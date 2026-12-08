package com.gv.soquyetdinh.ui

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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragIndicator
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pages
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import com.gv.soquyetdinh.data.SqdDocument

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonDetailScreen(
    onBack: () -> Unit,
    onOpenReader: (Long) -> Unit,
    onOpenDoc: (Long, Long) -> Unit
) {
    val vm: PersonDetailViewModel = viewModel()
    val person by vm.person.collectAsStateWithLifecycle()
    val documents by vm.documents.collectAsStateWithLifecycle()
    val importing by vm.importing.collectAsStateWithLifecycle()

    val context = LocalContext.current
    LaunchedEffect(vm) {
        vm.toasts.collect { Toast.makeText(context, it, Toast.LENGTH_SHORT).show() }
    }

    val pdfPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> vm.importUris(uris) }
    val imagePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris -> vm.importUris(uris) }

    var fabMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<SqdDocument?>(null) }
    var renamingDoc by remember { mutableStateOf<SqdDocument?>(null) }

    val listState = rememberLazyListState()
    val localDocs = remember { mutableStateListOf<SqdDocument>() }
    var draggingDocId by remember { mutableStateOf<Long?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(documents, draggingDocId) {
        if (draggingDocId == null) {
            localDocs.clear()
            localDocs.addAll(documents)
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                title = {
                    Text(
                        text = person?.name ?: "Hồ sơ",
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    FilledTonalButton(
                        onClick = { onOpenReader(vm.personId) },
                        enabled = localDocs.isNotEmpty(),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        modifier = Modifier.padding(end = 8.dp)
                    ) {
                        Icon(
                            Icons.Filled.Pages,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Trang liền", style = MaterialTheme.typography.labelLarge)
                    }
                }
            )
        },
        floatingActionButton = {
            Box {
                ExtendedFloatingActionButton(
                    onClick = { fabMenu = true },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Thêm quyết định") }
                )
                DropdownMenu(
                    expanded = fabMenu,
                    onDismissRequest = { fabMenu = false }
                ) {
                    DropdownMenuItem(
                        text = { Text("Nhập PDF") },
                        onClick = {
                            fabMenu = false
                            pdfPicker.launch(arrayOf("application/pdf"))
                        }
                    )
                    DropdownMenuItem(
                        text = { Text("Nhập ảnh (thành trang PDF)") },
                        onClick = {
                            fabMenu = false
                            imagePicker.launch(arrayOf("image/*"))
                        }
                    )
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            if (importing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (localDocs.isEmpty()) {
                EmptyState(
                    modifier = Modifier.fillMaxSize(),
                    text = "Hồ sơ chưa có quyết định nào.\nNhấn \u201CThêm quyết định\u201D để nhập PDF\nhoặc ảnh scan (tự chuyển thành trang PDF)\nrồi xem theo dạng trang liền nhau."
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item(key = "subheader") {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                text = "${localDocs.size} quyết định · Chạm để xem · Kéo nút 6 chấm để xếp",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                            )
                        }
                    }
                    itemsIndexed(localDocs, key = { _, doc -> doc.id }) { index, doc ->
                        val isDragging = draggingDocId == doc.id
                        DocumentRow(
                            index = index + 1,
                            doc = doc,
                            isDragging = isDragging,
                            dragOffsetY = if (isDragging) dragOffsetY else 0f,
                            modifier = if (isDragging) Modifier else Modifier.animateItem(),
                            onOpen = { onOpenDoc(vm.personId, doc.id) },
                            onRename = { renamingDoc = doc },
                            onShareOriginal = { vm.shareOriginal(doc) },
                            onRequestDelete = { confirmDelete = doc },
                            onDragStart = {
                                draggingDocId = doc.id
                                dragOffsetY = 0f
                            },
                            onDragDelta = { deltaY ->
                                dragOffsetY += deltaY
                                val visible = listState.layoutInfo.visibleItemsInfo
                                val currentItem = visible.firstOrNull { it.key == doc.id } ?: return@DocumentRow
                                val currentIdx = localDocs.indexOfFirst { it.id == doc.id }
                                if (currentIdx < 0) return@DocumentRow
                                val centerY = currentItem.offset + dragOffsetY + currentItem.size / 2f

                                if (dragOffsetY > 0f && currentIdx + 1 < localDocs.size) {
                                    val nextDoc = localDocs[currentIdx + 1]
                                    val nextItem = visible.firstOrNull { it.key == nextDoc.id }
                                    if (nextItem != null && centerY > nextItem.offset + nextItem.size / 2f) {
                                        localDocs[currentIdx] = nextDoc
                                        localDocs[currentIdx + 1] = doc
                                        dragOffsetY -= (nextItem.offset - currentItem.offset)
                                    }
                                } else if (dragOffsetY < 0f && currentIdx - 1 >= 0) {
                                    val prevDoc = localDocs[currentIdx - 1]
                                    val prevItem = visible.firstOrNull { it.key == prevDoc.id }
                                    if (prevItem != null && centerY < prevItem.offset + prevItem.size / 2f) {
                                        localDocs[currentIdx] = prevDoc
                                        localDocs[currentIdx - 1] = doc
                                        dragOffsetY += (currentItem.offset - prevItem.offset)
                                    }
                                }
                            },
                            onDragEnd = {
                                val orderedIds = localDocs.map { it.id }
                                draggingDocId = null
                                dragOffsetY = 0f
                                vm.reorderDocs(orderedIds)
                            }
                        )
                    }
                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(84.dp))
                    }
                }
            }
        }
    }

    renamingDoc?.let { doc ->
        NameDialog(
            title = "Đổi tên quyết định",
            initial = doc.title,
            confirmLabel = "Lưu",
            onConfirm = { vm.renameDoc(doc, it); renamingDoc = null },
            onDismiss = { renamingDoc = null }
        )
    }

    confirmDelete?.let { doc ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Xóa quyết định") },
            text = { Text("Xóa \u201C${doc.title}\u201D khỏi hồ sơ? File PDF gốc trong máy sẽ bị xóa.") },
            confirmButton = {
                TextButton(onClick = { vm.deleteDoc(doc); confirmDelete = null }) {
                    Text("Xóa", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = null }) { Text("Hủy") }
            }
        )
    }
}

@Composable
private fun DocumentRow(
    index: Int,
    doc: SqdDocument,
    isDragging: Boolean,
    dragOffsetY: Float,
    modifier: Modifier = Modifier,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onShareOriginal: () -> Unit,
    onRequestDelete: () -> Unit,
    onDragStart: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    val indexLabel = index.toString().padStart(2, '0')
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
            modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 12.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .pointerInput(doc.id) {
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
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = indexLabel,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = doc.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${doc.pageCount} trang · PDF",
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
                        onClick = { menu = false; onRename() }
                    )
                    DropdownMenuItem(
                        text = { Text("Chia sẻ bản gốc PDF") },
                        leadingIcon = { Icon(Icons.Filled.Share, null) },
                        onClick = { menu = false; onShareOriginal() }
                    )
                    DropdownMenuItem(
                        text = { Text("Xóa") },
                        leadingIcon = { Icon(Icons.Filled.Delete, null) },
                        onClick = { menu = false; onRequestDelete() }
                    )
                }
            }
        }
    }
}
