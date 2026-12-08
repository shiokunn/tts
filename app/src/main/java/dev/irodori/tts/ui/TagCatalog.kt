package dev.irodori.tts.ui

data class QuickTag(
    val label: String,
    val snippet: String,
    val closing: String? = null,
)

object TagCatalog {

    /** Inserted at the cursor. Labels are short, the snippet is what the model sees. */
    val quickTags = listOf(
        QuickTag("calm", "[calm, measured narration]"),
        QuickTag("落ち着いた", "[calm, matter-of-fact]"),
        QuickTag("笑い", "[soft breathy giggle]"),
        QuickTag("照れ", "[hesitant, shy]"),
        QuickTag("間", "[pause]"),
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
        タグはテキストの中に直接書きます。

        ・[calm, matter-of-fact] のような角括弧タグ:
          書いた位置で話し方や非言語音を制御します。
        ・<whisper> … </whisper> のようなスコープタグ:
          囲んだ範囲だけに効きます。
          対応: whisper / emphasis / soft / fast / slow / stress / forceful

        タグは英語の短い説明が安定します。タグが無いと抑揚が平坦になりがちです。
    """
}
