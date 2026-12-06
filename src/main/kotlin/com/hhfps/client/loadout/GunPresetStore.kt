package com.hhfps.client.loadout

import com.google.gson.GsonBuilder
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import net.minecraft.client.Minecraft
import java.io.File

/**
 * Client-side store for saved loadout presets (name -> `HHL1.` code) plus the last edited slot map.
 * Lives in `config/hhfps/loadouts.json`; the server never trusts these codes (it re-validates).
 */
object GunPresetStore {
    private val gson = GsonBuilder().setPrettyPrinting().create()
    private var loaded = false
    private val presets = LinkedHashMap<String, String>()
    private var activeName: String? = null

    private fun file(): File = File(Minecraft.getInstance().gameDirectory, "config/hhfps/loadouts.json")

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        runCatching {
            val f = file()
            if (!f.isFile) return@runCatching
            val root = JsonParser.parseString(f.readText(Charsets.UTF_8)).asJsonObject
            root.getAsJsonObject("presets")?.entrySet()?.forEach { (k, v) -> presets[k] = v.asString }
            activeName = root.get("active")?.takeIf { !it.isJsonNull }?.asString
        }
    }

    private fun persist() {
        runCatching {
            val root = JsonObject()
            val arr = JsonObject()
            presets.forEach { (k, v) -> arr.addProperty(k, v) }
            root.add("presets", arr)
            activeName?.let { root.addProperty("active", it) }
            val f = file()
            f.parentFile?.mkdirs()
            f.writeText(gson.toJson(root), Charsets.UTF_8)
        }
    }

    fun names(): List<String> {
        ensureLoaded()
        return presets.keys.toList()
    }

    fun code(name: String): String? {
        ensureLoaded()
        return presets[name]
    }

    val active: String?
        get() {
            ensureLoaded()
            return activeName
        }

    fun setActive(name: String?) {
        ensureLoaded()
        activeName = name
        persist()
    }

    /** Save/replace a preset. Returns the stored name (trimmed to a readable length). */
    fun save(name: String, code: String): String {
        ensureLoaded()
        val key = name.trim().ifBlank { "预设${presets.size + 1}" }.take(24)
        presets[key] = code
        activeName = key
        persist()
        return key
    }

    fun remove(name: String): Boolean {
        ensureLoaded()
        val removed = presets.remove(name) != null
        if (activeName == name) activeName = null
        if (removed) persist()
        return removed
    }

    /** Per-gun share codes (HHG1) saved as presets: name -> code. */
    private val gunCodes = LinkedHashMap<String, String>()
    private var gunLoaded = false

    private fun gunFile(): File = File(Minecraft.getInstance().gameDirectory, "config/hhfps/guncodes.json")

    private fun ensureGunLoaded() {
        if (gunLoaded) return
        gunLoaded = true
        runCatching {
            val f = gunFile()
            if (!f.isFile) return@runCatching
            val root = JsonParser.parseString(f.readText(Charsets.UTF_8)).asJsonObject
            root.entrySet().forEach { (k, v) -> gunCodes[k] = v.asString }
        }
    }

    fun gunCodeNames(): List<String> {
        ensureGunLoaded()
        return gunCodes.keys.toList()
    }

    fun gunCode(name: String): String? {
        ensureGunLoaded()
        return gunCodes[name]
    }

    fun saveGunCode(name: String, code: String): String {
        ensureGunLoaded()
        val key = name.trim().ifBlank { "枪码${gunCodes.size + 1}" }.take(24)
        gunCodes[key] = code
        persistGunCodes()
        return key
    }

    /** Ordered snapshot of every saved gun code. */
    fun allGunCodes(): Map<String, String> {
        ensureGunLoaded()
        return LinkedHashMap(gunCodes)
    }

    fun removeGunCode(name: String): Boolean {
        ensureGunLoaded()
        val removed = gunCodes.remove(name) != null
        if (removed) persistGunCodes()
        return removed
    }

    fun renameGunCode(oldName: String, newName: String): String? {
        ensureGunLoaded()
        val code = gunCodes.remove(oldName) ?: return null
        val key = newName.trim().ifBlank { oldName }.take(24)
        gunCodes[key] = code
        persistGunCodes()
        return key
    }

    private fun persistGunCodes() {
        runCatching {
            val root = JsonObject()
            gunCodes.forEach { (k, v) -> root.addProperty(k, v) }
            val f = gunFile()
            f.parentFile?.mkdirs()
            f.writeText(gson.toJson(root), Charsets.UTF_8)
        }
    }

    /** Short display name for a gun id ("tacz:hk416d" -> "hk416d", "tacz:bf1_ak47" -> "bf1 ak47"). */
    fun shortGunName(gunId: String): String =
        gunId.substringAfter(':').replace('_', ' ').uppercase()
}
