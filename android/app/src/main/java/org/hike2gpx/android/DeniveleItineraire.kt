package org.hike2gpx.android

/**
 * L'état du dénivelé d'un itinéraire : un nouvel itinéraire (nouveaux points,
 * autre destination) le remet à zéro, tandis qu'un recalcul GPS réutilise la
 * demande ou le résultat déjà obtenu. Le jeton rendu par [demander] écarte le
 * résultat d'un calcul devenu caduc entre-temps.
 */
class DeniveleItineraire {
    /** Le profil calculé pour l'itinéraire courant, ou null tant qu'il manque. */
    var profil: ProfilAltimetrique? = null
        private set
    /** La ligne « Dénivelé : …   Durée : … », ou la raison de l'indisponibilité. */
    var ligne: String? = null
        private set
    /** Vrai dès qu'un calcul a été demandé pour l'itinéraire courant. */
    var demande = false
        private set
    private var version = 0

    /** Nouvel itinéraire : tout calcul en cours devient caduc et sera ignoré. */
    fun recommencer() {
        version += 1
        profil = null
        ligne = null
        demande = false
    }

    /**
     * Réserve la demande si elle n'a pas déjà été faite pour cet itinéraire ;
     * rend son jeton, ou null si un calcul existe déjà (en cours ou fini).
     */
    fun demander(): Int? {
        if (demande) return null
        demande = true
        return version
    }

    /** Vrai si le résultat d'une demande à ce jeton concerne encore l'itinéraire courant. */
    fun accepte(jeton: Int): Boolean = jeton == version

    /** Enregistre le résultat d'une demande acceptée ; [profil] est null en cas d'échec. */
    fun terminer(profil: ProfilAltimetrique?, ligne: String) {
        this.profil = profil
        this.ligne = ligne
    }
}
