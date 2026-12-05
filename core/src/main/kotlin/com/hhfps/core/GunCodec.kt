package com.hhfps.core

import java.util.Base64
import java.util.zip.CRC32

/**
 * "改枪码" (gun share code) v1 - pure Kotlin, no Minecraft or TaCZ types.
 *
 * Wire format: `HHG1.<base64url-no-padding(body)>`
 *
 * body (big endian):
 *   u8  version (1)
 *   u16 gunIdLen;  u8[gunIdLen] gunId          (UTF-8, ResourceLocation-ish string)
 *   u8  slotCount  (<= 16)
 *   repeat slotCount:
 *     u8  typeId (ordinal of TaCZ AttachmentType; decoded by name on the mod side)
 *     u8  attIdLen; u8[attIdLen] attachmentId  (UTF-8)
 *   u32 crc32 over all previous bytes
 *
 * The mod side must still validate ids against the TaCZ resource index and the
 * gun allow-list; this class only guarantees transport integrity (see docs/schemas.md §2).
 */
object GunCodec {
    const val PREFIX = "HHG1."
    const val MAX_CODE_LEN = 512
    private const val VERSION = 1

    data class Result(val gunId: String, val attachments: Map<String, String>) {
        val isFailure get() = false

        companion object {
            fun failure(reason: String) = Failure(reason)
        }
    }

    data class Failure(val reason: String) {
        val isFailure get() = true
    }

    /** Encode; throws IllegalArgumentException on invalid input (better to fail at save-time). */
    fun encode(gunId: String, attachments: Map<String, String>): String {
        require(gunId.isNotEmpty()) { "gunId must not be empty" }
        require(attachments.size <= 16) { "too many attachment slots" }
        require(attachments.all { (t, a) -> t.isNotEmpty() && a.isNotEmpty() }) { "empty attachment ids" }

        val body = buildList {
            add(VERSION.toByte())
            addAll(len16(gunId.toByteArray(Charsets.UTF_8)))
            add(attachments.size.toByte())
            for ((type, att) in attachments.toSortedMap()) {
                add(typeId(type).toByte())
                addAll(len8(att.toByteArray(Charsets.UTF_8)))
            }
        }

        val crc = CRC32().apply { update(body.toBytes()) }.value.toInt()
        val full = body.toBytes() + byteArrayOf(
            (crc shr 24).toByte(), (crc shr 16).toByte(), (crc shr 8).toByte(), crc.toByte(),
        )
        val code = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(full)
        require(code.length <= MAX_CODE_LEN) { "encoded code too long" }
        return code
    }

    /** Decode with full validation; returns Failure instead of throwing for user input. */
    fun decode(code: String): Any {
        if (code.length > MAX_CODE_LEN) return Result.failure("code too long")
        if (!code.startsWith(PREFIX)) return Result.failure("bad prefix")
        val raw = try {
            Base64.getUrlDecoder().decode(code.substring(PREFIX.length))
        } catch (e: IllegalArgumentException) {
            return Result.failure("bad base64")
        }
        if (raw.size < 1 + 2 + 1 + 4) return Result.failure("truncated")

        val body = raw.copyOfRange(0, raw.size - 4)
        val crc = ((raw[raw.size - 4].toInt() and 0xFF) shl 24) or
            ((raw[raw.size - 3].toInt() and 0xFF) shl 16) or
            ((raw[raw.size - 2].toInt() and 0xFF) shl 8) or
            (raw[raw.size - 1].toInt() and 0xFF)
        if (crc != CRC32().apply { update(body) }.value.toInt()) return Result.failure("crc mismatch")

        var i = 0
        fun u8(): Int = body[i++].toInt() and 0xFF
        fun u16(): Int {
            val v = ((body[i].toInt() and 0xFF) shl 8) or (body[i + 1].toInt() and 0xFF)
            i += 2
            return v
        }
        fun bytes(n: Int): ByteArray {
            if (n < 0 || i + n > body.size) throw IndexOutOfBoundsException()
            val b = body.copyOfRange(i, i + n)
            i += n
            return b
        }

        try {
            if (u8() != VERSION) return Result.failure("unsupported version")
            val gunId = String(bytes(u16()), Charsets.UTF_8)
            if (gunId.isEmpty()) return Result.failure("empty gun id")
            val count = u8()
            if (count > 16) return Result.failure("too many slots")
            val attachments = LinkedHashMap<String, String>()
            repeat(count) {
                val typeId = u8()
                if (typeId !in TYPE_NAMES.indices) return Result.failure("unknown attachment type")
                val type = typeName(typeId)
                val att = String(bytes(u8()), Charsets.UTF_8)
                if (att.isEmpty()) return Result.failure("empty attachment")
                attachments[type] = att
            }
            if (i != body.size) return Result.failure("trailing bytes")
            return Result(gunId, attachments)
        } catch (e: IndexOutOfBoundsException) {
            return Result.failure("truncated")
        }
    }

    // Ordinal bindings for TaCZ AttachmentType; kept stable here, mapped by name on the mod side.
    private val TYPE_NAMES = listOf("scope", "muzzle", "stock", "grip", "laser", "extended_mag")

    private fun typeId(name: String): Int {
        val idx = TYPE_NAMES.indexOf(name)
        require(idx >= 0) { "unknown attachment type: $name" }
        return idx
    }

    private fun typeName(id: Int): String = TYPE_NAMES[id]

    private fun len8(bytes: ByteArray): List<Byte> {
        require(bytes.size <= 0xFF) { "id too long" }
        return listOf(bytes.size.toByte()) + bytes.toList()
    }

    private fun List<Byte>.toBytes(): ByteArray = ByteArray(size) { this[it] }

    private fun len16(bytes: ByteArray): List<Byte> {
        require(bytes.size <= 0xFFFF) { "id too long" }
        return listOf((bytes.size shr 8).toByte(), bytes.size.toByte()) + bytes.toList()
    }
}
