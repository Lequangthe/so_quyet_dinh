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
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    fun reorderDocs(orderedIds: List<Long>) {
        viewModelScope.launch {
            db.withTransaction {
                val dao = db.documentDao()
                val byId = dao.getByPerson(personId).associateBy { it.id }
                orderedIds.forEachIndexed { idx, id ->
                    byId[id]?.let { doc ->
                        if (doc.orderIndex != idx) {
                            dao.update(doc.copy(orderIndex = idx))
                        }
                    }
                }
            }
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