package com.gv.soquyetdinh.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.gv.soquyetdinh.data.AppDatabase
import com.gv.soquyetdinh.data.Person
import com.gv.soquyetdinh.data.SqdDocument
import com.gv.soquyetdinh.pdf.PdfRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

enum class DocSortMode { TITLE_ASC, TITLE_DESC, NEWEST, OLDEST }

/** Các file chọn nhập có tên trùng mục đã có trong ngăn. */
data class ImportConflict(
    val uris: List<Uri>,
    val dupDocs: Map<Uri, SqdDocument>
)

class PersonDetailViewModel(
    application: Application,
    private val handle: SavedStateHandle
) : AndroidViewModel(application) {

    private val db = AppDatabase.get(application)
    val personId: Long = checkNotNull(handle["personId"])

    private val _importing = MutableStateFlow(false)
    val importing: StateFlow<Boolean> = _importing

    private val _toasts = Channel<String>(Channel.BUFFERED)
    val toasts: Flow<String> = _toasts.receiveAsFlow()

    val person: StateFlow<Person?> = db.personDao().observeById(personId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val documents: StateFlow<List<SqdDocument>> = db.documentDao().observeByPerson(personId)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val otherPersons: StateFlow<List<Person>> = db.personDao().observeAll()
        .map { list -> list.filter { it.id != personId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    fun importUris(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            _importing.value = true
            try {
                val count = withContext(Dispatchers.IO) {
                    PdfRepo.importUris(getApplication(), db, personId, uris)
                }
                _toasts.send(if (count > 0) "Đã thêm $count quyết định" else "Không thêm được file nào")
            } finally {
                _importing.value = false
            }
        }
    }

    private val _conflict = MutableStateFlow<ImportConflict?>(null)
    val conflict: StateFlow<ImportConflict?> = _conflict

    /** Nhập file: nếu có file trùng tên mục đã có thì hỏi Thay thế / Giữ cả hai. */
    fun requestImport(uris: List<Uri>) {
        if (uris.isEmpty()) return
        viewModelScope.launch {
            val app = getApplication<Application>()
            val dups = withContext(Dispatchers.IO) {
                val byTitle = db.documentDao().getByPerson(personId)
                    .associateBy { PdfRepo.normalizeTitle(it.title) }
                uris.mapNotNull { u ->
                    byTitle[PdfRepo.normalizeTitle(PdfRepo.titleOf(app, u))]?.let { u to it }
                }.toMap()
            }
            if (dups.isEmpty()) importUris(uris) else _conflict.value = ImportConflict(uris, dups)
        }
    }

    fun cancelConflict() {
        _conflict.value = null
    }

    fun resolveConflict(replace: Boolean) {
        val c = _conflict.value ?: return
        _conflict.value = null
        if (!replace) {
            importUris(c.uris)
            return
        }
        viewModelScope.launch {
            _importing.value = true
            try {
                val app = getApplication<Application>()
                var replaced = 0
                var added = 0
                withContext(Dispatchers.IO) {
                    val rest = mutableListOf<Uri>()
                    for (u in c.uris) {
                        val d = c.dupDocs[u]
                        if (d == null) {
                            rest.add(u)
                        } else {
                            val ok = runCatching {
                                PdfRepo.replaceDocument(app, db, d) { app.contentResolver.openInputStream(u) }
                            }.isSuccess
                            if (ok) replaced++
                        }
                    }
                    if (rest.isNotEmpty()) added = PdfRepo.importUris(app, db, personId, rest)
                }
                _toasts.send("Đã thay thế $replaced, thêm mới $added quyết định")
            } finally {
                _importing.value = false
            }
        }
    }

    /** Thay PDF của một mục bằng file khác, giữ nguyên tên và vị trí. */
    fun replaceDoc(doc: SqdDocument, uri: Uri) {
        viewModelScope.launch {
            _importing.value = true
            try {
                val app = getApplication<Application>()
                withContext(Dispatchers.IO) {
                    PdfRepo.replaceDocument(app, db, doc) { app.contentResolver.openInputStream(uri) }
                }
                _toasts.send("Đã thay thế PDF của \u201C${doc.title}\u201D")
            } catch (e: Exception) {
                _toasts.send("Không thay thế được: ${e.message ?: "lỗi không xác định"}")
            } finally {
                _importing.value = false
            }
        }
    }

    fun reorderDocs(orderedIds: List<Long>) {
        viewModelScope.launch {
            db.withTransaction {
                val dao = db.documentDao()
                val byId = dao.getByPerson(personId).associateBy { it.id }
                val updated = orderedIds.mapIndexedNotNull { idx, id ->
                    byId[id]?.takeIf { it.orderIndex != idx }?.copy(orderIndex = idx)
                }
                if (updated.isNotEmpty()) dao.updateAll(updated)
            }
        }
    }

    fun moveDocStep(docId: Long, delta: Int) {
        val current = documents.value
        val idx = current.indexOfFirst { it.id == docId }
        if (idx < 0) return
        val targetIdx = (idx + delta).coerceIn(0, current.lastIndex)
        if (targetIdx == idx) return
        val mutable = current.toMutableList()
        val item = mutable.removeAt(idx)
        mutable.add(targetIdx, item)
        reorderDocs(mutable.map { it.id })
    }

    fun sortDocs(mode: DocSortMode) {
        val current = documents.value
        if (current.size < 2) return
        val sorted = when (mode) {
            DocSortMode.TITLE_ASC -> current.sortedBy { it.title.lowercase(Locale.ROOT) }
            DocSortMode.TITLE_DESC -> current.sortedByDescending { it.title.lowercase(Locale.ROOT) }
            DocSortMode.NEWEST -> current.sortedByDescending { it.createdAt }
            DocSortMode.OLDEST -> current.sortedBy { it.createdAt }
        }
        reorderDocs(sorted.map { it.id })
    }

    fun moveDocToPerson(doc: SqdDocument, targetPerson: Person) {
        if (targetPerson.id == personId) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                val nextOrder = db.documentDao().maxOrderIndex(targetPerson.id) + 1
                db.documentDao().update(doc.copy(personId = targetPerson.id, orderIndex = nextOrder))
            }
            _toasts.send("Đã chuyển \u201C${doc.title}\u201D sang ${targetPerson.name}")
        }
    }

    fun renameDoc(doc: SqdDocument, newTitle: String) {
        val trimmed = newTitle.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            db.documentDao().update(doc.copy(title = trimmed))
            _toasts.send("Đã đổi tên quyết định")
        }
    }

    fun deleteDoc(doc: SqdDocument) {
        viewModelScope.launch {
            PdfRepo.deleteDocumentFile(getApplication(), doc)
            db.documentDao().delete(doc)
            _toasts.send("Đã xóa \u201C${doc.title}\u201D")
        }
    }

    fun shareOriginal(doc: SqdDocument) {
        viewModelScope.launch {
            val file = withContext(Dispatchers.IO) {
                PdfRepo.copyOriginal(getApplication(), doc, "quyet-dinh-${sanitize(doc.title)}.pdf")
            }
            if (file != null) {
                PdfRepo.shareFile(getApplication(), file, "application/pdf", "Chia sẻ bản gốc PDF")
            } else {
                _toasts.send("Không tìm thấy file gốc")
            }
        }
    }

    fun renamePerson(newName: String) {
        val name = newName.trim()
        if (name.isEmpty()) return
        viewModelScope.launch {
            person.value?.let { db.personDao().update(it.copy(name = name)) }
        }
    }

    companion object {
        fun sanitize(value: String): String =
            value.replace(Regex("[^A-Za-z0-9._\\-]"), "_").take(60).ifBlank { "quyet-dinh" }
    }
}