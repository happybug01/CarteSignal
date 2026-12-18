package com.cartesignal.app.backup

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import com.cartesignal.app.data.Repo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Sauvegarde / restauration fichier (.zip) dans Téléchargements/CarteSignal/.
 *
 * Le zip contient :
 *  - manifest.json        (date, version, compteurs)
 *  - cartesignal.db       (base Room checkpointée en WAL)
 *  - maps/<fichier>.mbtiles (cartes offline téléchargées)
 *
 * À la réinstallation de l'app, si une sauvegarde existe et que l'app démarre
 * pour la première fois (préférences vierges), elle est restaurée automatiquement
 * AVANT que Room n'ouvre la base : l'app repart exactement d'où elle en était.
 */
object BackupRestore {

    const val BACKUP_DIR_REL = "Download/CarteSignal/"
    const val DB_NAME = "cartesignal.db"
    const val KEY_DB_INITIALIZED = "db_initialized"

    data class BackupInfo(val date: String, val sessions: Int, val samples: Int, val maps: Int)

    // ---------- Export ----------

    /**
     * Écrit le .zip de sauvegarde vers l'Uri choisie par l'utilisateur (SAF :
     * sélecteur de fichiers système, dossier Téléchargements proposé par défaut).
     * Un document créé via SAF appartient au package de l'app : il reste lisible
     * après désinstallation/réinstallation, ce qui permet la restauration auto.
     */
    suspend fun writeBackupToUri(context: Context, repo: Repo, uri: Uri): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            // checkpoint WAL pour avoir un .db autonome
            runCatching {
                repo.db.openHelper.writableDatabase.execSQL("PRAGMA wal_checkpoint(TRUNCATE)")
            }
            val dbFile = context.getDatabasePath(DB_NAME)
            require(dbFile.exists()) { "Base absente" }

            val maps = repo.offlineMaps.first()
            val sessions = repo.sessions.first()
            val samplesCount = repo.sampleCount().toInt()

            val resolver = context.contentResolver
            resolver.openOutputStream(uri)!!.use { out ->
                ZipOutputStream(out).use { zip ->
                    val manifest = JSONObject().apply {
                        put("app", "CarteSignal")
                        put("createdAt", System.currentTimeMillis())
                        put("sessions", sessions.size)
                        put("samples", samplesCount)
                        put("maps", maps.size)
                    }
                    zip.putNextEntry(ZipEntry("manifest.json"))
                    zip.write(manifest.toString().toByteArray())
                    zip.closeEntry()

                    zip.putNextEntry(ZipEntry(DB_NAME))
                    FileInputStream(dbFile).use { it.copyTo(zip) }
                    zip.closeEntry()

                    for (m in maps) {
                        val f = File(m.filePath)
                        if (!f.exists()) continue
                        zip.putNextEntry(ZipEntry("maps/${f.name}"))
                        FileInputStream(f).use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                }
            }
        }
    }

    // ---------- Recherche de sauvegarde ----------

    /** Uri de la sauvegarde la plus récente trouvée dans Téléchargements/CarteSignal/. */
    fun findLatestBackupUri(context: Context): Uri? = runCatching {
        val resolver = context.contentResolver
        // Pas de sélection SQL sur RELATIVE_PATH (peu fiable selon les versions) :
        // on lit les entrées Downloads visibles par l'app et on filtre en Kotlin.
        val projection = arrayOf(
            MediaStore.Downloads._ID,
            MediaStore.Downloads.DISPLAY_NAME,
            MediaStore.Downloads.RELATIVE_PATH,
            MediaStore.Downloads.DATE_MODIFIED
        )
        var best: Pair<Long, Uri>? = null
        resolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            projection, null, null,
            "${MediaStore.Downloads.DATE_MODIFIED} DESC"
        )?.use { c ->
            while (c.moveToNext()) {
                val name = c.getString(1) ?: continue
                val rel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) c.getString(2) ?: "" else ""
                if (!name.startsWith("carte-signal-backup") || !name.endsWith(".zip")) continue
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && !rel.contains("Download/")) continue
                val id = c.getLong(0)
                val date = c.getLong(3)
                if (best == null || date > best!!.first) {
                    best = date to Uri.withAppendedPath(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id.toString())
                }
            }
        }
        // secours : table Files générique (DATA contient le chemin)
        if (best == null) {
            resolver.query(
                MediaStore.Files.getContentUri("external"),
                arrayOf(MediaStore.Files.FileColumns._ID, MediaStore.MediaColumns.DISPLAY_NAME, MediaStore.MediaColumns.DATA, MediaStore.MediaColumns.DATE_MODIFIED),
                null, null,
                "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            )?.use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(1) ?: continue
                    val data = c.getString(2) ?: ""
                    if (!name.startsWith("carte-signal-backup") || !name.endsWith(".zip")) continue
                    if (!data.contains("/Download/")) continue
                    val id = c.getLong(0)
                    val date = c.getLong(3)
                    if (best == null || date > best!!.first) {
                        best = date to Uri.withAppendedPath(MediaStore.Files.getContentUri("external"), id.toString())
                    }
                }
            }
        }
        best?.second
    }.onFailure { android.util.Log.e("BackupRestore", "findLatestBackupUri error", it) }.getOrNull()

    // ---------- Restauration ----------

    /** Lit l'en-tête SQLite : PRAGMA user_version est stocké à l'offset 60 (big-endian). */
    private fun readUserVersion(dbFile: File): Int = runCatching {
        FileInputStream(dbFile).use { input ->
            val header = ByteArray(64)
            if (input.read(header) < 64) return -1
            ((header[60].toInt() and 0xFF) shl 24) or
                ((header[61].toInt() and 0xFF) shl 16) or
                ((header[62].toInt() and 0xFF) shl 8) or
                (header[63].toInt() and 0xFF)
        }
    }.getOrDefault(-1)

    /**
     * Restaure une sauvegarde .zip : remplace la base Room (avant son ouverture) et
     * les cartes offline. [maxSchemaVersion] = version du schéma de l'app courante :
     * une sauvegarde venant d'une app PLUS récente est refusée (migration impossible).
     */
    fun restoreFromUri(context: Context, uri: Uri, maxSchemaVersion: Int): Result<BackupInfo> = runCatching {
        val resolver = context.contentResolver
        val zip: ZipInputStream = ZipInputStream(resolver.openInputStream(uri)!!)
        var info: BackupInfo? = null
        var tmpDb: File? = null
        zip.use { z ->
            var entry: ZipEntry? = z.nextEntry
            while (entry != null) {
                when {
                    entry!!.name == "manifest.json" -> {
                        val json = JSONObject(z.readBytes().toString(Charsets.UTF_8))
                        info = BackupInfo(
                            date = json.optLong("createdAt").toString(),
                            sessions = json.optInt("sessions"),
                            samples = json.optInt("samples"),
                            maps = json.optInt("maps")
                        )
                    }
                    entry!!.name == DB_NAME -> {
                        tmpDb = File.createTempFile("backup-db", ".db", context.cacheDir)
                        tmpDb!!.outputStream().use { z.copyTo(it) }
                    }
                    entry!!.name.startsWith("maps/") -> {
                        val name = File(entry!!.name).name
                        val dir = File(context.filesDir, "maps").apply { mkdirs() }
                        File(dir, name).outputStream().use { z.copyTo(it) }
                    }
                }
                z.closeEntry()
                entry = z.nextEntry
            }
        }
        val db = tmpDb ?: error("Sauvegarde invalide : base absente")
        val version = readUserVersion(db)
        if (version > maxSchemaVersion) {
            db.delete()
            error("Sauvegarde trop récente (schéma $version > $maxSchemaVersion) : restaure d'abord une version de l'app plus récente.")
        }
        // remplace la base (Room ne doit pas être ouvert à ce moment)
        val target = context.getDatabasePath(DB_NAME)
        target.delete()
        File(context.getDatabasePath(DB_NAME).path + "-wal").delete()
        File(context.getDatabasePath(DB_NAME).path + "-shm").delete()
        db.copyTo(target, overwrite = true)
        db.delete()
        info ?: BackupInfo(date = "?", sessions = 0, samples = 0, maps = 0)
    }

    /**
     * Appelé au démarrage de l'app : si c'est une (ré)installation fraîche (préfs vierges)
     * et qu'une sauvegarde existe dans Téléchargements/CarteSignal/, elle est restaurée
     * automatiquement avant l'ouverture de Room. Retourne true si une restauration a eu lieu.
     */
    fun autoRestoreOnFreshInstall(context: Context, prefs: android.content.SharedPreferences, maxSchemaVersion: Int): Boolean {
        if (prefs.getBoolean(KEY_DB_INITIALIZED, false)) return false
        val uri = findLatestBackupUri(context) ?: return false
        return restoreFromUri(context, uri, maxSchemaVersion).isSuccess
    }
}
