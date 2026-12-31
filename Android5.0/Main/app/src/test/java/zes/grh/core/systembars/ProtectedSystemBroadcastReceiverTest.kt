package zes.grh.core.systembars

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Pure + source-contract tests for [ProtectedSystemBroadcastReceiver].
 *
 * AndroidX `RECEIVER_NOT_EXPORTED` installs an app-signature permission on API < 33 that
 * system_server/SystemUI cannot hold; the helper must therefore use EXPORTED on < 33 and
 * NOT_EXPORTED on >= 33 for protected system broadcasts only (same rule as Motion's original
 * USER_PRESENT fix). These tests are JVM-only: no Android runtime is started.
 */
class ProtectedSystemBroadcastReceiverTest {

    private companion object {
        // ContextCompat.RECEIVER_EXPORTED / RECEIVER_NOT_EXPORTED (compile-time constants).
        const val RECEIVER_EXPORTED = 0x2
        const val RECEIVER_NOT_EXPORTED = 0x4

        val REQUIRED_SYSTEM_ACTIONS = setOf(
            "android.intent.action.SCREEN_ON",
            "android.intent.action.SCREEN_OFF",
            "android.intent.action.USER_PRESENT",
            "android.intent.action.BATTERY_CHANGED",
            "android.intent.action.TIME_SET",
            "android.intent.action.TIMEZONE_CHANGED",
            "android.intent.action.DATE_CHANGED",
            "android.intent.action.WALLPAPER_CHANGED",
            "android.app.action.NEXT_ALARM_CLOCK_CHANGED"
        )

        /** Files that must register protected system receivers through the shared helper. */
        val MIGRATED_FILES = listOf(
            "core/anim/Motion.kt",
            "widget/Widgets.kt",
            "ui/launcher/LockScreen.kt"
        )

        /**
         * Pre-API-33 NOT_EXPORTED system receivers exempted during migration to the shared
         * helper: Home.lockReceiver and Visuals.wallpaperUpdates. The exemption drops
         * automatically once each file adopts the helper, so unguarded receivers fail this test.
         */
        val LEGACY_RECEIVER_ALLOWLIST = setOf(
            "ui/launcher/Home.kt",
            "core/theme/Visuals.kt"
        )
    }

    private fun mainJavaDir(): File {
        val candidates = listOf(
            File("src/main/java/zes/grh"),
            File("app/src/main/java/zes/grh")
        )
        return candidates.firstOrNull { it.isDirectory }
            ?: error("cannot locate app main sources from ${File(".").absolutePath}")
    }

    @Test
    fun allowListIsExactlyTheNineProtectedSystemBroadcastActions() {
        assertEquals(REQUIRED_SYSTEM_ACTIONS, ProtectedSystemBroadcastReceiver.PROTECTED_SYSTEM_ACTIONS)
        for (action in REQUIRED_SYSTEM_ACTIONS) {
            assertTrue("$action must be accepted", ProtectedSystemBroadcastReceiver.isProtectedSystemAction(action))
        }
    }

    @Test
    fun nonProtectedOrEmptyFiltersAreRejected() {
        assertFalse(ProtectedSystemBroadcastReceiver.isProtectedSystemAction(null))
        assertFalse(ProtectedSystemBroadcastReceiver.isProtectedSystemAction("zes.grh.CUSTOM_EVENT"))
        assertFalse(ProtectedSystemBroadcastReceiver.isProtectedSystemAction("android.intent.action.BOOT_COMPLETED"))
        assertFalse(ProtectedSystemBroadcastReceiver.isProtectedSystemActions(emptyList()))
        assertFalse(
            "one non-system action taints the whole filter",
            ProtectedSystemBroadcastReceiver.isProtectedSystemActions(
                listOf("android.intent.action.SCREEN_OFF", "zes.grh.CUSTOM_EVENT")
            )
        )
        assertTrue(
            ProtectedSystemBroadcastReceiver.isProtectedSystemActions(
                listOf("android.intent.action.SCREEN_OFF", "android.intent.action.USER_PRESENT")
            )
        )
    }

    @Test
    fun receiverFlagsAreExportedBelow33AndNotExportedFrom33() {
        for (sdk in 21..32) {
            assertEquals("API $sdk must use EXPORTED", RECEIVER_EXPORTED, ProtectedSystemBroadcastReceiver.receiverFlags(sdk))
        }
        for (sdk in 33..37) {
            assertEquals("API $sdk must use NOT_EXPORTED", RECEIVER_NOT_EXPORTED, ProtectedSystemBroadcastReceiver.receiverFlags(sdk))
        }
        assertTrue(ProtectedSystemBroadcastReceiver.receiverFlags(32) != ProtectedSystemBroadcastReceiver.receiverFlags(33))
    }

    @Test
    fun allSystemReceiverCallSitesUseTheHelperAndNoUnguardedNotExportedRemains() {
        val javaDir = mainJavaDir()
        for (rel in MIGRATED_FILES) {
            val src = File(javaDir, rel).readText()
            assertTrue(
                "$rel must register its system receiver via ProtectedSystemBroadcastReceiver.register",
                src.contains("ProtectedSystemBroadcastReceiver.register(")
            )
            assertFalse(
                "$rel must not keep a raw RECEIVER_NOT_EXPORTED registration for a protected system filter",
                src.contains("RECEIVER_NOT_EXPORTED")
            )
        }

        val offenders = mutableListOf<String>()
        for (file in javaDir.walkTopDown().filter { it.isFile && it.extension == "kt" }) {
            val rel = file.relativeTo(javaDir).invariantSeparatorsPath
            if (rel == "core/systembars/ProtectedSystemBroadcastReceiver.kt") continue
            val src = file.readText()
            if (!src.contains("RECEIVER_NOT_EXPORTED")) continue
            if (src.contains("ProtectedSystemBroadcastReceiver.register(")) {
                offenders += "$rel (uses the helper but still carries a raw RECEIVER_NOT_EXPORTED)"
                continue
            }
            if (rel in LEGACY_RECEIVER_ALLOWLIST) continue
            offenders += rel
        }
        assertTrue(
            "unguarded RECEIVER_NOT_EXPORTED (blocks protected system broadcasts on API < 33): $offenders",
            offenders.isEmpty()
        )
    }
}
