package com.hhfps.core

/**
 * Pure-Kotlin loadout model (4 slots) plus its transport codec. No Minecraft or TaCZ types so the
 * whole thing is unit-testable offline; the mod side must still validate ids against the TaCZ index.
 *
 * Slot layout (docs/decisions.md §3): 主武器 / 副武器 / 战术装备 / 特殊装备.
 * The first three carry a gun ([GunSpec]); 特殊装备 carries an equipment id from the P5 pool.
 */
data class GunSpec(
    val gunId: String,
    /** attachment type name ("scope" / "muzzle" / "stock" / "grip" / "laser" / "extended_mag") -> attachment id */
    val attachments: Map<String, String> = emptyMap(),
) {
    fun withAttachment(type: String, id: String?): GunSpec =
        if (id.isNullOrBlank()) copy(attachments = attachments - type) else copy(attachments = attachments + (type to id))
}

data class Loadout(
    val primary: GunSpec? = null,
    val secondary: GunSpec? = null,
    val tactical: GunSpec? = null,
    /** P5 special equipment id (empty = none). */
    val special: String = "",
) {
    fun gunOf(slot: String): GunSpec? = when (slot) {
        SLOT_PRIMARY -> primary
        SLOT_SECONDARY -> secondary
        SLOT_TACTICAL -> tactical
        else -> null
    }

    fun withGun(slot: String, spec: GunSpec?): Loadout = when (slot) {
        SLOT_PRIMARY -> copy(primary = spec)
        SLOT_SECONDARY -> copy(secondary = spec)
        SLOT_TACTICAL -> copy(tactical = spec)
        else -> this
    }

    val isEmpty: Boolean get() = primary == null && secondary == null && tactical == null && special.isEmpty()

    companion object {
        const val SLOT_PRIMARY = "primary"
        const val SLOT_SECONDARY = "secondary"
        const val SLOT_TACTICAL = "tactical"
        const val SLOT_SPECIAL = "special"

        val GUN_SLOTS = listOf(SLOT_PRIMARY, SLOT_SECONDARY, SLOT_TACTICAL)
        val ALL_SLOTS = GUN_SLOTS + SLOT_SPECIAL

        fun slotDisplayName(slot: String): String = when (slot) {
            SLOT_PRIMARY -> "主武器"
            SLOT_SECONDARY -> "副武器"
            SLOT_TACTICAL -> "战术装备"
            SLOT_SPECIAL -> "特殊装备"
            else -> slot
        }
    }
}

/** Attachment type ids shared by both codecs (order is part of the wire format - never reorder). */
object AttachmentTypes {
    val NAMES = listOf("scope", "muzzle", "stock", "grip", "laser", "extended_mag")

    fun idOf(name: String): Int = NAMES.indexOf(name.lowercase()).let { if (it < 0) -1 else it }

    fun nameOf(id: Int): String? = NAMES.getOrNull(id)

    const val MAX_PER_GUN = 6
}

/**
 * Multi-slot loadout share code, `HHL1.<base64url-no-padding(body)>`.
 *
 * body (big endian):
 *   u8  version (1)
 *   u8  gunSlotCount (<= 3)
 *   repeat: u16 slotIdLen; u8[slotIdLen] slot key; u16 gunIdLen; u8[gunIdLen] gunId;
 *           u8 attCount (<= 6); repeat: u8 typeId; u16 attIdLen; u8[attIdLen] attachmentId
 *   u16 specialLen; u8[specialLen] special equipment id
 *   u32 crc32 over all previous bytes
 */
object LoadoutCodec {
    const val PREFIX = "HHL1."
    const val MAX_CODE_LEN = 1024
    const val MAX_ID_LEN = 96
    private const val VERSION = 1

    sealed interface DecodeResult {
        data class Ok(val loadout: Loadout) : DecodeResult
        data class Err(val reason: String) : DecodeResult
    }

    fun encode(loadout: Loadout): String {
        val body = ByteWriter()
        body.u8(VERSION)
        val guns = Loadout.GUN_SLOTS.mapNotNull { slot -> loadout.gunOf(slot)?.let { slot to it } }
        require(guns.size <= Loadout.GUN_SLOTS.size) { "too many gun slots" }
        body.u8(guns.size)
        for ((slot, spec) in guns) {
            require(spec.gunId.isNotEmpty() && spec.gunId.length <= MAX_ID_LEN) { "bad gun id: ${spec.gunId}" }
            require(spec.attachments.size <= AttachmentTypes.MAX_PER_GUN) { "too many attachments on $slot" }
            body.str16(slot)
            body.str16(spec.gunId)
            val atts = spec.attachments.toSortedMap()
            body.u8(atts.size)
            for ((type, id) in atts) {
                val typeId = AttachmentTypes.idOf(type)
                require(typeId >= 0) { "unknown attachment type: $type" }
                require(id.isNotEmpty() && id.length <= MAX_ID_LEN) { "bad attachment id: $id" }
                body.u8(typeId)
                body.str16(id)
            }
        }
        val special = loadout.special
        require(special.length <= MAX_ID_LEN) { "bad special id" }
        body.str16(special)

        val raw = body.toByteArray()
        val crc = java.util.zip.CRC32().apply { update(raw) }.value.toInt()
        val full = raw + byteArrayOf((crc shr 24).toByte(), (crc shr 16).toByte(), (crc shr 8).toByte(), crc.toByte())
        val code = PREFIX + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(full)
        require(code.length <= MAX_CODE_LEN) { "loadout code too long (${code.length})" }
        return code
    }

    fun decode(code: String): DecodeResult {
        val trimmed = code.trim()
        if (trimmed.length > MAX_CODE_LEN) return DecodeResult.Err("改枪码过长")
        if (!trimmed.startsWith(PREFIX)) return DecodeResult.Err("改枪码前缀不正确（需要 $PREFIX）")
        val payload = trimmed.removePrefix(PREFIX)
        val bytes = try {
            java.util.Base64.getUrlDecoder().decode(payload)
        } catch (_: IllegalArgumentException) {
            return DecodeResult.Err("改枪码不是合法的 Base64URL")
        }
        if (bytes.size < 4 + 2) return DecodeResult.Err("改枪码过短")
        val body = bytes.copyOfRange(0, bytes.size - 4)
        val expected = ((bytes[bytes.size - 4].toInt() and 0xFF) shl 24) or
            ((bytes[bytes.size - 3].toInt() and 0xFF) shl 16) or
            ((bytes[bytes.size - 2].toInt() and 0xFF) shl 8) or
            (bytes[bytes.size - 1].toInt() and 0xFF)
        val actual = java.util.zip.CRC32().apply { update(body) }.value.toInt()
        if (expected != actual) return DecodeResult.Err("改枪码校验失败（可能被截断或篡改）")

        val r = ByteReader(body)
        val version = try {
            r.u8()
        } catch (_: IllegalArgumentException) {
            return DecodeResult.Err("改枪码结构损坏")
        }
        if (version != VERSION) return DecodeResult.Err("不支持的改枪码版本 $version")

        return try {
            var loadout = Loadout()
            val slotCount = r.u8()
            if (slotCount > Loadout.GUN_SLOTS.size) return DecodeResult.Err("槽位数非法 $slotCount")
            repeat(slotCount) {
                val slot = r.str16()
                if (slot !in Loadout.GUN_SLOTS) return DecodeResult.Err("未知槽位 $slot")
                val gunId = r.str16()
                if (gunId.isEmpty()) return DecodeResult.Err("枪械 id 为空")
                val attCount = r.u8()
                if (attCount > AttachmentTypes.MAX_PER_GUN) return DecodeResult.Err("配件数量非法 $attCount")
                val atts = LinkedHashMap<String, String>()
                repeat(attCount) {
                    val typeName = AttachmentTypes.nameOf(r.u8()) ?: return DecodeResult.Err("未知配件类型")
                    val attId = r.str16()
                    if (attId.isEmpty()) return DecodeResult.Err("配件 id 为空")
                    atts[typeName] = attId
                }
                loadout = loadout.withGun(slot, GunSpec(gunId, atts))
            }
            val special = r.str16()
            DecodeResult.Ok(loadout.copy(special = special))
        } catch (_: IllegalArgumentException) {
            DecodeResult.Err("改枪码结构损坏")
        }
    }

    private class ByteWriter {
        private val out = java.io.ByteArrayOutputStream()

        fun u8(v: Int) {
            out.write(v and 0xFF)
        }

        fun str16(s: String) {
            val b = s.toByteArray(Charsets.UTF_8)
            require(b.size <= 0xFFFF) { "string too long" }
            out.write((b.size shr 8) and 0xFF)
            out.write(b.size and 0xFF)
            out.write(b)
        }

        fun toByteArray(): ByteArray = out.toByteArray()
    }

    private class ByteReader(private val data: ByteArray) {
        private var pos = 0

        fun u8(): Int {
            require(pos < data.size) { "out of bounds" }
            return data[pos++].toInt() and 0xFF
        }

        fun str16(): String {
            require(pos + 2 <= data.size) { "out of bounds" }
            val len = ((data[pos].toInt() and 0xFF) shl 8) or (data[pos + 1].toInt() and 0xFF)
            pos += 2
            require(pos + len <= data.size) { "out of bounds" }
            val s = String(data, pos, len, Charsets.UTF_8)
            pos += len
            return s
        }
    }
}
