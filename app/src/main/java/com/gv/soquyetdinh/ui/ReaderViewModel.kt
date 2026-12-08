package com.gv.soquyetdinh.ui

import android.app.Application
import android.graphics.Bitmap
import android.util.LruCache
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import com.gv.soquyetdinh.data.AppDatabase
import com.gv.soquyetdinh.data.Person
import com.gv.soquyetdinh.data.SqdDocument
import com.gv.soquyetdinh.pdf.PdfPageRef
import com.gv.soquyetdinh.pdf.PdfRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ReaderPage(
    val path: String,
    val pdfIndex: Int,
    val globalPageNo: Int,
    val totalPages: Int,
    val docTitle: String,
    val docPageNo: Int,
    val docPageCount: Int,
    val startOfDoc: Boolean
)

class ReaderViewModel(
    application: Application,
    private val handle: SavedStateHandle
) : AndroidViewModel(application) {

    private val db = AppDatabase.get(application)
    val personId: Long = checkNotNull(handle["personId"])
    val docId: Long = handle["docId"] ?: -1L

    private val cache = object : LruCache<String, Bitmap>(64 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }

    val person: StateFlow<Person?> = db.personDao().observeById(personId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val targetDoc: StateFlow<SqdDocument?> = db.documentDao().observeByPerson(personId)
        .map { docs -> if (docId > 0L) docs.firstOrNull { it.id == docId } else null }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val pages: StateFlow<List<ReaderPage>> = db.documentDao().observeByPerson(personId)
        .map { docs ->
            val filtered = if (docId > 0L) docs.filter { it.id == docId } else docs
            buildPages(filtered)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private fun buildPages(docs: List<SqdDocument>): List<ReaderPage> {
        val result = mutableListOf<ReaderPage>()
        var global = 1
        for (doc in docs) {
            val path = PdfRepo.docFile(getApplication(), doc.personId, doc.storedName).path
            for (idx in 0 until doc.pageCount) {
                result.add(
                    ReaderPage(
                        path = path,
                        pdfIndex = idx,
                        globalPageNo = global,
                        totalPages = 0,
                        docTitle = doc.title,
                        docPageNo = idx + 1,
                        docPageCount = doc.pageCount,
                        startOfDoc = idx == 0
                    )
                )
                global++
            }
        }
        val total = result.size
        return result.map { it.copy(totalPages = total) }
    }

    suspend fun getBitmap(path: String, pageIndex: Int, targetWidthPx: Int): Bitmap? {
        val keyWidth = targetWidthPx.coerceIn(256, PdfRepo.MAX_RENDER_WIDTH)
        val key = "$path#$pageIndex@$keyWidth"
        cache.get(key)?.let { return it }
        return withContext(Dispatchers.IO) {
            val b = PdfRepo.renderPage(path, pageIndex, keyWidth) ?: return@withContext null
            cache.put(key, b)
            b
        }
    }

    fun sharePagePdf(page: ReaderPage) {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                PdfRepo.buildMergedPdf(
                    getApplication(),
                    listOf(PdfPageRef(page.path, page.pdfIndex)),
                    "trang-${page.globalPageNo}-${PersonDetailViewModel.sanitize(page.docTitle)}.pdf"
                )
            }
            if (file != null) {
                PdfRepo.shareFile(getApplication(), file, "application/pdf", "Chia sẻ trang (PDF)")
            }
        }
    }

    fun sharePagePng(page: ReaderPage) {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                PdfRepo.savePagePng(
                    getApplication(),
                    PdfPageRef(page.path, page.pdfIndex),
                    "trang-${page.globalPageNo}-${PersonDetailViewModel.sanitize(page.docTitle)}.png"
                )
            }
            if (file != null) {
                PdfRepo.shareFile(getApplication(), file, "image/png", "Chia sẻ trang (ảnh)")
            }
        }
    }

    fun shareAllPdf() {
        viewModelScope.launch {
            val allPages = pages.value.map { PdfPageRef(it.path, it.pdfIndex) }
            if (allPages.isEmpty()) return@launch
            val file = withContext(Dispatchers.IO) {
                PdfRepo.buildMergedPdf(
                    getApplication(),
                    allPages,
                    "toan-bo-quyet-dinh-${person.value?.let { PersonDetailViewModel.sanitize(it.name) }.orEmpty()}.pdf"
                )
            }
            if (file != null) {
                PdfRepo.shareFile(getApplication(), file, "application/pdf", "Chia sẻ toàn bộ (PDF)")
            }
        }
    }
}