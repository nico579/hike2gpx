package org.hike2gpx.android

import org.json.JSONArray
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Un point retenu dans une trace GPS, avec son instant (ms depuis 1970). */
data class PointTrace(val lat: Double, val lon: Double, val altitude: Double?, val instant: Long,
                      val vitesseMs: Double? = null)

data class BilanMouvement(val distanceM: Double, val dureeMs: Long) {
    val vitesseMoyenneKmh: Double?
        get() = if (dureeMs > 0) distanceM / (dureeMs / 1_000.0) * 3.6 else null
}

/** La distance en mètres entre deux points, formule de haversine (rayon terrestre moyen). */
/**
 * L'intervalle à demander au GPS, en millisecondes, pour un filtre de trace de
 * [dureeMin] ms : une seconde de moins, car une position arrivée à 9,99 s serait
 * refusée par un filtre de 10 s et la suivante ne viendrait qu'à 20 s. Jamais
 * moins d'une seconde. Demander plus souvent que le filtre ne garde réveillerait
 * le processeur pour rien, écran éteint.
 */
fun intervalleGps(dureeMin: Long?): Long = maxOf(1_000L, (dureeMin ?: 1_000L) - 1_000L)

/**
 * La distance minimale à demander au GPS, en mètres, pour un filtre de trace
 * de [distanceMin] mètres : un demi-mètre de moins, pour qu'un point calculé
 * par le GPS tout juste à la distance ne soit pas refusé par le filtre
 * (haversine). Zéro quand aucune distance n'est exigée.
 */
fun distanceGps(distanceMin: Double?): Float =
    if (distanceMin == null || distanceMin <= 0.0) 0f
    else maxOf(0.0, distanceMin - 0.5).toFloat()

fun distanceMetres(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val rayon = 6_371_000.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) +
        cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
    return 2 * rayon * asin(min(1.0, sqrt(a)))
}

private const val VITESSE_MOUVEMENT_MIN = 0.5       // m/s : seuil anti-pause
private const val INTERVALLE_MOUVEMENT_MAX = 120_000L

/**
 * Le filtre d'enregistrement de Locus Map : un point n'entre dans la trace
 * que si le GPS est assez précis (au plus [precisionMax] mètres de déviation),
 * et si [distanceMin] mètres et [dureeMin] millisecondes ont passé depuis le
 * point précédent. Le premier point n'a que la précision à respecter.
 *
 * Les fonctions sont pures : les tests les exercent sans réseau ni capteur.
 */
class TraceGps(
    var distanceMin: Double = 10.0,
    var dureeMin: Long = 10_000L,
    var precisionMax: Double = 100.0,
) {
    private val retenus = mutableListOf<PointTrace>()
    private val nommes = mutableListOf<PointNomme>()

    /** Le dénivelé gpx2elev de ce qui est déjà enregistré, ou null hors cache. */
    var profil: ProfilAltimetrique? = null

    /** Les points retenus, dans l'ordre. */
    val points: List<PointTrace> get() = retenus.toList()

    /** Les points nommés posés pendant la trace, dans l'ordre. */
    val pointsNommes: List<PointNomme> get() = nommes.toList()

    /**
     * Ajoute un point nommé à la trace : il n'entre pas dans le filtre du GPS
     * (son lieu est choisi sur la carte) et part dans le GPX final en `<wpt>`.
     * Rend le point retenu, ou null si le nom est vide ou le lieu invalide.
     */
    fun ajouterPointNomme(nom: String, lat: Double, lon: Double, instant: Long): PointNomme? {
        val propre = nom.trim().replace(Regex("\\s+"), " ")
        val point = PointNomme(propre, lat, lon, instant)
        if (!point.valide) return null
        nommes.add(point)
        return point
    }

    val taille: Int get() = retenus.size

    /** Le dernier point retenu, sans copier toute la trace. */
    val dernier: PointTrace? get() = retenus.lastOrNull()

    /** La longueur de la trace, en mètres. */
    val distance: Double
        get() = retenus.zipWithNext().sumOf {
            distanceMetres(it.first.lat, it.first.lon, it.second.lat, it.second.lon)
        }

    /** La durée entre le premier et le dernier point, en millisecondes, pauses comprises. */
    val duree: Long
        get() = if (retenus.size < 2) 0 else retenus.last().instant - retenus.first().instant

    /**
     * Distance et durée réellement en mouvement, d'après la vitesse fournie
     * par le GPS. Les intervalles lents et les trous GPS de plus de deux minutes
     * sont exclus ; sans vitesse GPS exploitable, le résultat reste indisponible
     * plutôt que de présenter une moyenne qui compterait les pauses.
     */
    val bilanMouvement: BilanMouvement
        get() {
            var distance = 0.0
            var duree = 0L
            for ((a, b) in retenus.zipWithNext()) {
                val intervalle = b.instant - a.instant
                if (intervalle <= 0L || intervalle > INTERVALLE_MOUVEMENT_MAX) continue
                val vitesse = when {
                    a.vitesseMs != null && b.vitesseMs != null -> minOf(a.vitesseMs, b.vitesseMs)
                    a.vitesseMs != null -> a.vitesseMs
                    b.vitesseMs != null -> b.vitesseMs
                    else -> continue
                }
                if (vitesse < VITESSE_MOUVEMENT_MIN) continue
                distance += distanceMetres(a.lat, a.lon, b.lat, b.lon)
                duree += intervalle
            }
            return BilanMouvement(distance, duree)
        }

    val vitesseMoyenneMouvementKmh: Double?
        get() = bilanMouvement.vitesseMoyenneKmh

    /**
     * Ajoute un point s'il passe le filtre. [precision] est la déviation
     * annoncée par le GPS, en mètres ; null quand le GPS ne la donne pas (le
     * point est alors accepté, comme le fait Locus).
     */
    fun ajouter(lat: Double, lon: Double, altitude: Double?, instant: Long,
                precision: Double?, vitesseMs: Double? = null): Boolean {
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0)
            return false
        if (precision != null && precision > precisionMax) return false
        val dernier = retenus.lastOrNull()
        if (dernier != null) {
            if (instant - dernier.instant < dureeMin) return false
            if (distanceMetres(dernier.lat, dernier.lon, lat, lon) < distanceMin) return false
        }
        val vitesseValide = vitesseMs?.takeIf { it.isFinite() && it >= 0.0 }
        retenus.add(PointTrace(lat, lon, altitude, instant, vitesseValide))
        return true
    }

    /** Le même ordre que les tracés de la page : [lon, lat, alt]. */
    fun geojson(): JSONArray = JSONArray().apply {
        retenus.forEach { p ->
            put(JSONArray().put(p.lon).put(p.lat).apply { p.altitude?.let { put(it) } })
        }
    }
}

/**
 * L'enregistrement en cours, gardé au niveau du processus : ServiceTrace y
 * verse les positions, l'écran s'y abonne pour dessiner. Une rotation, ou un
 * écran fermé pendant que le service tourne, ne perd ni les points ni l'état.
 *
 * Chaque point retenu s'ajoute aussi au journal `<trace>.gpx.journal`, une
 * ligne par point, synchronisée sur disque. Si Android tue le processus ou si
 * la batterie lâche en route, [recuperer] refait le GPX au lancement suivant ;
 * à l'arrêt normal, le GPX est écrit puis le journal effacé ([terminer]).
 *
 * Toutes les fonctions s'appellent sur le fil principal, sauf les lectures de
 * [trace] et de [fichier].
 */
object EnregistrementGps {
    @Volatile
    var trace: TraceGps? = null
        private set

    @Volatile
    var fichier: File? = null
        private set

    private var journal: FileOutputStream? = null
    private val observateurs = mutableSetOf<() -> Unit>()
    private val observateursPosition = mutableSetOf<(Double, Double, Float, Long) -> Unit>()

    val actif: Boolean get() = trace != null

    fun demarrer(trace: TraceGps, fichier: File) {
        fermerJournal()
        this.trace = trace
        this.fichier = fichier
        journal = try {
            FileOutputStream(journalDe(fichier), true)
        } catch (e: IOException) {
            null        // la trace continue en mémoire, comme avant le journal
        }
    }

    /** Une position reçue : filtre de la trace, journal, puis les écrans abonnés. */
    fun ajouter(lat: Double, lon: Double, altitude: Double?, instant: Long,
                precision: Double?, vitesseMs: Double? = null): Boolean {
        val trace = trace ?: return false
        if (!trace.ajouter(lat, lon, altitude, instant, precision, vitesseMs)) return false
        journal?.let { flux ->
            try {
                flux.write(ligne(trace.dernier!!))
                flux.fd.sync()
            } catch (e: IOException) {
                // disque plein ou retiré : le point reste en mémoire
            }
        }
        observateurs.toList().forEach { it() }
        return true
    }

    /**
     * Un point nommé posé pendant l'enregistrement : il entre dans la trace en
     * mémoire, au journal (`W;lat;lon;instant;nom`), et part dans le GPX final.
     */
    fun ajouterPointNomme(nom: String, lat: Double, lon: Double): PointNomme? {
        val trace = trace ?: return null
        val point = trace.ajouterPointNomme(nom, lat, lon, System.currentTimeMillis()) ?: return null
        journal?.let { flux ->
            try {
                flux.write(ligneNomme(point))
                flux.fd.sync()
            } catch (e: IOException) {
                // disque plein ou retiré : le point reste en mémoire
            }
        }
        return point
    }

    /** Arrête l'enregistrement ; le journal reste tant que le GPX n'est pas écrit. */
    fun arreter(): TraceGps? {
        val fini = trace
        trace = null
        fermerJournal()
        return fini
    }

    /** Le GPX de [fichier] est écrit : son journal ne sert plus. */
    fun terminer(fichier: File) {
        journalDe(fichier).delete()
    }

    fun abonner(observateur: () -> Unit) { observateurs.add(observateur) }

    fun desabonner(observateur: () -> Unit) { observateurs.remove(observateur) }

    /**
     * Une position brute reçue par ServiceTrace, même si le filtre de la trace
     * l'écarte : l'écran s'en sert pour le point bleu et l'itinéraire suivi,
     * sans demander un second GPS.
     */
    fun positionRecue(lat: Double, lon: Double, precision: Float, instant: Long) {
        observateursPosition.toList().forEach { it(lat, lon, precision, instant) }
    }

    fun abonnerPosition(observateur: (Double, Double, Float, Long) -> Unit) {
        observateursPosition.add(observateur)
    }

    fun desabonnerPosition(observateur: (Double, Double, Float, Long) -> Unit) {
        observateursPosition.remove(observateur)
    }

    private fun fermerJournal() {
        try {
            journal?.close()
        } catch (e: IOException) {
            // rien à sauver de plus
        }
        journal = null
    }

    fun journalDe(fichier: File) = File(fichier.parentFile, fichier.name + SUFFIXE)

    /** Une ligne du journal : latitude;longitude;altitude (vide si absente);instant. */
    fun ligne(p: PointTrace): ByteArray =
        "${p.lat};${p.lon};${p.altitude ?: ""};${p.instant};${p.vitesseMs ?: ""}\n".toByteArray(Charsets.US_ASCII)

    /** Une ligne du journal pour un point nommé : W;latitude;longitude;instant;nom. */
    private fun ligneNomme(p: PointNomme): ByteArray =
        "$MARQUE_POINT;${p.lat};${p.lon};${p.instant};${p.nom}\n".toByteArray(Charsets.UTF_8)

    /** Ce que porte un journal : les points de la trace et les points nommés posés en route. */
    data class JournalGps(val points: List<PointTrace>, val pointsNommes: List<PointNomme>)

    /** Les points d'un journal ; une dernière ligne coupée par l'arrêt brutal est ignorée. */
    fun lireJournal(journal: File): List<PointTrace> = lireJournalComplet(journal).points

    /** Tout un journal, points de trace et points nommés mêlés dans l'ordre d'écriture. */
    fun lireJournalComplet(journal: File): JournalGps {
        val points = mutableListOf<PointTrace>()
        val nommes = mutableListOf<PointNomme>()
        for (ligne in journal.readLines(Charsets.UTF_8)) {
            if (ligne.startsWith("$MARQUE_POINT;")) {
                val champs = ligne.split(';', limit = 5)
                if (champs.size != 5) continue
                val lat = champs[1].toDoubleOrNull() ?: continue
                val lon = champs[2].toDoubleOrNull() ?: continue
                val instant = champs[3].toLongOrNull() ?: continue
                PointNomme(champs[4].trim(), lat, lon, instant)
                    .takeIf { it.valide }?.let { nommes.add(it) }
                continue
            }
            val champs = ligne.split(';')
            if (champs.size !in 4..5) continue
            val lat = champs[0].toDoubleOrNull() ?: continue
            val lon = champs[1].toDoubleOrNull() ?: continue
            val instant = champs[3].toLongOrNull() ?: continue
            val vitesse = champs.getOrNull(4)?.toDoubleOrNull()
            points.add(PointTrace(lat, lon, champs[2].toDoubleOrNull(), instant, vitesse))
        }
        return JournalGps(points, nommes)
    }

    /**
     * Les traces interrompues de [dossier] : chaque journal resté sans
     * enregistrement en cours redevient un GPX, puis s'efface. Rend les GPX
     * refaits ; un journal vide s'efface sans rien produire.
     */
    fun recuperer(dossier: File): List<File> {
        if (actif) return emptyList()
        val journaux = dossier.listFiles { f -> f.isFile && f.name.endsWith(".gpx$SUFFIXE") }
            ?: return emptyList()
        return journaux.sortedBy { it.name }.mapNotNull { journal ->
            try {
                val contenu = lireJournalComplet(journal)
                val gpx = File(dossier, journal.name.removeSuffix(SUFFIXE))
                if (contenu.points.isNotEmpty())
                    gpx.writeText(Gpx.ecrireTrace(contenu.points, gpx.nameWithoutExtension,
                        pointsNommes = contenu.pointsNommes))
                journal.delete()
                if (contenu.points.isNotEmpty()) gpx else null
            } catch (e: IOException) {
                null    // illisible aujourd'hui : on réessaiera au prochain lancement
            }
        }
    }

    private const val SUFFIXE = ".journal"
    private const val MARQUE_POINT = "W"
}
