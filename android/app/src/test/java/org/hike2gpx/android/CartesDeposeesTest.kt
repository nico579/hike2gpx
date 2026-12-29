package org.hike2gpx.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CartesDeposeesTest {
    @get:Rule val dossier = TemporaryFolder()

    private fun poser(racine: File, chemin: String) =
        File(racine, chemin).apply { parentFile!!.mkdirs(); writeText("x") }

    @Test fun un_fichier_est_une_carte_et_un_sous_dossier_une_seule() {
        val racine = dossier.newFolder()
        // Deux noms de lidar2map finissant pareil restent deux cartes.
        poser(racine, "a_scan25_z8-16.mbtiles")
        poser(racine, "b_ombrage_z8-16.MBTILES")
        poser(racine, "Vosges/sud.mbtiles")
        poser(racine, "Vosges/crêtes/nord.mbtiles")
        poser(racine, "europe.map")
        assertEquals(listOf("a_scan25_z8-16" to 1, "b_ombrage_z8-16" to 1, "europe" to 1, "Vosges" to 2),
            CartesDeposees.lister(listOf(racine)).map { it.titre to it.fichiers.size })
    }

    @Test fun le_reste_du_dossier_est_ignore() {
        val racine = dossier.newFolder()
        poser(racine, "lisez-moi.txt")
        poser(racine, "._scan25.mbtiles")
        poser(racine, "vide/notes.txt")
        assertEquals(emptyList<CarteDeposee>(), CartesDeposees.lister(listOf(racine, File(racine, "absent"))))
    }

    @Test fun un_sous_dossier_partage_avec_la_carte_sd_fait_une_carte() {
        val telephone = dossier.newFolder(); val sd = dossier.newFolder()
        poser(telephone, "Alpes/1.mbtiles")
        poser(sd, "Alpes/2.mbtiles")
        assertEquals(listOf(2), CartesDeposees.lister(listOf(telephone, sd)).map { it.fichiers.size })
    }

    @Test fun la_cle_ne_se_confond_pas_avec_une_carte_en_ligne_ou_un_pc() {
        val cle = CarteDeposee("scan25", "scan25", emptyList()).cle
        assertTrue(CartesDeposees.estDeposee(cle))
        assertNull(Fonds.sourceDeCle(cle))
        assertNull(CartesEnLigne.parCle(cle))
        assertFalse(CartesDeposees.estDeposee(Fonds.cle("scan25")))
    }

    @Test fun les_tuiles_en_images_se_reconnaissent_a_leurs_premiers_octets() {
        fun octets(vararg o: Int) = ByteArray(o.size) { o[it].toByte() }
        assertTrue(ArchiveMbtiles.estImage(octets(0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0, 0, 0, 0x0d)))
        assertTrue(ArchiveMbtiles.estImage(octets(0xff, 0xd8, 0xff, 0xe0)))
        assertTrue(ArchiveMbtiles.estImage("RIFFxxxxWEBPVP8 ".toByteArray()))
        assertFalse(ArchiveMbtiles.estImage(octets(0x1f, 0x8b, 0x08, 0, 0, 0, 0, 0, 0, 0, 0, 0)))  // pbf en gzip
        assertFalse(ArchiveMbtiles.estImage(ByteArray(0)))
    }
}
