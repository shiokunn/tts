package dev.irodori.tts.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.irodori.tts.ui.TagCatalog
import dev.irodori.tts.ui.components.GlassButton
import dev.irodori.tts.ui.components.GlassCard
import dev.irodori.tts.ui.components.GlassIconButton
import dev.irodori.tts.ui.components.GlassPill
import dev.irodori.tts.ui.components.GlassTextArea
import dev.irodori.tts.ui.components.SectionLabel
import dev.irodori.tts.ui.components.SectionTitle
import dev.irodori.tts.vm.GenerationUiState
import dev.irodori.tts.vm.GenerationViewModel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

/**
 * Generate flow host: STEP1 prose input -> STEP2 tag editing -> STEP3 voice/settings/generate.
 * Draft state lives in GenerationViewModel + DraftStore so switching tabs or process death
 * never loses prose, tags, captions or settings.
 */
@Composable
fun GenerateScreen(
    onOpenSettings: () -> Unit,
    onThemeWriteOpenChange: (Boolean) -> Unit = {},
    onBottomUiVisibilityChange: (Boolean) -> Unit = {},
    bottomContentPadding: Dp = 0.dp,
    imeVisible: Boolean = false,
    vm: GenerationViewModel = viewModel(),
) {
    val context = LocalContext.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    val playbackTag by remember(vm) {
        vm.playback.map { it.tag }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = vm.playback.value.tag)
    val isPlaying by remember(vm) {
        vm.playback.map { it.playing }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = vm.playback.value.playing)
    val showsPause by remember(vm) {
        vm.playback.map { it.showsPause }.distinctUntilChanged()
    }.collectAsStateWithLifecycle(initialValue = vm.playback.value.showsPause)
    val settings by vm.settingsState.collectAsStateWithLifecycle()
    val pack by vm.packState.collectAsStateWithLifecycle()

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    val requestGenerate: () -> Unit = {
        if (Build.VERSION.SDK_INT >= 33 &&
            !settings.notificationsAsked &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            vm.setNotificationsAsked()
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        vm.generate()
    }

    val pickAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.attachReference(uri)
    }
    val recordPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) vm.startRecording() else vm.onRecordPermissionDenied()
    }
    val requestRecording: () -> Unit = {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) vm.startRecording() else recordPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    var infoPage by remember { mutableStateOf<InfoPage?>(null) }
    var showThemeWrite by rememberSaveable { mutableStateOf(false) }
    var previewOpen by rememberSaveable { mutableStateOf(false) }
    BackHandler(enabled = infoPage != null) { infoPage = null }
    BackHandler(enabled = showThemeWrite) { showThemeWrite = false }
    BackHandler(enabled = infoPage == null && !showThemeWrite && !previewOpen && ui.step > 1) {
        vm.goBackStep()
    }
    LaunchedEffect(showThemeWrite) { onThemeWriteOpenChange(showThemeWrite) }
    LaunchedEffect(ui.step) {
        // Restore the app's bottom navigation whenever the step changes; STEP3 manages
        // its own scroll-driven hide/show while visible.
        onBottomUiVisibilityChange(true)
        if (ui.step == 2) vm.ensureTokens()
    }

    Box(Modifier.fillMaxSize()) {
        when (ui.step) {
            1 -> InputStep(
                ui = ui,
                vm = vm,
                bottomContentPadding = bottomContentPadding,
                imeVisible = imeVisible,
                onThemeWrite = { showThemeWrite = true },
                onInfoPage = { infoPage = it },
                onNext = { vm.goToStep(2) },
            )
            2 -> TagEditorStep(
                ui = ui,
                vm = vm,
                bottomContentPadding = bottomContentPadding,
                onBack = { vm.goToStep(1) },
                onNext = { vm.goToStep(3) },
                onOpenPreview = { previewOpen = true },
            )
            else -> GenerationSettingsStep(
                ui = ui,
                settings = settings,
                vm = vm,
                playbackTag = playbackTag,
                isPlaying = isPlaying,
                showsPause = showsPause,
                bottomContentPadding = bottomContentPadding,
                imeVisible = imeVisible,
                onBack = { vm.goToStep(2) },
                onOpenPreview = { previewOpen = true },
                onOpenSettings = onOpenSettings,
                onGenerate = requestGenerate,
                onPickAudio = { pickAudio.launch(arrayOf("audio/*")) },
                onRecord = requestRecording,
                onBottomUiVisibilityChange = onBottomUiVisibilityChange,
            )
        }

        if (previewOpen) {
            val prompt = vm.composedPrompt()
            TagPreviewSheet(
                prompt = prompt,
                tagsSkipped = ui.tagsSkipped,
                legacyUnsupportedTags = ui.legacyUnsupportedTags,
                segmentCountBefore = ui.placements.size,
                onDismiss = { previewOpen = false },
                onContinue = if (ui.step == 2) {
                    {
                        previewOpen = false
                        vm.goToStep(3)
                    }
                } else {
                    null
                },
            )
        }

        if (infoPage != null) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                when (val page = infoPage) {
                    InfoPage.ReleaseNotes -> ReleaseNotesScreen(onBack = { infoPage = null })
                    InfoPage.SupportedModels -> SupportedModelsScreen(
                        onBack = { infoPage = null },
                        pack = pack,
                        onDownload = vm::downloadModel,
                        onDelete = vm::deleteModel,
                        onActivate = vm::activateModel,
                        onCancelDownload = vm::cancelPackDownload,
                    )
                    null -> Unit
                }
            }
        }

        if (showThemeWrite) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background),
            ) {
                ThemeWriteScreen(
                    onBack = { showThemeWrite = false },
                    llmModelState = vm.llmModelState,
                    onDownloadLlmModel = vm::downloadLlmModel,
                    onImportLlmModel = vm::importLlmModel,
                    onDeleteLlmModel = vm::deleteLlmModel,
                    onCancelLlmModelTransfer = vm::cancelLlmModelDownload,
                    generateDraft = vm::generateThemeDraft,
                    onApplyDraft = { text, tagLabel ->
                        vm.onTextChange(
                            TextFieldValue(
                                text = text,
                                selection = androidx.compose.ui.text.TextRange(text.length),
                            ),
                        )
                        if (tagLabel != null) {
                            TagCatalog.quickTags.firstOrNull { it.label == tagLabel }?.let { tag ->
                                vm.addGlobalTag(tag.snippet)
                            }
                        }
                        showThemeWrite = false
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InputStep(
    ui: GenerationUiState,
    vm: GenerationViewModel,
    bottomContentPadding: Dp,
    imeVisible: Boolean,
    onThemeWrite: () -> Unit,
    onInfoPage: (InfoPage) -> Unit,
    onNext: () -> Unit,
) {
    var actionBarHeightPx by remember { mutableIntStateOf(0) }
    val actionBarHeight = with(LocalDensity.current) { actionBarHeightPx.toDp() }
    val targetBottomPadding = if (imeVisible) 10.dp else bottomContentPadding + 10.dp
    val actionBarBottomPadding by animateDpAsState(
        targetValue = targetBottomPadding,
        animationSpec = tween(220),
        label = "step1ActionBarPadding",
    )
    val text = ui.text.text
    val heldTagCount = ui.placements.size + ui.globalTags.size
    val containsTagSyntax = text.any { it == '[' || it == '<' }

    Scaffold(
        modifier = Modifier.fillMaxSize(),
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(
                            text = "文章入力",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "STEP 1 / 3 ・ 音声にしたい文章を入力",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    GlassIconButton(
                        icon = Icons.Rounded.Newspaper,
                        contentDescription = "リリース情報",
                        onClick = { onInfoPage(InfoPage.ReleaseNotes) },
                        size = 44.dp,
                    )
                    Spacer(Modifier.width(4.dp))
                    GlassIconButton(
                        icon = Icons.Rounded.Layers,
                        contentDescription = "対応モデル",
                        onClick = { onInfoPage(InfoPage.SupportedModels) },
                        size = 44.dp,
                        modifier = Modifier.padding(end = 8.dp),
                    )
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
                .imePadding(),
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    top = 12.dp,
                    end = 16.dp,
                    bottom = actionBarBottomPadding + 20.dp + actionBarHeight,
                ),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item {
                    GlassButton(
                        label = "テーマから文章を作る",
                        icon = Icons.Rounded.EditNote,
                        onClick = onThemeWrite,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                item {
                    GlassCard {
                        SectionTitle(
                            title = "本文",
                            subtitle = "読み上げたい文章を入力してください（タグ記号は入れなくてもSTEP2で配置できます）",
                        )
                        Spacer(Modifier.height(10.dp))
                        GlassTextArea(
                            value = ui.text,
                            onValueChange = vm::onTextChange,
                            placeholder = "ここに文章を入力…",
                            minLines = 9,
                            maxLines = 16,
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            GlassPill(text = "${text.length} 文字")
                            Spacer(Modifier.width(8.dp))
                            if (containsTagSyntax) {
                                GlassPill(text = "貼り付けタグを自動抽出", accent = true)
                            }
                        }
                        if (heldTagCount > 0) {
                            Text(
                                text = "配置済みタグ ${ui.placements.size} 個・グローバル ${ui.globalTags.size} 個を保持しています。STEP2で位置を確認・編集できます。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                        if (ui.legacyUnsupportedTags) {
                            Text(
                                text = "未対応タグ（入れ子・未閉じ・未対応構文）は本文内にそのまま保持しています。",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(top = 6.dp),
                            )
                        }
                    }
                }
                item {
                    GlassCard(
                        padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        SectionLabel("次のステップ")
                        Text(
                            text = "「次へ」でタグ編集へ進みます。本文を編集しても、配置済みタグは文字位置の差分に追従します。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
            }

            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(20.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.Transparent,
                                    MaterialTheme.colorScheme.background,
                                ),
                            ),
                        ),
                )
                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(horizontal = 16.dp)
                        .padding(bottom = actionBarBottomPadding),
                ) {
                GlassCard(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { actionBarHeightPx = it.height },
                    strong = true,
                    padding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                ) {
                    GlassButton(
                        label = "次へ：タグ編集",
                        icon = Icons.Rounded.EditNote,
                        accent = true,
                        enabled = text.isNotBlank(),
                        onClick = onNext,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (heldTagCount > 0) {
                        Row(
                            Modifier.padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "保持中のタグ: ${ui.placements.size + ui.globalTags.size} 個",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { vm.goToStep(2) }) {
                                Text("タグ編集へ")
                            }
                        }
                    }
                }
            }
            }
        }
    }
}
