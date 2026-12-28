package org.hike2gpx.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Le dénivelé d'un itinéraire suivi : un recalcul GPS réutilise la demande ou
 * le résultat déjà obtenu, tandis qu'un nouvel itinéraire (ou un point changé)
 * remplace l'ancien calcul.
 */
class DeniveleItineraireTest {

    private fun profil() = ProfilAltimetrique(100, 50, 10, 200, 3600L, "Mapterhorn")
    private val ligne = "Dénivelé : +100 m, −50 m   Durée : 1 h"

    @Test fun un_recalcul_gps_garde_le_denivele_deja_calcule() {
        val etat = DeniveleItineraire()
        etat.recommencer()
        assertNotNull(etat.demander())
        etat.terminer(profil(), ligne)
        // Le GPS recalcule la géométrie sans recommencer l'itinéraire :
        assertNull(etat.demander())             // aucun nouveau calcul
        assertEquals(ligne, etat.ligne)
        assertNotNull(etat.profil)
    }

    @Test fun un_calcul_en_cours_n_est_pas_perdu_par_un_recalcul_gps() {
        val etat = DeniveleItineraire()
        etat.recommencer()
        val jeton = etat.demander()!!
        // Le recalcul GPS ne touche pas l'état : le résultat reste accepté.
        assertTrue(etat.accepte(jeton))
        etat.terminer(profil(), ligne)
        assertEquals(ligne, etat.ligne)
        assertNull(etat.demander())
    }

    @Test fun un_premier_calcul_supplante_demande_quand_meme_son_denivele() {
        val etat = DeniveleItineraire()
        etat.recommencer()
        // Le premier calcul est remplacé par un point GPS plus frais avant
        // d'avoir demandé le dénivelé : la demande reste possible ensuite.
        assertFalse(etat.demande)
        val jeton = etat.demander()
        assertNotNull(jeton)
        assertTrue(etat.accepte(jeton!!))
    }

    @Test fun un_nouvel_itineraire_remplace_le_denivele_et_annule_l_ancien() {
        val etat = DeniveleItineraire()
        etat.recommencer()
        val ancien = etat.demander()!!
        etat.terminer(profil(), ligne)
        etat.recommencer()
        assertNull(etat.ligne)
        assertNull(etat.profil)
        assertFalse(etat.demande)
        assertFalse(etat.accepte(ancien))
        assertNotNull(etat.demander())
    }

    @Test fun un_echec_garde_sa_raison_sans_relancer_le_calcul() {
        val etat = DeniveleItineraire()
        etat.recommencer()
        val jeton = etat.demander()!!
        etat.terminer(null, "Dénivelé indisponible : relief absent sur le parcours")
        assertTrue(etat.accepte(jeton))
        assertNull(etat.profil)
        assertEquals("Dénivelé indisponible : relief absent sur le parcours", etat.ligne)
        assertNull(etat.demander())
    }
}
