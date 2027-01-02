package com.tiagoventura.mmpapp

import org.junit.Assert.*
import org.junit.Test

class ProtoTest {
    @Test fun enderecosDaRede() {
        val h = Proto.hosts("192.168.1.20", 24)
        assertEquals(253, h.size); assertFalse("192.168.1.20" in h); assertTrue("192.168.1.1" in h && "192.168.1.254" in h); assertFalse("192.168.1.255" in h)
        assertEquals(1021, Proto.hosts("10.4.5.6", 8).size); assertTrue(Proto.hosts("10.4.5.6", 8).all { it.startsWith("10.4.") })
        assertEquals(0, Proto.hosts("10.0.0.1", 32).size); assertEquals("172.16.4.0/22", Proto.cidr("172.16.5.9", 22))
        assertTrue(Proto.inside("192.168.1.9", "192.168.1.200", 24)); assertFalse(Proto.inside("192.168.2.9", "192.168.1.200", 24))
        assertNull(Proto.toInt("192.168.1.256")); assertEquals("223.255.0.1", Proto.toIp(Proto.toInt("223.255.0.1")!!))
    }
    @Test fun enderecoEscrito() {
        assertEquals(Triple("192.168.1.5", 8080, ""), Proto.address(" 192.168.1.5 "))
        assertEquals(Triple("mmp.local", 8081, ""), Proto.address("mmp.local:8081"))
        assertEquals(Triple("192.168.1.5", 8080, "a b"), Proto.address("http://192.168.1.5:8080/?key=a%20b"))
        assertNull(Proto.address("")); assertNull(Proto.address("a:99999")); assertNull(Proto.address("javascript:alert(1)"))
    }
    private fun read(s: String) = Proto.read(s.toByteArray().inputStream(), 100_000)
    @Test fun respostas() {
        assertTrue(Proto.isPlayer(read("HTTP/1.1 200 OK\r\nContent-Length: 39\r\n\r\n<title>Multi-Monitor Player</title>olá!")))
        assertFalse(Proto.isPlayer(read("HTTP/1.1 200 OK\r\n\r\n<title>Impressora</title>"))); assertFalse(Proto.isPlayer(null))
        assertNull(read("SSH-2.0-OpenSSH")); assertNull(read("")); assertEquals(204, read("HTTP/1.1 204 No Content\r\nContent-Length: 0\r\n\r\n")!!.code)
    }
    @Test fun estado() {
        val i = Proto.info("""{"release":"Beta V0.121","outputs":[{},{}]}""")!!
        assertEquals("Beta V0.121", i.release); assertEquals(2, i.outputs); assertNull(Proto.info("x"))
        val u = Proto.urls("""{"urls":["http://mmp.local:8080/","http://192.168.1.5:8080/","http://10.0.0.5:8080/"]}""")
        assertEquals("mmp.local", u.first); assertEquals(listOf("192.168.1.5", "10.0.0.5"), u.second); assertEquals("", Proto.urls("{}").first)
    }
    @Test fun basicSettings() {
        assertEquals(2, Proto.basicOutputs(Proto.Reply(200, """{"items":[],"outs":[{},{}],"sig":"x"}""")))
        assertNull(Proto.basicOutputs(Proto.Reply(403, """{"ok":false,"error":"key"}"""))); assertNull(Proto.basicOutputs(Proto.Reply(200, "{}"))); assertNull(Proto.basicOutputs(null))
        assertEquals("regie", Proto.announcedHost("Multi-Monitor\\032Player\\032regie (2)")); assertEquals("mmp", Proto.announcedHost("MMP mmp"))
    }
    @Test fun nomes() {
        assertTrue(Proto.announced("Multi-Monitor\\032Player\\032mmp")); assertTrue(Proto.announced("MMP regie (2)")); assertFalse(Proto.announced("Impressora"))
        val q = Proto.nbQuery(); assertEquals(50, q.size)
        val b = ByteArray(56) + byteArrayOf(2) + "WORKGROUP      ".toByteArray() + byteArrayOf(0, 0x84.toByte(), 0) + "REGIE-PC       ".toByteArray() + byteArrayOf(0, 4, 0)
        assertEquals("REGIE-PC", Proto.nbName(b, b.size)); assertNull(Proto.nbName(b, 60)); assertNull(Proto.nbName(ByteArray(10), 10))
    }
}
