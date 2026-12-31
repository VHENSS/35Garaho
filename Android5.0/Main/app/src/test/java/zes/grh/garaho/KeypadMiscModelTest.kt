package zes.grh.garaho

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import zes.grh.widget.weather.WeatherKeypadTextModel

/**
 * Pure-JVM tests for the keypad replacement of the three remaining touch-only paths:
 * App Drawer full-text search, colour channel numeric entry and the third-party widget
 * provider picker. No Android types are referenced, so all bounds run on a plain JUnit JVM.
 */
class KeypadMiscModelTest {

    private val base = ColorChannelValues(r = 10, g = 20, b = 30, a = 128)

    // ------------------------------------------------------------ drawer full-text search

    @Test fun drawerSearchMatchesNameReadingOrPackageCaseInsensitively() {
        assertTrue("display name", DrawerSearchPolicy.matches("cam", "Camera", "zzz", "zzz"))
        assertTrue("reading", DrawerSearchPolicy.matches("cam", "zzz", "camera reading", "zzz"))
        assertTrue("package name", DrawerSearchPolicy.matches("cam", "zzz", "zzz", "com.example.camapp"))
        assertTrue("case-insensitive", DrawerSearchPolicy.matches("CAM", "Camera", "camera", "com.example"))
        assertTrue("trimmed query", DrawerSearchPolicy.matches("  cam  ", "Camera", "camera", "com.example"))
        assertTrue("single character", DrawerSearchPolicy.matches("c", "Camera", "camera", "com.example"))
        assertTrue("unicode substring stays supported", DrawerSearchPolicy.matches("相机", "相机", "z", "z"))
        assertTrue("package substring",
            DrawerSearchPolicy.matches("example.we", "WeChat", "wechat", "com.example.wechat"))

        assertFalse("no field contains the query",
            DrawerSearchPolicy.matches("camera", "Clock", "clock", "com.example.clock"))
        assertFalse("query must match as a substring, not by characters",
            DrawerSearchPolicy.matches("cmar", "Camera", "camera", "com.example.camera"))
        assertFalse("empty fields never match a non-blank query",
            DrawerSearchPolicy.matches("cam", "", "", ""))
    }

    @Test fun drawerSearchBlankQueryMatchesEverythingAndUsesTrimAndMaxLength() {
        assertTrue("blank query is the no-filter state", DrawerSearchPolicy.matches("", "Camera", "camera", "pkg"))
        assertTrue("whitespace-only query is also the no-filter state",
            DrawerSearchPolicy.matches("   ", "Camera", "camera", "pkg"))
        assertEquals("camera", DrawerSearchPolicy.normalize(" \t camera \n "))
        assertEquals("", DrawerSearchPolicy.normalize("   "))
        assertEquals(96, DrawerSearchPolicy.MAX_QUERY_LENGTH)
        assertTrue("keypad text page can hold any realistic app name/reading",
            DrawerSearchPolicy.MAX_QUERY_LENGTH >= 32)
    }

    @Test fun drawerSearchReachesJapaneseNamesViaRomajiBecauseTheKeypadIsAsciiOnly() {
        // ReadingIndex stores Japanese readings as Hiragana: "カメラ" -> "かめら" in a sort key.
        val reading = "2かかめら\u0000かめら\u0000カメラ"
        assertTrue("romaji reading", DrawerSearchPolicy.matches("kamera", "カメラ", reading, "jp.example.app"))
        assertTrue("romaji is case-insensitive", DrawerSearchPolicy.matches("KAMERA", "カメラ", reading, "jp.example.app"))
        assertTrue("romaji from the display name when reading is absent",
            DrawerSearchPolicy.matches("kamera", "カメラ", "", "jp.example.app"))
        assertFalse("unrelated romaji still misses",
            DrawerSearchPolicy.matches("denwa", "カメラ", reading, "jp.example.app"))
        // Digit/symbol queries stay exact substring matches: they never take the Romaji fallback.
        assertFalse("digit query is exact-only",
            DrawerSearchPolicy.matches("5", "カメラ", reading, "jp.example.app"))
        assertFalse("alphanumeric query is exact-only",
            DrawerSearchPolicy.matches("2k", "カメラ", reading, "jp.example.app"))
        assertFalse("punctuation query is exact-only",
            DrawerSearchPolicy.matches("ka-", "カメラ", reading, "jp.example.app"))
    }

    @Test fun sharedKeypadTextStateCanTypeADrawerQueryByPhoneKeypadMultiTap() {
        val model = WeatherKeypadTextModel("", DrawerSearchPolicy.MAX_QUERY_LENGTH)
        // "camera" on a T9 pad with the shared multi-tap state: c=222, a=2, m=6, e=33, r=777, a=2.
        repeat(3) { model.tapDigit(2) }
        model.moveRight()
        model.tapDigit(2); model.moveRight()
        model.tapDigit(6); model.moveRight()
        repeat(2) { model.tapDigit(3) }
        model.moveRight()
        repeat(3) { model.tapDigit(7) }
        model.moveRight()
        model.tapDigit(2)
        val query = DrawerSearchPolicy.normalize(model.apply())
        assertEquals("camera", query)
        assertTrue("typed query narrows the drawer with the same matcher",
            DrawerSearchPolicy.matches(query, "Camera", "camera", "com.example.camera"))
        assertFalse("typed query still excludes non-matching apps",
            DrawerSearchPolicy.matches(query, "Clock", "clock", "com.example.clock"))
    }

    // ------------------------------------------------------------ colour channel numeric entry

    @Test fun colorChannelMappingUsesRgb0To255AndAlpha0To100() {
        assertEquals(listOf(0, 1, 2, 3), ColorChannel.values().map { it.index })
        assertEquals(ColorChannel.RED, ColorChannel.fromIndex(0))
        assertEquals(ColorChannel.GREEN, ColorChannel.fromIndex(1))
        assertEquals(ColorChannel.BLUE, ColorChannel.fromIndex(2))
        assertEquals(ColorChannel.ALPHA, ColorChannel.fromIndex(3))
        assertNull(ColorChannel.fromIndex(-1))
        assertNull(ColorChannel.fromIndex(4))

        assertEquals(0..255, ColorChannel.RED.range)
        assertEquals(0..255, ColorChannel.GREEN.range)
        assertEquals(0..255, ColorChannel.BLUE.range)
        assertEquals(0..100, ColorChannel.ALPHA.range)
        assertTrue(ColorChannel.ALPHA.isAlpha)
        assertFalse(ColorChannel.RED.isAlpha)
    }

    @Test fun colorChannelTitlesPreserveTheOriginalChannelNames() {
        assertEquals("R (0–255)", ColorChannel.RED.title)
        assertEquals("G (0–255)", ColorChannel.GREEN.title)
        assertEquals("B (0–255)", ColorChannel.BLUE.title)
        assertEquals("Alpha (0–100%)", ColorChannel.ALPHA.title)
    }

    @Test fun colorChannelDisplayValueMirrorsTheOldDialog() {
        assertEquals(10, ColorChannelInput.displayValue(ColorChannel.RED, base))
        assertEquals(20, ColorChannelInput.displayValue(ColorChannel.GREEN, base))
        assertEquals(30, ColorChannelInput.displayValue(ColorChannel.BLUE, base))
        assertEquals("0..255 alpha bytes map to truncated 0..100 %", 50,
            ColorChannelInput.displayValue(ColorChannel.ALPHA, base))
        assertEquals(100, ColorChannelInput.displayValue(ColorChannel.ALPHA, base.copy(a = 255)))
        assertEquals(0, ColorChannelInput.displayValue(ColorChannel.ALPHA, base.copy(a = 0)))
        assertEquals(20, ColorChannelInput.displayValue(ColorChannel.ALPHA, base.copy(a = 51)))
        assertEquals(19, ColorChannelInput.displayValue(ColorChannel.ALPHA, base.copy(a = 50)))

        // Out-of-range stored bytes can never escape the visible ranges.
        assertEquals(255, ColorChannelInput.displayValue(ColorChannel.RED, base.copy(r = 300)))
        assertEquals(0, ColorChannelInput.displayValue(ColorChannel.RED, base.copy(r = -5)))
        assertEquals(100, ColorChannelInput.displayValue(ColorChannel.ALPHA, base.copy(a = 300)))
        assertEquals(0, ColorChannelInput.displayValue(ColorChannel.ALPHA, base.copy(a = -1)))
    }

    @Test fun colorChannelFormatIsPlainForRgbAndPercentForAlpha() {
        assertEquals("0", ColorChannelInput.format(ColorChannel.RED, 0))
        assertEquals("255", ColorChannelInput.format(ColorChannel.GREEN, 255))
        assertEquals("255", ColorChannelInput.format(ColorChannel.BLUE, 999))
        assertEquals("0", ColorChannelInput.format(ColorChannel.BLUE, -1))
        assertEquals("0%", ColorChannelInput.format(ColorChannel.ALPHA, 0))
        assertEquals("100%", ColorChannelInput.format(ColorChannel.ALPHA, 100))
        assertEquals("100%", ColorChannelInput.format(ColorChannel.ALPHA, 101))
        assertEquals("0%", ColorChannelInput.format(ColorChannel.ALPHA, -4))
    }

    @Test fun colorChannelCommitClampsEachChannelAndLeavesOtherBytesAlone() {
        assertEquals(ColorChannelValues(255, 20, 30, 128),
            ColorChannelInput.updated(ColorChannel.RED, 999, base))
        assertEquals(ColorChannelValues(10, 0, 30, 128),
            ColorChannelInput.updated(ColorChannel.GREEN, -4, base))
        assertEquals(ColorChannelValues(10, 20, 123, 128),
            ColorChannelInput.updated(ColorChannel.BLUE, 123, base))
        assertEquals(ColorChannelValues(10, 20, 30, 127),
            ColorChannelInput.updated(ColorChannel.ALPHA, 50, base))
        assertEquals(ColorChannelValues(10, 20, 30, 255),
            ColorChannelInput.updated(ColorChannel.ALPHA, 100, base))
        assertEquals(ColorChannelValues(10, 20, 30, 0),
            ColorChannelInput.updated(ColorChannel.ALPHA, 0, base))
        assertEquals("alpha percent clamps high", 255,
            ColorChannelInput.updated(ColorChannel.ALPHA, 101, base).a)
        assertEquals("alpha percent clamps low", 0,
            ColorChannelInput.updated(ColorChannel.ALPHA, -1, base).a)
    }

    @Test fun alphaPercentRoundTripMatchesTheOldDialogArithmetic() {
        // The old AlertDialog showed `a * 100 / 255` and stored `percent * 255 / 100`.
        assertEquals(255, ColorChannelInput.updated(ColorChannel.ALPHA,
            ColorChannelInput.displayValue(ColorChannel.ALPHA, base.copy(a = 255)), base).a)
        assertEquals(0, ColorChannelInput.updated(ColorChannel.ALPHA,
            ColorChannelInput.displayValue(ColorChannel.ALPHA, base.copy(a = 0)), base).a)
        assertEquals(127, ColorChannelInput.updated(ColorChannel.ALPHA,
            ColorChannelInput.displayValue(ColorChannel.ALPHA, base.copy(a = 128)), base).a)
        assertEquals(124, ColorChannelInput.updated(ColorChannel.ALPHA,
            ColorChannelInput.displayValue(ColorChannel.ALPHA, base.copy(a = 127)), base).a)
        assertEquals(48, ColorChannelInput.updated(ColorChannel.ALPHA,
            ColorChannelInput.displayValue(ColorChannel.ALPHA, base.copy(a = 50)), base).a)
    }

    // ------------------------------------------------------------ widget provider picker

    @Test fun widgetProviderTitleMirrorsTheOldPickerLabels() {
        assertEquals("Google · Calendar   (4 × 2)",
            WidgetProviderPickerModel.rowTitle("Google", "Calendar", 4, 2))
        assertEquals("Camera   (2 × 1)",
            WidgetProviderPickerModel.rowTitle("Camera", "", 2, 1))
        assertEquals("Camera   (2 × 1)",
            WidgetProviderPickerModel.rowTitle("Camera", " camera ", 2, 1))
        assertEquals("Camera   (2 × 1)",
            WidgetProviderPickerModel.rowTitle("Camera", null, 2, 1))
        assertEquals("Clock   (1 × 1)",
            WidgetProviderPickerModel.rowTitle("", "Clock", 1, 1))
        assertEquals("Clock   (1 × 1)",
            WidgetProviderPickerModel.rowTitle(null, " Clock ", 1, 1))
        assertEquals("(4 × 4)", WidgetProviderPickerModel.rowTitle(null, null, 4, 4))
        assertEquals("App · Widget   (1 × 2)",
            WidgetProviderPickerModel.rowTitle(" App ", " Widget ", 1, 2))
    }

    @Test fun widgetProviderDedupeKeyCombinesProfileAndFlattenedComponent() {
        assertEquals("UserHandle{0}:com.example/.Provider",
            WidgetProviderPickerModel.dedupeKey("UserHandle{0}", "com.example/.Provider"))
        assertEquals("UserHandle{10}:com.example/.ProviderOne",
            WidgetProviderPickerModel.dedupeKey("UserHandle{10}", "com.example/.ProviderOne"))
        // The same provider under two profiles must remain two separate rows.
        assertFalse(WidgetProviderPickerModel.dedupeKey("UserHandle{0}", "com.example/.W") ==
            WidgetProviderPickerModel.dedupeKey("UserHandle{10}", "com.example/.W"))
    }

    @Test fun pendingWidgetCleanupOnlyAbandonsTheUnpickedAllocatedId() {
        assertFalse("a chosen provider must never lose its allocated id",
            WidgetProviderPickerModel.shouldAbandonPendingWidget(true, 7, 7, 7))
        assertTrue("Back/cancel with only the in-memory pending id deletes it",
            WidgetProviderPickerModel.shouldAbandonPendingWidget(false, 7, 7, 0))
        assertTrue("Back/cancel with only the persisted pending id deletes it",
            WidgetProviderPickerModel.shouldAbandonPendingWidget(false, 7, 0, 7))
        assertTrue("both pending locations still point at the allocated id",
            WidgetProviderPickerModel.shouldAbandonPendingWidget(false, 7, 7, 7))
        assertFalse("another pending widget id must never be deleted",
            WidgetProviderPickerModel.shouldAbandonPendingWidget(false, 7, 8, 9))
        assertFalse("a stale pending value does not match the allocated id",
            WidgetProviderPickerModel.shouldAbandonPendingWidget(false, 7, 0, 0))
        assertFalse("id 0 is not a real allocated widget",
            WidgetProviderPickerModel.shouldAbandonPendingWidget(false, 0, 0, 0))
        assertFalse("negative ids are guarded",
            WidgetProviderPickerModel.shouldAbandonPendingWidget(false, -1, -1, -1))
    }
}
