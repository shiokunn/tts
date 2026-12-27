package dev.irodori.tts.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.irodori.tts.core.ModelPackDefaults
import dev.irodori.tts.core.PackState
import dev.irodori.tts.engine.DecoderProfile
import dev.irodori.tts.engine.SuperDecoder
import dev.irodori.tts.ui.components.GlassButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
internal fun decoderProfile(pack: PackState): DecoderProfile? = key(pack) {
    val ready = pack as? PackState.Ready
    val file = ready?.takeUnless { it.activeIsZonos }?.modelFile
    val profile by produceState<DecoderProfile?>(null, file) {
        if (file != null) value = withContext(Dispatchers.IO) { DecoderProfile.inspect(file) }
    }
    profile
}

@Composable
internal fun DecoderSettings(pack: PackState.Ready?, profile: DecoderProfile?, install: () -> Unit) {
    val context = LocalContext.current
    var mode by remember { mutableStateOf(SuperDecoder.mode(context)) }
    val w768 = profile?.w768 == true
    val enabled = profile?.irodori == true && !profile.research
    fun select(next: Int) {
        SuperDecoder.select(context, next)
        mode = next
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("デコーダー · Super Performance", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton("標準", { select(mode and 2.inv()) }, Modifier.weight(1f), accent = mode and 2 == 0)
            GlassButton("w768", { select(mode or 2) }, Modifier.weight(1f), enabled = w768, accent = mode and 2 != 0 && w768)
        }
        if (!w768) {
            Text(when {
                profile?.research == true -> "研究用の形式です。公式PDD 4stepに切り替えてください。"
                mode and 2 != 0 -> "保存中のw768は使用できません。標準に戻すか、対応モデルを選択してください。"
                else -> "w768には対応モデルが必要です。"
            }, style = MaterialTheme.typography.bodySmall)
            if (pack?.modelFile?.name != ModelPackDefaults.PDD_FILE || pack.activeIsZonos) {
                val installed = pack != null && java.io.File(pack.root, ModelPackDefaults.PDD_FILE).isFile
                TextButton(onClick = install, modifier = Modifier.fillMaxWidth()) {
                    Text(if (installed) "PDD 4step に切り替える" else "PDD 4step をダウンロード（1.76 GB）")
                }
            }
        } else Text("w768-48k 内蔵", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelMedium)
        Text("追加量子化", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GlassButton("なし（F32）", { select(mode and 4.inv()) }, Modifier.weight(1f), accent = mode and 4 == 0)
            GlassButton("Q8", { select(mode or 4) }, Modifier.weight(1f), enabled = enabled, accent = enabled && mode and 4 != 0)
        }
        Text("次の生成から適用。Q8は音質が変わる場合があります。", style = MaterialTheme.typography.bodySmall)
    }
}
