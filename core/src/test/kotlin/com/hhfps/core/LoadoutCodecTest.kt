package com.hhfps.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class LoadoutCodecTest {

    private fun sample() = Loadout(
        primary = GunSpec("tacz:hk416d", mapOf("scope" to "tacz:scope_acog_ta31", "muzzle" to "tacz:muzzle_silencer")),
        secondary = GunSpec("tacz:glock_17", emptyMap()),
        tactical = null,
        special = "hhfps:exo_skeleton",
    )

    @Test
    fun roundTrip() {
        val code = LoadoutCodec.encode(sample())
        assertTrue(code.startsWith(LoadoutCodec.PREFIX), "prefix: $code")
        val decoded = LoadoutCodec.decode(code)
        assertTrue(decoded is LoadoutCodec.DecodeResult.Ok, "decode failed: $decoded")
        assertEquals(sample(), (decoded as LoadoutCodec.DecodeResult.Ok).loadout)
    }

    @Test
    fun emptyLoadoutRoundTrip() {
        val code = LoadoutCodec.encode(Loadout())
        val decoded = LoadoutCodec.decode(code)
        assertTrue(decoded is LoadoutCodec.DecodeResult.Ok)
        assertTrue((decoded as LoadoutCodec.DecodeResult.Ok).loadout.isEmpty)
    }

    @Test
    fun rejectsWrongPrefix() {
        val code = LoadoutCodec.encode(sample()).replace(LoadoutCodec.PREFIX, "HHL9.")
        assertTrue(LoadoutCodec.decode(code) is LoadoutCodec.DecodeResult.Err)
    }

    @Test
    fun rejectsTamperedBody() {
        val code = LoadoutCodec.encode(sample())
        val payload = code.removePrefix(LoadoutCodec.PREFIX)
        val bytes = java.util.Base64.getUrlDecoder().decode(payload)
        bytes[3] = (bytes[3].toInt() xor 0x55).toByte()
        val tampered = LoadoutCodec.PREFIX + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val res = LoadoutCodec.decode(tampered)
        assertTrue(res is LoadoutCodec.DecodeResult.Err, "expected crc failure, got $res")
    }

    @Test
    fun rejectsOversizedCode() {
        val huge = LoadoutCodec.PREFIX + "A".repeat(LoadoutCodec.MAX_CODE_LEN)
        assertTrue(LoadoutCodec.decode(huge) is LoadoutCodec.DecodeResult.Err)
    }

    @Test
    fun rejectsUnknownAttachmentTypeOnEncode() {
        val bad = Loadout(primary = GunSpec("tacz:hk416d", mapOf("banana" to "tacz:scope")))
        val failed = runCatching { LoadoutCodec.encode(bad) }.isFailure
        assertTrue(failed, "unknown attachment type must not encode")
    }

    @Test
    fun attachmentTypeIds() {
        AttachmentTypes.NAMES.forEachIndexed { id, name ->
            assertEquals(id, AttachmentTypes.idOf(name))
            assertEquals(name, AttachmentTypes.nameOf(id))
        }
        assertTrue(AttachmentTypes.idOf("banana") < 0)
        assertTrue(AttachmentTypes.NAMES.size <= AttachmentTypes.MAX_PER_GUN)
        assertEquals("scope", AttachmentTypes.idOf("SCOPE").let { AttachmentTypes.nameOf(it) })
    }

    @Test
    fun differentGunsDifferentCodes() {
        val a = LoadoutCodec.encode(Loadout(primary = GunSpec("tacz:hk416d")))
        val b = LoadoutCodec.encode(Loadout(primary = GunSpec("tacz:ak47")))
        assertNotEquals(a, b)
    }

    @Test
    fun slotDisplayNames() {
        assertEquals("主武器", Loadout.slotDisplayName(Loadout.SLOT_PRIMARY))
        assertEquals("特殊装备", Loadout.slotDisplayName(Loadout.SLOT_SPECIAL))
    }
}
