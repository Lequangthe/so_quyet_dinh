package com.gv.soquyetdinh.ui

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gv.soquyetdinh.backup.BackupManager
import com.gv.soquyetdinh.backup.ImportMode
import com.gv.soquyetdinh.ai.AiPrefs
import com.gv.soquyetdinh.data.Person
import com.gv.soquyetdinh.data.PersonDocStats

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonsScreen(
    sharedUris: List<Uri> = emptyList(),
    onClearSharedUris: () -> Unit = {},
    onOpenPerson: (Long) -> Unit
) {
    val vm: PersonsViewModel = viewModel()
    val persons by vm.persons.collectAsStateWithLifecycle()
    val statsByPerson by vm.statsByPerson.collectAsStateWithLifecycle()
    val busy by vm.busy.collectAsStateWithLifecycle()

    val context = LocalContext.current
    LaunchedEffect(vm) {
        vm.toasts.collect { Toast.makeText(context, it, Toast.LENGTH_LONG).show() }
    }

    var showAdd by remember { mutableStateOf(false) }
    var showCreateForShare by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Person?>(null) }
    var topMenu by remember { mutableStateOf(false) }
    var pendingImportUri by remember { mutableStateOf<Uri?>(null) }
    var aiOn by remember { mutableStateOf(AiPrefs.isEnabled(context)) }
    var searchQuery by remember { mutableStateOf("") }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) vm.exportBackupToUri(uri)
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) pendingImportUri = uri
    }

    val filteredPersons = remember(persons, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isEmpty()) persons else persons.filter { it.name.lowercase().contains(q) }
    }
    val canDrag = searchQuery.isBlank()

    val listState = rememberLazyListState()
    val localPersons = remember { mutableStateListOf<Person>() }
    var draggingPersonId by remember { mutableStateOf<Long?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(filteredPersons, draggingPersonId) {
        if (draggingPersonId == null) {
            localPersons.clear()
            localPersons.addAll(filteredPersons)
        }
    }

    val totalDocs = remember(persons, statsByPerson) {
        persons.sumOf { statsByPerson[it.id]?.docCount ?: 0 }
    }
    val totalPages = remember(persons, statsByPerson) {
        persons.sumOf { statsByPerson[it.id]?.totalPages ?: 0 }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                title = {
                    Column {
                        Text(
                            text = "Sổ Quyết Định",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Hồ sơ & quyết định cá nhân",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { topMenu = true }, enabled = !busy) {
                            Icon(Icons.Filled.MoreVert, contentDescription = "Sao lưu và khôi phục")
                        }
                        DropdownMenu(expanded = topMenu, onDismissRequest = { topMenu = false }) {
                            DropdownMenuItem(
                                text = { Text("Xuất dữ liệu (.zip)") },
                                leadingIcon = { Icon(Icons.Filled.Upload, null) },
                                enabled = persons.isNotEmpty(),
                                onClick = {
                                    topMenu = false
                                    exportLauncher.launch(BackupManager.defaultBackupFileName())
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Chia sẻ bản sao lưu (.zip)") },
                                leadingIcon = { Icon(Icons.Filled.Share, null) },
                                enabled = persons.isNotEmpty(),
                                onClick = {
                                    topMenu = false
                                    vm.shareBackup()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text(if (aiOn) "Chế độ AI/ADB: BẬT (chạm để tắt)" else "Chế độ AI/ADB: TẮT (chạm để bật 4 giờ)") },
                                leadingIcon = { Icon(Icons.Filled.SmartToy, null) },
                                onClick = {
                                    topMenu = false
                                    aiOn = !aiOn
                                    AiPrefs.setEnabled(context, aiOn)
                                    Toast.makeText(
                                        context,
                                        if (aiOn) "Đã bật Chế độ AI/ADB (tự tắt sau 4 giờ)" else "Đã tắt Chế độ AI/ADB",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Nhập dữ liệu (.zip)") },
                                leadingIcon = { Icon(Icons.Filled.Download, null) },
                                onClick = {
                                    topMenu = false
                                    importLauncher.launch(
                                        arrayOf(
                                            "application/zip",
                                            "application/x-zip-compressed",
                                            "application/octet-stream",
                                            "*/*"
                                        )
                                    )
                                }
                            )
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showAdd = true },
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("Thêm ngăn") }
            )
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (busy) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (persons.isEmpty()) {
                EmptyState(
                    modifier = Modifier.fillMaxSize(),
                    text = "Chưa có ngăn hồ sơ nào.\nNhấn \u201CThêm ngăn\u201D để tạo mục mới\nhoặc chọn ⋮ → Nhập dữ liệu (.zip)."
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item(key = "overview") {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "${persons.size} ngăn hồ sơ · $totalDocs quyết định · $totalPages trang",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                            }
                        }
                    }
                    item(key = "search") {
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            singleLine = true,
                            placeholder = {
                        Text(
                            text = "Tìm ngăn hồ sơ",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                        )
                    },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            trailingIcon = {
                                if (searchQuery.isNotEmpty()) {
                                    IconButton(onClick = { searchQuery = "" }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Xóa tìm kiếm")
                                    }
                                }
                            },
                            shape = RoundedCornerShape(24.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surface,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                                unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (localPersons.isEmpty()) {
                        item(key = "no_match") {
                            Text(
                                text = "Không tìm thấy ngăn hồ sơ phù hợp.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(vertical = 24.dp, horizontal = 8.dp)
                            )
                        }
                    } else {
                        items(localPersons, key = { it.id }) { p ->
                            val isDragging = draggingPersonId == p.id
                            PersonRow(
                                person = p,
                                stats = statsByPerson[p.id],
                                showDragHandle = canDrag,
                                isDragging = isDragging,
                                dragOffsetY = if (isDragging) dragOffsetY else 0f,
                                modifier = if (isDragging) Modifier else Modifier.animateItem(),
                                onOpen = { onOpenPerson(p.id) },
                                onEdit = { editing = p },
                                onDelete = { vm.deletePerson(p) },
                                onDragStart = {
                                    draggingPersonId = p.id
                                    dragOffsetY = 0f
                                },
                                onDragDelta = { deltaY ->
                                    dragOffsetY += deltaY
                                    val visible = listState.layoutInfo.visibleItemsInfo
                                    val currentItem = visible.firstOrNull { it.key == p.id } ?: return@PersonRow
                                    val currentIdx = localPersons.indexOfFirst { it.id == p.id }
                                    if (currentIdx < 0) return@PersonRow
                                    val centerY = currentItem.offset + dragOffsetY + currentItem.size / 2f

                                    if (dragOffsetY > 0f && currentIdx + 1 < localPersons.size) {
                                        val nextPerson = localPersons[currentIdx + 1]
                                        val nextItem = visible.firstOrNull { it.key == nextPerson.id }
                                        if (nextItem != null && centerY > nextItem.offset + nextItem.size / 2f) {
                                            localPersons[currentIdx] = nextPerson
                                            localPersons[currentIdx + 1] = p
                                            dragOffsetY -= (nextItem.offset - currentItem.offset)
                                        }
                                    } else if (dragOffsetY < 0f && currentIdx - 1 >= 0) {
                                        val prevPerson = localPersons[currentIdx - 1]
                                        val prevItem = visible.firstOrNull { it.key == prevPerson.id }
                                        if (prevItem != null && centerY < prevItem.offset + prevItem.size / 2f) {
                                            localPersons[currentIdx] = prevPerson
                                            localPersons[currentIdx - 1] = p
                                            dragOffsetY += (currentItem.offset - prevItem.offset)
                                        }
                                    }
                                },
                                onDragEnd = {
                                    val orderedIds = localPersons.map { it.id }
                                    draggingPersonId = null
                                    dragOffsetY = 0f
                                    vm.reorderPersons(orderedIds)
                                }
                            )
                        }
                    }
                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(84.dp))
                    }
                }
            }
        }
    }

    if (showAdd) {
        NameDialog(
            title = "Thêm ngăn hồ sơ",
            initial = "",
            confirmLabel = "Thêm",
            onConfirm = { vm.addPerson(it); showAdd = false },
            onDismiss = { showAdd = false }
        )
    }
    editing?.let { p ->
        NameDialog(
            title = "Đổi tên ngăn hồ sơ",
            initial = p.name,
            confirmLabel = "Lưu",
            onConfirm = { vm.renamePerson(p, it); editing = null },
            onDismiss = { editing = null }
        )
    }
    pendingImportUri?.let { uri ->
        AlertDialog(
            onDismissRequest = { pendingImportUri = null },
            title = { Text("Chọn cách nhập dữ liệu") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "• Gộp thêm: giữ dữ liệu hiện có, chỉ thêm mục chưa có (so cả nội dung file).\n" +
                            "• Cập nhật: cùng ngăn + cùng tên mục thì thay file PDF; mục mới thì thêm.\n" +
                            "• Thay thế toàn bộ: xóa dữ liệu trên máy rồi khôi phục nguyên trạng từ file sao lưu."
                    )
                    TextButton(onClick = {
                        pendingImportUri = null
                        vm.importBackupFromUri(uri, ImportMode.MERGE)
                    }) { Text("Gộp thêm") }
                    TextButton(onClick = {
                        pendingImportUri = null
                        vm.importBackupFromUri(uri, ImportMode.UPDATE)
                    }) { Text("Cập nhật (thay file cùng tên)") }
                    TextButton(onClick = {
                        pendingImportUri = null
                        vm.importBackupFromUri(uri, ImportMode.REPLACE)
                    }) { Text("Thay thế toàn bộ", color = MaterialTheme.colorScheme.error) }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { pendingImportUri = null }) { Text("Hủy") }
            }
        )
    }

    if (sharedUris.isNotEmpty() && !showCreateForShare) {
        AlertDialog(
            onDismissRequest = { if (!busy) onClearSharedUris() },
            title = { Text("Lưu ${sharedUris.size} tệp vào ngăn nào?") },
            text = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    persons.forEach { p ->
                        val docs = statsByPerson[p.id]?.docCount ?: 0
                        Surface(
                            onClick = {
                                vm.importSharedToPerson(p.id, sharedUris) { id ->
                                    onClearSharedUris()
                                    onOpenPerson(id)
                                }
                            },
                            enabled = !busy,
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Folder,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = p.name,
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Text(
                                    text = "$docs",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    Surface(
                        onClick = { showCreateForShare = true },
                        enabled = !busy,
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Add,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = "Tạo ngăn mới...",
                                style = MaterialTheme.typography.bodyLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(
                    onClick = onClearSharedUris,
                    enabled = !busy
                ) {
                    Text("Huỷ")
                }
            }
        )
    }

    if (showCreateForShare && sharedUris.isNotEmpty()) {
        NameDialog(
            title = "Tạo ngăn mới để lưu",
            initial = "",
            confirmLabel = "Tạo & Lưu",
            onConfirm = { newName ->
                showCreateForShare = false
                vm.createPersonAndImportShared(newName, sharedUris) { id ->
                    onClearSharedUris()
                    onOpenPerson(id)
                }
            },
            onDismiss = { showCreateForShare = false }
        )
    }
}

@Composable
private fun PersonRow(
    person: Person,
    stats: PersonDocStats?,
    showDragHandle: Boolean,
    isDragging: Boolean,
    dragOffsetY: Float,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val docs = stats?.docCount ?: 0
    val pages = stats?.totalPages ?: 0
    val subtitle = if (docs == 0) "Chưa có quyết định" else "$docs quyết định · $pages trang"

    Surface(
        onClick = onOpen,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        shadowElevation = if (isDragging) 8.dp else 0.dp,
        border = BorderStroke(
            width = if (isDragging) 2.dp else 1.dp,
            color = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        modifier = modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 1f else 0f)
            .graphicsLayer {
                translationY = dragOffsetY
                if (isDragging) {
                    scaleX = 1.02f
                    scaleY = 1.02f
                }
            }
    ) {
        Row(
            modifier = Modifier.padding(
                start = if (showDragHandle) 8.dp else 14.dp,
                end = 6.dp,
                top = 12.dp,
                bottom = 12.dp
            ),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (showDragHandle) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .pointerInput(person.id) {
                            detectDragGestures(
                                onDragStart = { onDragStart() },
                                onDrag = { change, dragAmount ->
                                    change.consume()
                                    onDragDelta(dragAmount.y)
                                },
                                onDragEnd = { onDragEnd() },
                                onDragCancel = { onDragEnd() }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.DragIndicator,
                        contentDescription = "Kéo để sắp xếp",
                        tint = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
            }
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = person.name,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Tùy chọn")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    DropdownMenuItem(
                        text = { Text("Đổi tên") },
                        leadingIcon = { Icon(Icons.Filled.Edit, null) },
                        onClick = { menu = false; onEdit() }
                    )
                    DropdownMenuItem(
                        text = { Text("Xóa") },
                        leadingIcon = { Icon(Icons.Filled.Delete, null) },
                        onClick = { menu = false; onDelete() }
                    )
                }
            }
        }
    }
}
