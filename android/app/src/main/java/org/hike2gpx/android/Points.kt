package org.hike2gpx.android

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Un point nommé posé sur la carte par un appui long : son nom, ses
 * coordonnées et l'instant où il a été ajouté (ms depuis 1970).
 */
data class PointNomme(val nom: String, val lat: Double, val lon: Double, val instant: Long = 0L) {
    val valide: Boolean
        get() = nom.isNotBlank() && lat.isFinite() && lon.isFinite() &&
            lat in -90.0..90.0 && lon in -180.0..180.0
}

/**
 * Les points nommés, gardés à côté des traces dans `points.json` : un tableau
 * JSON d'objets `{nom, lat, lon, instant}`, lisible et réparable à la main.
 * Une entrée abîmée est ignorée sans perdre les autres.
 */
object Points {
    fun charger(fichier: File): List<PointNomme> = try {
        if (fichier.isFile) lire(fichier.readText()) else emptyList()
    } catch (e: Exception) {
        emptyList()
    }

    fun enregistrer(fichier: File, points: List<PointNomme>) {
        fichier.parentFile?.mkdirs()
        fichier.writeText(ecrire(points))
    }

    fun ecrire(points: List<PointNomme>): String {
        val tableau = JSONArray()
        for (p in points) {
            if (!p.valide) continue
            tableau.put(JSONObject().apply {
                put("nom", p.nom.trim())
                put("lat", p.lat)
                put("lon", p.lon)
                put("instant", p.instant)
            })
        }
        return tableau.toString(2) + "\n"
    }

    fun lire(texte: String): List<PointNomme> {
        val tableau = JSONArray(texte)
        val points = mutableListOf<PointNomme>()
        for (i in 0 until tableau.length()) {
            val o = tableau.optJSONObject(i) ?: continue
            val point = PointNomme(
                o.optString("nom").trim(),
                o.optDouble("lat", Double.NaN),
                o.optDouble("lon", Double.NaN),
                o.optLong("instant", 0L),
            )
            if (point.valide) points.add(point)
        }
        return points
    }
}
