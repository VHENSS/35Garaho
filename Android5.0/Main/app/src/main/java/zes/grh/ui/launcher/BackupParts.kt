package zes.grh.ui.launcher

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import zes.grh.widget.clock.Block

/**
 * Full selections retain the original v2 preference representation. A sparse
 * selection travels separately, so even an older reader cannot apply it as a
 * replacement block. No unselected text or neighbouring values go into the ZIP.
 */
internal object BackupParts {
    private val composite = BackupCatalog.leaves.values.mapNotNull { leaf ->
        val key = leaf.keys.singleOrNull() ?: return@mapNotNull null
        if (key.startsWith("widgets.clock.") || key == "tile.opacity") leaf.id to key else null
    }.toMap()
    private val sides = listOf("left","top","right","bottom")
    private val fieldTypes = Block("HH:mm",0,0,24).json()
    fun parent(id:String) = id.substringBefore('#')
    fun owners(ids:Set<String>) = ids.mapTo(linkedSetOf(), ::parent).also {
        require(it.isNotEmpty() && BackupCatalog.allIds.containsAll(it))
    }

    private fun initial(key:String):String {
        if (key == "tile.opacity") return "{}"
        if (".padding." in key) return "[0,0,0,0]"
        val size = key.substringAfterLast('.')
        val k = size.first().digitToInt()/2
        return JSONArray().put(Block("HH:mm",4*k,2*size.last().digitToInt(),24*k,
            weight=0,widthLimit=7*k).json()).toString()
    }

    private fun data(id:String, key:String, raw:String):Map<String,Any> {
        val out = linkedMapOf<String,Any>()
        when {
            key == "tile.opacity" -> {
                val o=JSONObject(raw)
                o.keys().forEach { out["$id#item.$it"]=o.getInt(it) }
            }
            ".padding." in key -> {
                val values=JSONArray(raw)
                sides.forEachIndexed { i,side -> out["$id#edge.$side"]=values.getInt(i) }
            }
            else -> {
                val blocks=JSONArray(raw)
                require(blocks.length()<=64)
                for (i in 0 until blocks.length()) {
                    val block=blocks.getJSONObject(i)
                    fieldTypes.keys().forEach { field ->
                        if(block.has(field)) out["$id#$i.$field"]=block.get(field)
                    }
                }
            }
        }
        return out
    }

    fun choices(ids:Set<String>, values:Map<String,*>, sparse:JSONObject=JSONObject()):Set<String> {
        val out=linkedSetOf<String>()
        for (id in ids) {
            val key=composite[id]
            val children=if (key==null) emptySet() else if (sparse.has(id))
                sparse.getJSONObject(id).keys().asSequence().toSet()
            else data(id,key,values[key] as? String ?: initial(key)).keys
            if(children.isEmpty()) out.add(id) else out.addAll(children)
        }
        return out
    }

    /** Only whitelisted scalar fields can be patched. */
    fun read(settings:JSONObject,flat:JSONObject):JSONObject {
        if (!settings.has("parts")) return JSONObject()
        val patches=settings.getJSONObject("parts")
        patches.keys().forEach { id ->
            val key=requireNotNull(composite[id])
            require(!flat.has(key))
            val fields=patches.getJSONObject(id)
            require(fields.length() in 1..4096)
            fields.keys().forEach { part ->
                require(parent(part)==id)
                val path=part.substringAfter('#')
                val group=path.substringBefore('.')
                val name=path.substringAfter('.')
                val value=fields.get(part)
                when {
                    key=="tile.opacity" -> require(group=="item" && name.length in 1..512 && value is Int && value in 0..100)
                    ".padding." in key -> require(group=="edge" && name in sides && value is Int && value in 0..450)
                    else -> {
                        val index=group.toInt()
                        require(index in 0..63 && index.toString()==group)
                        when (fieldTypes.get(name)) {
                            is String -> require(value is String && value.length<=128)
                            is Boolean -> require(value is Boolean)
                            else -> require(value is Int)
                        }
                    }
                }
            }
        }
        return patches
    }

    fun export(selected:Set<String>, desktop:MutableMap<String,Any>):JSONObject {
        val patches=JSONObject()
        for (id in owners(selected)) {
            val key=composite[id] ?: continue
            val raw=desktop[key] as? String ?: initial(key)
            val all=data(id,key,raw)
            val chosen=all.filterKeys { it in selected }
            if (id in selected || chosen.size==all.size && chosen.isNotEmpty()) desktop[key]=raw
            else {
                require(chosen.isNotEmpty()) { "The selected module changed during export" }
                desktop.remove(key)
                patches.put(id,JSONObject(chosen))
            }
        }
        return patches
    }

    fun merge(prefs:SharedPreferences,src:Map<String,Any>,selected:Set<String>,patches:JSONObject):Map<String,Any> {
        val fieldsToRestore = BackupCatalog.desktopFields(owners(selected))
        val dst = src.filterKeys { it in fieldsToRestore }.toMutableMap()
        for ((id,key) in composite) {
            if (id !in selected && selected.none { parent(it)==id }) continue
            val fields=patches.optJSONObject(id)
            val all=if (fields!=null) fields.keys().asSequence().associateWith { fields.get(it) }
                else data(id,key,src[key] as? String ?: continue)
            val chosen=if (id in selected) all else all.filterKeys { it in selected }
            if(fields==null && chosen.size==all.size && (all.isNotEmpty() || id in selected)) continue
            dst.remove(key)
            if (chosen.isEmpty()) continue
            val raw=prefs.getString(key,null) ?: initial(key)
            if (key=="tile.opacity") {
                val map=JSONObject(raw)
                chosen.forEach { (part,value) -> map.put(part.substringAfter("#item."),value) }
                dst[key]=map.toString()
            } else {
                val list=JSONArray(raw)
                chosen.forEach { (part,value) ->
                    val path=part.substringAfter('#')
                    val group=path.substringBefore('.')
                    val name=path.substringAfter('.')
                    if (group=="edge") list.put(sides.indexOf(name),value)
                    else {
                        val index=group.toInt()
                        // A partial patch must not create empty modules in between.
                        require(index<list.length()) { "A matching clock module is required" }
                        list.getJSONObject(index).put(name,value)
                    }
                }
                dst[key]=list.toString()
            }
        }
        Backup.decodeFields(Backup.fieldsJson(dst),false)
        return dst
    }
}
