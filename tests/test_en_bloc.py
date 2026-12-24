"""Les réponses des services nationaux, gardées d'une étape à l'autre d'un lot."""
import pytest

from hike2gpx import (atkis_laender, bdot10k_powiaty, bdtopo_regions, en_bloc, swisstlm3d_national,
                      zabaged_national)

CASE = (50.0, 10.0, 55.0, 15.0)
EDITION = {"nom": "x_2026-02", "date": "2026-02-01", "fichiers": [{"url": "https://x/x.zip", "octets": 1, "md5": None}]}


@pytest.mark.parametrize(("module", "reponses"), [
    (bdtopo_regions, {"regions_de_zone": ["R44"], "derniere_edition": EDITION}),
    (zabaged_national, {"derniere_edition": EDITION}),
    (swisstlm3d_national, {"derniere_edition": EDITION}),
    (bdot10k_powiaty, {"powiats_de_zone": [{"teryt": "0201", "date": "2026-02-01", "url": "https://x/x.zip"}]}),
    (atkis_laender, {"fichiers": {"BY": {"date": "2026-02-01", "url": "https://x/BY.gpkg"}}}),
], ids=lambda v: getattr(v, "__name__", "").rsplit(".", 1)[-1])
def test_les_etapes_suivantes_ne_redemandent_rien_aux_services(tmp_path, monkeypatch, module, reponses):
    # Le 2026-12-20, trois parts de calques ont échoué pour avoir redemandé à
    # basemap.de une liste que l'étape « données » venait de lire. Seul le
    # lecteur polonais gardait la sienne ; les cinq le font désormais.
    demandes = []
    for nom, reponse in reponses.items():
        monkeypatch.setattr(module, nom, lambda *a, nom=nom, reponse=reponse: demandes.append(nom) or reponse)
    monkeypatch.setattr(module, "geopackage", lambda dossier, *a: tmp_path / "base.sqlite")
    for _ in range(3):              # « données », « calcul », une part de calques : un lecteur neuf chacune
        lecteur = module.Lecteur(tmp_path)
        assert lecteur.date(*CASE) == "2026-02-01"
        lecteur.preparer(*CASE)
    assert sorted(demandes) == sorted(reponses), "une seule fois chaque service"


def test_une_reponse_gardee_se_relit_au_bout_d_une_semaine(tmp_path, monkeypatch):
    reponses = iter(["lundi", "dimanche"])
    demander = lambda: next(reponses)  # noqa: E731
    assert en_bloc.reponse_gardee(tmp_path, "service/edition", demander) == "lundi"
    assert en_bloc.reponse_gardee(tmp_path, "service/edition", demander) == "lundi"
    maintenant = en_bloc.time.time()
    monkeypatch.setattr(en_bloc.time, "time", lambda: maintenant + en_bloc.REPONSE_TTL_S + 1)
    assert en_bloc.reponse_gardee(tmp_path, "service/edition", demander) == "dimanche"


def test_un_service_en_echec_ne_laisse_rien_de_garde(tmp_path):
    def panne():
        raise OSError("Network is unreachable")
    with pytest.raises(OSError):
        en_bloc.reponse_gardee(tmp_path, "service/edition", panne)
    assert en_bloc.reponse_gardee(tmp_path, "service/edition", lambda: "neuve") == "neuve"


def test_sans_dossier_la_reponse_n_est_pas_gardee():
    # La tâche « bdtopo » du serveur cherche les éditions sans dossier de données.
    reponses = iter([1, 2])
    assert [en_bloc.reponse_gardee(None, "x", lambda: next(reponses)) for _ in range(2)] == [1, 2]


def test_la_liste_des_laender_se_retente_et_ne_peut_pas_etre_vide(monkeypatch):
    # Seul service des cinq interrogé sans nouvel essai ; et une page sans aucun
    # fichier donnait une Allemagne sans chemins officiels, sans rien dire.
    essais = []

    class Reponse:
        def __enter__(self):
            return self

        def __exit__(self, *exc):
            return False

        def read(self):
            return b'<a href="basisviews_bdlm_BY_EPSG4326_2026-12-13.gpkg">'

    def ouvrir(demande, timeout):
        essais.append(timeout)
        if len(essais) < 3:
            raise OSError("Network is unreachable")
        return Reponse()
    monkeypatch.setattr(en_bloc.urllib.request, "urlopen", ouvrir)
    monkeypatch.setattr(en_bloc.time, "sleep", lambda s: None)
    assert atkis_laender.fichiers()["BY"]["date"] == "2026-12-13" and len(essais) == 3
    with pytest.raises(en_bloc.ErreurArchive, match="basemap.de"):
        atkis_laender.fichiers(lambda url: "<html>en travaux</html>")
