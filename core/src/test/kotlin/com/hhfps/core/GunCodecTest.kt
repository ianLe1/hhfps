package com.hhfps.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class GunCodecTest {
    @Test
    fun roundTrip() {
        val code = GunCodec.encode(
            "tacz:ak47",
            linkedMapOf("scope" to "tacz:sight_acog", "muzzle" to "tacz:muzzle_suppressor"),
        )
        assertTrue(code.startsWith(GunCodec.PREFIX))
        val decoded = GunCodec.decode(code)
        assertIs<GunCodec.Result>(decoded)
        assertEquals("tacz:ak47", decoded.gunId)
        assertEquals(mapOf("scope" to "tacz:sight_acog", "muzzle" to "tacz:muzzle_suppressor"), decoded.attachments)
    }

    @Test
    fun deterministicOrdering() {
        val a = GunCodec.encode("tacz:m4a1", linkedMapOf("scope" to "x:1", "grip" to "x:2"))
        val b = GunCodec.encode("tacz:m4a1", linkedMapOf("grip" to "x:2", "scope" to "x:1"))
        assertEquals(a, b)
    }

    @Test
    fun tamperedCodeRejected() {
        val code = GunCodec.encode("tacz:m4a1", mapOf("scope" to "x:1"))
        val tampered = code.dropLast(1) + if (code.last() == 'A') 'B' else 'A'
        val decoded = GunCodec.decode(tampered)
        assertIs<GunCodec.Failure>(decoded)
    }

    @Test
    fun badInputsRejected() {
        assertIs<GunCodec.Failure>(GunCodec.decode("XXG1.abc"))
        assertIs<GunCodec.Failure>(GunCodec.decode("HHG1.@@@"))
        assertIs<GunCodec.Failure>(GunCodec.decode("HHG1." + "A".repeat(GunCodec.MAX_CODE_LEN)))
        assertIs<GunCodec.Failure>(GunCodec.decode("HHG1"))
    }

    @Test
    fun unknownVersionRejected() {
        val code = GunCodec.encode("tacz:m4a1", mapOf("scope" to "x:1"))
        val raw = java.util.Base64.getUrlDecoder().decode(code.substring(GunCodec.PREFIX.length)).copyOf()
        raw[0] = 99 // version byte corrupted (crc will also mismatch, either way must fail)
        val bad = GunCodec.PREFIX + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
        assertIs<GunCodec.Failure>(GunCodec.decode(bad))
    }
}
