package com.gv.soquyetdinh.ui

import android.graphics.Bitmap
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.exponentialDecay
import androidx.compose.animation.core.spring
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ReaderScreen(
    onBack: () -> Unit
) {
    val vm: ReaderViewModel = viewModel()
    val person by vm.person.collectAsStateWithLifecycle()
    val targetDoc by vm.targetDoc.collectAsStateWithLifecycle()
    val pages by vm.pages.collectAsStateWithLifecycle()

    var shareTarget by remember { mutableStateOf<ReaderPage?>(null) }
    val zoomStates = remember { mutableStateMapOf<Int, PageZoom>() }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Quay lại")
                    }
                },
                title = {
                    Text(
                        text = targetDoc?.title ?: person?.name ?: "Trang liền",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                actions = {
                    IconButton(
                        onClick = { vm.shareAllPdf() },
                        enabled = pages.isNotEmpty()
                    ) {
                        Icon(Icons.Filled.Share, contentDescription = "Chia sẻ toàn bộ PDF")
                    }
                }
            )
        }
    ) { padding ->
        BoxWithConstraints(modifier = Modifier.padding(padding).fillMaxSize()) {
            val density = LocalDensity.current
            val targetWidthPx = (maxWidth.value * density.density).roundToInt()
            if (pages.isEmpty()) {
                EmptyState(
                    modifier = Modifier.fillMaxSize(),
                    text = "Hồ sơ này chưa có quyết định nào.\nHãy thêm PDF trước khi xem theo trang liền nhau."
                )
            } else {
                val listState = rememberLazyListState()
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    items(pages, key = { it.globalPageNo }) { page ->
                        PageItem(
                            vm = vm,
                            page = page,
                            targetWidthPx = targetWidthPx,
                            zoom = zoomStates.getOrPut(page.globalPageNo) { PageZoom() },
                            listState = listState,
                            onShare = { shareTarget = page }
                        )
                    }
                }
            }
        }
    }

    shareTarget?.let { page ->
        AlertDialog(
            onDismissRequest = { shareTarget = null },
            title = { Text("Trang ${page.globalPageNo}/${page.totalPages}") },
            text = {
                Text("Chia sẻ riêng trang này của \u201C${page.docTitle}\u201D?\n\nChạm vào một trang để chia sẻ · nhấn hai lần (hoặc phóng bằng hai ngón tay) để thu phóng đọc.")
            },
            confirmButton = {
                TextButton(onClick = { vm.sharePagePdf(page); shareTarget = null }) {
                    Text("Chia sẻ PDF")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { vm.sharePagePng(page); shareTarget = null }) {
                        Text("Chia sẻ ảnh")
                    }
                    TextButton(onClick = { shareTarget = null }) {
                        Text("Hủy")
                    }
                }
            }
        )
    }
}

@Composable
private fun PageItem(
    vm: ReaderViewModel,
    page: ReaderPage,
    targetWidthPx: Int,
    zoom: PageZoom,
    listState: LazyListState,
    onShare: (ReaderPage) -> Unit
) {
    val bitmap by produceState<Bitmap?>(
        initialValue = null,
        key1 = page.path,
        key2 = page.pdfIndex,
        key3 = targetWidthPx
    ) {
        value = vm.getBitmap(page.path, page.pdfIndex, targetWidthPx)
    }

    val bmp = bitmap
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (page.startOfDoc) {
            ElevatedCard(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        text = page.docTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2
                    )
                    Text(
                        text = "Bắt đầu quyết định · ${page.docPageCount} trang",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (bmp != null) {
            ZoomableBox(
                modifier = Modifier.fillMaxWidth(),
                aspect = bmp.width.toFloat() / bmp.height,
                zoom = zoom,
                listState = listState,
                onTap = { onShare(page) }
            ) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = "Trang ${page.globalPageNo}",
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(6.dp))
                        .border(
                            width = 1.dp,
                            color = MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(6.dp)
                        ),
                    contentScale = ContentScale.FillBounds
                )
            }
            Text(
                text = "Trang ${page.globalPageNo}/${page.totalPages}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(0.707f),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(modifier = Modifier.size(28.dp), strokeWidth = 2.dp)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ZoomableBox(
    modifier: Modifier = Modifier,
    aspect: Float,
    zoom: PageZoom,
    listState: LazyListState,
    onTap: () -> Unit,
    content: @Composable BoxScope.() -> Unit
) {
    BoxWithConstraints(modifier = modifier) {
        val scope = rememberCoroutineScope()
        var settleJob by remember { mutableStateOf<Job?>(null) }
        val density = LocalDensity.current
        val baseWidthPx = constraints.maxWidth
        val contentHeightPx = baseWidthPx * zoom.scale / aspect
        val contentHeightDp = with(density) { contentHeightPx.toDp() }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(contentHeightDp)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(aspect)
                    .graphicsLayer {
                        scaleX = zoom.scale
                        scaleY = zoom.scale
                        translationX = zoom.panX.value
                        transformOrigin = TransformOrigin(0f, 0f)
                    }
                    .pointerInput(baseWidthPx) {
                        detectTapGestures(
                            onTap = { onTap() },
                            onDoubleTap = { tapOffset ->
                                settleJob?.cancel()
                                val oldScale = zoom.scale
                                if (oldScale > 1.01f) {
                                    zoom.reset()
                                    scope.launch {
                                        zoom.panX.snapTo(0f)
                                        listState.dispatchRawDelta(tapOffset.y * (1f - oldScale))
                                    }
                                } else {
                                    val newScale = 2.5f
                                    val maxPan = baseWidthPx * (newScale - 1f)
                                    val targetPanX = (tapOffset.x * (1f - newScale)).coerceIn(-maxPan, 0f)
                                    zoom.zoomTo(newScale)
                                    scope.launch {
                                        zoom.panX.snapTo(targetPanX)
                                        listState.dispatchRawDelta(tapOffset.y * (newScale - 1f))
                                    }
                                }
                            }
                        )
                    }
                    .pointerInput(baseWidthPx) {
                        val slop = viewConfiguration.touchSlop
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            settleJob?.cancel()
                            var lockedAxis = 0
                            var totalX = 0f
                            var totalY = 0f
                            var lastCount = 0
                            val recent = mutableListOf<Pair<Long, Float>>()
                            do {
                                val event = awaitPointerEvent()
                                val count = event.changes.count { it.pressed }
                                if (count != lastCount) {
                                    recent.clear()
                                    lastCount = count
                                }
                                if (count >= 2) {
                                    event.changes.forEach { it.consume() }
                                    val oldScale = zoom.scale
                                    val delZoom = event.calculateZoom()
                                    val newScale = if (abs(delZoom - 1f) > 0.005f) {
                                        (oldScale * delZoom).coerceIn(1f, 5f)
                                    } else {
                                        oldScale
                                    }
                                    val centroid = event.calculateCentroid(useCurrent = true)
                                    val pan = event.calculatePan()
                                    val maxPan = baseWidthPx * (newScale - 1f)
                                    val over = maxPan * OVERSCROLL_FRACTION
                                    val targetPanX = if (centroid != Offset.Unspecified) {
                                        zoom.panX.value + centroid.x * (oldScale - newScale) + pan.x * oldScale
                                    } else {
                                        zoom.panX.value + pan.x * oldScale
                                    }
                                    zoom.scale = newScale
                                    scope.launch {
                                        zoom.panX.snapTo(targetPanX.coerceIn(-maxPan - over, over))
                                        if (centroid != Offset.Unspecified) {
                                            val deltaScrollY = centroid.y * (newScale - oldScale) - pan.y * oldScale
                                            if (abs(deltaScrollY) > 0.5f) {
                                                listState.dispatchRawDelta(deltaScrollY)
                                            }
                                        }
                                    }
                                    lockedAxis = 0
                                    totalX = 0f
                                    totalY = 0f
                                } else if (count == 1) {
                                    val change = event.changes.first()
                                    if (!change.isConsumed) {
                                        if (lockedAxis != 2) {
                                            val dx = change.position.x - change.previousPosition.x
                                            val dy = change.position.y - change.previousPosition.y
                                            totalX += dx
                                            totalY += dy
                                            if (lockedAxis == 0 &&
                                                (abs(totalX) > slop || abs(totalY) > slop)
                                            ) {
                                                lockedAxis =
                                                    if (abs(totalX) > abs(totalY)) 1 else 2
                                            }
                                            if (lockedAxis == 1 && zoom.scale > 1.01f) {
                                                change.consume()
                                                recent.add(
                                                    change.uptimeMillis to change.position.x * zoom.scale
                                                )
                                                if (recent.size > 8) recent.removeAt(0)
                                                val maxPan = baseWidthPx * (zoom.scale - 1f)
                                                val over = maxPan * OVERSCROLL_FRACTION
                                                scope.launch {
                                                    zoom.panX.snapTo(
                                                        (zoom.panX.value + dx * zoom.scale)
                                                            .coerceIn(-maxPan - over, over)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                            var vx = 0f
                            if (recent.size >= 2) {
                                val st = recent.first()
                                val en = recent.last()
                                val dt = en.first - st.first
                                if (dt > 0) {
                                    vx = (en.second - st.second) / dt * 1000f
                                }
                            }
                            val maxPan = baseWidthPx * (zoom.scale - 1f)
                            settleJob?.cancel()
                            settleJob = scope.launch {
                                val hardMin = -maxPan
                                val hardMax = 0f
                                val cur = zoom.panX.value
                                if (maxPan <= 1f) {
                                    zoom.panX.animateTo(
                                        0f,
                                        spring(
                                            Spring.DampingRatioMediumBouncy,
                                            Spring.StiffnessMedium
                                        )
                                    )
                                } else if (cur < hardMin || cur > hardMax) {
                                    zoom.panX.animateTo(
                                        cur.coerceIn(hardMin, hardMax),
                                        spring(
                                            Spring.DampingRatioMediumBouncy,
                                            Spring.StiffnessMedium
                                        )
                                    )
                                } else if (abs(vx) > 60f) {
                                    zoom.panX.animateDecay(vx * 1.5f, exponentialDecay())
                                    val after = zoom.panX.value
                                    if (after < hardMin || after > hardMax) {
                                        zoom.panX.animateTo(
                                            after.coerceIn(hardMin, hardMax),
                                            spring(
                                                Spring.DampingRatioMediumBouncy,
                                                Spring.StiffnessMedium
                                            )
                                        )
                                    }
                                }
                            }
                        }
                    }
            ) {
                content()
            }
        }
    }
}

private const val OVERSCROLL_FRACTION = 0.25f

private class PageZoom {
    var scale by mutableFloatStateOf(1f)
    val panX = Animatable(0f)

    fun reset() {
        scale = 1f
    }

    fun zoomTo(value: Float) {
        scale = value
    }
}