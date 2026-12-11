package dev.irodori.tts.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.irodori.tts.core.LlmModelState
import dev.irodori.tts.engine.ThemeTextEngine
import dev.irodori.tts.ui.components.GlassButton
import dev.irodori.tts.ui.components.GlassCard
import dev.irodori.tts.ui.components.GlassChip
import dev.irodori.tts.ui.components.GlassIconButton
import dev.irodori.tts.ui.components.GlassSwitch
import dev.irodori.tts.ui.components.GlassTextArea
import dev.irodori.tts.ui.components.GlassTextField
import dev.irodori.tts.ui.components.SectionLabel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

private val themeTones = listOf("ナレーション", "朗読", "会話", "説明", "物語")
private val themeLengths = listOf("短文（約200字）", "中（約400字）", "長文（約800字）")

/** テーマから読み上げ原稿の下書きを作る画面（端末内LLM）。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeWriteScreen(
    onBack: () -> Unit,
    onApplyDraft: (text: String, globalTagLabel: String?) -> Unit,
    llmModelState: StateFlow<LlmModelState>,
    onDownloadLlmModel: () -> Unit,
    onImportLlmModel: (Uri) -> Unit,
    onDeleteLlmModel: () -> Unit,
    onCancelLlmModelTransfer: () -> Unit,
    generateDraft: suspend (ThemeTextEngine.Request, (String) -> Unit) -> ThemeTextEngine.Result,
) {
    val llmState by llmModelState.collectAsStateWithLifecycle()
    val modelReady = llmState is LlmModelState.Ready

    var theme by rememberSaveable { mutableStateOf("") }
    var tone by rememberSaveable { mutableStateOf(themeTones.first()) }
    var length by rememberSaveable { mutableStateOf(themeLengths[1]) }
    var keywords by rememberSaveable { mutableStateOf("") }
    var extra by rememberSaveable { mutableStateOf("") }
    var autoTag by rememberSaveable { mutableStateOf(true) }
    var autoTagInline by rememberSaveable { mutableStateOf(false) }

    var generating by remember { mutableStateOf(false) }
    var draft by remember { mutableStateOf(TextFieldValue()) }
    var hasDraft by remember { mutableStateOf(false) }
    var detectedTag by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var generationJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) onImportLlmModel(uri)
    }

    fun startGeneration() {
        if (generating) return
        error = null
        hasDraft = false
        detectedTag = null
        draft = TextFieldValue()
        generating = true
        val streamed = StringBuilder()
        generationJob = scope.launch {
            try {
                val result = generateDraft(
                    ThemeTextEngine.Request(
                        theme = theme,
                        tone = tone,
                        lengthLabel = length,
                        keywords = keywords,
                        extra = extra,
                        autoTagGlobal = autoTag,
                        autoTagInline = autoTagInline,
                    ),
                ) { token ->
                    streamed.append(token)
                    draft = TextFieldValue(streamed.toString())
                    hasDraft = true
                }
                draft = TextFieldValue(result.text)
                detectedTag = result.globalTagLabel
                hasDraft = true
            } catch (cancelled: CancellationException) {
                if (streamed.isBlank()) hasDraft = false
            } catch (failure: Exception) {
                hasDraft = streamed.isNotBlank()
                error = failure.message ?: "生成に失敗しました"
            } finally {
                generating = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassIconButton(
                icon = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "戻る",
                onClick = onBack,
                size = 44.dp,
            )
            Spacer(Modifier.width(12.dp))
            Text(
                text = "テーマから文章を作る",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            val state = llmState
            if (state is LlmModelState.Missing || state is LlmModelState.Failed) {
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        SectionLabel("文章作成AIモデル")
                        GlassButton(
                            label = "ダウンロード（2.6GB）",
                            icon = Icons.Rounded.Download,
                            onClick = onDownloadLlmModel,
                            accent = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        TextButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
                            Text("ファイルから選ぶ")
                        }
                        if (state is LlmModelState.Failed) {
                            Text(
                                text = state.message,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            } else if (
                state is LlmModelState.Downloading || state is LlmModelState.Importing ||
                state is LlmModelState.Verifying
            ) {
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = when (state) {
                                    is LlmModelState.Downloading ->
                                        "ダウンロード中 ${"%.0f".format(state.progress * 100)}%"
                                    is LlmModelState.Importing ->
                                        "取り込み中 ${"%.0f".format(state.progress * 100)}%"
                                    else -> "確認中…"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = onCancelLlmModelTransfer) {
                                Text("キャンセル")
                            }
                        }
                        LinearProgressIndicator(
                            progress = {
                                when (state) {
                                    is LlmModelState.Downloading -> state.progress
                                    is LlmModelState.Importing -> state.progress
                                    else -> 0f
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }

            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionLabel("テーマ")
                    GlassTextField(
                        value = theme,
                        onValueChange = { theme = it },
                        placeholder = "例：雨の日に傘を忘れた少女と、駅前で相合い傘をする人との出会い",
                        singleLine = false,
                        minLines = 2,
                        maxLines = 4,
                    )
                }
            }

            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    SectionLabel("トーン")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        themeTones.forEach { option ->
                            GlassChip(
                                label = option,
                                selected = tone == option,
                                onClick = { tone = option },
                            )
                        }
                    }
                    SectionLabel("長さ")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        themeLengths.forEach { option ->
                            GlassChip(
                                label = option,
                                selected = length == option,
                                onClick = { length = option },
                            )
                        }
                    }
                    SectionLabel("入れたい言葉（任意）")
                    GlassTextField(
                        value = keywords,
                        onValueChange = { keywords = it },
                        placeholder = "例：駅前、雨、温かい",
                    )
                    SectionLabel("その他の指示（任意）")
                    GlassTextField(
                        value = extra,
                        onValueChange = { extra = it },
                        placeholder = "例：雨の音の描写を多めに、最後は希望のある終わり方で",
                        singleLine = false,
                        minLines = 1,
                        maxLines = 3,
                    )
                }
            }

            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    ThemeToggleRow(
                        title = "感情タグを自動で付ける",
                        checked = autoTag,
                        onCheckedChange = { autoTag = it },
                    )
                    ThemeToggleRow(
                        title = "本文中のタグも付ける",
                        checked = autoTagInline,
                        onCheckedChange = { autoTagInline = it },
                    )
                }
            }

            item {
                if (generating) {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "文章を作成しています…",
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { generationJob?.cancel() }) {
                                Text("キャンセル")
                            }
                        }
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                } else {
                    GlassButton(
                        label = "文章を作る",
                        icon = Icons.Rounded.AutoAwesome,
                        onClick = { startGeneration() },
                        enabled = theme.isNotBlank() && modelReady,
                        accent = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (modelReady && !generating) {
                    TextButton(onClick = onDeleteLlmModel) {
                        Text("モデルを削除")
                    }
                }
            }

            if (error != null && !generating) {
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(
                            text = error!!,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            if (hasDraft) {
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        SectionLabel("下書き")
                        GlassTextArea(
                            value = draft,
                            onValueChange = { draft = it },
                            minLines = 5,
                            maxLines = 12,
                        )
                        if (autoTag && detectedTag != null) {
                            SectionLabel("推定タグ")
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                GlassChip(
                                    label = detectedTag!!,
                                    selected = true,
                                    onClick = {},
                                    onRemove = { detectedTag = null },
                                    removeContentDescription = "推定タグを外す",
                                )
                            }
                        }
                    }
                }

                item {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        GlassButton(
                            label = "再生成",
                            icon = Icons.Rounded.Refresh,
                            onClick = { startGeneration() },
                            enabled = !generating,
                            modifier = Modifier.weight(1f),
                        )
                        GlassButton(
                            label = "この文を使う",
                            icon = Icons.Rounded.Check,
                            onClick = {
                                onApplyDraft(
                                    draft.text,
                                    if (autoTag) detectedTag else null,
                                )
                            },
                            enabled = draft.text.isNotBlank() && !generating,
                            accent = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ThemeToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f),
        )
        GlassSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}
