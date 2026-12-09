package dev.irodori.tts.ui

data class QuickTag(
    val label: String,
    val snippet: String,
    val closing: String? = null,
    val inlineOnly: Boolean = false,
)

object TagCatalog {

    /** Toggled as independent global chips; the snippet is serialized before the body. */
    val quickTags = listOf(
        QuickTag("calm", "[calm, measured narration]"),
        QuickTag("落ち着いた", "[calm, matter-of-fact]"),
        QuickTag("笑い", "[soft breathy giggle]", inlineOnly = true),
        QuickTag("照れ", "[hesitant, shy]"),
        QuickTag("間", "[pause]", inlineOnly = true),
        QuickTag("温かい", "[warm, reassuring]"),
        QuickTag("驚き", "[surprised]"),
        QuickTag("怒り", "[stern, commanding]"),
    )

    val scopedTags = listOf(
        QuickTag("囁き", "<whisper>", "</whisper>"),
        QuickTag("強調", "<emphasis>", "</emphasis>"),
        QuickTag("小さく", "<soft>", "</soft>"),
        QuickTag("ゆっくり", "<slow>", "</slow>"),
        QuickTag("速く", "<fast>", "</fast>"),
        QuickTag("力強く", "<forceful>", "</forceful>"),
    )

    val freeTagSuggestions = listOf(
        "soft breathy giggle",
        "pause",
        "hesitant, shy",
        "amused",
        "relaxed, conversational",
        "long pause",
        "audible inhalation",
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

        本文内タグは入力欄の下にチップで表示され、×でタグだけを削除できます。
        タグは英語の短い説明が安定します。タグが無いと抑揚が平坦になりがちです。
    """
}
