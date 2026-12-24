"""Un lot enrichi fabriqué en étapes sur plusieurs machines : calcul, K parts
de calques, fin. Le résultat doit être celui d'une fabrication d'un seul tenant.

E0_N45 prenait 4 h 14 d'une traite, dont près d'une heure et demie de calques :
répartis sur K machines, la plus longue tâche laisse de la marge sous les 6 h.
"""
import gzip
import json
import shutil
import sqlite3

import pytest

from hike2gpx import fabrication, geofabrik, lot

from test_fabrication import CHEMIN_IGN, REGIONS, ZONE, Compilation, Installation


@pytest.fixture
def compilation(monkeypatch):
    from hike2gpx import brouter, relief

    def compiler(inst, pbf, dossier, *, relief=None, tas="1g"):
        (dossier / "segments").mkdir(parents=True)
        (dossier / "segments" / "E5_N40.rd5").write_bytes(b"rd5 enrichie")
        return dossier / "segments"
    monkeypatch.setattr(brouter, "fabriquer_tuiles", compiler)
    monkeypatch.setattr(relief, "fabriquer", lambda inst, boite, dossier, cache, **o: dossier / "bef")


def fabriquer(tmp_path, sortie, etape="tout", part=None):
    return fabrication.fabriquer(tmp_path / "donnees", Compilation(), "E5_N40", sortie, zone=ZONE,
                                 fournisseurs=["ign"], troncons={"ign": lambda *b: [CHEMIN_IGN]},
                                 editions={"ign": "2026-09-15"}, etape=etape, part=part)


def contenu(dossier):
    with sqlite3.connect(dossier / "calques.mbtiles") as base:
        tuiles = sorted(base.execute("SELECT * FROM tiles"))
        metadonnees = dict(base.execute("SELECT name, value FROM metadata"))
    with gzip.open(dossier / "franchissements.json.gz", "rt", encoding="utf-8") as f:
        franchissements = json.load(f)
    manifeste = json.loads((dossier / "manifest.json").read_text(encoding="utf-8"))
    return {"tuiles": tuiles, "metadonnees": metadonnees, "franchissements": franchissements,
            "rd5": (dossier / "E5_N40.rd5").read_bytes(),
            "sources": manifeste["sources"], "fournisseurs": manifeste["fournisseurs"],
            "fichiers": sorted(f["nom"] for f in manifeste["fichiers"])}


def test_en_etapes_comme_d_un_seul_tenant(tmp_path, osm_installe, compilation):
    d_un_tenant = tmp_path / "tout"
    fabriquer(tmp_path, d_un_tenant)
    reparti, k = tmp_path / "reparti", 3
    assert fabriquer(tmp_path, reparti, "calcul") is None
    assert (reparti / fabrication.ETAT_CALCUL).is_file()
    for i in range(1, k + 1):
        # Chaque part sur sa machine : une copie du dossier, comme un artefact.
        machine = tmp_path / f"machine{i}"
        shutil.copytree(reparti, machine)
        assert fabriquer(tmp_path, machine, "calques", (i, k)) is None
        for nom in (fabrication.nom_part(i, k), fabrication.nom_part(i, k) + ".json"):
            shutil.copy(machine / nom, reparti / nom)
    assert fabriquer(tmp_path, reparti, "fin", (k, k)).name == "manifest.json"
    attendu, obtenu = contenu(d_un_tenant), contenu(reparti)
    assert obtenu["tuiles"] and obtenu == attendu
    # Rien des étapes ne part avec le lot.
    assert sorted(p.name for p in reparti.iterdir() if p.is_file()) == sorted(
        p.name for p in d_un_tenant.iterdir() if p.is_file())


def test_la_fin_refuse_des_calques_incomplets(tmp_path, osm_installe, compilation):
    reparti = tmp_path / "reparti"
    fabriquer(tmp_path, reparti, "calcul")
    fabriquer(tmp_path, reparti, "calques", (1, 2))
    with pytest.raises(fabrication.ErreurEtape, match=r"il manque calques\.2-2\.mbtiles"):
        fabriquer(tmp_path, reparti, "fin", (2, 2))
    assert not (reparti / "manifest.json").exists()


def test_les_calques_sans_calcul_disent_ce_qui_manque(tmp_path, osm_installe, compilation):
    with pytest.raises(fabrication.ErreurEtape, match="calcul"):
        fabriquer(tmp_path, tmp_path / "vide", "calques", (1, 2))


@pytest.fixture
def lancer(tmp_path, osm_installe, monkeypatch):
    """bundles --stage ETAPE pour E5_N40, comme une tâche du serveur."""
    monkeypatch.setattr(geofabrik, "age_s", lambda e: 0)
    monkeypatch.setattr(geofabrik, "regions_attendues", lambda dossier: REGIONS)
    lignes = []

    def lancer(etape, part=None, installation=None, edition=lambda *zone: "2026-09-15", **options):
        return fabrication.fabriquer_lots(
            tmp_path / "donnees", installation or Compilation(), ["E5_N40"], tmp_path / "lots", zone=ZONE,
            fournisseurs=["ign"], troncons={"ign": lambda *b: [CHEMIN_IGN]}, editions={"ign": edition},
            ecrire=lignes.append, etape=etape, part=part, **options)["E5_N40"]
    lancer.lignes = lignes
    return lancer


def sans_reseau(*a, **o):
    raise geofabrik.ErreurExtrait("L'index des régions de Geofabrik n'a pas pu être lu.")


def test_la_suite_reprend_ce_que_le_calcul_a_decide(tmp_path, compilation, lancer, monkeypatch):
    # Le 2026-12-20, une machine qui ne joignait pas Geofabrik a conclu « rien à
    # faire » à la fin d'E15_N50 : tâche verte, et l'ancien lot republié. Une
    # autre a échoué pour avoir redemandé aux calques l'édition d'ATKIS.
    assert lancer("calcul") == "calcul fait"
    demander = lambda *zone: pytest.fail("édition redemandée")  # noqa: E731
    monkeypatch.setattr(fabrication, "renouveler_extraits", demander)
    for i in (1, 2):
        assert lancer("calques", (i, 2), edition=demander) == "calques fait"
    monkeypatch.setattr(geofabrik, "regions_attendues", sans_reseau)
    assert lancer("fin", (2, 2), edition=demander) == "fabriqué"
    manifeste = json.loads((tmp_path / "lots" / "E5_N40" / "manifest.json").read_text(encoding="utf-8"))
    assert manifeste["fournisseurs"] == ["ign"] and manifeste["sources"]["bdtopo"] == "2026-09-15"
    assert manifeste["sources"]["osm"] == "2026-10-25T21:21:21Z"
    assert sorted(p.name for p in (tmp_path / "lots").iterdir()) == ["E5_N40"], "aucun reste des étapes"


@pytest.mark.parametrize("etape", ["tout", "donnees", "calcul"])
def test_sans_index_aucune_etape_ne_conclut(tmp_path, compilation, lancer, monkeypatch, etape):
    monkeypatch.setattr(geofabrik, "regions_attendues", sans_reseau)
    assert lancer(etape).startswith("erreur : L'index des régions")
    assert not list((tmp_path / "lots").rglob("manifest.json")), "surtout pas un lot vide"


@pytest.mark.parametrize("etape", ["calques", "fin"])
def test_sans_calcul_la_suite_est_en_erreur(lancer, etape):
    assert "n'a pas laissé" in lancer(etape, (1, 2)), "ni « rien à faire », ni tâche verte"


def test_un_lot_deja_complet_ne_laisse_rien_a_faire_a_la_suite(tmp_path, compilation, lancer, monkeypatch):
    # Un lot à jour : le calcul le dit, les calques et la fin le lisent. La fin,
    # sans extrait sur sa machine, le croyait à refaire et échouait.
    assert lancer("tout") == "fabriqué" and lancer("calcul") == "à jour"
    monkeypatch.setattr(geofabrik, "extraits_de_tuile", lambda dossier, i, j: [])
    assert lancer("calques", (1, 2)) == "rien à faire" and lancer("fin", (2, 2)) == "rien à faire"
    assert "lot à jour" in lancer.lignes[-1]
    assert sorted(p.name for p in (tmp_path / "lots").iterdir()) == ["E5_N40"]


def test_un_lot_osm_se_fait_en_entier_au_calcul(tmp_path, lancer, monkeypatch):
    monkeypatch.setattr(geofabrik, "regions_attendues", lambda dossier: REGIONS[1:])       # hors de France
    monkeypatch.setattr(fabrication, "regions_a_installer", lambda dossier, zone: [])
    assert lancer("calcul", installation=Installation()) == "fabriqué"
    monkeypatch.setattr(geofabrik, "regions_attendues", sans_reseau)
    assert lancer("calques", (1, 2)) == "rien à faire" and lancer("fin", (2, 2)) == "rien à faire"
    assert "lot OSM" in lancer.lignes[-1] and (tmp_path / "lots" / "E5_N40" / "manifest.json").is_file()


def test_assembler_reprend_tuiles_et_champs(tmp_path):
    import shapely
    boite = lot.boite_case("E5_N40")
    parts = []
    for k, (lon, lat) in enumerate(((6.015, 43.315), (6.315, 43.615))):
        chemin = tmp_path / f"p{k}.mbtiles"
        calques = lot.Calques(chemin, "p", boite, "")
        x10, y10 = lot.tuile_du_point(lot.ZOOM_BLOC, lon, lat)
        calques.ajouter_bloc(x10, y10, {"voies": [(shapely.LineString([(lon - 0.005, lat - 0.005),
                                                                        (lon + 0.005, lat + 0.005)]),
                                                     {"id": k, "genre" if k else "nature": "x"})]})
        calques.fermer()
        parts.append(chemin)
    total = lot.assembler_calques(parts, tmp_path / "tout.mbtiles", "tout", boite, "")
    with sqlite3.connect(tmp_path / "tout.mbtiles") as base:
        assert base.execute("SELECT COUNT(*) FROM tiles").fetchone()[0] == total > 1
        champs = json.loads(base.execute("SELECT value FROM metadata WHERE name='json'").fetchone()[0])
    assert champs["vector_layers"][0]["fields"] == {"id": "Number", "nature": "String", "genre": "String"}


def test_une_etape_inconnue_est_refusee_d_emblee(tmp_path):
    # Audit BRouter B09 (2026-11-13) : elle retombait sur la relecture de
    # l'état, puis reconstruisait tous les calques sans rien dire.
    with pytest.raises(ValueError, match="étape inconnue"):
        fabrication.fabriquer(tmp_path, None, "E5_N40", tmp_path / "lot", etape="calque")
