package dev.irodori.tts.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import dev.irodori.tts.core.PlacementKind
import dev.irodori.tts.core.PlacementStatus
import dev.irodori.tts.core.TagParser
import dev.irodori.tts.core.TagPlacement
import dev.irodori.tts.core.TagSyntax
import dev.irodori.tts.core.TokenBoundaryHeuristic
import dev.irodori.tts.core.TokenSpan
import dev.irodori.tts.ui.TagCatalog
import dev.irodori.tts.ui.TagGroup
import dev.irodori.tts.ui.components.GlassButton
import dev.irodori.tts.ui.components.GlassCard
import dev.irodori.tts.ui.components.GlassChip
import dev.irodori.tts.ui.components.GlassIconButton
import dev.irodori.tts.ui.components.GlassPill
import dev.irodori.tts.ui.components.GlassTextField
import dev.irodori.tts.ui.components.SectionLabel
import dev.irodori.tts.ui.components.glassBorder
import dev.irodori.tts.ui.components.glassFill
import dev.irodori.tts.vm.GenerationUiState
import dev.irodori.tts.vm.GenerationViewModel
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

private enum class PaletteCategory(val title: String) {
    BODY("本文"),
    GLOBAL("全体"),
    SCOPE("範囲"),
}

private sealed interface DragPayload {
    fun label(): String
    data class NewInline(val payload: String) : DragPayload {
        override fun label(): String = TagCatalog.inlineDisplayName(payload)
    }
    data class NewScope(val name: String) : DragPayload {
        override fun label(): String = TagCatalog.scopeDisplayName(name)
    }
    data class MoveInline(val id: Long, val payload: String) : DragPayload {
        override fun label(): String = TagCatalog.inlineDisplayName(payload)
    }
    data class ScopeHandle(val id: Long, val isStart: Boolean) : DragPayload {
        override fun label(): String = if (isStart) "開始位置" else "終了位置"
    }
    data class DraftScopeHandle(val isStart: Boolean) : DragPayload {
        override fun label(): String = if (isStart) "開始位置" else "終了位置"
    }
}

private data class EditorDrag(
    val payload: DragPayload,
    val position: Offset,
    val insertion: Int? = null,
)

private data class ScopeDraft(
    val tagName: String,
    val start: Int? = null,
    val end: Int? = null,
    val editingId: Long? = null,
)

private data class TokenLine(
    val tokens: List<TokenSpan>,
    val newlineOffset: Int?,
    val boundaries: List<Int>,
)

/** Separate scope range layers so committed, draft, and selected ranges stay distinguishable. */
private data class TokenHighlightState(
    val committedScope: Boolean = false,
    val draftScope: Boolean = false,
    val selectedScope: Boolean = false,
)

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun TagEditorStep(
    ui: GenerationUiState,
    vm: GenerationViewModel,
    bottomContentPadding: androidx.compose.ui.unit.Dp,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onOpenPreview: () -> Unit,
) {
    val body = ui.text.text
    val density = LocalDensity.current
    val bodyListState = rememberLazyListState()
    val tokenRects = remember { mutableMapOf<Int, Rect>() }

    var armedInline by remember { mutableStateOf<String?>(null) }
    var movingId by remember { mutableStateOf<Long?>(null) }
    var selectedId by remember { mutableStateOf<Long?>(null) }
    var scopeDraft by remember { mutableStateOf<ScopeDraft?>(null) }
    var drag by remember { mutableStateOf<EditorDrag?>(null) }
    var bodyBounds by remember { mutableStateOf(Rect.Zero) }
    var rootOrigin by remember { mutableStateOf(Offset.Zero) }
    var showList by rememberSaveable { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var showFreeInline by rememberSaveable { mutableStateOf(false) }
    var showFreeGlobal by rememberSaveable { mutableStateOf(false) }
    var freeDraft by rememberSaveable { mutableStateOf("") }
    var freeError by remember { mutableStateOf<String?>(null) }
    var jumpTarget by remember { mutableStateOf<Int?>(null) }

    LaunchedEffect(ui.placements) {
        if (selectedId != null && ui.placements.none { it.id == selectedId }) selectedId = null
        if (movingId != null && ui.placements.none { it.id == movingId }) movingId = null
    }

    val displayTokens = remember(ui.tokens, body, ui.placements, scopeDraft) {
        buildDisplayTokens(ui.tokens, body, ui.placements, scopeDraft)
    }
    val lines = remember(displayTokens, body) { buildLines(displayTokens, body.length) }
    val selected = ui.placements.firstOrNull { it.id == selectedId }
    val scopeConflict = scopeDraft?.let { d ->
        val s = d.start
        val e = d.end
        if (s != null && e != null && s < e) {
            ui.placements.firstOrNull {
                it.kind == PlacementKind.SCOPE && it.id != d.editingId &&
                    it.start < e && s < it.end
            }
        } else {
            null
        }
    }

    // Boundaries are stored in root coordinates. Built after layout; drag callbacks read
    // the latest map through rememberUpdatedState wrappers on the drag source.
    val boundaryPositions = remember(displayTokens, tokenRects.toMap(), body.length, bodyBounds) {
        buildBoundaryPositions(displayTokens, tokenRects, body.length)
    }

    fun nearestBoundary(position: Offset, bounds: Rect, positions: Map<Int, Offset>): Int? {
        if (bounds == Rect.Zero || bounds.width <= 0f || bounds.height <= 0f) return null
        if (!bounds.contains(position)) return null
        val lineHalf = with(density) { 14.dp.toPx() }
        var best: Int? = null
        var bestDistance = Float.MAX_VALUE
        for ((offset, point) in positions) {
            val dx = abs(position.x - point.x)
            val dy = abs(position.y - (point.y + lineHalf))
            val distance = dx + dy * 0.6f
            if (distance < bestDistance) {
                bestDistance = distance
                best = offset
            }
        }
        return best
    }

    fun refreshDragInsertion(current: EditorDrag): EditorDrag {
        val positions = buildBoundaryPositions(displayTokens, tokenRects, body.length)
        val offset = nearestBoundary(current.position, bodyBounds, positions)
        return current.copy(insertion = offset)
    }

    fun beginDrag(payload: DragPayload, rootPos: Offset) {
        if (selectedId != null) selectedId = null
        val state = EditorDrag(payload, rootPos)
        drag = refreshDragInsertion(state)
    }

    fun moveDrag(rootPos: Offset) {
        val current = drag ?: return
        drag = refreshDragInsertion(current.copy(position = rootPos))
    }

    fun finishDrag() {
        val current = drag ?: return
        drag = null
        val offset = current.insertion ?: return
        if (!bodyBounds.contains(current.position)) return
        when (val payload = current.payload) {
            is DragPayload.NewInline -> {
                vm.addInlineTag(payload.payload, offset)
                armedInline = null
            }
            is DragPayload.NewScope -> {
                armedInline = null
                movingId = null
                showFreeInline = false
                scopeDraft = ScopeDraft(tagName = payload.name, start = offset, end = null)
            }
            is DragPayload.MoveInline -> {
                vm.moveInlinePlacement(payload.id, offset)
                movingId = null
            }
            is DragPayload.ScopeHandle -> {
                val target = ui.placements.firstOrNull { it.id == payload.id } ?: return
                if (payload.isStart) {
                    vm.updateScopeRange(target.id, offset.coerceAtMost(target.end - 1), target.end)
                } else {
                    vm.updateScopeRange(target.id, target.start, offset.coerceAtLeast(target.start + 1))
                }
            }
            is DragPayload.DraftScopeHandle -> {
                val draft = scopeDraft ?: return
                scopeDraft = if (payload.isStart) {
                    draft.copy(start = offset)
                } else {
                    draft.copy(end = offset)
                }
            }
        }
    }

    fun cancelDrag() {
        drag = null
    }

    // Auto-scroll the body while a drag hovers near the top/bottom edge. LazyColumn
    // keeps long documents comfortable; only visible boundary rects are consulted.
    LaunchedEffect(drag != null) {
        while (isActive && drag != null) {
            val current = drag ?: break
            val bounds = bodyBounds
            val edge = with(density) { 56.dp.toPx() }
            val delta = when {
                bounds.height <= 0f -> 0f
                current.position.y < bounds.top + edge -> -20f
                current.position.y > bounds.bottom - edge -> 20f
                else -> 0f
            }
            if (delta != 0f) {
                val consumed = bodyListState.dispatchRawDelta(delta)
                if (consumed == 0f) {
                    delay(60)
                } else {
                    delay(32)
                    val latest = drag
                    if (latest != null) drag = refreshDragInsertion(latest)
                }
            } else {
                delay(60)
            }
        }
    }

    fun onTokenTap(token: TokenSpan) {
        val draft = scopeDraft
        when {
            draft != null -> {
                if (draft.start == null) {
                    scopeDraft = draft.copy(start = token.start, end = null)
                } else if (draft.end == null) {
                    val anchor = draft.start
                    scopeDraft = if (token.end <= anchor) {
                        draft.copy(start = token.start, end = anchor)
                    } else {
                        draft.copy(start = anchor, end = token.end)
                    }
                } else {
                    // A third tap restarts the range from this unit.
                    scopeDraft = draft.copy(start = token.start, end = null)
                }
            }
            armedInline != null -> {
                vm.addInlineTag(armedInline!!, token.start)
                armedInline = null
            }
            movingId != null -> {
                vm.moveInlinePlacement(movingId!!, token.start)
                movingId = null
            }
            selectedId != null -> selectedId = null
        }
    }

    // Jump from the placement list to the token's line.
    LaunchedEffect(jumpTarget, lines) {
        val target = jumpTarget ?: return@LaunchedEffect
        val index = lines.indexOfFirst { line ->
            line.tokens.any { target in it.start..it.end } ||
                (line.tokens.isEmpty() && line.boundaries.firstOrNull() == target)
        }.takeIf { it >= 0 } ?: lines.lastIndex
        if (index >= 0) bodyListState.animateScrollToItem(index)
        jumpTarget = null
    }

    val editingScopeId = scopeDraft?.editingId
    val highlightPlacements = remember(ui.placements, editingScopeId) {
        if (editingScopeId == null) ui.placements else ui.placements.filterNot { it.id == editingScopeId }
    }
    val hintText = when {
        scopeDraft != null ->
            "「${TagCatalog.scopeDisplayName(scopeDraft!!.tagName)}」の開始・終了を順にタップ"
        movingId != null -> "移動先の単語をタップ"
        armedInline != null -> "「${TagCatalog.inlineDisplayName(armedInline!!)}」の挿入位置をタップ"
        drag != null -> "本文の挿入位置へドロップ"
        else -> if (ui.tokenizing) "単語分割中…" else null
    }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "タグ編集",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "STEP 2 / 3 ・ 本文 ${body.length} 文字 / タグ ${ui.placements.size + ui.globalTags.size}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "文章入力へ戻る",
                        )
                    }
                },
                actions = {
                    TextButton(onClick = onOpenPreview) { Text("確認") }
                    Box {
                        IconButton(onClick = { menuOpen = true }) {
                            Icon(Icons.Rounded.MoreVert, contentDescription = "その他")
                        }
                        DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                            DropdownMenuItem(
                                text = { Text("タグを使わず音声設定へ") },
                                onClick = {
                                    menuOpen = false
                                    vm.skipTagsAndContinue()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("元に戻す") },
                                enabled = ui.canUndo,
                                onClick = {
                                    menuOpen = false
                                    vm.undoTagEdit()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("やり直す") },
                                enabled = ui.canRedo,
                                onClick = {
                                    menuOpen = false
                                    vm.redoTagEdit()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("タグの使い方") },
                                onClick = {
                                    menuOpen = false
                                    showHelp = true
                                },
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                ),
            )
        },
    ) { padding ->
        Box(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .onGloballyPositioned { rootOrigin = it.localToRoot(Offset.Zero) },
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                ) {
                    // ---------------- left: body & inline tag overlay ----------------
                    Column(
                        Modifier
                            .weight(0.7f)
                            .fillMaxHeight(),
                    ) {
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (hintText != null) Text(
                                text = hintText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (scopeDraft != null || armedInline != null || movingId != null) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (ui.tokenError != null) {
                                Text(
                                    text = "辞書トークナイザを読めなかったため簡易分割で表示中（配置は可能です）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.error,
                                )
                            }
                            if (ui.legacyUnsupportedTags) {
                                Text(
                                    text = "未対応タグを本文にそのまま保持しています（削除・変換しません）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                            }
                            if (ui.placements.any { it.status == PlacementStatus.NEEDS_REVIEW }) {
                                Text(
                                    text = "本文編集により位置確認が必要なタグがあります（「!」表示）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.tertiary,
                                )
                            }
                        }
                        LazyColumn(
                            state = bodyListState,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                                .onGloballyPositioned { bodyBounds = it.boundsInRoot() }
                                .padding(horizontal = 8.dp),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            if (lines.isEmpty()) {
                                item {
                                    Text(
                                        text = "本文がありません。STEP1で文章を入力してください。",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            itemsIndexed(lines) { lineIndex, line ->
                                val locked = drag?.insertion
                                if (line.tokens.isEmpty()) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(22.dp),
                                        contentAlignment = Alignment.CenterStart,
                                    ) {
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            verticalArrangement = Arrangement.Center,
                                        ) {
                                            line.boundaries.forEach { offset ->
                                                BoundaryTags(
                                                    offset = offset,
                                                    placements = ui.placements,
                                                    draft = scopeDraft,
                                                    selectedId = selectedId,
                                                    insertHighlight = locked == offset,
                                                    onSelect = { selectedId = it },
                                                    onRemove = { id ->
                                                        vm.removePlacement(id)
                                                        if (selectedId == id) selectedId = null
                                                    },
                                                    beginDrag = ::beginDrag,
                                                    moveDrag = ::moveDrag,
                                                    endDrag = ::finishDrag,
                                                    cancelDrag = ::cancelDrag,
                                                )
                                            }
                                        }
                                    }
                                } else {
                                    FlowRow(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.Start,
                                        verticalArrangement = Arrangement.Center,
                                    ) {
                                        line.tokens.forEach { token ->
                                            key(token.start, token.end) {
                                                BoundaryTags(
                                                    offset = token.start,
                                                    placements = ui.placements,
                                                    draft = scopeDraft,
                                                    selectedId = selectedId,
                                                    insertHighlight = locked == token.start,
                                                    onSelect = { selectedId = it },
                                                    onRemove = { id ->
                                                        vm.removePlacement(id)
                                                        if (selectedId == id) selectedId = null
                                                    },
                                                    beginDrag = ::beginDrag,
                                                    moveDrag = ::moveDrag,
                                                    endDrag = ::finishDrag,
                                                    cancelDrag = ::cancelDrag,
                                                )
                                                BodyToken(
                                                    token = token,
                                                    highlight = tokenHighlightState(
                                                        token = token,
                                                        placements = highlightPlacements,
                                                        draft = scopeDraft,
                                                        selected = selected,
                                                    ),
                                                    interactive = armedInline != null || scopeDraft != null ||
                                                        movingId != null || selectedId != null,
                                                    showTapHint = armedInline != null || scopeDraft != null || movingId != null,
                                                    insertHighlight = locked == token.start,
                                                    onTap = { onTokenTap(token) },
                                                    onRect = { start, rect -> tokenRects[start] = rect },
                                                    onDispose = { tokenRects.remove(token.start) },
                                                )
                                            }
                                        }
                                        key("line-end-${line.tokens.last().end}") {
                                            BoundaryTags(
                                                offset = line.tokens.last().end,
                                                placements = ui.placements,
                                                draft = scopeDraft,
                                                selectedId = selectedId,
                                                insertHighlight = locked == line.tokens.last().end,
                                                onSelect = { selectedId = it },
                                                onRemove = { id ->
                                                    vm.removePlacement(id)
                                                    if (selectedId == id) selectedId = null
                                                },
                                                beginDrag = ::beginDrag,
                                                moveDrag = ::moveDrag,
                                                endDrag = ::finishDrag,
                                                cancelDrag = ::cancelDrag,
                                            )
                                        }
                                    }
                                }
                            }
                            item {
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    if (armedInline != null) {
                                        val armed = armedInline!!
                                        GlassChip(
                                            label = "末尾に「${TagCatalog.inlineDisplayName(armed)}」を配置",
                                            selected = true,
                                            onClick = {
                                                vm.addInlineTag(armed, body.length)
                                                armedInline = null
                                            },
                                        )
                                    }
                                    if (ui.tokenSource == "lucene" && !ui.tokenizing) {
                                        Text(
                                            text = "単語境界: 辞書",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                        )
                                    }
                                }
                            }
                        }
                    }
                    Box(
                        Modifier
                            .width(1.dp)
                            .fillMaxHeight()
                            .background(MaterialTheme.colorScheme.outline.copy(alpha = 0.25f)),
                    )
                    // ---------------- right: palette ----------------
                    TagPalettePanel(
                        ui = ui,
                        armedInline = armedInline,
                        scopeDraft = scopeDraft,
                        modifier = Modifier
                            .weight(0.3f)
                            .fillMaxHeight(),
                        onArmInline = { payload ->
                            scopeDraft = null
                            movingId = null
                            armedInline = if (armedInline == payload) null else payload
                        },
                        onScopeSelect = { name ->
                            armedInline = null
                            movingId = null
                            scopeDraft = if (scopeDraft?.tagName == name && scopeDraft?.editingId == null) {
                                null
                            } else {
                                ScopeDraft(tagName = name)
                            }
                        },
                        onToggleGlobal = { payload -> vm.toggleGlobalTag(payload) },
                        onFreeInline = {
                            freeDraft = ""
                            freeError = null
                            showFreeInline = true
                        },
                        onFreeGlobal = {
                            freeDraft = ""
                            freeError = null
                            showFreeGlobal = true
                        },
                        beginDrag = ::beginDrag,
                        moveDrag = ::moveDrag,
                        endDrag = ::finishDrag,
                        cancelDrag = ::cancelDrag,
                    )
                }

                // ---------------- bottom action area ----------------
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                        .padding(bottom = bottomContentPadding + 6.dp),
                ) {
                    GlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        strong = true,
                        padding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    ) {
                        val draft = scopeDraft
                        when {
                            draft != null -> {
                                val s = draft.start
                                val e = draft.end
                                val rangeReady = s != null && e != null && s < e
                                Text(
                                    text = buildString {
                                        val display = TagCatalog.scopeDisplayName(draft.tagName)
                                        append(if (draft.editingId == null) "スコープ「$display」" else "範囲変更「$display」")
                                        append("  ")
                                        if (s != null && e != null && s < e) {
                                            val snippet = body.substring(s, e)
                                                .replace("\n", " ")
                                                .take(18)
                                            append("$s–$e（$snippet${if (snippet.length >= 18) "…" else ""}）")
                                        } else {
                                            append("開始と終了をタップ")
                                        }
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (scopeConflict != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (scopeConflict != null) {
                                    Text(
                                        text = "他の範囲タグと重ならないように選択してください",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                                Row(
                                    Modifier.padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    GlassButton(
                                        label = "キャンセル",
                                        onClick = { scopeDraft = null },
                                        modifier = Modifier.weight(1f),
                                    )
                                    GlassButton(
                                        label = if (draft.editingId == null) "範囲を決定" else "範囲を更新",
                                        accent = true,
                                        enabled = rangeReady && scopeConflict == null,
                                        onClick = {
                                            val s = draft.start!!
                                            val e = draft.end!!
                                            val ok = if (draft.editingId == null) {
                                                vm.addScopeTag(draft.tagName, s, e)
                                            } else {
                                                vm.updateScopeRange(draft.editingId, s, e)
                                            }
                                            if (ok) scopeDraft = null
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            movingId != null -> {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "移動先の単語をタップ",
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.weight(1f),
                                    )
                                    GlassButton(
                                        label = "キャンセル",
                                        onClick = { movingId = null },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            selected != null -> {
                                val displayName = if (selected.kind == PlacementKind.INLINE) {
                                    TagCatalog.inlineDisplayName(selected.payload)
                                } else {
                                    TagCatalog.scopeDisplayName(selected.payload)
                                }
                                val rawTag = if (selected.kind == PlacementKind.INLINE) {
                                    "[${selected.payload}]"
                                } else {
                                    "<${selected.payload}> … </${selected.payload}>"
                                }
                                Text(
                                    text = "選択中: $displayName" +
                                        if (selected.kind == PlacementKind.SCOPE) "（範囲タグ）" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "タグ: $rawTag",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Row(
                                    Modifier.padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    GlassButton(
                                        label = "移動",
                                        onClick = {
                                            selectedId = null
                                            armedInline = null
                                            if (selected.kind == PlacementKind.INLINE) {
                                                movingId = selected.id
                                            } else {
                                                scopeDraft = ScopeDraft(
                                                    tagName = selected.payload,
                                                    start = selected.start,
                                                    end = selected.end,
                                                    editingId = selected.id,
                                                )
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    GlassButton(
                                        label = "削除",
                                        onClick = {
                                            vm.removePlacement(selected.id)
                                            selectedId = null
                                        },
                                        modifier = Modifier.weight(1f),
                                    )
                                    GlassButton(
                                        label = "選択解除",
                                        onClick = { selectedId = null },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Row(
                                    Modifier.padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    GlassButton(label = "戻る", onClick = onBack, modifier = Modifier.weight(1f))
                                    GlassButton(
                                        label = "次へ",
                                        onClick = onNext,
                                        accent = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                            else -> {
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    GlassButton(
                                        label = "元に戻す",
                                        enabled = ui.canUndo,
                                        onClick = vm::undoTagEdit,
                                        modifier = Modifier.weight(1f),
                                    )
                                    GlassButton(
                                        label = "やり直す",
                                        enabled = ui.canRedo,
                                        onClick = vm::redoTagEdit,
                                        modifier = Modifier.weight(1f),
                                    )
                                    GlassButton(
                                        label = "配置一覧",
                                        onClick = { showList = true },
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Row(
                                    Modifier.padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    GlassButton(label = "戻る", onClick = onBack, modifier = Modifier.weight(1f))
                                    GlassButton(
                                        label = "次へ",
                                        onClick = onNext,
                                        accent = true,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                        if (draft == null && movingId == null && selected == null) {
                            // Keep the normal row height compact; no extra filler.
                        }
                    }
                }
            }

            // ---------------- drag overlay: caret + floating chip ----------------
            val activeDrag = drag
            if (activeDrag != null) {
                val point = activeDrag.insertion?.let { boundaryPositions[it] }
                if (point != null) {
                    val local = point - rootOrigin
                    Box(
                        Modifier
                            .offset {
                                IntOffset(local.x.roundToInt() - 2, local.y.roundToInt() - 4)
                            }
                            .width(3.dp)
                            .height(28.dp)
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(2.dp)),
                    )
                    GlassPill(
                        text = activeDrag.payload.label(),
                        accent = true,
                        modifier = Modifier.offset {
                            IntOffset(
                                (local.x - 28).coerceAtLeast(0f).roundToInt(),
                                (local.y - 38).coerceAtLeast(0f).roundToInt(),
                            )
                        },
                    )
                }
                val ghostLocal = activeDrag.position - rootOrigin
                GlassPill(
                    text = activeDrag.payload.label(),
                    accent = true,
                    modifier = Modifier
                        .offset {
                            IntOffset(
                                (ghostLocal.x - 20).roundToInt(),
                                (ghostLocal.y - 18).roundToInt(),
                            )
                        }
                        .background(Color.Transparent),
                )
            }
        }
    }

    // ---------------- dialogs & sheets ----------------
    if (showList) {
        PlacementListSheet(
            ui = ui,
            onDismiss = { showList = false },
            onSelect = { placement ->
                selectedId = placement.id
                jumpTarget = placement.start
                showList = false
            },
            onDelete = { id -> vm.removePlacement(id) },
            onRemoveGlobal = { payload -> vm.removeGlobalTag(payload) },
        )
    }

    if (showFreeInline) {
        AlertDialog(
            onDismissRequest = { showFreeInline = false },
            title = { Text("自由タグを配置") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassTextField(
                        value = freeDraft,
                        onValueChange = {
                            freeDraft = it
                            freeError = null
                        },
                        placeholder = "soft breathy giggle",
                        label = "タグ（英語推奨）",
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        TagCatalog.freeTagSuggestions.take(6).forEach { suggestion ->
                            GlassChip(
                                label = TagCatalog.inlineDisplayName(suggestion),
                                selected = freeDraft == suggestion,
                                onClick = { freeDraft = suggestion },
                            )
                        }
                    }
                    Text(
                        text = "角括弧 [ ] は自動で付きます。確定後、本文の配置位置をタップします。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    freeError?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val normalized = TagSyntax.normalizeInlinePayload(freeDraft)
                        if (normalized == null) {
                            freeError = "タグは1行の短いテキストで入力してください（[ ] は不要）"
                        } else {
                            armedInline = normalized
                            scopeDraft = null
                            movingId = null
                            showFreeInline = false
                        }
                    },
                ) { Text("配置する") }
            },
            dismissButton = {
                TextButton(onClick = { showFreeInline = false }) { Text("キャンセル") }
            },
        )
    }

    if (showFreeGlobal) {
        AlertDialog(
            onDismissRequest = { showFreeGlobal = false },
            title = { Text("グローバルタグを追加") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassTextField(
                        value = freeDraft,
                        onValueChange = {
                            freeDraft = it
                            freeError = null
                        },
                        placeholder = "calm, measured narration",
                        label = "タグ（英語推奨）",
                    )
                    Text(
                        text = "本文全体に適用され、生成時に本文の先頭へ [ ] として渡されます。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    freeError?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val normalized = TagParser.normalizeGlobalTag(freeDraft)
                        if (normalized == null) {
                            freeError = "タグを入力してください"
                        } else {
                            vm.addGlobalTag(normalized)
                            showFreeGlobal = false
                        }
                    },
                ) { Text("追加") }
            },
            dismissButton = {
                TextButton(onClick = { showFreeGlobal = false }) { Text("キャンセル") }
            },
            properties = DialogProperties(usePlatformDefaultWidth = true),
        )
    }

    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text("タグの使い方") },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    Text(
                        text = TagCatalog.TAG_HELP.trimIndent() +
                            "\n\n【STEP2の操作】\n" +
                            "・右のタグを長押しして左の本文へドラッグ、またはタグをタップして配置先の単語をタップします。\n" +
                            "・配置済みタグをタップすると、下のバーで移動・削除・選択解除ができます。\n" +
                            "・スコープタグは開始→終了の単語をタップして範囲を指定します。範囲の境界チップは長押しドラッグで調整できます。\n" +
                            "・「⋮」からタグを使わず音声設定へ進めます（配置済みタグは保持されます）。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showHelp = false }) { Text("閉じる") }
            },
        )
    }
}

@Composable
private fun BodyToken(
    token: TokenSpan,
    highlight: TokenHighlightState,
    interactive: Boolean,
    showTapHint: Boolean,
    insertHighlight: Boolean,
    onTap: () -> Unit,
    onRect: (Int, Rect) -> Unit,
    onDispose: () -> Unit,
) {
    DisposableEffect(token.start) {
        onDispose { onDispose() }
    }
    val scheme = MaterialTheme.colorScheme
    val display = token.text.replace(" ", "\u00A0")
    val bg = when {
        insertHighlight -> scheme.primary.copy(alpha = 0.32f)
        highlight.selectedScope -> scheme.tertiary.copy(alpha = 0.34f)
        highlight.draftScope -> scheme.primary.copy(alpha = 0.24f)
        highlight.committedScope -> scheme.tertiary.copy(alpha = 0.19f)
        showTapHint -> scheme.primary.copy(alpha = 0.07f)
        else -> Color.Transparent
    }
    Text(
        text = display,
        style = MaterialTheme.typography.bodyLarge,
        color = scheme.onSurface,
        modifier = Modifier
            .onGloballyPositioned { coordinates ->
                onRect(token.start, coordinates.boundsInRoot())
            }
            .clip(RoundedCornerShape(3.dp))
            .background(bg)
            .then(
                if (interactive) {
                    Modifier.clickable(onClick = onTap)
                } else {
                    Modifier
                },
            )
            .padding(vertical = 2.dp),
    )
}

@Composable
private fun BoundaryTags(
    offset: Int,
    placements: List<TagPlacement>,
    draft: ScopeDraft?,
    selectedId: Long?,
    insertHighlight: Boolean,
    onSelect: (Long) -> Unit,
    onRemove: (Long) -> Unit,
    beginDrag: (DragPayload, Offset) -> Unit,
    moveDrag: (Offset) -> Unit,
    endDrag: () -> Unit,
    cancelDrag: () -> Unit,
) {
    val visiblePlacements = placements.filter { it.id != draft?.editingId }
    val inline = visiblePlacements.filter { it.kind == PlacementKind.INLINE && it.start == offset }
    val scopeStarts = visiblePlacements.filter { it.kind == PlacementKind.SCOPE && it.start == offset }
    val scopeEnds = visiblePlacements.filter { it.kind == PlacementKind.SCOPE && it.end == offset }
    if (inline.isEmpty() && scopeStarts.isEmpty() && scopeEnds.isEmpty() &&
        draft?.start != offset && draft?.end != offset
    ) {
        return
    }
    Row(
        modifier = Modifier.padding(horizontal = 1.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (draft?.start == offset) {
            val display = TagCatalog.scopeDisplayName(draft.tagName)
            DraftHandleChip(
                label = if (draft.editingId == null) "▶ $display" else "変更▶ $display",
                isStart = true,
                beginDrag = { pos -> beginDrag(DragPayload.DraftScopeHandle(true), pos) },
                moveDrag = moveDrag,
                endDrag = endDrag,
                cancelDrag = cancelDrag,
            )
        }
        scopeStarts.forEach { placement ->
            PlacedTagChip(
                label = "▶ ${TagCatalog.scopeDisplayName(placement.payload)}",
                selected = selectedId == placement.id,
                needsReview = placement.status == PlacementStatus.NEEDS_REVIEW,
                scope = true,
                onClick = { onSelect(placement.id) },
                onRemove = { onRemove(placement.id) },
                beginDrag = { pos -> beginDrag(DragPayload.ScopeHandle(placement.id, true), pos) },
                moveDrag = moveDrag,
                endDrag = endDrag,
                cancelDrag = cancelDrag,
            )
        }
        inline.forEach { placement ->
            PlacedTagChip(
                label = TagCatalog.inlineDisplayName(placement.payload),
                selected = selectedId == placement.id,
                needsReview = placement.status == PlacementStatus.NEEDS_REVIEW,
                onClick = { onSelect(placement.id) },
                onRemove = { onRemove(placement.id) },
                beginDrag = { pos -> beginDrag(DragPayload.MoveInline(placement.id, placement.payload), pos) },
                moveDrag = moveDrag,
                endDrag = endDrag,
                cancelDrag = cancelDrag,
            )
        }
        if (draft?.end == offset) {
            DraftHandleChip(
                label = "◀ 終了",
                isStart = false,
                beginDrag = { pos -> beginDrag(DragPayload.DraftScopeHandle(false), pos) },
                moveDrag = moveDrag,
                endDrag = endDrag,
                cancelDrag = cancelDrag,
            )
        }
        scopeEnds.forEach { placement ->
            PlacedTagChip(
                label = "◀ 終了",
                actionLabel = "${TagCatalog.scopeDisplayName(placement.payload)}の終了位置を選択",
                selected = selectedId == placement.id,
                needsReview = placement.status == PlacementStatus.NEEDS_REVIEW,
                scope = true,
                muted = true,
                onClick = { onSelect(placement.id) },
                onRemove = null,
                beginDrag = { pos -> beginDrag(DragPayload.ScopeHandle(placement.id, false), pos) },
                moveDrag = moveDrag,
                endDrag = endDrag,
                cancelDrag = cancelDrag,
            )
        }
    }
}

@Composable
private fun PlacedTagChip(
    label: String,
    actionLabel: String = "${label}を選択",
    selected: Boolean,
    needsReview: Boolean,
    onClick: () -> Unit,
    onRemove: (() -> Unit)?,
    beginDrag: (Offset) -> Unit,
    moveDrag: (Offset) -> Unit,
    endDrag: () -> Unit,
    cancelDrag: () -> Unit,
    muted: Boolean = false,
    scope: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(7.dp)
    val accent = if (scope) scheme.tertiary else scheme.primary
    val borderColor = when {
        selected -> accent
        needsReview -> scheme.error.copy(alpha = 0.75f)
        else -> accent.copy(alpha = 0.5f)
    }
    DragSourceBox(
        key = "$label-${scope}-${onRemove != null}",
        onStart = beginDrag,
        onMove = moveDrag,
        onEnd = endDrag,
        onCancel = cancelDrag,
    ) {
        Row(
            modifier = Modifier
                .clip(shape)
                .background(
                    if (selected) accent.copy(alpha = 0.3f)
                    else accent.copy(alpha = if (muted) 0.08f else 0.16f),
                    shape,
                )
                .border(1.dp, borderColor, shape)
                .padding(start = 5.dp, top = 3.dp, bottom = 3.dp, end = if (onRemove != null) 1.dp else 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = (if (needsReview) "! " else "") + label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp),
                color = if (muted) scheme.onSurfaceVariant else scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .clickable(onClickLabel = actionLabel, onClick = onClick)
                    .padding(vertical = 1.dp),
            )
            if (onRemove != null) {
                Text(
                    text = "×",
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp, lineHeight = 13.sp),
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier
                        .clickable(onClickLabel = "${label}を削除", onClick = onRemove)
                        .padding(horizontal = 4.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun DraftHandleChip(
    label: String,
    isStart: Boolean,
    beginDrag: (Offset) -> Unit,
    moveDrag: (Offset) -> Unit,
    endDrag: () -> Unit,
    cancelDrag: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(7.dp)
    DragSourceBox(
        key = "draft-$label-$isStart",
        onStart = beginDrag,
        onMove = moveDrag,
        onEnd = endDrag,
        onCancel = cancelDrag,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp),
            color = scheme.onTertiaryContainer,
            maxLines = 1,
            modifier = Modifier
                .clip(shape)
                .background(scheme.tertiary.copy(alpha = 0.32f), shape)
                .border(1.dp, scheme.tertiary, shape)
                .padding(horizontal = 5.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun DragSourceBox(
    key: Any?,
    onStart: (Offset) -> Unit,
    onMove: (Offset) -> Unit,
    onEnd: () -> Unit,
    onCancel: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var origin by remember { mutableStateOf(Offset.Zero) }
    val latestStart by rememberUpdatedState(onStart)
    val latestMove by rememberUpdatedState(onMove)
    val latestEnd by rememberUpdatedState(onEnd)
    val latestCancel by rememberUpdatedState(onCancel)
    Box(
        modifier = modifier
            .onGloballyPositioned { origin = it.localToRoot(Offset.Zero) }
            .pointerInput(key) {
                detectDragGesturesAfterLongPress(
                    onDragStart = { local -> latestStart(origin + local) },
                    onDrag = { change, _ ->
                        change.consume()
                        latestMove(origin + change.position)
                    },
                    onDragEnd = { latestEnd() },
                    onDragCancel = { latestCancel() },
                )
            },
    ) {
        content()
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagPalettePanel(
    ui: GenerationUiState,
    armedInline: String?,
    scopeDraft: ScopeDraft?,
    modifier: Modifier = Modifier,
    onArmInline: (String) -> Unit,
    onScopeSelect: (String) -> Unit,
    onToggleGlobal: (String) -> Unit,
    onFreeInline: () -> Unit,
    onFreeGlobal: () -> Unit,
    beginDrag: (DragPayload, Offset) -> Unit,
    moveDrag: (Offset) -> Unit,
    endDrag: () -> Unit,
    cancelDrag: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    var category by rememberSaveable { mutableStateOf(PaletteCategory.BODY) }
    var categoryMenu by remember { mutableStateOf(false) }
    val knownGlobals = remember {
        TagCatalog.quickTags.filterNot { it.inlineOnly }
            .mapNotNull { TagParser.normalizeGlobalTag(it.snippet) }
            .toSet()
    }
    Column(
        modifier = modifier.padding(horizontal = 6.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(glassFill(), RoundedCornerShape(10.dp))
                    .border(1.dp, glassBorder(), RoundedCornerShape(10.dp))
                    .clickable { categoryMenu = true }
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = category.title,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text("▼", style = MaterialTheme.typography.labelSmall, color = scheme.onSurfaceVariant)
            }
            DropdownMenu(expanded = categoryMenu, onDismissRequest = { categoryMenu = false }) {
                PaletteCategory.entries.forEach { item ->
                    DropdownMenuItem(
                        text = { Text(item.title) },
                        onClick = {
                            category = item
                            categoryMenu = false
                        },
                    )
                }
            }
        }
        Text(
            text = when (category) {
                PaletteCategory.BODY -> "タップで選択\n長押しでドラッグ"
                PaletteCategory.GLOBAL -> "タップで切替\n本文全体に適用"
                PaletteCategory.SCOPE -> "タップで範囲選択\n長押しで開始位置へ"
            },
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 12.sp),
            color = scheme.onSurfaceVariant.copy(alpha = 0.8f),
        )
        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(bottom = 8.dp),
        ) {
            when (category) {
                PaletteCategory.BODY -> {
                    item {
                        PaletteActionChip(label = "＋ 自由入力", onClick = onFreeInline)
                    }
                    TagGroup.entries.forEach { group ->
                        val groupTags = TagCatalog.quickTags.filter { it.group == group }
                        if (groupTags.isNotEmpty()) {
                            item(key = "body-header-${group.name}") {
                                PaletteGroupHeader(group.title)
                            }
                            itemsIndexed(
                                groupTags,
                                key = { _, tag -> "body-tag-${tag.label}" },
                            ) { _, tag ->
                                val payload = TagParser.normalizeGlobalTag(tag.snippet) ?: tag.label
                                PaletteTagChip(
                                    label = tag.displayLabel,
                                    code = tag.snippet,
                                    selected = armedInline == payload,
                                    onClick = { onArmInline(payload) },
                                    dragPayload = DragPayload.NewInline(payload),
                                    beginDrag = beginDrag,
                                    moveDrag = moveDrag,
                                    endDrag = endDrag,
                                    cancelDrag = cancelDrag,
                                )
                            }
                        }
                    }
                }
                PaletteCategory.GLOBAL -> {
                    item {
                        PaletteActionChip(label = "＋ 自由入力", onClick = onFreeGlobal)
                    }
                    val globalTags = TagCatalog.quickTags.filterNot { it.inlineOnly }
                    TagGroup.entries.forEach { group ->
                        val groupTags = globalTags.filter { it.group == group }
                        if (groupTags.isNotEmpty()) {
                            item(key = "global-header-${group.name}") {
                                PaletteGroupHeader(group.title)
                            }
                            itemsIndexed(
                                groupTags,
                                key = { _, tag -> "global-tag-${tag.label}" },
                            ) { _, tag ->
                                val payload = TagParser.normalizeGlobalTag(tag.snippet) ?: tag.label
                                PaletteTagChip(
                                    label = tag.displayLabel,
                                    code = tag.snippet,
                                    selected = payload in ui.globalTags,
                                    onClick = { onToggleGlobal(payload) },
                                    dragPayload = null,
                                    beginDrag = beginDrag,
                                    moveDrag = moveDrag,
                                    endDrag = endDrag,
                                    cancelDrag = cancelDrag,
                                )
                            }
                        }
                    }
                    itemsIndexed(
                        ui.globalTags.filterNot { it in knownGlobals },
                        key = { _, payload -> "global-custom-$payload" },
                    ) { _, payload ->
                        PaletteTagChip(
                            label = "${TagCatalog.inlineDisplayName(payload)} ×",
                            code = "[$payload]",
                            selected = true,
                            onClick = { onToggleGlobal(payload) },
                            dragPayload = null,
                            beginDrag = beginDrag,
                            moveDrag = moveDrag,
                            endDrag = endDrag,
                            cancelDrag = cancelDrag,
                        )
                    }
                }
                PaletteCategory.SCOPE -> {
                    item(key = "scope-header") {
                        PaletteGroupHeader("範囲タグ（開始と終了を指定）")
                    }
                    itemsIndexed(
                        TagCatalog.scopedTags,
                        key = { _, tag -> "scope-tag-${tag.label}" },
                    ) { _, tag ->
                        val name = tag.snippet.trim('<', '>').lowercase()
                        PaletteTagChip(
                            label = tag.displayLabel,
                            code = tag.snippet,
                            selected = scopeDraft?.tagName == name && scopeDraft?.editingId == null,
                            onClick = { onScopeSelect(name) },
                            dragPayload = DragPayload.NewScope(name),
                            beginDrag = beginDrag,
                            moveDrag = moveDrag,
                            endDrag = endDrag,
                            cancelDrag = cancelDrag,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PaletteGroupHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelSmall.copy(
            fontSize = 10.sp,
            lineHeight = 12.sp,
            fontWeight = FontWeight.SemiBold,
        ),
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 3.dp, start = 2.dp),
    )
}

@Composable
private fun PaletteTagChip(
    label: String,
    code: String?,
    selected: Boolean,
    onClick: () -> Unit,
    dragPayload: DragPayload?,
    beginDrag: (DragPayload, Offset) -> Unit,
    moveDrag: (Offset) -> Unit,
    endDrag: () -> Unit,
    cancelDrag: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(
                    if (selected) {
                        Brush.linearGradient(
                            listOf(scheme.primary.copy(alpha = 0.55f), scheme.tertiary.copy(alpha = 0.4f)),
                        )
                    } else {
                        glassFill()
                    },
                    shape,
                )
                .border(
                    1.dp,
                    if (selected) SolidColor(scheme.primary.copy(alpha = 0.7f)) else glassBorder(),
                    shape,
                )
                .clickable(onClick = onClick)
                .padding(horizontal = 6.dp, vertical = 5.dp),
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, lineHeight = 13.sp),
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!code.isNullOrBlank()) {
                Text(
                    text = code,
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 9.sp, lineHeight = 11.sp),
                    color = scheme.onSurfaceVariant.copy(alpha = 0.82f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
    if (dragPayload != null) {
        DragSourceBox(
            key = "${dragPayload.javaClass.simpleName}-${dragPayload.label()}",
            onStart = { pos -> beginDrag(dragPayload, pos) },
            onMove = moveDrag,
            onEnd = endDrag,
            onCancel = cancelDrag,
            modifier = Modifier.fillMaxWidth(),
        ) { content() }
    } else {
        content()
    }
}

@Composable
private fun PaletteActionChip(label: String, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(scheme.secondaryContainer.copy(alpha = 0.4f), shape)
            .border(1.dp, scheme.secondary.copy(alpha = 0.5f), shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp),
            color = scheme.onSecondaryContainer,
            maxLines = 1,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlacementListSheet(
    ui: GenerationUiState,
    onDismiss: () -> Unit,
    onSelect: (TagPlacement) -> Unit,
    onDelete: (Long) -> Unit,
    onRemoveGlobal: (String) -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                SectionLabel("配置一覧")
                Spacer(Modifier.weight(1f))
                GlassPill(text = "${ui.placements.size + ui.globalTags.size} 個")
            }
            if (ui.placements.isEmpty() && ui.globalTags.isEmpty()) {
                Text(
                    text = "配置済みタグはありません。右のタグ一覧からドラッグまたはタップで配置できます。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (ui.globalTags.isNotEmpty()) {
                    item { SectionLabel("グローバル（本文先頭）") }
                    itemsIndexed(ui.globalTags) { _, payload ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(glassFill(), RoundedCornerShape(12.dp))
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = TagCatalog.inlineDisplayName(payload),
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "[$payload]",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            IconButton(onClick = { onRemoveGlobal(payload) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "グローバルタグを削除")
                            }
                        }
                    }
                }
                if (ui.placements.isNotEmpty()) {
                    item { SectionLabel("本文内（開始位置順）") }
                    val sorted = ui.placements.sortedBy { it.start }
                    itemsIndexed(sorted, key = { _, p -> p.id }) { _, placement ->
                        val displayLabel = if (placement.kind == PlacementKind.INLINE) {
                            TagCatalog.inlineDisplayName(placement.payload)
                        } else {
                            "${TagCatalog.scopeDisplayName(placement.payload)}（範囲）"
                        }
                        val rawLabel = if (placement.kind == PlacementKind.INLINE) {
                            "[${placement.payload}]"
                        } else {
                            "<${placement.payload}> … </${placement.payload}>"
                        }
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(glassFill(), RoundedCornerShape(12.dp))
                                .clickable { onSelect(placement) }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = (if (placement.status == PlacementStatus.NEEDS_REVIEW) "! " else "") +
                                        displayLabel,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = rawLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${placement.start}文字目付近" +
                                        if (placement.status == PlacementStatus.NEEDS_REVIEW) " ・要確認" else "",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (placement.status == PlacementStatus.NEEDS_REVIEW) {
                                        MaterialTheme.colorScheme.error
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                            IconButton(onClick = { onDelete(placement.id) }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "タグを削除")
                            }
                        }
                    }
                }
            }
            GlassButton(
                label = "閉じる",
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

private fun buildDisplayTokens(
    tokens: List<TokenSpan>,
    body: String,
    placements: List<TagPlacement>,
    scopeDraft: ScopeDraft?,
): List<TokenSpan> {
    if (body.isEmpty()) return emptyList()
    val base = TokenBoundaryHeuristic.normalize(
        body,
        tokens.ifEmpty { TokenBoundaryHeuristic.split(body) },
    )
    val extra = mutableSetOf<Int>()
    placements.forEach {
        extra += it.start
        extra += it.end
    }
    scopeDraft?.let {
        it.start?.let(extra::add)
        it.end?.let(extra::add)
    }
    for (i in body.indices) {
        if (body[i] == '\n') {
            extra += i
            extra += i + 1
        }
    }
    val out = mutableListOf<TokenSpan>()
    for (token in base) {
        val cuts = extra.filter { it > token.start && it < token.end }.sorted()
        var cursor = token.start
        for (cut in cuts) {
            if (cut > cursor) {
                out += TokenSpan(cursor, cut, body.substring(cursor, cut))
                cursor = cut
            }
        }
        if (cursor < token.end) {
            out += TokenSpan(cursor, token.end, body.substring(cursor, token.end))
        }
    }
    return out
}

private fun buildLines(tokens: List<TokenSpan>, bodyLength: Int): List<TokenLine> {
    if (tokens.isEmpty()) return emptyList()
    val raw = mutableListOf<Pair<List<TokenSpan>, Int?>>()
    var current = mutableListOf<TokenSpan>()
    for (token in tokens) {
        if (token.text == "\n") {
            raw += current to token.start
            current = mutableListOf()
        } else {
            current += token
        }
    }
    raw += current to null
    return raw.map { (list, newlineOffset) ->
        val boundaries = if (list.isNotEmpty()) {
            list.map { it.start } + list.last().end
        } else {
            listOf(newlineOffset ?: bodyLength)
        }
        TokenLine(list, newlineOffset, boundaries)
    }
}

private fun buildBoundaryPositions(
    tokens: List<TokenSpan>,
    tokenRects: Map<Int, Rect>,
    bodyLength: Int,
): Map<Int, Offset> {
    val map = mutableMapOf<Int, Offset>()
    for (token in tokens) {
        val rect = tokenRects[token.start] ?: continue
        map.putIfAbsent(token.start, Offset(rect.left, rect.top))
        map[token.end] = Offset(rect.right, rect.top)
    }
    if (map.isNotEmpty()) {
        map.putIfAbsent(0, map.values.first())
        map.putIfAbsent(bodyLength, map[bodyLength] ?: map.values.last())
    }
    return map
}

private fun tokenHighlightState(
    token: TokenSpan,
    placements: List<TagPlacement>,
    draft: ScopeDraft?,
    selected: TagPlacement?,
): TokenHighlightState {
    fun coversRange(placement: TagPlacement): Boolean =
        placement.kind == PlacementKind.SCOPE &&
            token.start < placement.end &&
            placement.start < token.end
    val committed = placements.any(::coversRange)
    val selectedScope = selected
        ?.takeIf { it.kind == PlacementKind.SCOPE }
        ?.let(::coversRange)
        ?: false
    val draftCovers = draft?.let { d ->
        val s = d.start
        val e = d.end
        s != null && e != null && token.start < e && s < token.end
    } ?: false
    return TokenHighlightState(
        committedScope = committed,
        draftScope = draftCovers,
        selectedScope = selectedScope,
    )
}
