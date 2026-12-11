package dev.irodori.tts.ui.screens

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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import dev.irodori.tts.ui.components.GlassButton
import dev.irodori.tts.ui.components.GlassCard
import dev.irodori.tts.ui.components.GlassChip
import dev.irodori.tts.ui.components.GlassIconButton
import dev.irodori.tts.ui.components.GlassSwitch
import dev.irodori.tts.ui.components.GlassTextArea
import dev.irodori.tts.ui.components.GlassTextField
import dev.irodori.tts.ui.components.SectionLabel
import kotlinx.coroutines.delay

private val themeTones = listOf("ナレーション", "朗読", "会話", "説明", "物語")
private val themeLengths = listOf("短文（約200字）", "中（約400字）", "長文（約800字）")

// UI-prototype sample drafts (actual on-device generation is wired in a later phase).
private const val MOCK_DRAFT_PLAIN =
    "しとしとと雨が降り続く午後でした。小さな少女は急いでいたので、傘を忘れてしまったことに気づきませんでした。駅前の広場を歩いていると、突然空が暗くなり、雨が強くなってきたのです。傘がないことに気づいた少女は、少し不安になりました。\n\n" +
        "その時、優しい声がかけられました。振り返ると、そこに立っていたのは見知らぬ素敵な方でした。その方はすぐに優しく微笑み、自分の大きな傘を差し出してくれました。二人で並んで歩き出すと、急な雨から身を守ることができました。知らない人とこうして傘を分け合うなんて、なんだか不思議で温かい気持ちになりました。雨がやんでいくにつれて、その優しい出会いが、少女の心に小さな希望を灯してくれたようでした。"

private const val MOCK_DRAFT_TAGGED =
    "<emphasis>雨に濡れて肩をすぼめる少女の前に</emphasis>、<soft>見知らぬ女性が傘を差し出しました</soft>。よければ、<slow>一緒に入りなさい</slow>。少女は小さく首を振ってから、<emphasis>ありがとうございます</emphasis>、と照れたように笑いました。二人は肩を寄せ合い、雨の音を聞きながら<slow>駅までの道をゆっくり歩きました</slow>。"

/**
 * テーマから読み上げ原稿の下書きを作る画面（UIのみ）。
 * 文章生成エンジン（ローカルLLM）は後続フェーズで接続する。
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemeWriteScreen(
    onBack: () -> Unit,
    onApplyDraft: (text: String, globalTagLabel: String?) -> Unit,
) {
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

    // Mock generation: fills a sample draft after a short delay so the layout can be reviewed.
    LaunchedEffect(generating) {
        if (generating) {
            delay(1800)
            draft = TextFieldValue(if (autoTagInline) MOCK_DRAFT_TAGGED else MOCK_DRAFT_PLAIN)
            hasDraft = true
            detectedTag = if (autoTag) "温かい" else null
            generating = false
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
                    Text(
                        text = "大まかな内容で大丈夫です。\n箇条書きのメモのような書き方でも構いません。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                        subtitle = "文章の雰囲気に合う全体タグを選びます",
                        checked = autoTag,
                        onCheckedChange = { autoTag = it },
                    )
                    ThemeToggleRow(
                        title = "本文中のタグも付ける",
                        subtitle = "間・強調などのタグを本文中にも挿入します",
                        checked = autoTagInline,
                        onCheckedChange = { autoTagInline = it },
                    )
                    Text(
                        text = "タグは Irodori-TTS 使用時に有効です。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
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
                            TextButton(onClick = { generating = false }) {
                                Text("キャンセル")
                            }
                        }
                        LinearProgressIndicator(Modifier.fillMaxWidth())
                    }
                } else {
                    GlassButton(
                        label = "文章を作る",
                        icon = Icons.Rounded.AutoAwesome,
                        onClick = {
                            hasDraft = false
                            generating = true
                        },
                        enabled = theme.isNotBlank(),
                        accent = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Text(
                    text = "現在は画面のみの試作です。\n文章生成エンジンは後で接続します。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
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
                            onClick = {
                                hasDraft = false
                                generating = true
                            },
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
                            enabled = draft.text.isNotBlank(),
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
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        GlassSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange,
        )
    }
}
