package org.hike2gpx.android

import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Les noms des traces enregistrées, dans `traces/` comme dans Téléchargements :
 * « 2026-10-02_12-50.gpx ». L'ancien nom « trace-20261002-125000.gpx » et le
 * format compact « 20261002-125000.gpx » restent relus pour les fichiers déjà là.
 */
object NomsGpx {
    private val FORMAT_TRACE = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm", Locale.US)
    private val FORMAT_ANCIEN = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US)
    private val SUFFIXE = Regex("_\\d+$")

    /**
     * Le nom d'une nouvelle trace : [moment] à la minute, suivi de `_2`, `_3`…
     * si un fichier de ce nom existe déjà, pour ne jamais écraser une trace.
     */
    fun traceEnregistree(moment: LocalDateTime = LocalDateTime.now(),
                         libre: (String) -> Boolean = { true }): String {
        val base = FORMAT_TRACE.format(moment)
        var nom = "$base.gpx"
        var rang = 2
        while (!libre(nom)) {
            nom = "${base}_$rang.gpx"
            rang++
        }
        return nom
    }

    /** L'instant d'une trace enregistrée, au format actuel ou à l'ancien. */
    fun instantTraceEnregistree(nomSansExtension: String): LocalDateTime? {
        val base = nomSansExtension.replace(SUFFIXE, "")
        return runCatching { LocalDateTime.parse(base, FORMAT_TRACE) }.getOrNull()
            ?: runCatching { LocalDateTime.parse(base, FORMAT_ANCIEN) }.getOrNull()
    }
}
