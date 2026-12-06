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

    /**
     * Per-gun share codes (HHG1): gunId -> (name -> code).
     * Schemes are kept strictly per weapon, so each gun has its own list.
     */
    private val gunCodes = LinkedHashMap<String, LinkedHashMap<String, String>>()
    private var gunLoaded = false

    private fun gunFile(): File = File(Minecraft.getInstance().gameDirectory, "config/hhfps/guncodes.json")

    private fun ensureGunLoaded() {
        if (gunLoaded) return
        gunLoaded = true
        runCatching {
            val f = gunFile()
            if (!f.isFile) return@runCatching
            val root = JsonParser.parseString(f.readText(Charsets.UTF_8)).asJsonObject
            root.entrySet().forEach { (key, value) ->
                if (value.isJsonObject) {
                    // current format: { "tacz:hk416d": { "方案1": "HHG1..." } }
                    val bucket = gunCodes.getOrPut(key) { LinkedHashMap() }
                    value.asJsonObject.entrySet().forEach { (n, c) -> bucket[n] = c.asString }
                } else {
                    // legacy flat format: migrate by reading the gun id out of the code
                    val code = value.asString
                    val gunId = runCatching { (com.hhfps.core.GunCodec.decode(code) as? com.hhfps.core.GunCodec.Result)?.gunId }
                        .getOrNull() ?: "unknown"
                    gunCodes.getOrPut(gunId) { LinkedHashMap() }[key] = code
                }
            }
            persistGunCodes()
        }
    }

    private fun persistGunCodes() {
        runCatching {
            val root = JsonObject()
            gunCodes.forEach { (gunId, schemes) ->
                val obj = JsonObject()
                schemes.forEach { (n, c) -> obj.addProperty(n, c) }
                root.add(gunId, obj)
            }
            val f = gunFile()
            f.parentFile?.mkdirs()
            f.writeText(gson.toJson(root), Charsets.UTF_8)
        }
    }

    /** Scheme names stored for one gun. */
    fun gunCodeNames(gunId: String): List<String> {
        ensureGunLoaded()
        return gunCodes[gunId]?.keys?.toList() ?: emptyList()
    }

    fun gunCode(gunId: String, name: String): String? {
        ensureGunLoaded()
        return gunCodes[gunId]?.get(name)
    }

    /** All schemes of one gun, in save order. */
    fun gunCodesOf(gunId: String): Map<String, String> {
        ensureGunLoaded()
        return LinkedHashMap(gunCodes[gunId] ?: LinkedHashMap())
    }

    fun saveGunCode(gunId: String, name: String, code: String): String {
        ensureGunLoaded()
        val bucket = gunCodes.getOrPut(gunId) { LinkedHashMap() }
        val key = name.trim().ifBlank { "方案${bucket.size + 1}" }.take(24)
        bucket[key] = code
        persistGunCodes()
        return key
    }

    fun removeGunCode(gunId: String, name: String): Boolean {
        ensureGunLoaded()
        val removed = gunCodes[gunId]?.remove(name) != null
        if (removed) persistGunCodes()
        return removed
    }

    fun renameGunCode(gunId: String, oldName: String, newName: String): String? {
        ensureGunLoaded()
        val bucket = gunCodes[gunId] ?: return null
        val code = bucket.remove(oldName) ?: return null
        val key = newName.trim().ifBlank { oldName }.take(24)
        bucket[key] = code
        persistGunCodes()
        return key
    }

    // ---- last configured attachments per gun (so switching guns keeps them) ----
    private val gunAttachments = LinkedHashMap<String, LinkedHashMap<String, String>>()
    private var attLoaded = false

    private fun attFile(): File = File(Minecraft.getInstance().gameDirectory, "config/hhfps/gun_attachments.json")

    private fun ensureAttLoaded() {
        if (attLoaded) return
        attLoaded = true
        runCatching {
            val f = attFile()
            if (!f.isFile) return@runCatching
            JsonParser.parseString(f.readText(Charsets.UTF_8)).asJsonObject.entrySet().forEach { (gunId, value) ->
                val bucket = gunAttachments.getOrPut(gunId) { LinkedHashMap() }
                value.asJsonObject.entrySet().forEach { (type, id) -> bucket[type] = id.asString }
            }
        }
    }

    private fun persistAttachments() {
        runCatching {
            val root = JsonObject()
            gunAttachments.forEach { (gunId, map) ->
                val obj = JsonObject()
                map.forEach { (t, id) -> obj.addProperty(t, id) }
                root.add(gunId, obj)
            }
            val f = attFile()
            f.parentFile?.mkdirs()
            f.writeText(gson.toJson(root), Charsets.UTF_8)
        }
    }

    /** Attachments this gun had when it was last configured. */
    fun attachmentsOf(gunId: String): Map<String, String> {
        ensureAttLoaded()
        return LinkedHashMap(gunAttachments[gunId] ?: LinkedHashMap())
    }

    fun saveAttachments(gunId: String, attachments: Map<String, String>) {
        ensureAttLoaded()
        if (attachments.isEmpty()) gunAttachments.remove(gunId)
        else gunAttachments[gunId] = LinkedHashMap(attachments)
        persistAttachments()
    }

    /** Short display name for a gun id ("tacz:hk416d" -> "hk416d", "tacz:bf1_ak47" -> "bf1 ak47"). */
    fun shortGunName(gunId: String): String =
        gunId.substringAfter(':').replace('_', ' ').uppercase()
}
