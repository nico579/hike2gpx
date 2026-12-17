package org.hike2gpx.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Les profils d'écoute de la position : au repos, l'écran n'active pas le GPS ;
 * en itinéraire suivi, il ne demande que le GPS à une cadence choisie ; pendant
 * une trace, le service de premier plan reste seul maître du GPS.
 */
class ProfilsPositionTest {

    @Test fun au_repos_seul_le_fournisseur_passif_ecoute() {
        val profil = profilPosition(ModePosition.REPOS)
        assertFalse(profil.gps)
        assertFalse(profil.reseau)
        assertTrue(profil.passif)
    }

    @Test fun le_recentrage_demande_gps_et_reseau_une_seconde() {
        val profil = profilPosition(ModePosition.RECENTRER)
        assertTrue(profil.gps)
        assertTrue(profil.reseau)
        assertFalse(profil.passif)
        assertEquals(1_000L, profil.intervalleMs)
        assertEquals(0f, profil.distanceM, 0f)
    }

    @Test fun l_itineraire_suivi_ne_demande_que_le_gps_a_cadence_espacée() {
        val profil = profilPosition(ModePosition.ITINERAIRE)
        assertTrue(profil.gps)
        assertFalse(profil.reseau)
        assertFalse(profil.passif)
        assertEquals(2_000L, profil.intervalleMs)
        // Sous le seuil de recalcul de 5 m : un point livré par le GPS le franchit.
        assertTrue(profil.distanceM in 0f..SEUIL_RECALCUL_ITINERAIRE.toFloat())
    }

    @Test fun pendant_une_trace_l_ecran_ne_demande_aucun_fournisseur() {
        val profil = profilPosition(ModePosition.TRACE)
        assertFalse(profil.gps)
        assertFalse(profil.reseau)
        assertFalse(profil.passif)
    }

    @Test fun le_recalcul_ne_part_que_si_le_deplacement_est_suffisant_et_precis() {
        assertTrue(doitRecalculerItineraire(5.0, 10f))
        assertTrue(doitRecalculerItineraire(20.0, 0f))          // précision inconnue
        assertFalse(doitRecalculerItineraire(4.9, 10f))
        assertFalse(doitRecalculerItineraire(20.0, 150f))       // point trop imprécis
    }
}
