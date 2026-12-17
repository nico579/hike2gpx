package org.hike2gpx.android

/**
 * Les modes de l'écran qui demandent la position, et le profil d'écoute
 * associé. Chaque profil dit quels fournisseurs Android solliciter et à quel
 * rythme : c'est là que se joue l'essentiel de la batterie.
 */
enum class ModePosition {
    /** Carte au repos : rien à suivre activement, on ne fait qu'écouter passivement. */
    REPOS,
    /** Recentrage demandé par le bouton de position : un point précis, puis retour au repos. */
    RECENTRER,
    /** Itinéraire suivi depuis la position : GPS seul, au rythme du recalcul. */
    ITINERAIRE,
    /** Trace en cours : le service de premier plan tient le GPS, l'écran n'en redemande pas. */
    TRACE,
}

/** Ce que l'écran demande au LocationManager pour un mode donné. */
data class ProfilPosition(
    val gps: Boolean,
    val reseau: Boolean,
    val passif: Boolean,
    val intervalleMs: Long,
    val distanceM: Float,
)

/**
 * Le profil de chaque mode :
 * - REPOS : fournisseur passif seulement, qui reçoit les positions déjà
 *   calculées pour d'autres applications sans réveiller le GPS ni la radio ;
 * - RECENTRER : GPS et réseau chaque seconde, le temps de trouver le point
 *   (15 s au plus), puis on revient au repos ;
 * - ITINERAIRE : GPS seul toutes les 2 s et à partir de 4 m, sans le réseau ;
 *   les 4 m garantissent qu'un point délivré dépasse les 5 m qui déclenchent
 *   le recalcul ;
 * - TRACE : aucun fournisseur pour l'écran : ServiceTrace tient déjà le GPS au
 *   rythme du filtre de la trace et prévient l'écran à chaque position brute.
 */
fun profilPosition(mode: ModePosition): ProfilPosition = when (mode) {
    ModePosition.REPOS -> ProfilPosition(gps = false, reseau = false, passif = true,
        intervalleMs = 0L, distanceM = 0f)
    ModePosition.RECENTRER -> ProfilPosition(gps = true, reseau = true, passif = false,
        intervalleMs = 1_000L, distanceM = 0f)
    ModePosition.ITINERAIRE -> ProfilPosition(gps = true, reseau = false, passif = false,
        intervalleMs = 2_000L, distanceM = 4f)
    ModePosition.TRACE -> ProfilPosition(gps = false, reseau = false, passif = false,
        intervalleMs = 0L, distanceM = 0f)
}

/** Déplacement GPS à partir duquel l'itinéraire suivi est recalculé. */
const val SEUIL_RECALCUL_ITINERAIRE = 5.0

/**
 * Précision GPS au-delà de laquelle la position ne déplace pas le départ de
 * l'itinéraire suivi : un point trop imprécis ferait sauter le tracé pour rien.
 */
const val PRECISION_RECALCUL_ITINERAIRE = 100f

/** Vrai si la nouvelle position doit déplacer le départ de l'itinéraire suivi. */
fun doitRecalculerItineraire(distanceM: Double, precisionM: Float): Boolean =
    distanceM >= SEUIL_RECALCUL_ITINERAIRE &&
        (precisionM <= 0f || precisionM <= PRECISION_RECALCUL_ITINERAIRE)

/** Délai accordé au bouton de position pour obtenir un point précis avant de rendre le GPS. */
const val DELAI_RECHERCHE_POSITION_MS = 15_000L

/** Précision acceptée pour arrêter la recherche d'un point : au-delà, on attend encore. */
const val PRECISION_RECHERCHE_POSITION = 100f
