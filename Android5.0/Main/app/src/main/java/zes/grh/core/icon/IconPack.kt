package zes.grh.core.icon

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.content.res.XmlResourceParser
import android.graphics.drawable.Drawable
import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.util.Locale

internal class IconPack private constructor(private val resources: Resources, val pkg: String) {
    private val mapped = HashMap<String, String>()
    private val fallback = HashMap<String, String>()
    private val chooser = linkedSetOf<String>()
    private val aliasesByDrawable = HashMap<String, LinkedHashSet<String>>()
    private val packagesByDrawable = HashMap<String, LinkedHashSet<String>>()
    val names: List<String> by lazy { chooser.sorted() }
    val backs = ArrayList<String>()
    var mask = ""
        private set
    var upon = ""
        private set
    var scale = 1f
        private set

    fun aliasesFor(drawableName: String): Set<String> = aliasesByDrawable[drawableName].orEmpty()

    fun packagesFor(drawableName: String): Set<String> = packagesByDrawable[drawableName].orEmpty()

    private fun recordAlias(drawableName: String, comp: ComponentName?, rawKey: String) {
        val aliases = aliasesByDrawable.getOrPut(drawableName) { LinkedHashSet() }
        if (aliases.size >= 12) return
        if (comp != null) {
            val pkg = comp.packageName
            if (pkg.isNotBlank()) {
                aliases.add(pkg)
                packagesByDrawable.getOrPut(drawableName) { LinkedHashSet() }.add(pkg)
            }
            val cls = comp.shortClassName.substringAfterLast('.').trim()
            if (cls.isNotBlank()) aliases.add(cls)
        } else if (rawKey.isNotBlank()) {
            aliases.add(rawKey)
        }
    }

    fun match(component: ComponentName): String? =
        mapped[component.flattenToString().lowercase(Locale.ROOT)] ?: fallback[component.packageName]

    private fun resourceId(name: String, type: String) = resources.getIdentifier(name, type, pkg)
    fun drawable(name: String?): Drawable? {
        if (name.isNullOrBlank()) return null
        return runCatching {
            val id = resourceId(name, "drawable").takeIf { it != 0 } ?: resourceId(name, "mipmap")
            if (id == 0) null else resources.getDrawable(id, null).mutate()
        }.getOrNull()
    }

    private fun readFile(name: String) {
        val id = resourceId(name, "xml")
        if (id != 0) {
            resources.getXml(id).use { parse(it) }
        } else {
            resources.assets.open("$name.xml").use { input ->
                val parser = Xml.newPullParser()
                parser.setInput(input, null)
                parse(parser)
            }
        }
    }

    private fun parse(p: XmlPullParser) {
        fun attribute(i: Int): String {
            if (i < 0) return ""
            val id = (p as? XmlResourceParser)?.getAttributeResourceValue(i, 0) ?: 0
            val v = if (id != 0) resources.getResourceEntryName(id) else p.getAttributeValue(i)
            return v?.removePrefix("@drawable/")?.removePrefix("@mipmap/")?.trim().orEmpty()
        }
        fun field(name: String): String {
            for (i in 0 until p.attributeCount) if (p.getAttributeName(i).equals(name, true)) return attribute(i)
            return ""
        }
        var tags = 0
        while (p.next() != XmlPullParser.END_DOCUMENT && tags < 100000) {
            if (p.eventType != XmlPullParser.START_TAG) continue
            tags++
            when (p.name.lowercase(Locale.ROOT)) {
                "item" -> {
                    val key = field("component").substringAfter('{').substringBefore('}')
                    val value = field("drawable")
                    if (value.isEmpty() || value.length > 256) continue
                    chooser.add(value)
                    val comp = ComponentName.unflattenFromString(key)
                    if (comp != null) {
                        mapped[comp.flattenToString().lowercase(Locale.ROOT)] = value
                        if (comp.packageName !in fallback) fallback[comp.packageName] = value
                    } else if (key.isNotEmpty()) fallback[key] = value
                    if (key.isNotEmpty()) recordAlias(value, comp, key)
                }
                "iconback" -> for (i in 0 until p.attributeCount) if (p.getAttributeName(i).startsWith("img", true)) {
                    attribute(i).takeIf { it.isNotBlank() }?.let { backs.add(it) }
                }
                "iconmask" -> mask = field("img1").ifBlank { attribute(if (p.attributeCount > 0) 0 else -1) }
                "iconupon" -> upon = field("img1").ifBlank { attribute(if (p.attributeCount > 0) 0 else -1) }
                "scale" -> field("factor").toFloatOrNull()?.takeIf { it.isFinite() }?.let { scale = it.coerceIn(.1f, 2f) }
            }
        }
    }

    companion object {
        fun discover(context: Context): List<Pair<String, String>> {
            val pm = context.packageManager
            return listOf("org.adw.launcher.THEMES", "com.novalauncher.THEME", "com.teslacoilsw.launcher.THEME")
                .flatMap { pm.queryIntentActivities(Intent(it), 0) }
                .distinctBy { it.activityInfo.packageName }
                .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.sortedBy { it.second }
        }

        fun open(context: Context, pkg: String, picker: Boolean = false): IconPack? {
            if (pkg.isBlank()) return null
            val resources = runCatching { context.packageManager.getResourcesForApplication(pkg) }.getOrNull() ?: return null
            val pack = IconPack(resources, pkg)
            runCatching { pack.readFile("appfilter") }
            if (picker) runCatching { pack.readFile("drawable") }
            return pack
        }
    }
}
