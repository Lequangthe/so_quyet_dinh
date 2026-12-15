package com.gv.soquyetdinh.backup

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.gv.soquyetdinh.data.AppDatabase
import com.gv.soquyetdinh.data.Person
import com.gv.soquyetdinh.data.SqdDocument
import com.gv.soquyetdinh.pdf.PdfRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

enum class ImportMode {
    /** Gộp thêm: bỏ qua mục trùng hoàn toàn (tên + số trang + nội dung SHA-256). */
    MERGE,
    /** Xóa sạch dữ liệu máy rồi khôi phục nguyên trạng từ gói. */
    REPLACE,
    /** Cùng ngăn + cùng tên mục: thay file PDF (nếu nội dung khác), mục mới thì thêm. */
    UPDATE
}

data class BackupResult(
    val personsCount: Int,
    val docsCount: Int
)

object BackupManager {

    const val BACKUP_FORMAT = "soquyetdinh-backup"
    const val BACKUP_VERSION = 1

    fun defaultBackupFileName(): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        return "SoQuyetDinh_Backup_$stamp.zip"
    }

    suspend fun exportToUri(
        context: Context,
        db: AppDatabase,
        destUri: Uri
    ): BackupResult = withContext(Dispatchers.IO) {
        val os = context.contentResolver.openOutputStream(destUri)
            ?: throw IOException("Không thể mở file đích để ghi")
        os.use { stream ->
            writeBackupZip(context, db, stream)
        }
    }

    suspend fun exportToShareFile(
        context: Context,
        db: AppDatabase
    ): Pair<File, BackupResult> = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val outFile = File(dir, defaultBackupFileName())
        val result = FileOutputStream(outFile).use { fos ->
            writeBackupZip(context, db, fos)
        }
        outFile to result
    }

    private suspend fun writeBackupZip(
        context: Context,
        db: AppDatabase,
        outputStream: OutputStream
    ): BackupResult {
        val persons = db.personDao().getAll()
        val docDao = db.documentDao()
        val personsArray = JSONArray()
        var docsCount = 0

        ZipOutputStream(BufferedOutputStream(outputStream)).use { zos ->
            for (person in persons) {
                val docs = docDao.getByPerson(person.id)
                val docsArray = JSONArray()

                for (doc in docs) {
                    val pdfFile = PdfRepo.docFile(context, person.id, doc.storedName)
                    val relPath = "pdfs/person_${person.id}/${doc.storedName}"
                    if (pdfFile.exists()) {
                        zos.putNextEntry(ZipEntry(relPath))
                        FileInputStream(pdfFile).use { fis -> fis.copyTo(zos) }
                        zos.closeEntry()
                        docsCount++
                    }

                    docsArray.put(
                        JSONObject().apply {
                            put("title", doc.title)
                            put("file", relPath)
                            put("pageCount", doc.pageCount)
                            put("orderIndex", doc.orderIndex)
                            put("createdAt", doc.createdAt)
                        }
                    )
                }

                personsArray.put(
                    JSONObject().apply {
                        put("id", person.id)
                        put("name", person.name)
                        put("orderIndex", person.orderIndex)
                        put("createdAt", person.createdAt)
                        put("documents", docsArray)
                    }
                )
            }

            val manifest = JSONObject().apply {
                put("format", BACKUP_FORMAT)
                put("version", BACKUP_VERSION)
                put("exportedAt", System.currentTimeMillis())
                put("persons", personsArray)
            }

            zos.putNextEntry(ZipEntry("manifest.json"))
            zos.write(manifest.toString(2).toByteArray(Charsets.UTF_8))
            zos.closeEntry()
        }

        return BackupResult(personsCount = persons.size, docsCount = docsCount)
    }

    suspend fun importFromUri(
        context: Context,
        db: AppDatabase,
        srcUri: Uri,
        mode: ImportMode
    ): BackupResult = withContext(Dispatchers.IO) {
        val tempDir = File(context.cacheDir, "import_${System.currentTimeMillis()}").apply { mkdirs() }
        try {
            val input = context.contentResolver.openInputStream(srcUri)
                ?: throw IOException("Không mở được file sao lưu")

            input.use { stream ->
                unzipSafely(stream, tempDir)
            }

            val manifestFile = File(tempDir, "manifest.json")
            if (!manifestFile.exists()) {
                throw IOException("File sao lưu không hợp lệ (thiếu manifest.json)")
            }

            val manifest = JSONObject(manifestFile.readText(Charsets.UTF_8))
            val format = manifest.optString("format", "")
            val version = manifest.optInt("version", 0)
            if (format != BACKUP_FORMAT || version != BACKUP_VERSION) {
                throw IOException("Định dạng sao lưu không được hỗ trợ ($format v$version)")
            }

            val personsArray = manifest.optJSONArray("persons")
                ?: throw IOException("Dữ liệu hồ sơ trong manifest.json bị lỗi")

            var importedPersons = 0
            var importedDocs = 0

            db.withTransaction {
                val personDao = db.personDao()
                val docDao = db.documentDao()

                if (mode == ImportMode.REPLACE) {
                    personDao.deleteAll()
                    File(context.filesDir, "quyetdinh").deleteRecursively()
                }

                val existingByName = if (mode != ImportMode.REPLACE) {
                    personDao.getAll().associateBy { it.name.trim().lowercase(Locale.ROOT) }.toMutableMap()
                } else {
                    mutableMapOf()
                }
                var nextPersonOrder = personDao.maxOrderIndex() + 1

                for (i in 0 until personsArray.length()) {
                    val pObj = personsArray.getJSONObject(i)
                    val pName = pObj.optString("name", "").trim()
                    if (pName.isEmpty()) continue
                    val pCreatedAt = pObj.optLong("createdAt", System.currentTimeMillis())
                    val pOrderIndex = pObj.optInt("orderIndex", nextPersonOrder)

                    val key = pName.lowercase(Locale.ROOT)
                    val existing = existingByName[key]
                    val targetPersonId: Long
                    if (existing != null) {
                        targetPersonId = existing.id
                    } else {
                        val assignedOrder = if (mode == ImportMode.REPLACE) pOrderIndex else nextPersonOrder++
                        val newPerson = Person(name = pName, orderIndex = assignedOrder, createdAt = pCreatedAt)
                        targetPersonId = personDao.insert(newPerson)
                        existingByName[key] = newPerson.copy(id = targetPersonId)
                        importedPersons++
                    }

                    val existingDocs = docDao.getByPerson(targetPersonId)
                    val existingSignatures: MutableSet<Triple<String, Int, String>> = if (mode == ImportMode.MERGE) {
                        existingDocs.mapNotNull { d ->
                            val f = PdfRepo.docFile(context, targetPersonId, d.storedName)
                            if (f.exists()) Triple(d.title, d.pageCount, PdfRepo.sha256(f)) else null
                        }.toMutableSet()
                    } else {
                        mutableSetOf()
                    }
                    val existingByTitle = existingDocs
                        .associateBy { PdfRepo.normalizeTitle(it.title) }
                        .toMutableMap()
                    var nextOrder = docDao.maxOrderIndex(targetPersonId) + 1

                    val docsArray = pObj.optJSONArray("documents") ?: JSONArray()
                    for (j in 0 until docsArray.length()) {
                        val dObj = docsArray.getJSONObject(j)
                        val title = dObj.optString("title", "Quyết định").ifBlank { "Quyết định" }
                        val relFile = dObj.optString("file", "")
                        val pageCount = dObj.optInt("pageCount", 1).coerceAtLeast(1)
                        val orderIndex = dObj.optInt("orderIndex", nextOrder)
                        val createdAt = dObj.optLong("createdAt", System.currentTimeMillis())

                        val srcPdf = resolveSafeChild(tempDir, relFile)
                        if (srcPdf == null || !srcPdf.exists()) continue

                        val srcSha = if (mode == ImportMode.REPLACE) "" else PdfRepo.sha256(srcPdf)
                        if (mode == ImportMode.MERGE && Triple(title, pageCount, srcSha) in existingSignatures) {
                            continue
                        }
                        if (mode == ImportMode.UPDATE) {
                            val ex = existingByTitle[PdfRepo.normalizeTitle(title)]
                            if (ex != null) {
                                val oldFile = PdfRepo.docFile(context, targetPersonId, ex.storedName)
                                val oldSha = if (oldFile.exists()) PdfRepo.sha256(oldFile) else ""
                                if (oldSha == srcSha) continue
                                val newName = "doc_${UUID.randomUUID()}.pdf"
                                val newFile = PdfRepo.docFile(context, targetPersonId, newName)
                                srcPdf.inputStream().use { inp ->
                                    newFile.outputStream().use { out -> inp.copyTo(out) }
                                }
                                val updated = ex.copy(storedName = newName, pageCount = pageCount)
                                docDao.update(updated)
                                oldFile.delete()
                                existingByTitle[PdfRepo.normalizeTitle(title)] = updated
                                importedDocs++
                                continue
                            }
                        }

                        val storedName = "doc_${UUID.randomUUID()}.pdf"
                        val destPdf = PdfRepo.docFile(context, targetPersonId, storedName)
                        srcPdf.inputStream().use { inp ->
                            destPdf.outputStream().use { out -> inp.copyTo(out) }
                        }

                        val newDoc = SqdDocument(
                            personId = targetPersonId,
                            title = title,
                            storedName = storedName,
                            pageCount = pageCount,
                            orderIndex = if (mode == ImportMode.REPLACE) orderIndex else nextOrder,
                            createdAt = createdAt
                        )
                        val newId = docDao.insert(newDoc)
                        if (mode == ImportMode.MERGE) existingSignatures.add(Triple(title, pageCount, srcSha))
                        existingByTitle[PdfRepo.normalizeTitle(title)] = newDoc.copy(id = newId)
                        nextOrder++
                        importedDocs++
                    }
                }
            }

            BackupResult(personsCount = importedPersons, docsCount = importedDocs)
        } finally {
            tempDir.deleteRecursively()
        }
    }

    private fun unzipSafely(inputStream: java.io.InputStream, destDir: File) {
        val canonicalDest = destDir.canonicalPath + File.separator
        ZipInputStream(BufferedInputStream(inputStream)).use { zis ->
            var entry: ZipEntry? = zis.nextEntry
            while (entry != null) {
                val outFile = File(destDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalDest)) {
                    throw SecurityException("Entry ngoài thư mục đích: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos -> zis.copyTo(fos) }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
    }

    private fun resolveSafeChild(baseDir: File, relativePath: String): File? {
        if (relativePath.isBlank()) return null
        val target = File(baseDir, relativePath)
        val canonicalBase = baseDir.canonicalPath + File.separator
        return if (target.canonicalPath.startsWith(canonicalBase)) target else null
    }
}
