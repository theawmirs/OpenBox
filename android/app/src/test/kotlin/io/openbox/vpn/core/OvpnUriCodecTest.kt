package io.openbox.vpn.core

import com.google.gson.JsonParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OvpnUriCodecTest {

    @Test
    fun decodesGoGeneratedInteropVectorByteForByte() {
        val stream = javaClass.classLoader!!.getResourceAsStream("interop_vector.json")
            ?: error("Missing interop_vector.json test resource")
        val vec = JsonParser.parseString(stream.bufferedReader().readText()).asJsonObject

        val uri = vec.get("uri").asString
        val decoded = OvpnUriCodec.decode(uri)

        assertEquals(vec.get("name").asString, decoded.name)
        assertEquals(vec.get("group").asString, decoded.group)
        assertEquals(vec.get("username").asString, decoded.username)
        assertEquals(vec.get("password").asString, decoded.password)
        assertEquals(vec.get("ca").asString, decoded.ca)
        assertEquals(vec.get("cert").asString, decoded.cert)
        assertEquals(vec.get("key").asString, decoded.key)
        assertEquals(vec.get("tls_crypt").asString, decoded.tlsCrypt)
        assertEquals(2, decoded.remotes.size)
        assertEquals("tcp", decoded.remotes[1].proto)
        assertEquals(443, decoded.remotes[1].port)
        assertEquals(1400, decoded.mssFix)

        // Re-encode in Kotlin and decode again
        val reEncoded = OvpnUriCodec.encode(decoded)
        assertTrue(reEncoded.startsWith("ovpn://v1/"))
        val roundTripped = OvpnUriCodec.decode(reEncoded)
        assertEquals(decoded.name, roundTripped.name)
        assertEquals(decoded.ca, roundTripped.ca)
        assertEquals(decoded.key, roundTripped.key)
        assertEquals(decoded.tlsCrypt, roundTripped.tlsCrypt)
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsNonOvpnScheme() {
        OvpnUriCodec.decode("vless://example")
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsCorruptedPayload() {
        OvpnUriCodec.decode("ovpn://v1/!!!not-base64!!!")
    }
}
