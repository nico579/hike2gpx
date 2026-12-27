package org.hike2gpx.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

/** Le nom d'une trace enregistrée : « 2026-10-02_12-50.gpx », sans écraser une autre trace. */
class NomsGpxTest {
    private val moment = LocalDateTime.of(2026, 10, 2, 12, 50, 7)

    @Test fun une_trace_enregistree_s_appelle_date_et_heure() {
        assertEquals("2026-10-02_12-50.gpx", NomsGpx.traceEnregistree(moment))
    }

    @Test fun une_trace_deja_presente_ne_s_ecrase_pas() {
        val existants = setOf("2026-10-02_12-50.gpx", "2026-10-02_12-50_2.gpx")
        assertEquals("2026-10-02_12-50_3.gpx", NomsGpx.traceEnregistree(moment) { it !in existants })
    }

    @Test fun le_nom_d_une_trace_se_relit_aux_formats_actuel_et_anciens() {
        val attendu = LocalDateTime.of(2026, 10, 2, 12, 50)
        assertEquals(attendu, NomsGpx.instantTraceEnregistree("2026-10-02_12-50"))
        assertEquals(attendu, NomsGpx.instantTraceEnregistree("2026-10-02_12-50_2"))
        assertEquals(attendu, NomsGpx.instantTraceEnregistree("20261002-125000"))
        assertNull(NomsGpx.instantTraceEnregistree("importe-autre"))
    }
}
