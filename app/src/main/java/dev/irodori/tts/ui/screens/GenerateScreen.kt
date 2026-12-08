package dev.irodori.tts.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.irodori.tts.core.PackState
import dev.irodori.tts.ui.TagCatalog
import dev.irodori.tts.ui.components.HintText
import dev.irodori.tts.ui.components.ScreenHeader
import dev.irodori.tts.ui.components.SectionCard
import dev.irodori.tts.ui.components.StatusBadge
import dev.irodori.tts.ui.components.WaveBars
import dev.irodori.tts.vm.GenerationViewModel

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GenerateScreen(
    onOpenSettings: () -> Unit,
    vm: GenerationViewModel = viewModel(),
) {
    val context = LocalContext.current
    val ui by vm.ui.collectAsStateWithLifecycle()
    val playback by vm.playback.collectAsStateWithLifecycle()
    val settings by vm.settingsState.collectAsStateWithLifecycle()
    val pack by vm.packState.collectAsStateWithLifecycle()

    var showTagDialog by rememberSaveable { mutableStateOf(false) }
    var showTagHelp by rememberSaveable { mutableStateOf(false) }
    var tagDraft by rememberSaveable { mutableStateOf("") }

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

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            ScreenHeader(
                title = "音声生成",
                subtitle = "Irodori-TTS v5 で日本語音声を作る（現在はスタブ）",
            )
        }

        item {
            SectionCard(
                title = "エンジン",
                trailing = {
                    StatusBadge(
                        text = if (playback.playing) "再生中" else if (pack is PackState.Ready) "パック準備済み" else "スタブ",
                        accent = pack is PackState.Ready,
                    )
                },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .background(MaterialTheme.colorScheme.secondary, CircleShape),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(ui.engine.label, style = MaterialTheme.typography.titleSmall)
                }
                HintText(ui.engine.detail)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HintText(
                        text = if (ui.engine.packReady) "モデルパック: 準備済み" else "モデルパック: 未準備",
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = onOpenSettings) { Text("設定を開く") }
                }
            }
        }

        item {
            SectionCard(
                title = "テキスト",
                subtitle = "読み上げる文章。タグはここに直接書きます。",
            ) {
                OutlinedTextField(
                    value = ui.text,
                    onValueChange = vm::onTextChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { vm.setTextFieldFocused(it.isFocused) },
                    minLines = 5,
                    maxLines = 12,
                    placeholder = { Text("こんにちは。今日はいい天気ですね。") },
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "${ui.text.text.length} 文字",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { showTagHelp = true }) {
                        Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("タグの書き方")
                    }
                }

                Text(
                    text = "クイックタグ",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TagCatalog.quickTags.forEach { tag ->
                        AssistChip(
                            onClick = { vm.insertTagSnippet(tag.snippet) },
                            label = { Text(tag.label) },
                        )
                    }
                }

                Text(
                    text = "スコープタグ（選択範囲を囲む）",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TagCatalog.scopedTags.forEach { tag ->
                        AssistChip(
                            onClick = { vm.insertScopedTag(tag.snippet, tag.closing ?: "") },
                            label = { Text(tag.label) },
                        )
                    }
                }

                OutlinedButton(
                    onClick = { showTagDialog = true },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("自由タグを挿入")
                }
            }
        }

        item {
            SectionCard(title = "Voice Caption", subtitle = "声の質感を自由記述（任意）") {
                OutlinedTextField(
                    value = ui.voiceCaption,
                    onValueChange = vm::setVoiceCaption,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4,
                    placeholder = { Text("落ち着いた低めの声の男性") },
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TagCatalog.voiceExamples.forEach { example ->
                        AssistChip(
                            onClick = { vm.setVoiceCaption(example) },
                            label = {
                                Text(
                                    text = example,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
                HintText("参照音声とVoice Captionは同時に指定できません（v5は話者条件を1つだけ使います）。")
            }
        }

        item {
            SectionCard(title = "Style Caption", subtitle = "話し方・感情・速さを自由記述（任意）") {
                OutlinedTextField(
                    value = ui.styleCaption,
                    onValueChange = vm::setStyleCaption,
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 4,
                    placeholder = { Text("穏やかに、ゆっくりと話す") },
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TagCatalog.styleExamples.forEach { example ->
                        AssistChip(
                            onClick = { vm.setStyleCaption(example) },
                            label = {
                                Text(
                                    text = example,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
            }
        }

        item {
            SectionCard(
                title = "参照音声（ボイスクローン）",
                subtitle = "任意・最大120秒。声を参照音声から決めます。",
            ) {
                val reference = ui.reference
                when {
                    ui.isRecording -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                Modifier
                                    .size(10.dp)
                                    .background(MaterialTheme.colorScheme.error, CircleShape),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "録音中 ${formatClock(ui.recordSeconds * 1000L)}",
                                style = MaterialTheme.typography.titleSmall,
                            )
                            Spacer(Modifier.weight(1f))
                            Button(onClick = vm::stopRecording) {
                                Icon(
                                    imageVector = Icons.Filled.Clear,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("停止")
                            }
                        }
                    }

                    reference == null -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { pickAudio.launch(arrayOf("audio/*")) },
                                modifier = Modifier.weight(1f),
                            ) { Text("ファイルを選択") }
                            OutlinedButton(
                                onClick = requestRecording,
                                modifier = Modifier.weight(1f),
                            ) { Text("録音する") }
                        }
                    }

                    else -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val playing = playback.playing && playback.tag == GenerationViewModel.TAG_REFERENCE
                            IconButton(onClick = { vm.playerToggleReference() }) {
                                Icon(
                                    imageVector = if (playing) Icons.Filled.Clear else Icons.Filled.PlayArrow,
                                    contentDescription = if (playing) "停止" else "プレビュー再生",
                                )
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = reference.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${formatClock(reference.durationMs)} ・ ${formatBytes(reference.sizeBytes)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = vm::clearReference) {
                                Icon(Icons.Filled.Clear, contentDescription = "参照音声をクリア")
                            }
                        }
                    }
                }
                HintText("参照音声はまだスタブでは使われません。ONNXエンジン接続時に参照音声エンコーダへ渡します。")
            }
        }

        item {
            SectionCard(
                title = "生成",
                subtitle = "${settings.steps}ステップ ・ CFG text ${settings.cfgText} / voice ${settings.cfgVoice} / style ${settings.cfgStyle} / tag ${settings.cfgTag}",
                trailing = { TextButton(onClick = onOpenSettings) { Text("変更") } },
            ) {
                Button(
                    onClick = vm::generate,
                    enabled = !ui.isGenerating && ui.text.text.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                ) {
                    if (ui.isGenerating) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("生成中…")
                    } else {
                        Icon(Icons.Filled.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("音声を生成")
                    }
                }
                if (ui.isGenerating) {
                    LinearProgressIndicator(
                        progress = { ui.progress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = ui.stage,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "${(ui.progress * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    TextButton(onClick = vm::cancelGeneration) { Text("キャンセル") }
                    HintText("生成中にアプリを離れると処理が止まる場合があります。")
                }
            }
        }

        val result = ui.result
        if (result != null) {
            item {
                SectionCard(
                    title = "生成結果",
                    trailing = {
                        StatusBadge(
                            text = if (result.isStub) "スタブ" else "Irodori",
                            accent = !result.isStub,
                        )
                    },
                ) {
                    WaveBars(seed = result.file.name.hashCode())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(result.engineLabel, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "${formatClock(result.durationMs)} ・ ${result.file.name}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val playing = playback.playing && playback.tag == GenerationViewModel.TAG_RESULT
                        Button(
                            onClick = vm::toggleResultPlayback,
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = if (playing) Icons.Filled.Clear else Icons.Filled.PlayArrow,
                                contentDescription = null,
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(if (playing) "停止" else "再生")
                        }
                        OutlinedButton(
                            onClick = vm::saveResult,
                            modifier = Modifier.weight(1f),
                        ) { Text("WAVを保存") }
                    }
                    result.notes.forEach { note -> HintText("・$note") }
                }
            }
        }
    }

    if (showTagDialog) {
        AlertDialog(
            onDismissRequest = { showTagDialog = false },
            title = { Text("自由タグを挿入") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = tagDraft,
                        onValueChange = { tagDraft = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("タグ（英語推奨）") },
                        placeholder = { Text("soft breathy giggle") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TagCatalog.freeTagSuggestions.forEach { suggestion ->
                            AssistChip(
                                onClick = { tagDraft = suggestion },
                                label = { Text(suggestion, style = MaterialTheme.typography.labelSmall) },
                            )
                        }
                    }
                    HintText("角括弧 [ ] は自動で付きます。現在のカーソル位置に挿入します。")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val cleaned = tagDraft.trim().trim('[', ']', ' ', '　')
                        if (cleaned.isNotEmpty()) vm.insertTagSnippet("[$cleaned]")
                        tagDraft = ""
                        showTagDialog = false
                    },
                ) { Text("挿入") }
            },
            dismissButton = {
                TextButton(onClick = { showTagDialog = false }) { Text("キャンセル") }
            },
        )
    }

    if (showTagHelp) {
        AlertDialog(
            onDismissRequest = { showTagHelp = false },
            title = { Text("タグの書き方") },
            text = {
                Text(
                    text = TagCatalog.TAG_HELP.trimIndent(),
                    style = MaterialTheme.typography.bodySmall,
                )
            },
            confirmButton = {
                TextButton(onClick = { showTagHelp = false }) { Text("閉じる") }
            },
        )
    }
}

private fun formatClock(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
}

private fun formatBytes(bytes: Long): String = when {
    bytes >= 1_048_576L -> "%.1f MB".format(bytes / 1_048_576f)
    bytes >= 1_024L -> "%.0f KB".format(bytes / 1_024f)
    else -> "$bytes B"
}
