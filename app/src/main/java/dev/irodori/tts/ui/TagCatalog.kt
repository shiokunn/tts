package dev.irodori.tts.ui

enum class TagGroup(val title: String) {
    TONE("雰囲気"),
    EMOTION("感情"),
    VOICE("声・息"),
    SOUND("効果音"),
    PAUSE("間"),
    SCOPE("範囲タグ"),
}

data class QuickTag(
    /** Internal stable label; matching/history logic can depend on this value. */
    val label: String,
    val snippet: String,
    val closing: String? = null,
    val inlineOnly: Boolean = false,
    /** Japanese name shown in STEP2 instead of the English tag payload. */
    val displayLabel: String = label,
    val group: TagGroup = TagGroup.TONE,
)

object TagCatalog {

    /** Toggled as independent global chips; the snippet is serialized before the body. */
    val quickTags = listOf(
        QuickTag("calm", "[calm, measured narration]", displayLabel = "穏やか", group = TagGroup.TONE),
        QuickTag("落ち着いた", "[calm, matter-of-fact]", displayLabel = "落ち着いた", group = TagGroup.TONE),
        QuickTag("笑い", "[soft breathy giggle]", inlineOnly = true, displayLabel = "笑い", group = TagGroup.EMOTION),
        QuickTag("照れ", "[hesitant, shy]", displayLabel = "照れ", group = TagGroup.EMOTION),
        QuickTag("間", "[pause]", inlineOnly = true, displayLabel = "間", group = TagGroup.PAUSE),
        QuickTag("温かい", "[warm, reassuring]", displayLabel = "温かい", group = TagGroup.TONE),
        QuickTag("驚き", "[surprised]", displayLabel = "驚き", group = TagGroup.EMOTION),
        QuickTag("怒り", "[stern, commanding]", displayLabel = "怒り", group = TagGroup.EMOTION),
        QuickTag("息継ぎ", "[soft inhalation]", inlineOnly = true, displayLabel = "息継ぎ", group = TagGroup.VOICE),
        QuickTag("ため息", "[soft breathy sigh]", inlineOnly = true, displayLabel = "ため息", group = TagGroup.VOICE),
        QuickTag("涙声", "[tearful, trembling]", displayLabel = "涙声", group = TagGroup.EMOTION),
        QuickTag("キスの音", "[wet kissing sound]", inlineOnly = true, displayLabel = "キスの音", group = TagGroup.SOUND),
        QuickTag("口の音", "[wet mouth sound]", inlineOnly = true, displayLabel = "口の音", group = TagGroup.SOUND),
        QuickTag("呻き", "[breathy moan]", inlineOnly = true, displayLabel = "呻き", group = TagGroup.VOICE),
        QuickTag("小さな呻き", "[soft breathy moan]", inlineOnly = true, displayLabel = "小さな呻き", group = TagGroup.VOICE),
        QuickTag("高い呻き", "[high-pitched breathy moan]", inlineOnly = true, displayLabel = "高い呻き", group = TagGroup.VOICE),
        QuickTag("からかい", "[teasing, breathy]", displayLabel = "からかい", group = TagGroup.EMOTION),
        QuickTag("懇願", "[breathy, pleading]", displayLabel = "懇願", group = TagGroup.EMOTION),
    )

    val scopedTags = listOf(
        QuickTag("囁き", "<whisper>", "</whisper>", group = TagGroup.SCOPE),
        QuickTag("強調", "<emphasis>", "</emphasis>", group = TagGroup.SCOPE),
        QuickTag("小さく", "<soft>", "</soft>", group = TagGroup.SCOPE),
        QuickTag("ゆっくり", "<slow>", "</slow>", group = TagGroup.SCOPE),
        QuickTag("速く", "<fast>", "</fast>", group = TagGroup.SCOPE),
        QuickTag("力強く", "<forceful>", "</forceful>", group = TagGroup.SCOPE),
        QuickTag("対比", "<stress>", "</stress>", group = TagGroup.SCOPE),
    )

    val freeTagSuggestions = listOf(
        "soft breathy giggle",
        "pause",
        "hesitant, shy",
        "amused",
        "relaxed, conversational",
        "long pause",
        "audible inhalation",
        "soft inhalation",
        "tearful, trembling",
        "breathy moan",
        "wet kissing sound",
    )

    val voiceExamples = listOf(
        "落ち着いた低めの声の男性",
        "明るい声の若い女性",
        "温かみのある中性的な声",
    )

    val styleExamples = listOf(
        "穏やかに、ゆっくりと話す",
        "明るく元気に、はきはきと",
        "緊張感のある抑えた話し方",
    )

    /** Japanese display name for a bracket payload such as `calm, measured narration`. */
    fun inlineDisplayName(payload: String): String {
        val key = inlineKey(payload)
        return quickTags.firstOrNull { inlineKey(it.snippet).equals(key, ignoreCase = true) }
            ?.displayLabel
            ?: scopedTags.firstOrNull { scopeKey(it.snippet).equals(key, ignoreCase = true) }
                ?.displayLabel
            ?: payload.trim()
    }

    /** Japanese display name for a scoped tag name such as `whisper`. */
    fun scopeDisplayName(name: String): String {
        val key = scopeKey(name)
        return scopedTags.firstOrNull { scopeKey(it.snippet).equals(key, ignoreCase = true) }
            ?.displayLabel
            ?: quickTags.firstOrNull { scopeKey(it.snippet).equals(key, ignoreCase = true) }
                ?.displayLabel
            ?: name.trim()
    }

    private fun inlineKey(value: String): String = value.trim().trim('[', ']').trim()

    private fun scopeKey(value: String): String = value.trim().trim('<', '>', '/').trim()

    const val TAG_HELP = """
        タグは「全体」と「本文内」の2種類です。

        ・グローバルタグ:
          「グローバルタグ」のチップで追加します。本文全体に効き、
          生成時に本文の先頭へ [calm, ...] の形でまとめて渡されます。
        ・本文内の角括弧タグ:
          [calm, matter-of-fact] のように本文へ直接書くと、その位置で効きます。
          自由タグからも挿入できます。
        ・<whisper> … </whisper> のようなスコープタグ:
          囲んだ範囲だけに効きます。
          対応: whisper / emphasis / soft / fast / slow / stress / forceful

        パレットでは日本語名（例: 穏やか、囁き）で分類表示し、実際に渡すタグは
        小さな英語表記で確認できます。
        本文内タグは入力欄の下にチップで表示され、×でタグだけを削除できます。
        タグは英語の短い説明が安定します。タグが無いと抑揚が平坦になりがちです。
    """
}
