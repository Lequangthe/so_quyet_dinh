package com.gv.soquyetdinh.ai

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.gv.soquyetdinh.backup.BackupManager
import com.gv.soquyetdinh.backup.ImportMode
import com.gv.soquyetdinh.data.AppDatabase
import com.gv.soquyetdinh.data.Person
import com.gv.soquyetdinh.data.SqdDocument
import com.gv.soquyetdinh.pdf.PdfRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class AiException(message: String) : Exception(message)

/**
 * Bộ lệnh cho AI/ADB. Gọi bằng:
 *   adb shell am start -n com.gv.soquyetdinh/.ai.AiCommandActivity --es cmd <lệnh> [--es key value ...]
 * Kết quả ghi ra `<externalFiles>/ai/out/result.json`.
 * File đầu vào đặt ở `<externalFiles>/ai/in/`.
 */
object AiCommands {

    const val PROTOCOL_VERSION = 1
    private const val MAX_BACKUPS = 5

    private fun baseDir(context: Context): File {
        val root = context.getExternalFilesDir(null) ?: context.filesDir
        return File(root, "ai").also { it.mkdirs() }
    }

    fun inDir(context: Context): File = File(baseDir(context), "in").also { it.mkdirs() }
    fun outDir(context: Context): File = File(baseDir(context), "out").also { it.mkdirs() }
    fun backupDir(context: Context): File = File(baseDir(context), "backup").also { it.mkdirs() }

    suspend fun execute(context: Context, args: Map<String, String>): JSONObject =
        withContext(Dispatchers.IO) {
            val cmd = (args["cmd"] ?: "").trim().lowercase(Locale.ROOT)
            val result = JSONObject()
            File(outDir(context), "result.json").delete()
            try {
                if (!AiPrefs.isEnabled(context)) {
                    throw AiException(
                        "Chế độ AI/ADB đang TẮT (hoặc đã hết hạn). Bật trong menu ⋮ ở màn hình chính."
                    )
                }
                val db = AppDatabase.get(context)
                when (cmd) {
                    "ping" -> result.put("pong", true)
                    "list" -> result.put("persons", listAll(context, db))
                    "create_person" -> createPerson(db, args, result)
                    "add" -> add(context, db, args, result)
                    "replace" -> replace(context, db, args, result)
                    "remove" -> remove(context, db, args, result)
                    "rename" -> rename(context, db, args, result)
                    "move" -> move(context, db, args, result)
                    "transfer" -> transfer(context, db, args, result)
                    "reorder" -> reorder(context, db, args, result)
                    "export" -> export(context, db, args, result)
                    "restore" -> restore(context, db, args, result)
                    else -> throw AiException(
                        "Lệnh không hỗ trợ: '$cmd'. Hỗ trợ: ping, list, create_person, add, replace, " +
                            "remove, rename, move, transfer, reorder, export, restore"
                    )
                }
                result.put("ok", true)
            } catch (e: AiException) {
                result.put("ok", false).put("error", e.message ?: "Lỗi")
            } catch (e: Throwable) {
                result.put("ok", false).put("error", "${e.javaClass.simpleName}: ${e.message}")
            }
            result.put("cmd", cmd)
            result.put("protocol", PROTOCOL_VERSION)
            result.put("inDir", inDir(context).path)
            writeResult(context, result)
            result
        }

    private fun writeResult(context: Context, result: JSONObject) {
        val out = File(outDir(context), "result.json")
        val tmp = File(outDir(context), "result.json.tmp")
        tmp.writeText(result.toString(2), Charsets.UTF_8)
        if (!tmp.renameTo(out)) {
            out.writeText(result.toString(2), Charsets.UTF_8)
            tmp.delete()
        }
    }

    // ---------------------------------------------------------------- helpers

    private fun req(a: Map<String, String>, key: String): String =
        a[key]?.takeIf { it.isNotBlank() } ?: throw AiException("Thiếu tham số --es $key")

    private fun flag(a: Map<String, String>, key: String): Boolean =
        a[key]?.trim()?.lowercase(Locale.ROOT) in setOf("1", "true", "yes")

    private fun resolveInput(context: Context, name: String): File {
        val raw = File(name)
        val file = if (raw.isAbsolute) {
            raw
        } else {
            val base = inDir(context)
            val f = File(base, name)
            if (!f.canonicalPath.startsWith(base.canonicalPath + File.separator)) {
                throw AiException("Đường dẫn không hợp lệ: $name")
            }
            f
        }
        if (!file.isFile || !file.canRead()) {
            throw AiException("Không đọc được file: ${file.path} (đặt file vào ${inDir(context).path})")
        }
        return file
    }

    private suspend fun findPerson(db: AppDatabase, name: String): Person {
        val key = PdfRepo.normalizeTitle(name)
        val m = db.personDao().getAll().filter { PdfRepo.normalizeTitle(it.name) == key }
        return when {
            m.isEmpty() -> throw AiException("Không tìm thấy ngăn: '$name'")
            m.size > 1 -> throw AiException("Có ${m.size} ngăn trùng tên '$name' (id: ${m.joinToString { it.id.toString() }})")
            else -> m[0]
        }
    }

    private suspend fun matchDocs(db: AppDatabase, person: Person, a: Map<String, String>): List<SqdDocument> {
        val docs = db.documentDao().getByPerson(person.id)
        val id = a["id"]?.toLongOrNull()
        if (id != null) return docs.filter { it.id == id }
        val key = PdfRepo.normalizeTitle(req(a, "title"))
        return docs.filter { PdfRepo.normalizeTitle(it.title) == key }
    }

    private suspend fun findDoc(db: AppDatabase, person: Person, a: Map<String, String>): SqdDocument {
        val m = matchDocs(db, person, a)
        return when {
            m.isEmpty() -> throw AiException("Không tìm thấy mục '${a["title"] ?: a["id"]}' trong ngăn '${person.name}'")
            m.size > 1 -> throw AiException(
                "Có ${m.size} mục trùng tên trong ngăn '${person.name}', hãy dùng --es id (id: ${m.joinToString { it.id.toString() }})"
            )
            else -> m[0]
        }
    }

    private fun docJson(d: SqdDocument): JSONObject = JSONObject()
        .put("id", d.id)
        .put("title", d.title)
        .put("pageCount", d.pageCount)
        .put("orderIndex", d.orderIndex)

    private suspend fun autoBackup(context: Context, db: AppDatabase): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val f = File(backupDir(context), "AutoBackup_$stamp.zip")
        BackupManager.exportToUri(context, db, Uri.fromFile(f))
        backupDir(context).listFiles { x -> x.name.startsWith("AutoBackup_") }
            ?.sortedBy { it.name }
            ?.dropLast(MAX_BACKUPS)
            ?.forEach { it.delete() }
        return f.path
    }

    // --------------------------------------------------------------- commands

    private suspend fun listAll(context: Context, db: AppDatabase): JSONArray {
        val arr = JSONArray()
        for (p in db.personDao().getAll()) {
            val docs = JSONArray()
            for (d in db.documentDao().getByPerson(p.id)) {
                val f = PdfRepo.docFile(context, p.id, d.storedName)
                docs.put(
                    docJson(d)
                        .put("sizeBytes", if (f.exists()) f.length() else -1L)
                        .put("sha256", if (f.exists()) PdfRepo.sha256(f) else "")
                )
            }
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("orderIndex", p.orderIndex)
                    .put("documents", docs)
            )
        }
        return arr
    }

    private suspend fun createPerson(db: AppDatabase, a: Map<String, String>, result: JSONObject) {
        val name = req(a, "name").trim()
        val key = PdfRepo.normalizeTitle(name)
        val existing = db.personDao().getAll().firstOrNull { PdfRepo.normalizeTitle(it.name) == key }
        if (existing != null) {
            result.put("person", JSONObject().put("id", existing.id).put("name", existing.name))
            result.put("note", "Ngăn đã tồn tại")
            return
        }
        val order = db.personDao().maxOrderIndex() + 1
        val id = db.personDao().insert(Person(name = name, orderIndex = order))
        result.put("person", JSONObject().put("id", id).put("name", name))
    }

    private suspend fun add(context: Context, db: AppDatabase, a: Map<String, String>, result: JSONObject) {
        val file = resolveInput(context, req(a, "file"))
        val personName = req(a, "person")
        val key = PdfRepo.normalizeTitle(personName)
        var person = db.personDao().getAll().firstOrNull { PdfRepo.normalizeTitle(it.name) == key }
        val createPerson = flag(a, "create_person")
        if (person == null && !createPerson) throw AiException("Không tìm thấy ngăn: '$personName' (thêm --es create_person true để tạo)")
        val title = a["title"]?.takeIf { it.isNotBlank() }?.trim()
            ?: PdfRepo.titleOf(context, Uri.fromFile(file))
        if (person != null && !flag(a, "allow_duplicate")) {
            val tk = PdfRepo.normalizeTitle(title)
            if (db.documentDao().getByPerson(person.id).any { PdfRepo.normalizeTitle(it.title) == tk }) {
                throw AiException("Đã có mục tên '$title' trong ngăn. Dùng cmd=replace hoặc --es allow_duplicate true")
            }
        }
        result.put("backup", autoBackup(context, db))
        if (person == null) {
            val order = db.personDao().maxOrderIndex() + 1
            val id = db.personDao().insert(Person(name = personName.trim(), orderIndex = order))
            person = Person(id = id, name = personName.trim(), orderIndex = order)
            result.put("createdPerson", true)
        }
        val doc = PdfRepo.addDocument(context, db, person.id, title) { file.inputStream() }
        result.put("added", docJson(doc))
    }

    private suspend fun replace(context: Context, db: AppDatabase, a: Map<String, String>, result: JSONObject) {
        val file = resolveInput(context, req(a, "file"))
        val person = findPerson(db, req(a, "person"))
        val matches = matchDocs(db, person, a)
        if (matches.isEmpty() && flag(a, "add_if_missing")) {
            result.put("backup", autoBackup(context, db))
            val title = req(a, "title").trim()
            val doc = PdfRepo.addDocument(context, db, person.id, title) { file.inputStream() }
            result.put("added", docJson(doc))
            return
        }
        val old = findDoc(db, person, a)
        result.put("backup", autoBackup(context, db))
        val updated = PdfRepo.replaceDocument(context, db, old) { file.inputStream() }
        result.put("replaced", docJson(updated).put("oldPageCount", old.pageCount))
    }

    private suspend fun remove(context: Context, db: AppDatabase, a: Map<String, String>, result: JSONObject) {
        val person = findPerson(db, req(a, "person"))
        val doc = findDoc(db, person, a)
        result.put("backup", autoBackup(context, db))
        PdfRepo.deleteDocumentFile(context, doc)
        db.documentDao().delete(doc)
        result.put("removed", docJson(doc))
    }

    private suspend fun rename(context: Context, db: AppDatabase, a: Map<String, String>, result: JSONObject) {
        val person = findPerson(db, req(a, "person"))
        val doc = findDoc(db, person, a)
        val newTitle = req(a, "new_title").trim()
        result.put("backup", autoBackup(context, db))
        val updated = doc.copy(title = newTitle)
        db.documentDao().update(updated)
        result.put("renamed", docJson(updated).put("oldTitle", doc.title))
    }

    private suspend fun move(context: Context, db: AppDatabase, a: Map<String, String>, result: JSONObject) {
        val person = findPerson(db, req(a, "person"))
        val doc = findDoc(db, person, a)
        val target = req(a, "index").toIntOrNull() ?: throw AiException("--es index phải là số nguyên (bắt đầu từ 0)")
        result.put("backup", autoBackup(context, db))
        val docs = db.documentDao().getByPerson(person.id).toMutableList()
        docs.removeAll { it.id == doc.id }
        docs.add(target.coerceIn(0, docs.size), doc)
        db.withTransaction {
            docs.forEachIndexed { i, d ->
                if (d.orderIndex != i) db.documentDao().update(d.copy(orderIndex = i))
            }
        }
        result.put("moved", docJson(doc).put("newIndex", docs.indexOfFirst { it.id == doc.id }))
    }

    private suspend fun transfer(context: Context, db: AppDatabase, a: Map<String, String>, result: JSONObject) {
        val srcPerson = findPerson(db, req(a, "person"))
        val dstPerson = findPerson(db, req(a, "target_person"))
        if (srcPerson.id == dstPerson.id) throw AiException("Ngăn đích trùng với ngăn nguồn")
        val doc = findDoc(db, srcPerson, a)
        result.put("backup", autoBackup(context, db))
        val newOrder = db.documentDao().maxOrderIndex(dstPerson.id) + 1
        val updated = doc.copy(personId = dstPerson.id, orderIndex = newOrder)
        db.documentDao().update(updated)
        result.put("transferred", docJson(updated)
            .put("fromPersonId", srcPerson.id)
            .put("toPersonId", dstPerson.id))
    }

    private suspend fun reorder(context: Context, db: AppDatabase, a: Map<String, String>, result: JSONObject) {
        val person = findPerson(db, req(a, "person"))
        val current = db.documentDao().getByPerson(person.id)
        if (current.isEmpty()) {
            result.put("count", 0)
            return
        }
        val idsArg = a["ids"]?.takeIf { it.isNotBlank() }
        val sortArg = a["sort"]?.trim()?.lowercase(Locale.ROOT)
        val ordered: List<SqdDocument> = when {
            idsArg != null -> {
                val byId = current.associateBy { it.id }
                val requested = idsArg.split(",").mapNotNull { it.trim().toLongOrNull() }
                    .distinct().mapNotNull { byId[it] }
                val rest = current.filter { d -> requested.none { it.id == d.id } }
                requested + rest
            }
            sortArg == "title_asc" -> current.sortedBy { it.title.lowercase(Locale.ROOT) }
            sortArg == "title_desc" -> current.sortedByDescending { it.title.lowercase(Locale.ROOT) }
            sortArg == "newest" -> current.sortedByDescending { it.createdAt }
            sortArg == "oldest" -> current.sortedBy { it.createdAt }
            else -> throw AiException("Cần --es ids 1,2,3 hoặc --es sort title_asc|title_desc|newest|oldest")
        }
        result.put("backup", autoBackup(context, db))
        val updated = ordered.mapIndexed { i, d -> d.copy(orderIndex = i) }
        db.withTransaction {
            db.documentDao().updateAll(updated)
        }
        result.put("count", updated.size)
        result.put("order", JSONArray(updated.map { it.id }))
    }

    private suspend fun export(context: Context, db: AppDatabase, a: Map<String, String>, result: JSONObject) {
        val name = File(a["file"]?.takeIf { it.isNotBlank() } ?: BackupManager.defaultBackupFileName()).name
        val out = File(outDir(context), name)
        val res = BackupManager.exportToUri(context, db, Uri.fromFile(out))
        result.put("file", out.path)
        result.put("persons", res.personsCount)
        result.put("docs", res.docsCount)
    }

    private suspend fun restore(context: Context, db: AppDatabase, a: Map<String, String>, result: JSONObject) {
        val file = resolveInput(context, req(a, "file"))
        val modeText = req(a, "mode").uppercase(Locale.ROOT)
        val mode = runCatching { ImportMode.valueOf(modeText) }.getOrNull()
            ?: throw AiException("--es mode phải là MERGE, UPDATE hoặc REPLACE")
        result.put("backup", autoBackup(context, db))
        val res = BackupManager.importFromUri(context, db, Uri.fromFile(file), mode)
        result.put("mode", mode.name)
        result.put("newPersons", res.personsCount)
        result.put("importedDocs", res.docsCount)
    }
}
