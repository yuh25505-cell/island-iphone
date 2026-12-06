package com.island.phone.system.backup

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import com.island.phone.data.db.DB_NAME
import com.island.phone.data.db.DB_VERSION
import com.island.phone.data.db.IslandDatabase
import com.island.phone.data.files.autoBackupDir
import com.island.phone.data.files.mediaDir
import com.island.phone.data.files.settingsFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

private const val MANIFEST_ENTRY = "manifest.json"
private const val DB_ENTRY = "island.db"
private const val SETTINGS_ENTRY = "settings.preferences_pb"
private const val MEDIA_PREFIX = "media/"
private const val BACKUP_FORMAT = "island-backup"
private const val KEEP_AUTO_BACKUPS = 3

// 备份格式第 3 版起，桌面布局、桌面组件、自定义组件这几处单独存档也一起打包
private const val FORMAT_VERSION = 3
private const val FORMAT_WITH_EXTRAS = 3

private const val MANIFEST_EXTRAS = "extras"

private class Checked(val reject: RejectReason?, val manifest: JSONObject?)

class BackupManager(
    private val context: Context,
    private val database: IslandDatabase,
) {

    // 先在手机里做好一份并检查完整，确认没问题才写到你选的位置
    suspend fun exportTo(target: Uri): Boolean = withContext(Dispatchers.IO) {
        val temp = File(context.cacheDir, "export_backup.zip")
        try {
            if (!buildBackup(temp)) return@withContext false
            val stream = context.contentResolver.openOutputStream(target) ?: return@withContext false
            stream.use { out -> temp.inputStream().use { it.copyTo(out) } }
            true
        } catch (e: Exception) {
            false
        } finally {
            temp.delete()
        }
    }

    suspend fun autoBackup(): File? = withContext(Dispatchers.IO) {
        val dir = context.autoBackupDir()
        val file = File(dir, "backup-${System.currentTimeMillis()}.zip")
        val ok = runCatching { buildBackup(file) }.getOrDefault(false)
        if (!ok) {
            file.delete()
            return@withContext null
        }
        dir.listFiles()
            ?.sortedByDescending { it.name }
            ?.drop(KEEP_AUTO_BACKUPS)
            ?.forEach { it.delete() }
        file
    }

    // 导入前的检查：只读备份，统计有多少记忆、预设、挂载，并找出问题，不改任何现有数据
    suspend fun preview(source: Uri, mode: ImportMode): PreviewResult = withContext(Dispatchers.IO) {
        val temp = freshTemp()
        try {
            val checked = extractAndCheck(source, temp, mode)
            val reject = checked.reject
            if (reject != null) {
                PreviewResult.Rejected(reject)
            } else {
                PreviewResult.Ready(scan(temp, mode))
            }
        } catch (e: Exception) {
            PreviewResult.Rejected(RejectReason.BROKEN_DATA)
        } finally {
            temp.deleteRecursively()
        }
    }

    // skipProblems：检查发现问题时，用户选了「跳过这些」才为真；有问题而没选跳过就不导入
    suspend fun importFrom(
        source: Uri,
        mode: ImportMode,
        skipProblems: Boolean = false,
    ): ImportResult = withContext(Dispatchers.IO) {
        val temp = freshTemp()
        try {
            val checked = extractAndCheck(source, temp, mode)
            val reject = checked.reject
            if (reject != null) {
                return@withContext ImportResult.Rejected(reject)
            }

            val preview = scan(temp, mode)
            if (preview.hasProblems && !skipProblems) {
                return@withContext ImportResult.Rejected(RejectReason.HAS_PROBLEMS)
            }
            val skip = skipProblems && preview.hasProblems

            // 导入前先把现在的数据自动备份一次；备份不成功就不动现有数据
            if (autoBackup() == null) {
                return@withContext ImportResult.Rejected(RejectReason.SAFETY_BACKUP_FAILED)
            }

            when (mode) {
                ImportMode.OVERWRITE -> overwrite(temp, checked.manifest, skip)
                ImportMode.MERGE -> merge(temp, skip)
            }
        } catch (e: Exception) {
            ImportResult.Rejected(RejectReason.BROKEN_DATA)
        } finally {
            temp.deleteRecursively()
        }
    }

    private fun freshTemp(): File {
        val temp = File(context.cacheDir, "import_tmp")
        temp.deleteRecursively()
        temp.mkdirs()
        return temp
    }

    // 解压到临时文件夹并检查是不是能用的备份。通过返回清单，不通过返回拒绝原因
    private fun extractAndCheck(source: Uri, temp: File, mode: ImportMode): Checked {
        val extracted = runCatching {
            val stream = context.contentResolver.openInputStream(source)
                ?: error("cannot open source")
            stream.use { extract(it, temp) }
        }
        if (extracted.isFailure) return Checked(RejectReason.READ_FAILED, null)

        val manifestFile = File(temp, MANIFEST_ENTRY)
        val dbFile = File(temp, DB_ENTRY)
        if (!manifestFile.exists() || !dbFile.exists()) return Checked(RejectReason.NOT_A_BACKUP, null)
        val manifest = runCatching { JSONObject(manifestFile.readText()) }.getOrNull()
        if (manifest == null || manifest.optString("format") != BACKUP_FORMAT) {
            return Checked(RejectReason.NOT_A_BACKUP, null)
        }
        val backupDbVersion = manifest.optInt("dbVersion", -1)
        if (backupDbVersion < 1) return Checked(RejectReason.NOT_A_BACKUP, null)
        if (backupDbVersion > DB_VERSION) return Checked(RejectReason.BACKUP_TOO_NEW, null)
        if (!looksLikeSqlite(dbFile)) return Checked(RejectReason.BROKEN_DATA, null)
        if (mode == ImportMode.MERGE && backupDbVersion != DB_VERSION) {
            return Checked(RejectReason.VERSION_MISMATCH_FOR_MERGE, null)
        }
        return Checked(null, manifest)
    }

    private fun scan(temp: File, mode: ImportMode): BackupPreview {
        val dbFile = File(temp, DB_ENTRY)
        if (mode == ImportMode.OVERWRITE) return BackupScanner.scanStandalone(dbFile.absolutePath)

        val db = database.openHelper.writableDatabase
        db.execSQL("ATTACH DATABASE ? AS backup", arrayOf<Any>(dbFile.absolutePath))
        try {
            db.beginTransaction()
            try {
                return BackupScanner.scanAttached(db)
            } finally {
                db.endTransaction()
            }
        } finally {
            db.execSQL("DETACH DATABASE backup")
        }
    }

    // 覆盖导入：先把要换进来的东西全部准备好放在旁边，准备成功了才动现有数据。准备阶段出错，现有数据原样不动
    private fun overwrite(temp: File, manifest: JSONObject?, purgeBadGrants: Boolean): ImportResult {
        if (purgeBadGrants) BackupScanner.purgeBadGrants(File(temp, DB_ENTRY).absolutePath)

        val dbPath = context.getDatabasePath(DB_NAME)
        val dbIncoming = File(dbPath.path + ".incoming")
        val media = context.mediaDir()
        val mediaIncoming = File(context.filesDir, "media_incoming")
        val mediaOld = File(context.filesDir, "media_old")

        try {
            dbIncoming.delete()
            File(temp, DB_ENTRY).copyTo(dbIncoming, overwrite = true)
            mediaIncoming.deleteRecursively()
            mediaIncoming.mkdirs()
            copyTree(File(temp, MEDIA_PREFIX.trimEnd('/')), mediaIncoming, overwrite = true)
        } catch (e: Exception) {
            dbIncoming.delete()
            mediaIncoming.deleteRecursively()
            return ImportResult.Rejected(RejectReason.BROKEN_DATA)
        }

        database.close()
        File(dbPath.path + "-wal").delete()
        File(dbPath.path + "-shm").delete()
        dbPath.delete()
        if (!dbIncoming.renameTo(dbPath)) {
            dbIncoming.copyTo(dbPath, overwrite = true)
            dbIncoming.delete()
        }

        val settings = File(temp, SETTINGS_ENTRY)
        if (settings.exists()) {
            val target = context.settingsFile()
            target.parentFile?.mkdirs()
            settings.copyTo(target, overwrite = true)
        }

        // 桌面布局、桌面组件、自定义组件：备份里有就换回来；新格式的备份里没有，说明备份时本来就是空的，现在的也清掉
        val hasExtrasFormat = (manifest?.optInt("formatVersion", 1) ?: 1) >= FORMAT_WITH_EXTRAS
        BackupExtras.files.forEach { relative ->
            val source = File(temp, BackupExtras.PREFIX + relative)
            val target = File(context.filesDir, relative)
            if (source.isFile) {
                target.parentFile?.mkdirs()
                source.copyTo(target, overwrite = true)
                File(target.path + ".tmp").delete()
            } else if (hasExtrasFormat) {
                target.delete()
                File(target.path + ".tmp").delete()
            }
        }

        mediaOld.deleteRecursively()
        media.renameTo(mediaOld)
        if (!mediaIncoming.renameTo(media)) {
            media.mkdirs()
            copyTree(mediaIncoming, media, overwrite = true)
            mediaIncoming.deleteRecursively()
        }
        mediaOld.deleteRecursively()

        return ImportResult.NeedRestart
    }

    private fun merge(temp: File, skipProblems: Boolean): ImportResult {
        val db = database.openHelper.writableDatabase
        db.execSQL("ATTACH DATABASE ? AS backup", arrayOf<Any>(File(temp, DB_ENTRY).absolutePath))
        try {
            db.beginTransaction()
            try {
                db.execSQL(
                    "INSERT INTO messages (charId, sessionId, senderType, kind, content, filePath, createdAt) " +
                        "SELECT b.charId, b.sessionId, b.senderType, b.kind, b.content, b.filePath, b.createdAt " +
                        "FROM backup.messages b WHERE NOT EXISTS (" +
                        "SELECT 1 FROM main.messages m WHERE m.charId = b.charId " +
                        "AND m.sessionId = b.sessionId AND m.createdAt = b.createdAt " +
                        "AND m.senderType = b.senderType AND m.content = b.content)",
                )
                BackupMerger.mergeStructured(db, skipProblems)
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        } finally {
            db.execSQL("DETACH DATABASE backup")
        }
        copyTree(File(temp, MEDIA_PREFIX.trimEnd('/')), context.mediaDir(), overwrite = false)
        return ImportResult.Merged
    }

    // 做一份完整备份：数据库先抄一份并检查没坏，再打包，最后把打好的包再读一遍确认完整。成功返回 true
    private fun buildBackup(dest: File): Boolean {
        val snapshot = File(context.cacheDir, "backup_snapshot_${System.nanoTime()}.db")
        try {
            if (!snapshotDatabase(snapshot)) return false
            dest.parentFile?.mkdirs()
            val extras = BackupExtras.files.filter { File(context.filesDir, it).isFile }
            val hasSettings = context.settingsFile().isFile
            dest.outputStream().use { writeZip(it, snapshot, extras) }
            val expected = ArrayList<String>()
            expected.add(MANIFEST_ENTRY)
            expected.add(DB_ENTRY)
            if (hasSettings) expected.add(SETTINGS_ENTRY)
            extras.forEach { expected.add(BackupExtras.PREFIX + it) }
            return verifyZip(dest, expected)
        } catch (e: Exception) {
            return false
        } finally {
            snapshot.delete()
            File(snapshot.path + "-wal").delete()
            File(snapshot.path + "-shm").delete()
        }
    }

    // 把数据库抄到临时文件。抄的时候数据库可能正好在写，所以抄完检查一遍，坏了就重抄，最多 3 次
    private fun snapshotDatabase(target: File): Boolean {
        val source = context.getDatabasePath(DB_NAME)
        repeat(3) {
            database.openHelper.writableDatabase.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            target.delete()
            source.copyTo(target, overwrite = true)
            if (databaseIsHealthy(target)) return true
        }
        return false
    }

    // 只有检查明确说「坏了」才算坏；检查本身打不开时不拦着，改看文件头对不对
    private fun databaseIsHealthy(file: File): Boolean {
        return try {
            SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                db.rawQuery("PRAGMA quick_check", null).use { c -> c.moveToFirst() && c.getString(0) == "ok" }
            }
        } catch (e: Exception) {
            looksLikeSqlite(file)
        } finally {
            File(file.path + "-wal").delete()
            File(file.path + "-shm").delete()
        }
    }

    private fun writeZip(out: OutputStream, snapshot: File, extras: List<String>) {
        ZipOutputStream(out.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(MANIFEST_ENTRY))
            zip.write(buildManifest(extras).toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            addFile(zip, snapshot, DB_ENTRY)
            addFile(zip, context.settingsFile(), SETTINGS_ENTRY)
            extras.forEach { relative ->
                addFile(zip, File(context.filesDir, relative), BackupExtras.PREFIX + relative)
            }

            val media = context.mediaDir()
            media.walkTopDown().filter { it.isFile }.forEach { file ->
                val relative = file.relativeTo(media).path.replace(File.separatorChar, '/')
                addFile(zip, file, MEDIA_PREFIX + relative)
            }
        }
    }

    // 把打好的包从头到尾读一遍（读坏了会报错），再确认该有的文件都在
    private fun verifyZip(file: File, expected: List<String>): Boolean {
        return runCatching {
            val seen = HashSet<String>()
            val sink = ByteArray(16 * 1024)
            ZipInputStream(file.inputStream().buffered()).use { zip ->
                var entry = zip.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        seen.add(entry.name)
                        while (zip.read(sink) >= 0) {
                            // 只是读一遍，检查有没有损坏
                        }
                    }
                    zip.closeEntry()
                    entry = zip.nextEntry
                }
            }
            expected.all { it in seen }
        }.getOrDefault(false)
    }

    private fun buildManifest(extras: List<String>): String {
        val versionName = runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName
        }.getOrNull().orEmpty()
        val extraList = JSONArray()
        extras.forEach { extraList.put(it) }
        return JSONObject()
            .put("format", BACKUP_FORMAT)
            .put("formatVersion", FORMAT_VERSION)
            .put("dbVersion", DB_VERSION)
            .put("appVersion", versionName)
            .put(MANIFEST_EXTRAS, extraList)
            .put("createdAt", System.currentTimeMillis())
            .toString()
    }

    private fun addFile(zip: ZipOutputStream, file: File, entryName: String) {
        if (!file.exists()) return
        zip.putNextEntry(ZipEntry(entryName))
        file.inputStream().use { it.copyTo(zip) }
        zip.closeEntry()
    }

    private fun extract(input: InputStream, targetDir: File) {
        val root = targetDir.canonicalFile
        ZipInputStream(input.buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name
                val allowed = name == MANIFEST_ENTRY || name == DB_ENTRY ||
                    name == SETTINGS_ENTRY || name.startsWith(MEDIA_PREFIX) || BackupExtras.isKnown(name)
                if (!entry.isDirectory && allowed) {
                    val dest = File(root, name).canonicalFile
                    if (dest.path.startsWith(root.path + File.separator)) {
                        dest.parentFile?.mkdirs()
                        dest.outputStream().use { zip.copyTo(it) }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
    }

    private fun copyTree(from: File, to: File, overwrite: Boolean) {
        if (!from.exists()) return
        from.walkTopDown().filter { it.isFile }.forEach { file ->
            val dest = File(to, file.relativeTo(from).path)
            if (overwrite || !dest.exists()) {
                dest.parentFile?.mkdirs()
                file.copyTo(dest, overwrite = true)
            }
        }
    }

    private fun looksLikeSqlite(file: File): Boolean {
        val header = ByteArray(16)
        val read = file.inputStream().use { it.read(header) }
        return read == 16 && String(header, Charsets.ISO_8859_1) == "SQLite format 3\u0000"
    }
}
