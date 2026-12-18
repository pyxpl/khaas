package com.khaas.player

import com.khaas.player.lyrics.*
import com.khaas.player.ui.MAX_EPISODE_BYTES
import com.khaas.player.ui.readAtMost
import com.khaas.player.ui.validRecords
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.util.Random
import java.util.zip.Deflater
import java.util.zip.DeflaterOutputStream

class SecurityHardeningTests {
    private val key = intArrayOf(64, 71, 97, 119, 94, 50, 116, 71, 81, 54, 49, 45, 206, 210, 110, 105)

    private fun krc(plain: ByteArray): ByteArray {
        val packed = java.io.ByteArrayOutputStream()
        DeflaterOutputStream(packed, Deflater(9)).use { it.write(plain) }
        val body = packed.toByteArray()
        return "krc1".toByteArray() + ByteArray(body.size) { ((body[it].toInt() and 0xff) xor key[it % key.size]).toByte() }
    }

    @Test fun aNormalKrcStillDecodes() {
        assertEquals("[0,1000]<0,500,0>hi", decodeKrc(krc("[0,1000]<0,500,0>hi".toByteArray())))
    }

    @Test fun aKrcBombIsRefused() {
        val bomb = krc(ByteArray(MAX_KRC_INFLATED + 1))
        assertTrue("the bomb is small on the wire", bomb.size < 64 * 1024)
        assertNull(decodeKrc(bomb))
        assertNotNull(decodeKrc(krc(ByteArray(MAX_KRC_INFLATED) { 'a'.code.toByte() })))
    }

    @Test fun linearTagStripperMatchesTheOldRegex() {
        val old = Regex("<[^>]+>")
        val alphabet = "<<>>ab \n/"
        val r = Random(7)
        repeat(20_000) {
            val s = String(CharArray(r.nextInt(24)) { alphabet[r.nextInt(alphabet.length)] })
            assertEquals(s, s.replace(old, ""), stripAngleTags(s))
        }
    }

    @Test(timeout = 60_000) fun hostileInputsStayFast() {
        assertEquals(1_000_000, stripAngleTags("<".repeat(1_000_000)).length)
        parseLrc("[00:01.00]" + " ".repeat(200_000) + "x")
    }

    @Test fun cacheReadsAreBounded() {
        val data = ByteArray(1000) { it.toByte() }
        assertArrayEquals(data, readAtMost(ByteArrayInputStream(data), 1000))
        assertThrows(java.io.IOException::class.java) { readAtMost(ByteArrayInputStream(data), 999) }
        assertTrue(MAX_EPISODE_BYTES >= 32 * 1024 * 1024)
    }

    @Test fun unknownDrawCommandsAreRefused() {
        val frame = ByteArray(52)
        frame[0] = 1; frame[26] = 6
        assertTrue(validRecords(frame, 0, 52))
        frame[26] = 7
        assertFalse(validRecords(frame, 0, 52))
    }
}
