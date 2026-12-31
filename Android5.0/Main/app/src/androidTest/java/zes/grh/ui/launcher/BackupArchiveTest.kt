package zes.grh.ui.launcher

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupArchiveTest {
    private val base = InstrumentationRegistry.getInstrumentation().targetContext
    private val root = File(base.cacheDir, "archive-${System.nanoTime()}").apply { mkdirs() }
    private val context = object : ContextWrapper(base) {
        override fun getFilesDir() = root
        override fun getCacheDir() = root
        override fun getSharedPreferences(name: String, mode: Int) =
            baseContext.getSharedPreferences("archive-test-$name",Context.MODE_PRIVATE)
    }
    private val prefs = context.getSharedPreferences("layout",0)
    private val secrets = context.getSharedPreferences("private",0)
    private val zip = File(root,"backup.vhlbackup")
    private val uri = Uri.fromFile(zip)
    private val wall = File(root,"wall.png")
    private fun id(key:String) = BackupCatalog.leaves.values.single { key in it.keys }.id

    @Test fun dbgCatalog() {
        BackupCatalog.leaves.values.filter { it.id.contains("motion") || it.keys.any { k -> k.contains("Icon") } }.forEach { android.util.Log.d("DBGCAT", it.id + " => " + it.keys) }
    }

    @After fun cleanup() {
        prefs.edit().clear().commit()
        secrets.edit().clear().commit()
        context.getSharedPreferences("weather_cache",0).edit().clear().commit()
        root.deleteRecursively()
    }

    @Test fun independentSwitchesAndWallpaperSurviveSeparateRestores() {
        val open = "motion.openEnabled"
        val close = "motion.closeEnabled"
        val image = BackupCatalog.leaves.values.single { BackupAsset.WALL in it.assets }.id
        val selected = setOf(id(open),id(close),id("rows"),image)
        prefs.edit().putBoolean(open,false).putBoolean(close,false).putInt("rows",8).commit()
        val bitmap = Bitmap.createBitmap(64,32,Bitmap.Config.ARGB_8888)
        bitmap.eraseColor(Color.CYAN)
        wall.outputStream().use { assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,it)) }
        bitmap.recycle()
        val cyan = wall.readBytes()
        zip.outputStream().use { BackupArchive.export(context,prefs,secrets,selected,it) }
        assertEquals(selected,BackupArchive.inspect(context,uri).leaves)
        prefs.edit().putBoolean(open,true).putBoolean(close,true).putInt("rows",6).commit()
        wall.writeText("unchanged")
        BackupArchive.restore(context,prefs,secrets,uri,setOf(id(open)))
        assertFalse(prefs.getBoolean(open,true))
        assertTrue(prefs.getBoolean(close,false))
        assertEquals(6,prefs.getInt("rows",0))
        assertEquals("unchanged",wall.readText())
        BackupArchive.restore(context,prefs,secrets,uri,setOf(image))
        assertArrayEquals(cyan,wall.readBytes())
        assertTrue(prefs.getBoolean(close,false))
    }

    @Test fun proStylesAndFloatingIconAreIndividuallySelectableAcrossVersions() {
        val showOpen = "motion.showIconOnOpenMask"
        val showClose = "motion.showIconOnCloseMask"
        val open = "motion.openStyle"
        val close = "motion.closeStyle"
        val pro = "FLIPPING_TILE_PRO"
        val sizeKey = "motion.maskIconSizeDp"
        val selected = setOf(id(open),id(close),id(showOpen),id(showClose),id(sizeKey))
        prefs.edit().putString(open,pro).putString(close,pro)
            .putBoolean(showOpen,false).putBoolean(showClose,false).putInt(sizeKey,96).commit()
        zip.outputStream().use { BackupArchive.export(context,prefs,secrets,selected,it) }
        assertEquals(selected,BackupArchive.inspect(context,uri).leaves)
        prefs.edit().putString(open,"MODERN").putString(close,"CENTER_SCALE")
            .putBoolean(showOpen,true).putBoolean(showClose,true).putInt(sizeKey,64).commit()
        BackupArchive.restore(context,prefs,secrets,uri,setOf(id(showOpen),id(showClose),id(sizeKey)))
        assertFalse(prefs.getBoolean(showOpen,true))
        assertFalse(prefs.getBoolean(showClose,true))
        assertEquals(96,prefs.getInt(sizeKey,0))
        assertEquals("MODERN",prefs.getString(open,null))
        assertEquals("CENTER_SCALE",prefs.getString(close,null))
        BackupArchive.restore(context,prefs,secrets,uri,setOf(id(open),id(close)))
        assertEquals(pro,prefs.getString(open,null))
        assertEquals(pro,prefs.getString(close,null))

        // A new selective archive must not invent the omitted icon leaf.
        zip.outputStream().use { BackupArchive.export(context,prefs,secrets,setOf(id(open)),it) }
        assertEquals(setOf(id(open)),BackupArchive.inspect(context,uri).leaves)
        ZipOutputStream(zip.outputStream()).use { z ->
            fun entry(path:String, json:String) {
                z.putNextEntry(ZipEntry(path))
                z.write(json.toByteArray())
                z.closeEntry()
            }
            entry("manifest.json","""{"format":"zes.grh.backup","version":2}""")
            entry("layout.json","""{"format":"zes.grh.layout","version":1}""")
            entry("settings.json","""{"format":"zes.grh.settings","version":1,"groups":{"motion":{
                "motion.openStyle":"FLYING_TILES","motion.closeStyle":"FLYING_TILES",
                "motion.openMaskEnabled":false,"motion.closeMaskEnabled":false,"motion.overlayIcon":false}}}""")
        }
        val legacy = BackupArchive.inspect(context,uri).leaves
        assertEquals(selected,legacy)
        BackupArchive.restore(context,prefs,secrets,uri,setOf(id(open)))
        assertFalse(prefs.getBoolean(showOpen,true))
        assertFalse(prefs.getBoolean(showClose,true))
        assertEquals("FLIPPING_TILE_PRO",prefs.getString(open,null))
        assertEquals(pro,prefs.getString(close,null))
        BackupArchive.restore(context,prefs,secrets,uri,legacy)
        // Older archives offer the two icon leaves defaulted to true (requirement).
        assertTrue(prefs.getBoolean(showOpen,false))
        assertTrue(prefs.getBoolean(showClose,false))
        assertEquals("FLIPPING_TILE_PRO",prefs.getString(close,null))
    }

    @Test fun oversizedUnselectedEntryCannotBypassStreamingBudget() {
        ZipOutputStream(zip.outputStream()).use {
            it.putNextEntry(ZipEntry("unrelated"))
            val block = ByteArray(8192)
            repeat(1025) { _ -> it.write(block) }
            it.closeEntry()
        }
        prefs.edit().putInt("rows",7).commit()
        val failure = runCatching { BackupArchive.restore(context,prefs,secrets,uri,setOf(id("rows"))) }.exceptionOrNull()
        assertTrue(failure is IllegalArgumentException)
        assertNotEquals("Missing manifest",failure?.message)
        assertEquals(7,prefs.getInt("rows",0))
        assertEquals(listOf(zip),root.listFiles()!!.toList())
    }

    @Test fun clockAndTilePatchesDoNotCarryOrOverwriteNeighbours() {
        val clock = "widgets.clock.4x4"
        val pad = "widgets.clock.padding.4x4"
        val alpha = "tile.opacity"
        prefs.edit().putString(clock, """[{"pattern":"private text","size":34,"weight":1}]""")
            .putString(pad,"[20,3,7,4]").putString(alpha,"""{"clock":30,"alarm":80}""").commit()
        val selected = setOf(id(clock)+"#0.size", id(pad)+"#edge.top", id(alpha)+"#item.alarm")
        assertTrue(BackupParts.choices(BackupCatalog.allIds,prefs.all).containsAll(selected))
        zip.outputStream().use { BackupArchive.export(context,prefs,secrets,selected,it) }
        val preview = BackupArchive.inspect(context,uri)
        assertEquals(selected,preview.choices)
        java.util.zip.ZipFile(zip).use { z ->
            val json = z.getInputStream(z.getEntry("settings.json")).bufferedReader().use { it.readText() }
            assertFalse(json.contains("private text"))
        }
        prefs.edit().putString(clock, """[{"pattern":"HH:mm","size":22,"weight":4}]""")
            .putString(pad,"[0,0,0,8]").putString(alpha,"""{"clock":11,"alarm":22}""").commit()
        BackupArchive.restore(context,prefs,secrets,uri,preview.choices)
        val restored=org.json.JSONArray(prefs.getString(clock,null)).getJSONObject(0)
        assertEquals("HH:mm",restored.getString("pattern"))
        assertEquals(34,restored.getInt("size"))
        assertEquals(4,restored.getInt("weight"))
        assertEquals("[0,3,0,8]",prefs.getString(pad,null))
        val opacity=org.json.JSONObject(prefs.getString(alpha,null))
        assertEquals(80,opacity.getInt("alarm"))
        assertEquals(11,opacity.getInt("clock"))
    }

    @Test fun freshInstallExportsEveryAvailableDefault() {
        val selected = BackupCatalog.allIds.filterTo(mutableSetOf()) {
            BackupCatalog.leaves.getValue(it).assets.isEmpty()
        }
        zip.outputStream().use { BackupArchive.export(context,prefs,secrets,selected,it) }
        val preview = BackupArchive.inspect(context,uri)
        assertTrue(preview.leaves.containsAll(listOf(id("motion.openEnabled"),id("motion.closeEnabled"),id("rows"))))
        assertTrue(preview.leaves.all { it in selected })
        BackupArchive.restore(context,prefs,secrets,uri,preview.leaves)
        assertTrue(prefs.getBoolean("motion.closeEnabled",false))
        assertEquals(350,prefs.getInt("motion.duration",0))
        assertEquals(350,prefs.getInt("motion.closeDuration",0))
    }

    @Test fun openAndCloseDurationsRestoreIndependentlyAndInheritFromOlderArchives() {
        val openDur = "motion.duration"
        val closeDur = "motion.closeDuration"
        val selected = setOf(id(openDur), id(closeDur))
        prefs.edit().putInt(openDur, 480).putInt(closeDur, 260).commit()
        zip.outputStream().use { BackupArchive.export(context, prefs, secrets, selected, it) }
        assertEquals(selected, BackupArchive.inspect(context, uri).leaves)
        prefs.edit().putInt(openDur, 350).putInt(closeDur, 350).commit()
        BackupArchive.restore(context, prefs, secrets, uri, setOf(id(closeDur)))
        assertEquals(350, prefs.getInt(openDur, 0))
        assertEquals(260, prefs.getInt(closeDur, 0))

        // Selective schema-3 archive exporting only open duration must NOT invent closeDuration.
        zip.outputStream().use { BackupArchive.export(context, prefs, secrets, setOf(id(openDur)), it) }
        assertEquals(setOf(id(openDur)), BackupArchive.inspect(context, uri).leaves)

        // Older schema-2 archive with motion.duration only inherits that value into motion.closeDuration.
        ZipOutputStream(zip.outputStream()).use { z ->
            fun entry(path: String, json: String) {
                z.putNextEntry(ZipEntry(path))
                z.write(json.toByteArray())
                z.closeEntry()
            }
            entry("manifest.json", """{"format":"zes.grh.backup","version":2}""")
            entry("layout.json", """{"format":"zes.grh.layout","version":1}""")
            entry("settings.json", """{"format":"zes.grh.settings","version":1,"motionSchema":2,"groups":{"motion":{"motion.duration":620}}}""")
        }
        val legacyLeaves = BackupArchive.inspect(context, uri).leaves
        assertEquals(selected, legacyLeaves)
        BackupArchive.restore(context, prefs, secrets, uri, legacyLeaves)
        assertEquals(620, prefs.getInt(openDur, 0))
        assertEquals(620, prefs.getInt(closeDur, 0))
    }
}
