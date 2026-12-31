package zes.grh.core.systembars

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * M2: Home's top layout inset must distinguish
 *  (a) an intentionally hidden/fullscreen status bar (0 — no phantom gap), from
 *  (b) a visible bar whose first WindowInsets dispatch has not arrived yet (real
 *      `status_bar_height` dimen fallback), and
 *  (c) a measured-visible bar (its real top wins even when the hide pref is on — KYF31 ROM).
 *
 * Pure matrix across representative API tiers: 21–22, 23–28, 29–34, 35–37+.
 * The tier switch is at API 30: legacy WindowInsetsCompat visibility is derived from the top
 * inset (zero is ambiguous), API 30+ trusts the platform visibility flag.
 */
class StatusBarLayoutInsetPolicyTest {

    private companion object {
        val TIERS: Map<String, List<Int>> = linkedMapOf(
            "21–22" to listOf(21, 22),
            "23–28" to listOf(23, 28),
            "29–34" to listOf(29, 30, 34),
            "35–37+" to listOf(35, 36, 37)
        )
        val LEGACY = listOf(21, 22, 23, 28, 29)      // API < 30
        val MODERN = listOf(30, 31, 34, 35, 36, 37)  // API >= 30
        const val REAL_TOP = 54
        const val FALLBACK = 54

        fun resolve(
            sdk: Int,
            measured: Boolean,
            visible: Boolean,
            top: Int,
            hide: Boolean,
            dimen: Int = FALLBACK
        ) = StatusBarLayoutInsetPolicy.resolve(sdk, measured, visible, top, hide, dimen)
    }

    @Test
    fun measuredVisibleBarAlwaysReturnsItsRealTopAcrossAllTiers() {
        for ((tier, sdks) in TIERS) for (sdk in sdks) {
            assertEquals("$tier sdk=$sdk visible 54", REAL_TOP,
                resolve(sdk, measured = true, visible = true, top = REAL_TOP, hide = false))
            // KYF31 quirk: hide pref is on, yet the OEM still draws the bar -> measured wins.
            assertEquals("$tier sdk=$sdk visible 54 despite hide pref", REAL_TOP,
                resolve(sdk, measured = true, visible = true, top = REAL_TOP, hide = true))
        }
    }

    @Test
    fun measuredHiddenBarIsZeroAcrossAllTiersWhenExplicitlyRequested() {
        for ((tier, sdks) in TIERS) for (sdk in sdks) {
            assertEquals("$tier sdk=$sdk hidden (hide pref) -> 0", 0,
                resolve(sdk, measured = true, visible = false, top = 0, hide = true))
        }
    }

    @Test
    fun modernTiersTrustMeasuredVisibilityEvenWithoutHidePref() {
        for (sdk in MODERN) {
            // API 30+: isVisible(statusBars()) is authoritative -> hidden bar is 0.
            assertEquals("sdk=$sdk modern hidden -> 0", 0,
                resolve(sdk, measured = true, visible = false, top = 0, hide = false))
            // Visible but top still 0 (first pass before layout): keep the dimen fallback.
            assertEquals("sdk=$sdk modern visible top 0 -> fallback", FALLBACK,
                resolve(sdk, measured = true, visible = true, top = 0, hide = false))
            // Measured-visible beats a stale hide pref even when top is still 0.
            assertEquals("sdk=$sdk modern visible top 0, hide pref -> fallback", FALLBACK,
                resolve(sdk, measured = true, visible = true, top = 0, hide = true))
        }
    }

    @Test
    fun legacyTiersTreatZeroTopAsAmbiguousNotAsHidden() {
        for (sdk in LEGACY) {
            // API < 30 visibility is derived from the top inset; zero cannot mean "hidden"
            // unless the user explicitly requested hiding.
            assertEquals("sdk=$sdk legacy zero-top, no hide pref -> fallback", FALLBACK,
                resolve(sdk, measured = true, visible = false, top = 0, hide = false))
            // Explicit hide request: zero (no phantom gap).
            assertEquals("sdk=$sdk legacy zero-top, hide pref -> 0", 0,
                resolve(sdk, measured = true, visible = false, top = 0, hide = true))
        }
    }

    @Test
    fun coldStartBeforeFirstInsetDispatchUsesHidePrefOrRealDimenFallback() {
        for ((tier, sdks) in TIERS) for (sdk in sdks) {
            // Visible bar intended: insets not delivered -> real status_bar_height fallback,
            // never 0 (that was the hidden-bar phantom gap / overlap bug).
            assertEquals("$tier sdk=$sdk cold-start visible expected -> fallback", FALLBACK,
                resolve(sdk, measured = false, visible = false, top = 0, hide = false))
            // Intentional hidden/fullscreen bar: 0 even before the first inset dispatch.
            assertEquals("$tier sdk=$sdk cold-start intentional hidden -> 0", 0,
                resolve(sdk, measured = false, visible = false, top = 0, hide = true))
        }
    }

    @Test
    fun fallbackBoundsAndZeroDimenAreSafe() {
        for (sdk in listOf(21, 29, 30, 37)) {
            // Missing dimen (getIdentifier failed -> 0) must not crash or invent a gap.
            assertEquals(0, resolve(sdk, measured = false, visible = false, top = 0, hide = false, dimen = 0))
            // Negative / garbage measured top falls back, never propagates a negative inset.
            assertEquals(FALLBACK,
                resolve(sdk, measured = true, visible = true, top = -8, hide = false))
            assertEquals(0, resolve(sdk, measured = false, visible = false, top = 0, hide = true, dimen = 0))
        }
    }

    @Test
    fun homeDelegatesToThePolicyAndDropsTheStaleCapturedFirstShortcut() {
        val home = File("src/main/java/zes/grh/ui/launcher/Home.kt").readText()
        assertTrue("Home must resolve the top inset through StatusBarLayoutInsetPolicy",
            home.contains("StatusBarLayoutInsetPolicy.resolve("))
        assertTrue("Home must pass the explicit hide request",
            home.contains("hideRequested = p.getBoolean(\"status\", false)"))
        assertTrue("Home must read the measured WindowInsets top",
            home.contains("WindowInsetsCompat.Type.statusBars()"))
        assertFalse("the old 'captured > 0 wins' shortcut would ignore a measured hidden bar",
            home.contains("if (capturedStatusBarInsetPx > 0) return capturedStatusBarInsetPx"))
    }

    @Test
    fun orientationFactoryDefaultIsPortraitWhileAllThreeModesRemain() {
        assertEquals(OrientationPolicyHelper.PORTRAIT, OrientationPolicyHelper.DEFAULT)
        assertEquals(1, OrientationPolicyHelper.PORTRAIT)
        assertEquals(0, OrientationPolicyHelper.AUTO)
        assertEquals(2, OrientationPolicyHelper.LANDSCAPE)
        val src = File("src/main/java/zes/grh/core/systembars/OrientationPolicyHelper.kt").readText()
        assertTrue("DEFAULT must be PORTRAIT, not AUTO", src.contains("const val DEFAULT = PORTRAIT"))
        assertTrue("absent key must fall back to DEFAULT via getInt",
            src.contains("prefs.getInt(KEY_ORIENTATION, DEFAULT)"))
    }
}
