package zes.grh.core.input

import android.view.InputDevice
import android.view.MotionEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Source-contract + Android-constant-parity checks for the MotionEvent glue.
 *
 * MotionEvent cannot be instantiated in a pure JVM unit test (there is no Robolectric in this
 * project), so the adapter stays intentionally tiny and this test pins:
 *  - the hard-coded [TouchpadSource] masks against `android.view.InputDevice`,
 *  - the exact MotionEvent actions/axes the adapter reads (scroll axes, trackball relative x/y,
 *    ACTION_SCROLL / ACTION_MOVE / gesture-end actions), and
 *  - that source filtering happens BEFORE any processor call (SOURCE_TOUCHSCREEN can never
 *    reach the policy) and that the pure policy file has no Android imports.
 *
 * The policy itself is covered behaviourally by [TouchpadDpadProcessorTest] and
 * [TouchpadDpadSettingsTest].
 */
class TouchpadMotionAdapterContractTest {
    private val appDir: File = File("src/main/java/zes/grh/core/input")
    private val adapterRaw: String = File(appDir, "TouchpadMotionAdapter.kt").readText()
    private val policyRaw: String = File(appDir, "TouchpadDpad.kt").readText()
    private val settingsRaw: String = File(appDir, "TouchpadDpadSettings.kt").readText()

    private val adapter: String = stripComments(adapterRaw)
    private val policy: String = stripComments(policyRaw)
    private val settings: String = stripComments(settingsRaw)

    private fun stripComments(src: String): String =
        src.replace(Regex("/\\*[\\s\\S]*?\\*/"), "").replace(Regex("//[^\\n]*"), "")

    @Test fun sourceMasksMirrorAndroidInputDeviceConstants() {
        assertEquals(InputDevice.SOURCE_TOUCHPAD, TouchpadSource.TOUCHPAD)
        assertEquals(InputDevice.SOURCE_TOUCHSCREEN, TouchpadSource.TOUCHSCREEN)
        assertEquals(InputDevice.SOURCE_MOUSE, TouchpadSource.MOUSE)
        assertEquals(InputDevice.SOURCE_TRACKBALL, TouchpadSource.TRACKBALL)
        assertEquals(InputDevice.SOURCE_DPAD, TouchpadSource.DPAD)
        assertEquals(InputDevice.SOURCE_CLASS_TRACKBALL, TouchpadSource.CLASS_TRACKBALL)
        assertEquals(InputDevice.SOURCE_CLASS_MASK, TouchpadSource.CLASS_MASK)
    }

    @Test fun motionEventActionsAndAxisIdsAreTheExpectedFrameworkValues() {
        assertEquals(9, MotionEvent.AXIS_VSCROLL)
        assertEquals(10, MotionEvent.AXIS_HSCROLL)
        assertEquals(8, MotionEvent.ACTION_SCROLL)
        assertEquals(2, MotionEvent.ACTION_MOVE)
        assertEquals(1, MotionEvent.ACTION_UP)
        assertEquals(3, MotionEvent.ACTION_CANCEL)
        assertEquals(10, MotionEvent.ACTION_HOVER_EXIT)
    }

    @Test fun genericMotionReadsScrollAxesAndFeedsNormalizedScrollPath() {
        assertTrue(adapter.contains("MotionEvent.ACTION_SCROLL"))
        assertTrue(adapter.contains("event.getAxisValue(MotionEvent.AXIS_HSCROLL)"))
        assertTrue(adapter.contains("event.getAxisValue(MotionEvent.AXIS_VSCROLL)"))
        assertTrue(adapter.contains("processor.feedScroll("))
        assertTrue(adapter.contains("source = source"))
        assertTrue(adapter.contains("eventTimeMs = event.eventTime"))
        assertTrue(adapter.contains("event.actionMasked"))
        assertTrue(adapter.contains("event.source"))
    }

    @Test fun trackballMotionReadsRelativeXYAndFeedsTrackballPath() {
        assertTrue(adapter.contains("MotionEvent.ACTION_MOVE"))
        assertTrue(adapter.contains("processor.feedTrackballDelta("))
        assertTrue(adapter.contains("dx = event.x"))
        assertTrue(adapter.contains("dy = event.y"))
        assertTrue(adapter.contains("event.eventTime"))
    }

    @Test fun gestureEndActionsResetTheGesture() {
        assertTrue(adapter.contains("MotionEvent.ACTION_UP"))
        assertTrue(adapter.contains("MotionEvent.ACTION_CANCEL"))
        assertTrue(adapter.contains("MotionEvent.ACTION_HOVER_EXIT"))
        assertTrue(adapter.contains("processor.onGestureEnd()"))
    }

    @Test fun bothEntryPointsGuardOnEnabledAndAcceptedSourceBeforeTouchingTheProcessor() {
        val guard = "if (!processor.config.enabled || !TouchpadSource.accepts(source)) return Result.IGNORED"
        assertEquals("both generic motion and trackball must use the guard", 2, Regex(Regex.escape(guard)).findAll(adapter).count())
        assertTrue(adapter.contains("TouchpadSource.accepts(source)"))
        assertFalse("the adapter must not special-case touchscreen acceptance", adapter.contains("SOURCE_TOUCHSCREEN"))
        assertFalse("the adapter must not call the raw feed() directly", adapter.contains("processor.feed("))
        assertEquals(1, Regex("processor\\.feedScroll\\(").findAll(adapter).count())
        assertEquals(1, Regex("processor\\.feedTrackballDelta\\(").findAll(adapter).count())
    }

    @Test fun policyIsPureJvmWithNoAndroidImportsAndNoRawFeedPathBypass() {
        assertFalse("TouchpadDpad.kt must not import Android", policy.contains("import android."))
        assertFalse("policy code must not reference MotionEvent", policy.contains("MotionEvent"))
        assertFalse("policy code must not reference InputDevice", policy.contains("InputDevice"))
        assertTrue(policy.contains("fun feed(dx: Float, dy: Float, source: Int, eventTimeMs: Long = clock()): TouchpadStep?"))
        assertTrue(policy.contains("fun reset()"))
        assertTrue(policy.contains("fun expireIfIdle(nowMs: Long = clock()): Boolean"))
    }

    @Test fun touchscreenGuardIsCheckedBeforeAnyAllowedSourceIsAccepted() {
        assertTrue(policy.contains("fun isTouchscreen(source: Int): Boolean = (source and TOUCHSCREEN) == TOUCHSCREEN"))
        val guardIndex = policy.indexOf("if (source == 0 || isTouchscreen(source)) return false")
        val firstAcceptIndex = policy.indexOf("if ((source and TOUCHPAD) == TOUCHPAD) return true")
        assertTrue("touchscreen guard must exist in accepts()", guardIndex >= 0)
        assertTrue("touchscreen guard must run before the allow-list", firstAcceptIndex > guardIndex)
        assertTrue(policy.contains("if (!TouchpadSource.accepts(source)) return null"))
    }

    @Test fun settingsCodecUsesExactlyTheFiveDocumentedKeys() {
        val keys = Regex("\"[a-zA-Z0-9_.]+\"").findAll(settings).map { it.value.trim('"') }.filter { it.startsWith("input.touchpad.") }.toSet()
        assertEquals(
            setOf(
                "input.touchpad.enabled",
                "input.touchpad.scope",
                "input.touchpad.sensitivity",
                "input.touchpad.invertVertical",
                "input.touchpad.invertHorizontal"
            ),
            keys
        )
        assertTrue(settings.contains("android.content.SharedPreferences"))
        assertTrue(settings.contains("const val KEY_ENABLED = \"input.touchpad.enabled\""))
        assertTrue(settings.contains("const val KEY_SCOPE = \"input.touchpad.scope\""))
        assertTrue(settings.contains("const val KEY_SENSITIVITY = \"input.touchpad.sensitivity\""))
    }

    @Test fun integrationNotesArePresentInTheModuleDocumentation() {
        assertTrue("generic motion wiring note", policyRaw.contains("dispatchGenericMotionEvent"))
        assertTrue("trackball wiring note", policyRaw.contains("dispatchTrackballEvent"))
        assertTrue("D-pad routing note", policyRaw.contains("onRepeatStep"))
        assertTrue("scope note", policyRaw.contains("TouchpadScope.GLOBAL"))
        assertTrue("adapter wiring note", adapterRaw.contains("dispatchGenericMotionEvent"))
        assertTrue("adapter wiring note", adapterRaw.contains("dispatchTrackballEvent"))
    }

    @Test fun newModuleFilesContainNoTodoOrPlaceholderMarkers() {
        for (src in listOf(policyRaw, adapterRaw, settingsRaw)) {
            for (marker in listOf("TODO", "FIXME", "not implemented", "NotImplementedError")) {
                assertFalse("unexpected $marker in new module", src.contains(marker))
            }
        }
    }
}
