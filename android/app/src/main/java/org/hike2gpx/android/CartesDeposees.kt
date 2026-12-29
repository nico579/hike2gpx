package org.hike2gpx.android

import java.io.File

/** Une carte déposée par l'utilisateur : un ou plusieurs fichiers affichés ensemble. */
data class CarteDeposee(val nom: String, val titre: String, val fichiers: List<File>) {
    /** La clé du fond dans les réglages, distincte de celles des cartes en ligne et des PC. */
    val cle: String get() = CartesDeposees.PREFIXE + nom
}

/**
 * Les cartes que l'utilisateur copie lui-même, par USB ou avec un gestionnaire
 * de fichiers, dans Android/media/<application>/cartes :
 *
 *   cartes/scan25-var.mbtiles          une carte, « scan25-var »
 *   cartes/Vosges/nord.mbtiles         une seule carte, « Vosges »,
 *   cartes/Vosges/sud.mbtiles          en deux morceaux
 *
 * Ce dossier appartient à l'application (lu par son chemin, sans permission) et
 * reste ouvert aux autres, contrairement à Android/data depuis Android 11.
 */
object CartesDeposees {
    const val PREFIXE = "dossier:"
    const val DOSSIER = "cartes"

    fun estDeposee(cle: String): Boolean = cle.startsWith(PREFIXE)

    /** Les cartes de ces dossiers (téléphone, puis carte SD) ; un même sous-dossier des deux côtés n'en fait qu'une. */
    fun lister(dossiers: List<File>): List<CarteDeposee> =
        dossiers.flatMap { (it.listFiles() ?: emptyArray()).toList() }
            .filterNot { it.name.startsWith(".") }
            .groupBy { it.name }
            .mapNotNull { (nom, entrees) ->
                val fichiers = entrees.flatMap { e -> e.walkTopDown().filter(::estCarte) }.sortedBy { it.path }
                val titre = if (entrees.any { it.isDirectory }) nom else nom.substringBeforeLast('.')
                if (fichiers.isEmpty()) null else CarteDeposee(nom, titre, fichiers)
            }
            .sortedBy { it.titre.lowercase() }

    /** « ._nom » est le fichier annexe que macOS sème à côté de chaque copie. */
    private fun estCarte(f: File): Boolean =
        f.isFile && !f.name.startsWith(".") && f.extension.lowercase() in setOf("mbtiles", "map")
}
