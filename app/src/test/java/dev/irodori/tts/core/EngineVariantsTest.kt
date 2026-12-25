package dev.irodori.tts.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineVariantsTest {

    private val arrows = HardwareInfo(
        socModel = "MT6897",
        socManufacturer = "Mediatek",
        hardware = "mt6897",
        cpuFeatures = setOf("asimd", "i8mm", "sve2"),
        cpuParts = setOf(0xD46, 0xD4D),
    )

    @Test
    fun defaultEngineAndCodecAlwaysEnabled() {
        assertTrue(
            EngineVariantCatalog.engine(IrodoriEngineVariant.DEFAULT, HardwareInfo()).enabled,
        )
        assertTrue(
            EngineVariantCatalog.codec(CodecVariant.ORIGINAL).enabled,
        )
    }

    @Test
    fun optimizedVariantsDisabledWithReasonsUntilImplemented() {
        val generic = EngineVariantCatalog.engine(IrodoriEngineVariant.OPTIMIZED_GENERIC, arrows)
        assertFalse(generic.enabled)
        assertTrue(generic.reason.isNotBlank())

        val arrowsAlpha = EngineVariantCatalog.engine(
            IrodoriEngineVariant.OPTIMIZED_ARROWS_ALPHA,
            arrows,
            arrowsImplemented = false,
            arrowsBuildSupported = false,
        )
        assertFalse(arrowsAlpha.enabled)
        assertTrue(arrowsAlpha.reason.contains("未搭載"))
    }

    @Test
    fun arrowsRequiresSocCpuIsaAndBuildTogether() {
        val ready = EngineVariantCatalog.engine(
            IrodoriEngineVariant.OPTIMIZED_ARROWS_ALPHA,
            arrows,
            arrowsImplemented = true,
            arrowsBuildSupported = true,
        )
        assertTrue(ready.enabled)

        val otherSoc = EngineVariantCatalog.engine(
            IrodoriEngineVariant.OPTIMIZED_ARROWS_ALPHA,
            arrows.copy(socModel = "SM8650", hardware = "qcom"),
            arrowsImplemented = true,
            arrowsBuildSupported = true,
        )
        assertFalse(otherSoc.enabled)
        assertTrue(otherSoc.reason.contains("対象SoC外"))

        val noA715 = EngineVariantCatalog.engine(
            IrodoriEngineVariant.OPTIMIZED_ARROWS_ALPHA,
            arrows.copy(cpuParts = setOf(0xD46)),
            arrowsImplemented = true,
            arrowsBuildSupported = true,
        )
        assertFalse(noA715.enabled)
        assertTrue(noA715.reason.contains("Cortex-A715"))

        val noI8mm = EngineVariantCatalog.engine(
            IrodoriEngineVariant.OPTIMIZED_ARROWS_ALPHA,
            arrows.copy(cpuFeatures = setOf("asimd")),
            arrowsImplemented = true,
            arrowsBuildSupported = true,
        )
        assertFalse(noI8mm.enabled)
        assertTrue(noI8mm.reason.contains("i8mm"))

        val noBuild = EngineVariantCatalog.engine(
            IrodoriEngineVariant.OPTIMIZED_ARROWS_ALPHA,
            arrows,
            arrowsImplemented = true,
            arrowsBuildSupported = false,
        )
        assertFalse(noBuild.enabled)
        assertTrue(noBuild.reason.contains("ビルド"))
    }

    @Test
    fun w768AndUpQ8StayDisabledWithReasonsInIntermediateBuild() {
        val optimized = EngineVariantCatalog.codec(
            CodecVariant.OPTIMIZED_ORIGINAL,
            optimizedImplemented = false,
            codec28Compatible = false,
        )
        assertFalse(optimized.enabled)
        assertTrue(optimized.reason.isNotBlank())

        val w768 = EngineVariantCatalog.codec(
            CodecVariant.W768_48K_Q8,
            w768ModelReady = false,
            w768Verified = false,
        )
        assertFalse(w768.enabled)
        assertTrue(w768.reason.contains("モデルパック"))

        val w768Unverified = EngineVariantCatalog.codec(
            CodecVariant.W768_48K_Q8,
            w768ModelReady = true,
            w768Verified = false,
        )
        assertFalse(w768Unverified.enabled)
        assertTrue(w768Unverified.reason.contains("検証未完了"))

        assertFalse(EngineVariantCatalog.upQ8().enabled)
        assertTrue(EngineVariantCatalog.upQ8().reason.contains("OFF"))
    }
}
