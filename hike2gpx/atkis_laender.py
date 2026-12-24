"""Le Basis-DLM des seize Länder, pour fabriquer les cases allemandes sur le
serveur.

En ligne, le lecteur ATKIS (providers/atkis.py) interroge par petite emprise
les WFS de Bavière et de Thuringe et les tuiles vectorielles de basemap.de ;
une case entière en demanderait des dizaines de milliers. basemap.de publie
aussi le Basis-DLM de chaque Land en un GeoPackage, au modèle de données de
ses tuiles, en WGS 84, refait chaque jour (« basisviews ») : une seule source,
un seul format pour toute l'Allemagne.

1. les Länder qui touchent l'emprise (BORNES) et le fichier du jour de
   chacun, d'après la liste du dossier de téléchargement ;
2. le GeoPackage du Land (de 38 Mo pour Brême à 3,6 Go pour la Bavière), en
   plages parallèles ;
3. de sa table verkehrslinie_bdlm, seules les classes de chemins que garde le
   lecteur en ligne (basemap_atkis.CLASSES) sont gardées, dans une petite
   base avec son index RTree ;
4. les chemins d'une emprise, lus par l'index RTree (en_bloc.lignes_gpkg).

Les tronçons portent leur Land et leur niveau, comme ceux des tuiles de
basemap.de, mais pas de « bords » : ce sont les objets entiers, non coupés
en tuiles. Licence : celle de chaque Land, le plus souvent la Datenlizenz
Deutschland (dl-de/by-2-0 ou zero-2-0), liée depuis basemap.de/open-data.
"""
from __future__ import annotations

import logging
import re
import urllib.error
from pathlib import Path

from . import __version__, en_bloc
from .providers.basemap_atkis import CLASSES

journal = logging.getLogger(__name__)
LISTE = "https://basemap.de/dienste/opendata/basisviews/"
AGENT = {"User-Agent": f"hike2gpx/{__version__} (Basis-DLM des Länder)"}
EPSG = 4326
DOSSIER = "atkis-laender"           # « atkis » est le cache des tuiles du mode en ligne
PLAGES = 8
SOURCE, TABLE, GEOMETRIE, CLE = "verkehrslinie_bdlm", "Weg", "geom", "fid"
# Emprise de chaque Land (sud, ouest, nord, est), un peu élargie : un Land de
# trop ne coûte qu'un téléchargement, un Land oublié laisserait un trou.
BORNES = {
    "BW": (47.45, 7.45, 49.85, 10.55), "BY": (47.2, 8.9, 50.65, 13.9), "BE": (52.3, 13.05, 52.7, 13.8),
    "BB": (51.3, 11.2, 53.6, 14.8), "HB": (53.0, 8.45, 53.65, 9.0), "HH": (53.35, 8.1, 54.0, 10.35),
    "HE": (49.35, 7.75, 51.7, 10.3), "MV": (53.1, 10.55, 54.7, 14.45), "NI": (51.25, 6.6, 53.95, 11.65),
    "NW": (50.3, 5.85, 52.55, 9.5), "RP": (48.95, 6.1, 50.95, 8.55), "SL": (49.1, 6.35, 49.65, 7.45),
    "SN": (50.15, 11.85, 51.7, 15.05), "ST": (50.9, 10.55, 53.05, 13.2), "SH": (53.35, 7.85, 55.1, 11.35),
    "TH": (50.2, 9.85, 51.65, 12.65),
}
_FICHIER = re.compile(r'href="(basisviews_bdlm_([A-Z]{2})_EPSG4326_(\d{4}-\d{2}-\d{2})\.gpkg)"')


def _texte(url: str) -> str:
    return en_bloc.lire(url, lambda corps: corps.decode("utf-8", "replace"), entetes=AGENT,
                        nom="Basis-DLM : liste des fichiers")


def _taille(url: str) -> int:
    return en_bloc.taille(url)      # une seule copie, qui échoue sans Content-Length (audit A04)


def fichiers(lire=_texte) -> dict:
    """{Land: {"date", "url"}} : le fichier le plus récent de chaque Land."""
    resultat = {}
    for nom, land, date in _FICHIER.findall(lire(LISTE)):
        if land in BORNES and date > resultat.get(land, {}).get("date", ""):
            resultat[land] = {"date": date, "url": LISTE + nom}
    if not resultat:
        raise en_bloc.ErreurArchive("Aucun fichier du Basis-DLM dans la liste de basemap.de.")
    return resultat


def laender_de_zone(sud: float, ouest: float, nord: float, est: float) -> list:
    """Les Länder dont l'emprise touche celle-ci."""
    return sorted(land for land, (s, o, n, e) in BORNES.items()
                  if s <= nord and n >= sud and o <= est and e >= ouest)


def _base(dossier, land: str, fichier: dict) -> Path:
    return Path(dossier) / DOSSIER / f"{land}_{fichier['date']}.chemins.sqlite"


def geopackage(dossier, land: str, fichier: dict, taille=None) -> Path:
    """Les chemins du Land à la date du fichier, téléchargés une fois et gardés
    dans dossier/atkis-laender ; les dates plus anciennes du Land sont
    effacées."""
    def fabriquer(travail: Path, cible: Path) -> None:
        complet = travail / fichier["url"].rsplit("/", 1)[-1]
        a_telecharger = {"url": fichier["url"], "octets": (taille or _taille)(fichier["url"]), "md5": None}
        journal.info("Basis-DLM : téléchargement de %s (%.0f Mo)", complet.name, a_telecharger["octets"] / 1e6)
        en_bloc.telecharger(a_telecharger, complet, essais=8, plages=PLAGES)
        journal.info("Basis-DLM %s : %d chemins gardés", land, _garder_les_chemins(complet, cible))
    return en_bloc.base_reduite(_base(dossier, land, fichier), f"{land}_*.chemins.sqlite", fabriquer)


def _garder_les_chemins(gpkg: Path, cible: Path) -> int:
    """Les voies des classes de chemins (CLASSES) et leur index RTree, avec les
    seules colonnes que lit la fusion ; fid reste la clé que rend l'index."""
    classes = sorted(CLASSES)
    return en_bloc.garder_couches(
        gpkg, cible, [(SOURCE, TABLE, "id TEXT, land TEXT, ebene INTEGER, klasse TEXT",
                       f"klasse IN ({', '.join('?' for _ in classes)})", classes)],
        geometrie=GEOMETRIE, cle=CLE)


class Lecteur:
    """Lecture des chemins du Basis-DLM d'une emprise dans les bases des
    Länder, pour fabrication.fabriquer(troncons={"atkis": ...}). La liste
    des fichiers n'est lue qu'une fois (en_bloc.reponse_gardee), et chaque
    Land n'est téléchargé qu'à la première emprise qui en a besoin."""

    def __init__(self, dossier):
        self.dossier = dossier
        self._fichiers = None
        self._bases = {}            # Land -> chemin

    def fichiers(self) -> dict:
        if self._fichiers is None:
            self._fichiers = en_bloc.reponse_gardee(self.dossier, f"{DOSSIER}/fichiers", lambda: fichiers())
        return self._fichiers

    def _geopackage(self, land: str) -> Path:
        """La base du Land. basemap.de refait ses fichiers chaque nuit et
        retire ceux de la veille : un fichier disparu (404) fait relire la
        liste, une fois. Les Länder déjà pris y gardent leur date, sans quoi
        l'étape suivante les retéléchargerait."""
        try:
            return geopackage(self.dossier, land, self.fichiers()[land])
        except urllib.error.HTTPError as exc:
            if exc.code != 404:
                raise
        pris = {l: f for l, f in self.fichiers().items() if _base(self.dossier, l, f).is_file()}
        en_bloc.oublier_reponse(self.dossier, f"{DOSSIER}/fichiers")
        self._fichiers = en_bloc.reponse_gardee(self.dossier, f"{DOSSIER}/fichiers", lambda: {**fichiers(), **pris})
        return geopackage(self.dossier, land, self.fichiers()[land])

    def laender(self, sud: float, ouest: float, nord: float, est: float) -> list:
        return [land for land in laender_de_zone(sud, ouest, nord, est) if land in self.fichiers()]

    def date(self, sud: float, ouest: float, nord: float, est: float) -> str | None:
        """L'édition pour le manifeste : le fichier le plus récent des Länder de l'emprise."""
        return max((self.fichiers()[land]["date"] for land in self.laender(sud, ouest, nord, est)), default=None)

    def preparer(self, sud: float, ouest: float, nord: float, est: float) -> None:
        """Télécharge d'avance les Länder de l'emprise, sans rien lire : l'étape
        « données » les range dans son artefact, et la fusion en damier ne
        s'active que si chaque lecteur de la case sait le faire."""
        for land in self.laender(sud, ouest, nord, est):
            if land not in self._bases:
                self._bases[land] = self._geopackage(land)

    def __call__(self, sud: float, ouest: float, nord: float, est: float) -> list:
        self.preparer(sud, ouest, nord, est)
        # Un tronçon qui passe la limite de deux Länder est dans les deux : une
        # seule fois, comme les lecteurs de la BDOT10k et de la BD TOPO (audit A08).
        vus, resultat = set(), []
        for land in self.laender(sud, ouest, nord, est):
            for (identifiant, ebene, klasse), k, pts in en_bloc.lignes_gpkg(
                    self._bases[land], TABLE, ("id", "ebene", "klasse"), EPSG, sud, ouest, nord, est,
                    geometrie=GEOMETRIE, cle=CLE):
                if (identifiant, k) in vus:
                    continue
                vus.add((identifiant, k))
                resultat.append({"id": f"DLM:{land}:{identifiant}:{k}", "land": land, "niveau": ebene or 0,
                                 "nature": CLASSES[klasse], "pts": pts})
        return resultat
