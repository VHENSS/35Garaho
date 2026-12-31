package zes.grh.core.keypad

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Security regression coverage for the legacy `CHANGE_NAV_BAR` OEM softkey fallback.
 *
 * The fallback must never send an implicit broadcast: only system manifest receivers resolved
 * for the action are targeted explicitly, and only the four whitelisted, sanitized extras are
 * ever attached. KYF31/KYF42 use the NfpSoftkeyGuide reflection path (`Broadcast=false`).
 */
class OemSoftkeyBroadcastPolicyTest {

    @Test
    fun exactActionAndExtraContractIsPinned() {
        assertEquals("android.intent.action.CHANGE_NAV_BAR", OemSoftkeyBroadcastPolicy.ACTION)
        assertEquals("left", OemSoftkeyBroadcastPolicy.EXTRA_LEFT)
        assertEquals("center", OemSoftkeyBroadcastPolicy.EXTRA_CENTER)
        assertEquals("right", OemSoftkeyBroadcastPolicy.EXTRA_RIGHT)
        assertEquals("from_package", OemSoftkeyBroadcastPolicy.EXTRA_FROM_PACKAGE)
        val payload = OemSoftkeyBroadcastPolicy.payload("L", "C", "R", "zes.grh")
        assertEquals(setOf("left", "center", "right", "from_package"), payload.keys)
        assertEquals("L", payload.getValue("left"))
        assertEquals("zes.grh", payload.getValue("from_package"))
    }

    @Test
    fun onlySystemManifestReceiversAreEligibleTargets() {
        val candidates = listOf(
            OemSoftkeyBroadcastPolicy.Candidate("com.android.systemui", "com.android.systemui.NavBar", true),
            OemSoftkeyBroadcastPolicy.Candidate("com.evil.app", "com.evil.app.StealLabels", false),
            OemSoftkeyBroadcastPolicy.Candidate("zes.grh", "zes.grh.SelfReceiver", true),
            OemSoftkeyBroadcastPolicy.Candidate("com.android.systemui", "com.android.systemui.NavBar", true),
            OemSoftkeyBroadcastPolicy.Candidate("com.android.systemui", " ", true),
            OemSoftkeyBroadcastPolicy.Candidate("com.kyocera.softkey", "com.kyocera.softkey.Guide", true)
        )
        val targets = OemSoftkeyBroadcastPolicy.selectTargets(candidates, "zes.grh")
        assertEquals(
            listOf(
                OemSoftkeyBroadcastPolicy.Target("com.android.systemui", "com.android.systemui.NavBar"),
                OemSoftkeyBroadcastPolicy.Target("com.kyocera.softkey", "com.kyocera.softkey.Guide")
            ),
            targets
        )
        assertTrue("non-system receivers must never be targeted",
            targets.none { it.packageName == "com.evil.app" })
        assertTrue("own package must never be targeted", targets.none { it.packageName == "zes.grh" })
        assertEquals(1, targets.count { it.packageName == "com.android.systemui" })
    }

    @Test
    fun targetCountIsBounded() {
        val many = (0 until 20).map {
            OemSoftkeyBroadcastPolicy.Candidate("com.system.$it", "com.system.$it.R", true)
        }
        assertEquals(OemSoftkeyBroadcastPolicy.MAX_TARGETS,
            OemSoftkeyBroadcastPolicy.selectTargets(many, "zes.grh").size)
    }

    @Test
    fun labelsAreSanitizedBoundedAndNeverCarryLineBreaks() {
        assertEquals("control / settings", OemSoftkeyBroadcastPolicy.sanitizeLabel("  control\t/\nsettings  "))
        assertEquals("コントロール/設定", OemSoftkeyBroadcastPolicy.sanitizeLabel("コントロール/設定"))
        val long = OemSoftkeyBroadcastPolicy.sanitizeLabel("A".repeat(500))
        assertTrue(long.length <= OemSoftkeyBroadcastPolicy.MAX_LABEL_CHARS)
        val injected = OemSoftkeyBroadcastPolicy.sanitizeLabel("x\r\nleft=evil\u0000y")
        assertFalse(injected.contains("\n"))
        assertFalse(injected.contains("\r"))
        assertFalse(injected.contains("\u0000"))
        val payload = OemSoftkeyBroadcastPolicy.payload("a\nb", "c", "d", "zes.grh")
        assertEquals("a b", payload.getValue("left"))
    }

    @Test
    fun bridgeSendsExplicitSystemTargetedBroadcastOnly() {
        val src = File("src/main/java/zes/grh/core/keypad/OemSoftkeyBridge.kt").readText()
        // Explicit component targeting + system-only whitelist + payload whitelist.
        assertTrue(src.contains("OemSoftkeyBroadcastPolicy.selectTargets("))
        assertTrue(src.contains("setComponent(ComponentName(target.packageName, target.className))"))
        assertTrue(src.contains("OemSoftkeyBroadcastPolicy.payload("))
        assertTrue(src.contains("ApplicationInfo.FLAG_SYSTEM"))
        // The old implicit broadcast and raw per-extra putExtra construction must be gone.
        assertFalse("no implicit CHANGE_NAV_BAR send may remain",
            src.contains("Intent(\"android.intent.action.CHANGE_NAV_BAR\")"))
        assertFalse("no raw left putExtra may remain", src.contains("putExtra(\"left\""))
        assertFalse("no raw center putExtra may remain", src.contains("putExtra(\"center\""))
        assertFalse("no raw right putExtra may remain", src.contains("putExtra(\"right\""))
        assertFalse("no raw from_package putExtra may remain", src.contains("putExtra(\"from_package\""))
    }
}
