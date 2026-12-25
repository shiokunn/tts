package dev.irodori.tts.core

/** Inference engine variants inside the speech.cpp/Irodori path (STEP3 生成構成). */
enum class IrodoriEngineVariant(
    val label: String,
    val shortLabel: String,
    val description: String,
) {
    DEFAULT(
        label = "Default Irodori",
        shortLabel = "標準",
        description = "標準 speech.cpp / layout6 公式GGUF。常に利用できる基準構成です。",
    ),
    OPTIMIZED_GENERIC(
        label = "Optimized Generic",
        shortLabel = "汎用高速化",
        description = "codec28 などを移植した汎用高速化版。検証完了まで無効です。",
    ),
    OPTIMIZED_ARROWS_ALPHA(
        label = "Optimized arrows Alpha",
        shortLabel = "arrows Alpha",
        description = "Dimensity 8350 (MT6897) / Cortex-A715 + i8mm 向け専用最適化。",
    ),
}

/** Codec / decoder variants inside the Irodori path. */
enum class CodecVariant(
    val label: String,
    val shortLabel: String,
    val description: String,
) {
    ORIGINAL(
        label = "Original",
        shortLabel = "標準",
        description = "公式GGUF内蔵の codec / decoder。",
    ),
    OPTIMIZED_ORIGINAL(
        label = "Optimized Original",
        shortLabel = "最適化",
        description = "codec28 優先の最適化版。layout6 互換性・品質検証後に有効化します。",
    ),
    W768_48K_Q8(
        label = "w768-48k Q8",
        shortLabel = "w768",
        description = "高品質候補。対応モデルパックと検証（安定性・発熱・客観品質）が揃うまで無効です。",
    ),
}

data class HardwareInfo(
    val socModel: String = "",
    val socManufacturer: String = "",
    val hardware: String = "",
    val cpuFeatures: Set<String> = emptySet(),
    val cpuParts: Set<Int> = emptySet(),
) {
    /** ARM Cortex-A715 MIDR part number (0xD4D). */
    val hasCortexA715: Boolean get() = CORTEX_A715_PART in cpuParts

    companion object {
        const val CORTEX_A715_PART = 0xD4D
    }
}

data class OptionAvailability(
    val enabled: Boolean,
    val reason: String,
)

/**
 * Capability gate for STEP3 生成構成. Pure logic so it can be unit-tested and so
 * unavailable variants are always shown with a concrete, non-hidden reason.
 */
object EngineVariantCatalog {
    const val ARROWS_SOC_MODEL = "MT6897"
    const val ARROWS_SOC_DISPLAY = "Dimensity 8350 / MT6897"

    /**
     * @param genericImplemented true only after the native generic optimized path is ported,
     *   verified on real layout6 models, and enabled by default-safe gating.
     * @param arrowsImplemented true only when the arrows-specific native build path exists.
     * @param arrowsBuildSupported whether the current APK flavor/build actually compiled
     *   the arrows-specific ISA path (e.g. performance flavor with i8mm source selected).
     * @param codec28Compatible true only after layout6 compatibility verification passes.
     * @param w768ModelReady whether the matching w768-48k model pack is installed.
     * @param w768Verified whether stability/quality/thermal verification is complete.
     */
    fun engine(
        variant: IrodoriEngineVariant,
        hardware: HardwareInfo,
        genericImplemented: Boolean = false,
        arrowsImplemented: Boolean = false,
        arrowsBuildSupported: Boolean = false,
    ): OptionAvailability {
        val baseReason = variant.description
        return when (variant) {
            IrodoriEngineVariant.DEFAULT -> OptionAvailability(true, baseReason)
            IrodoriEngineVariant.OPTIMIZED_GENERIC -> when {
                !genericImplemented -> OptionAvailability(
                    false,
                    "このバージョンでは未搭載です。Default Irodori で生成できます。",
                )
                else -> OptionAvailability(true, baseReason)
            }
            IrodoriEngineVariant.OPTIMIZED_ARROWS_ALPHA -> {
                val reasons = buildList {
                    val soc = "${hardware.socModel} ${hardware.hardware}".uppercase()
                    if (!soc.contains(ARROWS_SOC_MODEL)) {
                        add("対象SoC外（$ARROWS_SOC_DISPLAY が必要）")
                    }
                    if (!hardware.hasCortexA715) {
                        add("Cortex-A715 クラスタを検出できません")
                    }
                    if ("i8mm" !in hardware.cpuFeatures.map { it.lowercase() }) {
                        add("CPU が i8mm 命令に対応していません")
                    }
                    if (!arrowsBuildSupported) {
                        add("このAPKには arrows Alpha 用ビルドが含まれていません")
                    }
                    if (!arrowsImplemented) {
                        add("このバージョンでは未搭載です")
                    }
                }
                if (reasons.isEmpty()) {
                    OptionAvailability(true, baseReason)
                } else {
                    OptionAvailability(false, reasons.joinToString("・"))
                }
            }
        }
    }

    fun codec(
        variant: CodecVariant,
        optimizedImplemented: Boolean = false,
        codec28Compatible: Boolean = false,
        w768ModelReady: Boolean = false,
        w768Verified: Boolean = false,
        upQ8Implemented: Boolean = false,
    ): OptionAvailability = when (variant) {
        CodecVariant.ORIGINAL -> OptionAvailability(true, variant.description)
        CodecVariant.OPTIMIZED_ORIGINAL -> when {
            !optimizedImplemented || !codec28Compatible -> OptionAvailability(
                false,
                "このバージョンでは未搭載です（layout6 互換性・品質検証後に有効化）",
            )
            else -> OptionAvailability(true, variant.description)
        }
        CodecVariant.W768_48K_Q8 -> when {
            !w768ModelReady -> OptionAvailability(
                false,
                "w768-48k Q8 対応モデルパックが未導入です。通常の Q8 モデルでは選択できません。",
            )
            !w768Verified -> OptionAvailability(
                false,
                "検証未完了のため選択できません（安定性・発熱・客観品質の確認待ち）",
            )
            else -> OptionAvailability(true, variant.description)
        }
    }

    /** UP_Q8 is an independent experimental option, default OFF, enabled only after qualification. */
    fun upQ8(implemented: Boolean = false, verified: Boolean = false): OptionAvailability = when {
        !implemented || !verified -> OptionAvailability(
            false,
            "実験的オプションです（品質・性能検証完了まで OFF 固定）",
        )
        else -> OptionAvailability(true, "codec28 と併用できる実験的な Q8 最適化")
    }
}
