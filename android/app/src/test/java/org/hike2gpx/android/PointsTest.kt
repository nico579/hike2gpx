package org.hike2gpx.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * Les points nommés de la carte, gardés dans points.json : le fichier se relit
 * tel qu'il a été écrit, et une entrée abîmée n'emporte pas les autres.
 */
class PointsTest {
    @get:Rule val dossier = TemporaryFolder()

    private val points = listOf(
        PointNomme("Refuge du midi", 43.30, 5.70, 1_700_000_000_000L),
        PointNomme("Col & source <haute>", 43.31, 5.71, 1_700_000_060_000L),
    )

    @Test fun les_points_nommes_se_relisent_apres_ecriture() {
        val fichier = File(dossier.root, "traces/points.json")
        Points.enregistrer(fichier, points)
        val relus = Points.charger(fichier)
        assertEquals(points, relus)
    }

    @Test fun un_fichier_absent_ne_casse_rien() {
        assertTrue(Points.charger(File(dossier.root, "jamais-ecrit.json")).isEmpty())
    }

    @Test fun un_fichier_abime_ne_casse_rien() {
        val fichier = File(dossier.root, "points.json")
        fichier.writeText("{ pas du json")
        assertTrue(Points.charger(fichier).isEmpty())
    }

    @Test fun une_entree_invalide_est_ignoree_sans_perdre_les_autres() {
        val texte = """
            [
              {"nom": "Bon", "lat": 43.0, "lon": 5.0, "instant": 1000},
              {"nom": "", "lat": 43.1, "lon": 5.1, "instant": 2000},
              {"nom": "Hors bornes", "lat": 91.0, "lon": 5.0, "instant": 3000},
              {"nom": "Sans longitude", "lat": 43.2, "instant": 4000},
              "pas un objet"
            ]
        """.trimIndent()
        val relus = Points.lire(texte)
        assertEquals(listOf(PointNomme("Bon", 43.0, 5.0, 1000L)), relus)
    }

    @Test fun un_point_nomme_sans_nom_ou_hors_bornes_n_est_pas_valide() {
        assertTrue(!PointNomme("  ", 43.0, 5.0).valide)
        assertTrue(!PointNomme("X", 43.0, 181.0).valide)
        assertTrue(PointNomme("X", 43.0, 5.0).valide)
    }

    @Test fun fusionner_ajoute_les_points_importes_sans_doublon() {
        val existants = listOf(PointNomme("Refuge du midi", 43.30, 5.70, 1_000L))
        val importes = listOf(
            PointNomme(" refuge du midi ", 43.30 + 1e-8, 5.70, 2_000L),
            PointNomme("Col", 43.31, 5.71, 3_000L),
            PointNomme("Hors bornes", 91.0, 5.0, 4_000L),
        )
        val (fusion, ajoutes) = Points.fusionner(existants, importes)
        assertEquals(1, ajoutes)
        assertEquals(listOf("Refuge du midi", "Col"), fusion.map { it.nom })
        assertEquals(3_000L, fusion[1].instant)
    }
}
