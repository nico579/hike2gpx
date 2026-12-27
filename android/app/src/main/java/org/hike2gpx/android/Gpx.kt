package org.hike2gpx.android

import org.json.JSONArray
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Le tracé GeoJSON [lon, lat, alt] en GPX 1.1, une trace d'un seul segment. */
object Gpx {
    private val POINT = Regex("<trkpt\\b([^>]*)>(.*?)</trkpt>", RegexOption.DOT_MATCHES_ALL)
    private val LAT = Regex("\\blat=\"([^\"]+)\"")
    private val LON = Regex("\\blon=\"([^\"]+)\"")
    private val ELE = Regex("<ele>([^<]+)</ele>")
    private val TIME = Regex("<time>([^<]+)</time>")
    private val WPT = Regex("<wpt\\b([^>]*)>(.*?)</wpt>", RegexOption.DOT_MATCHES_ALL)
    private val NAME = Regex("<name>([^<]*)</name>")

    fun ecrire(coordonnees: JSONArray, nom: String = "hike2gpx"): String {
        val gpx = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            .append("<gpx version=\"1.1\" creator=\"hike2gpx\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
            .append("<trk><name>").append(echapper(nom)).append("</name><trkseg>\n")
        for (i in 0 until coordonnees.length()) {
            val p = coordonnees.getJSONArray(i)
            gpx.append("<trkpt lat=\"").append(p.getDouble(1)).append("\" lon=\"").append(p.getDouble(0)).append("\">")
            if (p.length() > 2) gpx.append("<ele>").append(p.getDouble(2)).append("</ele>")
            gpx.append("</trkpt>\n")
        }
        return gpx.append("</trkseg></trk></gpx>\n").toString()
    }

    /**
     * Plusieurs segments dans une même trace, un `<trkseg>` chacun : c'est ce
     * qu'un KML importé devient pour rester dans `traces/`, ses segments sans
     * le trait qui les joint. Les points s'écrivent sans altitude, comme ils
     * sont lus, et se relisent avec [lireTrace].
     */
    fun ecrireSegments(segments: List<List<Pair<Double, Double>>>, nom: String = "hike2gpx"): String {
        val gpx = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            .append("<gpx version=\"1.1\" creator=\"hike2gpx\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
            .append("<trk><name>").append(echapper(nom)).append("</name>\n")
        for (segment in segments) {
            gpx.append("<trkseg>\n")
            for ((lat, lon) in segment)
                gpx.append("<trkpt lat=\"").append(lat).append("\" lon=\"").append(lon).append("\"></trkpt>\n")
            gpx.append("</trkseg>\n")
        }
        return gpx.append("</trk></gpx>\n").toString()
    }

    /**
     * Une trace enregistrée, avec l'heure de chaque point (Locus Map les garde
     * aussi) : le GPX produit se relit dans les autres applications. [description]
     * porte le dénivelé gpx2elev quand il a été calculé à l'export.
     * [pointsNommes] sont les points nommés posés pendant la trace, écrits en
     * balises `<wpt>` avant la trace, comme le veut le format GPX.
     */
    fun ecrireTrace(points: List<PointTrace>, nom: String = "hike2gpx",
                    description: String? = null,
                    pointsNommes: List<PointNomme> = emptyList()): String {
        val heure = heureUtc()
        val gpx = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            .append("<gpx version=\"1.1\" creator=\"hike2gpx\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        for (w in pointsNommes) ecrireWpt(gpx, w, heure)
        gpx.append("<trk><name>").append(echapper(nom)).append("</name>")
        if (description != null) gpx.append("<desc>").append(echapper(description)).append("</desc>")
        gpx.append("<trkseg>\n")
        for (p in points) {
            gpx.append("<trkpt lat=\"").append(p.lat).append("\" lon=\"").append(p.lon).append("\">")
            p.altitude?.let { gpx.append("<ele>").append(it).append("</ele>") }
            gpx.append("<time>").append(heure.format(Date(p.instant))).append("</time>")
            gpx.append("</trkpt>\n")
        }
        return gpx.append("</trkseg></trk></gpx>\n").toString()
    }

    /**
     * Des points nommés seuls, en GPX 1.1 : un `<wpt>` par point, sans trace.
     * Le fichier se relit avec [lirePointsNommes] et s'importe dans d'autres
     * applications comme dans hike2gpx.
     */
    fun ecrirePoints(points: List<PointNomme>): String {
        val heure = heureUtc()
        val gpx = StringBuilder("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n")
            .append("<gpx version=\"1.1\" creator=\"hike2gpx\" xmlns=\"http://www.topografix.com/GPX/1/1\">\n")
        for (w in points) ecrireWpt(gpx, w, heure)
        return gpx.append("</gpx>\n").toString()
    }

    private fun heureUtc() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("UTC")
    }

    private fun ecrireWpt(gpx: StringBuilder, w: PointNomme, heure: SimpleDateFormat) {
        if (!w.valide) return
        gpx.append("<wpt lat=\"").append(w.lat).append("\" lon=\"").append(w.lon).append("\"><name>")
            .append(echapper(w.nom.trim())).append("</name>")
        if (w.instant > 0) gpx.append("<time>").append(heure.format(Date(w.instant))).append("</time>")
        gpx.append("</wpt>\n")
    }

    /** Relit un GPX de l'historique : latitude, longitude, altitude et heure des points. */
    fun lireTrace(texte: String): List<PointTrace> {
        val heure = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return POINT.findAll(texte).mapNotNull { point ->
            val attributs = point.groupValues[1]
            val corps = point.groupValues[2]
            val lat = LAT.find(attributs)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
            val lon = LON.find(attributs)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
            val altitude = ELE.find(corps)?.groupValues?.get(1)?.toDoubleOrNull()
            val instant = TIME.find(corps)?.groupValues?.get(1)?.let {
                try {
                    heure.parse(it)?.time
                } catch (e: Exception) {
                    null
                }
            } ?: 0L
            PointTrace(lat, lon, altitude, instant)
        }.toList()
    }

    /** Relit les points nommés d'un GPX (ses balises `<wpt>`), dans l'ordre du fichier. */
    fun lirePointsNommes(texte: String): List<PointNomme> {
        val heure = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply {
            timeZone = TimeZone.getTimeZone("UTC")
        }
        return WPT.findAll(texte).mapNotNull { w ->
            val attributs = w.groupValues[1]
            val corps = w.groupValues[2]
            val lat = LAT.find(attributs)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
            val lon = LON.find(attributs)?.groupValues?.get(1)?.toDoubleOrNull() ?: return@mapNotNull null
            val nom = NAME.find(corps)?.groupValues?.get(1)?.let(::desEchapper)?.trim()
                ?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val instant = TIME.find(corps)?.groupValues?.get(1)?.let {
                try {
                    heure.parse(it)?.time
                } catch (e: Exception) {
                    null
                }
            } ?: 0L
            PointNomme(nom, lat, lon, instant).takeIf { it.valide }
        }.toList()
    }

    fun enrichir(points: List<PointTrace>, relief: ModeleTerrain): Pair<List<PointTrace>, ProfilAltimetrique> =
        enrichir(points, listOf(relief.enSource(Mapterhorn.NOM)))

    /**
     * Remplace l'altitude GPS par celle de gpx2elev et calcule le profil, avec
     * la première des [sources] qui couvre toute la trace (IGN LiDAR HD, puis
     * Mapterhorn). Sans aucune, [ErreurDenivele] : l'appelant garde alors le
     * GPX d'origine.
     */
    fun enrichir(points: List<PointTrace>, sources: List<SourceRelief>): Pair<List<PointTrace>, ProfilAltimetrique> {
        if (points.size < 2) throw ErreurDenivele("tracé trop court")
        val lats = DoubleArray(points.size) { points[it].lat }
        val lons = DoubleArray(points.size) { points[it].lon }
        val (source, valeurs) = Denivele.obtenir(sources, lats, lons)
        val profil = Denivele.calculer(points.map { doubleArrayOf(it.lon, it.lat) }, listOf(source))
        return points.mapIndexed { i, p -> p.copy(altitude = valeurs[i]) } to profil
    }

    private fun echapper(texte: String) = texte
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun desEchapper(texte: String) = texte
        .replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&apos;", "'")
        .replace("&amp;", "&")
}
