package org.hike2gpx.android

import android.database.sqlite.SQLiteDatabase
import android.util.Log
import org.osmdroid.tileprovider.modules.IArchiveFile
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.util.MapTileIndex
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.ConcurrentHashMap

/**
 * Le lecteur de MBTiles donné à osmdroid (ArchiveFileFactory) à la place du
 * sien, qui ouvre la base avec le gestionnaire d'erreurs par défaut d'Android :
 * à la première page abîmée, celui-ci EFFACE le fichier. Une carte copiée par
 * USB et pas encore complète disparaissait ainsi dès l'affichage. Ici, une
 * tuile illisible manque, et le fichier reste.
 */
class ArchiveMbtiles : IArchiveFile {
    /** La table metadata (bounds « ouest,sud,est,nord », minzoom…), et si ses tuiles sont des images (faux : pbf, ou illisible). */
    class Infos(val metadonnees: Map<String, String>, val enImages: Boolean)

    private var fichier: File? = null
    private var base: SQLiteDatabase? = null
    private val colonnesParZoom = ConcurrentHashMap<Int, IntRange>()

    /** La base s'ouvre à la première tuile, dans un fil de chargement : ouvrir ici figeait l'écran, à 60 fichiers. */
    override fun init(fichier: File) { this.fichier = fichier }

    @Synchronized private fun base(): SQLiteDatabase? =
        base ?: fichier?.let { ouvrir(it) }?.also { base = it }

    @Synchronized override fun close() {
        fichier = null
        base?.close()
        base = null
    }

    /**
     * Les colonnes que le fichier couvre à ce zoom, lues dans son index. osmdroid
     * demande chaque tuile à tous les fichiers d'une carte, puis ses parentes
     * zoom après zoom : sans ce tri, 60 fichiers mettaient 14 s à s'afficher.
     */
    private fun colonnes(base: SQLiteDatabase, z: Int): IntRange = colonnesParZoom.getOrPut(z) {
        base.rawQuery("SELECT (SELECT min(tile_column) FROM tiles WHERE zoom_level=$z), " +
            "(SELECT max(tile_column) FROM tiles WHERE zoom_level=$z)", null).use { c ->
            if (c.moveToFirst() && !c.isNull(0)) c.getInt(0)..c.getInt(1) else IntRange.EMPTY
        }
    }

    override fun getInputStream(source: ITileSource?, tuile: Long): InputStream? = try {
        val z = MapTileIndex.getZoom(tuile)
        val x = MapTileIndex.getX(tuile)
        // Les lignes d'un MBTiles se comptent depuis le sud (TMS).
        val ligne = (1 shl z) - 1 - MapTileIndex.getY(tuile)
        base()?.takeIf { x in colonnes(it, z) }?.rawQuery(
            "SELECT tile_data FROM tiles WHERE zoom_level=$z AND tile_column=$x AND tile_row=$ligne", null)?.use { c ->
            if (c.moveToFirst()) ByteArrayInputStream(c.getBlob(0)) else null
        }
    } catch (e: Exception) {
        Log.w("hike2gpx", "tuile illisible ${MapTileIndex.toString(tuile)} : ${e.message}")
        null
    }

    override fun getTileSources(): Set<String> = emptySet()
    override fun setIgnoreTileSource(ignorer: Boolean) = Unit

    companion object {
        /** La base en lecture seule ; abîmée, elle lève une exception mais n'est jamais effacée. */
        fun ouvrir(f: File): SQLiteDatabase =
            SQLiteDatabase.openDatabase(f.path, null, SQLiteDatabase.OPEN_READONLY) { }

        private val lues = ConcurrentHashMap<String, Infos>()

        /** Ce qu'un fichier dit de lui, lu une fois tant qu'il ne change pas. */
        fun infos(f: File): Infos =
            lues.getOrPut("${f.path}:${f.length()}:${f.lastModified()}") {
                try {
                    ouvrir(f).use { base -> Infos(metadonnees(base), enImages(base)) }
                } catch (e: Exception) {
                    Infos(emptyMap(), false)
                }
            }

        private fun metadonnees(base: SQLiteDatabase): Map<String, String> = try {
            base.rawQuery("SELECT name, value FROM metadata", null).use { c ->
                buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
            }
        } catch (e: Exception) {
            emptyMap()
        }

        private fun enImages(base: SQLiteDatabase): Boolean =
            base.rawQuery("SELECT tile_data FROM tiles LIMIT 1", null).use { c ->
                c.moveToFirst() && estImage(c.getBlob(0))
            }

        /** PNG, JPEG, WebP ou GIF, à leurs premiers octets : la table metadata ne dit pas toujours le format. */
        fun estImage(octets: ByteArray): Boolean {
            val debut = String(octets, 0, minOf(12, octets.size), Charsets.ISO_8859_1)
            return debut.startsWith("\u0089PNG") || debut.startsWith("\u00ff\u00d8\u00ff") ||
                debut.startsWith("GIF8") || (debut.startsWith("RIFF") && debut.endsWith("WEBP"))
        }
    }
}
