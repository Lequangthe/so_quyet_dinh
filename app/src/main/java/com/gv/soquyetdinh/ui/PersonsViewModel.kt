package com.gv.soquyetdinh.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.room.withTransaction
import com.gv.soquyetdinh.backup.BackupManager
import com.gv.soquyetdinh.backup.ImportMode
import com.gv.soquyetdinh.data.AppDatabase
import com.gv.soquyetdinh.data.Person
import com.gv.soquyetdinh.data.PersonDocStats
import com.gv.soquyetdinh.pdf.PdfRepo
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class PersonsViewModel(application: Application) : AndroidViewModel(application) {

    private val db = AppDatabase.get(application)

    val persons: StateFlow<List<Person>> = db.personDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val statsByPerson: StateFlow<Map<Long, PersonDocStats>> = db.documentDao().observeAllStats()
        .map { list -> list.associateBy { it.personId } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _toasts = MutableSharedFlow<String>()
    val toasts: SharedFlow<String> = _toasts.asSharedFlow()

    fun addPerson(name: String) {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            val nextOrder = db.personDao().maxOrderIndex() + 1
            db.personDao().insert(Person(name = trimmed, orderIndex = nextOrder))
        }
    }

    fun reorderPersons(orderedIds: List<Long>) {
        viewModelScope.launch {
            db.withTransaction {
                val dao = db.personDao()
                val byId = dao.getAll().associateBy { it.id }
                orderedIds.forEachIndexed { idx, id ->
                    byId[id]?.let { person ->
                        if (person.orderIndex != idx) {
                            dao.update(person.copy(orderIndex = idx))
                        }
                    }
                }
            }
        }
    }

    fun renamePerson(person: Person, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        viewModelScope.launch {
            db.personDao().update(person.copy(name = trimmed))
        }
    }

    fun deletePerson(person: Person) {
        viewModelScope.launch {
            db.personDao().delete(person)
            PdfRepo.deletePersonData(getApplication(), person.id)
        }
    }

    fun exportBackupToUri(destUri: Uri) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                val res = BackupManager.exportToUri(getApplication(), db, destUri)
                _toasts.emit("Đã xuất ${res.personsCount} hồ sơ, ${res.docsCount} quyết định")
            } catch (e: Exception) {
                _toasts.emit("Lỗi xuất dữ liệu: ${e.message ?: "Không xác định"}")
            } finally {
                _busy.value = false
            }
        }
    }

    fun shareBackup() {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                val (file, res) = BackupManager.exportToShareFile(getApplication(), db)
                PdfRepo.shareFile(
                    getApplication(),
                    file,
                    "application/zip",
                    "Chia sẻ bản sao lưu (${res.personsCount} hồ sơ)"
                )
            } catch (e: Exception) {
                _toasts.emit("Lỗi tạo bản chia sẻ: ${e.message ?: "Không xác định"}")
            } finally {
                _busy.value = false
            }
        }
    }

    fun importBackupFromUri(srcUri: Uri, mode: ImportMode) {
        if (_busy.value) return
        viewModelScope.launch {
            _busy.value = true
            try {
                val res = BackupManager.importFromUri(getApplication(), db, srcUri, mode)
                val actionLabel = when (mode) { ImportMode.REPLACE -> "Đã khôi phục"; ImportMode.UPDATE -> "Đã cập nhật"; ImportMode.MERGE -> "Đã nhập thêm" }
                _toasts.emit("$actionLabel ${res.personsCount} hồ sơ mới, ${res.docsCount} quyết định")
            } catch (e: Exception) {
                _toasts.emit("Lỗi nhập dữ liệu: ${e.message ?: "Không xác định"}")
            } finally {
                _busy.value = false
            }
        }
    }

    fun importSharedToPerson(personId: Long, uris: List<Uri>, onDone: (Long) -> Unit) {
        if (_busy.value || uris.isEmpty()) return
        viewModelScope.launch {
            _busy.value = true
            try {
                val count = withContext(Dispatchers.IO) {
                    PdfRepo.importUris(getApplication(), db, personId, uris)
                }
                _toasts.emit(
                    if (count > 0) "Đã lưu $count/${uris.size} tệp vào ngăn"
                    else "Không đọc được tệp đã chia sẻ"
                )
                if (count > 0) onDone(personId)
            } catch (e: Exception) {
                _toasts.emit("Lỗi nhận tệp: ${e.message ?: "Không xác định"}")
            } finally {
                _busy.value = false
            }
        }
    }

    fun createPersonAndImportShared(name: String, uris: List<Uri>, onDone: (Long) -> Unit) {
        val trimmed = name.trim()
        if (_busy.value || trimmed.isEmpty() || uris.isEmpty()) return
        viewModelScope.launch {
            _busy.value = true
            try {
                val nextOrder = db.personDao().maxOrderIndex() + 1
                val newId = db.personDao().insert(Person(name = trimmed, orderIndex = nextOrder))
                val count = withContext(Dispatchers.IO) {
                    PdfRepo.importUris(getApplication(), db, newId, uris)
                }
                _toasts.emit(
                    if (count > 0) "Đã tạo \"$trimmed\" và lưu $count/${uris.size} tệp"
                    else "Đã tạo \"$trimmed\" nhưng không đọc được tệp"
                )
                onDone(newId)
            } catch (e: Exception) {
                _toasts.emit("Lỗi nhận tệp: ${e.message ?: "Không xác định"}")
            } finally {
                _busy.value = false
            }
        }
    }
}