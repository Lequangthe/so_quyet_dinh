package com.gv.soquyetdinh.pdf

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.gv.soquyetdinh.data.AppDatabase
import com.gv.soquyetdinh.data.SqdDocument
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.math.roundToInt

data class PageSize(val widthPts: Float, val heightPts: Float)

data class PdfPageRef(val path: String, val index: Int)

object PdfRepo {

    const val MAX_RENDER_WIDTH = 2400

    fun personDir(context: Context, personId: Long): File {
        val dir = File(context.filesDir, "quyetdinh/person_$personId")
        if (!dir.exists()) dir.mkdirs()
        return dir
    }

    fun docFile(context: Context, personId: Long, storedName: String): File =
        File(personDir(context, personId), storedName)

    private fun <T> withRenderer(path: String, block: (PdfRenderer) -> T): T {
        val fd = ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY)
        try {
            val renderer = PdfRenderer(fd)
            try {
                return block(renderer)
            } finally {
                renderer.close()
            }
        } finally {
            fd.close()
        }
    }

    private fun <T> withPage(renderer: PdfRenderer, index: Int, block: (PdfRenderer.Page) -> T): T {
        val page = renderer.openPage(index)
        try {
            return block(page)
        } finally {
            page.close()
        }
    }

    fun pageCount(path: String): Int = runCatching {
        withRenderer(path) { it.pageCount }
    }.getOrDefault(0)

    fun pageInfos(path: String): List<PageSize> = runCatching {
        withRenderer(path) { renderer ->
            (0 until renderer.pageCount).map { i ->
                withPage(renderer, i) { p ->
                    PageSize(p.width.toFloat(), p.height.toFloat())
                }
            }
        }
    }.getOrDefault(emptyList())

    fun renderPage(path: String, index: Int, targetWidthPx: Int): Bitmap? = runCatching {
        withRenderer(path) { renderer ->
            if (index >= renderer.pageCount) return@withRenderer null
            withPage(renderer, index) { page ->
                val w = targetWidthPx.coerceIn(256, MAX_RENDER_WIDTH)
                val h = (page.height.toFloat() * w / page.width.toFloat()).roundToInt()
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val matrix = Matrix()
                matrix.postScale(w.toFloat() / page.width, h.toFloat() / page.height)
                page.render(bitmap, null, matrix, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                bitmap
            }
        }
    }.getOrNull()

    private fun queryDisplayName(context: Context, uri: Uri): String? {
        return runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        }.getOrNull()
    }

    suspend fun importUris(
        context: Context,
        db: AppDatabase,
        personId: Long,
        uris: List<Uri>
    ): Int {
        var imported = 0
        val dir = personDir(context, personId)
        val dao = db.documentDao()
        var order = dao.maxOrderIndex(personId) + 1
        for (uri in uris) {
            val storedName = "doc_${UUID.randomUUID()}.pdf"
            try {
                val displayName = queryDisplayName(context, uri)?.toString() ?: "Quyết định ${imported + 1}"
                val title = cleanTitle(displayName).ifBlank { "Quyết định" }

                val tmp = File(dir, "tmp_${System.currentTimeMillis()}.pdf")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    tmp.outputStream().use { out -> input.copyTo(out) }
                } ?: throw IOException("Không mở được nguồn file")

                val mime = context.contentResolver.getType(uri)
                val pages: Int
                if (mime?.startsWith("image/") == true) {
                    if (!convertImageToPdf(tmp, tmp)) throw IOException("Không đọc được ảnh")
                    pages = 1
                } else {
                    pages = pageCount(tmp.path)
                    if (pages <= 0) throw IOException("File không phải PDF hợp lệ")
                }

                dao.insert(
                    SqdDocument(
                        personId = personId,
                        title = title,
                        storedName = storedName,
                        pageCount = pages,
                        orderIndex = order
                    )
                )
                val finalFile = File(dir, storedName)
                if (tmp.renameTo(finalFile)) {
                    imported++
                    order++
                } else {
                    throw IOException("Không lưu được file PDF")
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        return imported
    }

    // ---- API dùng chung cho UI "Thay thế PDF" và AI/ADB ----

    fun normalizeTitle(s: String): String =
        java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC)
            .trim().replace(Regex("\\s+"), " ").lowercase(java.util.Locale.ROOT)

    fun titleOf(context: Context, uri: Uri): String {
        val name = queryDisplayName(context, uri)
            ?: uri.lastPathSegment?.substringAfterLast('/')
            ?: ""
        return cleanTitle(name).ifBlank { "Quyết định" }
    }

    fun sha256(file: File): String {
        val md = java.security.MessageDigest.getInstance("SHA-256")
        file.inputStream().use { ins ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = ins.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Chép nguồn vào file tạm trong thư mục ngăn, kiểm tra là PDF (hoặc ảnh -> PDF). */
    private fun stage(dir: File, openInput: () -> java.io.InputStream?): Pair<File, Int> {
        val tmp = File(dir, "tmp_${System.nanoTime()}.pdf")
        try {
            val input = openInput() ?: throw IOException("Không mở được nguồn file")
            input.use { ins -> tmp.outputStream().use { out -> ins.copyTo(out) } }
            var pages = pageCount(tmp.path)
            if (pages <= 0) {
                if (convertImageToPdf(tmp, tmp)) {
                    pages = pageCount(tmp.path).coerceAtLeast(1)
                } else {
                    throw IOException("File không phải PDF hoặc ảnh hợp lệ")
                }
            }
            return tmp to pages
        } catch (e: Exception) {
            tmp.delete()
            throw e
        }
    }

    /** Thay nội dung PDF của một mục, giữ nguyên id/tên/thứ tự. Gọi trong luồng IO. */
    suspend fun replaceDocument(
        context: Context,
        db: AppDatabase,
        doc: SqdDocument,
        openInput: () -> java.io.InputStream?
    ): SqdDocument {
        val dir = personDir(context, doc.personId)
        val (tmp, pages) = stage(dir, openInput)
        val storedName = "doc_${UUID.randomUUID()}.pdf"
        if (!tmp.renameTo(File(dir, storedName))) {
            tmp.delete()
            throw IOException("Không lưu được file PDF")
        }
        val updated = doc.copy(storedName = storedName, pageCount = pages)
        db.documentDao().update(updated)
        File(dir, doc.storedName).delete()
        return updated
    }

    /** Thêm một mục mới vào cuối ngăn với tên chỉ định. Gọi trong luồng IO. */
    suspend fun addDocument(
        context: Context,
        db: AppDatabase,
        personId: Long,
        title: String,
        openInput: () -> java.io.InputStream?
    ): SqdDocument {
        val dir = personDir(context, personId)
        val dao = db.documentDao()
        val (tmp, pages) = stage(dir, openInput)
        val storedName = "doc_${UUID.randomUUID()}.pdf"
        if (!tmp.renameTo(File(dir, storedName))) {
            tmp.delete()
            throw IOException("Không lưu được file PDF")
        }
        val doc = SqdDocument(
            personId = personId,
            title = title,
            storedName = storedName,
            pageCount = pages,
            orderIndex = dao.maxOrderIndex(personId) + 1
        )
        return doc.copy(id = dao.insert(doc))
    }

    private val IMAGE_EXTS = setOf(
        "pdf", "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif"
    )

    private fun cleanTitle(name: String): String {
        val dot = name.lastIndexOf('.')
        if (dot > 0) {
            val ext = name.substring(dot + 1).lowercase()
            if (ext in IMAGE_EXTS) return name.substring(0, dot)
        }
        return name
    }

    private fun convertImageToPdf(input: File, output: File): Boolean = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(input.path, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return@runCatching false
        var sample = 1
        while (w / sample > MAX_RENDER_WIDTH || h / sample > MAX_RENDER_WIDTH) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeFile(input.path, opts) ?: return@runCatching false
        val orientation = runCatching {
            ExifInterface(input.path).getAttributeInt(ExifInterface.TAG_ORIENTATION, 0)
        }.getOrDefault(0)
        val rotation = when (orientation) {
            6 -> 90
            3 -> 180
            8 -> 270
            else -> 0
        }
        val rotated: Bitmap =
            if (rotation != 0) {
                val m = Matrix().apply { postRotate(rotation.toFloat()) }
                val r = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
                if (r != bmp) bmp.recycle()
                r
            } else {
                bmp
            }
        val scale = 600f / maxOf(rotated.width, rotated.height)
        val pageW = (rotated.width * scale).roundToInt().coerceAtLeast(1)
        val pageH = (rotated.height * scale).roundToInt().coerceAtLeast(1)
        val doc = PdfDocument()
        try {
            val info = PdfDocument.PageInfo.Builder(pageW, pageH, 1).create()
            val page = doc.startPage(info)
            try {
                page.canvas.scale(pageW.toFloat() / rotated.width, pageH.toFloat() / rotated.height)
                page.canvas.drawBitmap(rotated, 0f, 0f, null)
            } finally {
                doc.finishPage(page)
            }
            FileOutputStream(output).use { fos -> doc.writeTo(fos) }
            true
        } finally {
            doc.close()
            rotated.recycle()
        }
    }.getOrElse { false }

    fun buildMergedPdf(context: Context, pages: List<PdfPageRef>, outName: String): File? {
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val doc = PdfDocument()
        try {
            val sizes = mutableMapOf<String, List<PageSize>>()
            for (ref in pages) {
                val sz = sizes.getOrPut(ref.path) { pageInfos(ref.path) }
                if (ref.index >= sz.size) continue
                val pageSize = sz[ref.index]
                val bitmap = renderPage(ref.path, ref.index, 1600) ?: continue
                try {
                    val info = PdfDocument.PageInfo.Builder(
                        pageSize.widthPts.roundToInt().coerceAtLeast(1),
                        pageSize.heightPts.roundToInt().coerceAtLeast(1),
                        doc.pages.size + 1
                    ).create()
                    val page = doc.startPage(info)
                    try {
                        page.canvas.scale(pageSize.widthPts / bitmap.width, pageSize.heightPts / bitmap.height)
                        page.canvas.drawBitmap(bitmap, 0f, 0f, null)
                    } finally {
                        doc.finishPage(page)
                    }
                } finally {
                    bitmap.recycle()
                }
            }
            if (doc.pages.isEmpty()) return null
            val out = File(dir, outName)
            FileOutputStream(out).use { fos -> doc.writeTo(fos) }
            return out
        } finally {
            doc.close()
        }
    }

    fun savePagePng(context: Context, ref: PdfPageRef, outName: String): File? {
        val bitmap = renderPage(ref.path, ref.index, 1600) ?: return null
        return try {
            val dir = File(context.cacheDir, "shared").apply { mkdirs() }
            val out = File(dir, outName)
            FileOutputStream(out).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos)
            }
            out
        } finally {
            bitmap.recycle()
        }
    }

    fun copyOriginal(context: Context, doc: SqdDocument, destName: String): File? {
        val src = docFile(context, doc.personId, doc.storedName)
        if (!src.exists()) return null
        val dir = File(context.cacheDir, "shared").apply { mkdirs() }
        val out = File(dir, destName)
        src.inputStream().use { i -> out.outputStream().use { o -> i.copyTo(o) } }
        return out
    }

    fun shareFile(context: Context, file: File, mime: String, dialogTitle: String) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mime
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, dialogTitle).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun deletePersonData(context: Context, personId: Long) {
        val dir = File(context.filesDir, "quyetdinh/person_$personId")
        if (dir.exists()) dir.deleteRecursively()
    }

    fun deleteDocumentFile(context: Context, doc: SqdDocument) {
        docFile(context, doc.personId, doc.storedName).delete()
    }
}