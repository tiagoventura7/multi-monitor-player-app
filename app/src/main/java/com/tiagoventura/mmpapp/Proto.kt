package com.tiagoventura.mmpapp

import org.json.JSONObject
import java.io.InputStream

/** O que não depende do Android: contas de endereços, HTTP mínimo e leitura das respostas do player. */
object Proto {
    const val PORT = 8080
    const val APP = "Multi-Monitor Player"

    class Reply(val code: Int, val body: String)
    class Info(val release: String, val outputs: Int)

    fun toInt(ip: String): Int? {
        val p = ip.split('.'); if (p.size != 4) return null
        var v = 0
        for (s in p) { val n = s.toIntOrNull() ?: return null; if (n !in 0..255) return null; v = (v shl 8) or n }
        return v
    }
    fun toIp(v: Int) = "${v ushr 24}.${(v ushr 16) and 255}.${(v ushr 8) and 255}.${v and 255}"
    fun mask(prefix: Int) = if (prefix <= 0) 0 else -1 shl (32 - prefix)
    fun inside(ip: String, lan: String, prefix: Int): Boolean {
        val a = toInt(ip) ?: return false; val b = toInt(lan) ?: return false
        return (a and mask(prefix)) == (b and mask(prefix))
    }
    fun cidr(ip: String, prefix: Int) = "${toIp((toInt(ip) ?: 0) and mask(prefix))}/$prefix"

    /** Os endereços a percorrer. Redes muito grandes ficam pelos 1022 endereços à volta do telemóvel. */
    fun hosts(ip: String, prefix: Int): List<String> {
        val me = toInt(ip) ?: return emptyList()
        if (prefix > 30) return emptyList()
        val m = mask(maxOf(prefix, 22)); val base = me and m; val last = base or m.inv()
        // Primeiro os mais próximos do telemóvel, que é onde o computador costuma estar.
        return (base + 1 until last).filter { it != me }.sortedBy { Math.abs(it - me) }.map(::toIp)
    }

    /** "192.168.1.5", "mmp.local:8081" ou "http://192.168.1.5:8080/?key=x" -> (anfitrião, porta, chave). */
    fun address(text: String): Triple<String, Int, String>? {
        val m = Regex("^(?:http://)?([A-Za-z0-9._-]+)(?::(\\d{1,5}))?(?:/[^?#]*)?(?:\\?([^#]*))?(?:#.*)?$", RegexOption.IGNORE_CASE).find(text.trim()) ?: return null
        val port = m.groupValues[2].ifEmpty { "$PORT" }.toInt(); if (port !in 1..65535) return null
        val key = m.groupValues[3].split('&').firstOrNull { it.startsWith("key=") }?.substring(4)?.let { runCatching { java.net.URLDecoder.decode(it, "UTF-8") }.getOrNull() } ?: ""
        return Triple(m.groupValues[1], port, key)
    }

    fun request(path: String, host: String, key: String = ""): ByteArray {
        val k = key.filter { it.code in 32..255 }
        return ("GET $path HTTP/1.1\r\nHost: $host\r\nUser-Agent: MMP-App\r\nConnection: close\r\n" + (if (k.isEmpty()) "" else "X-Api-Key: $k\r\n") + "\r\n").toByteArray(Charsets.ISO_8859_1)
    }

    /** Lê a resposta até ao fim ou até [max] bytes. */
    fun read(i: InputStream, max: Int): Reply? {
        val out = java.io.ByteArrayOutputStream(); val b = ByteArray(8192); var total = -1
        while (out.size() < max) {
            val n = i.read(b); if (n < 0) break
            out.write(b, 0, n)
            if (total < 0) {
                val s = out.toString("ISO-8859-1"); val e = s.indexOf("\r\n\r\n")
                if (!"HTTP/".startsWith(s.take(5))) return null
                if (e >= 0) total = Regex("(?im)^content-length:\\s*(\\d{1,9})").find(s.substring(0, e))?.let { e + 4 + it.groupValues[1].toInt() } ?: Int.MAX_VALUE
            }
            if (total in 0..out.size()) break
        }
        val all = out.toByteArray(); val s = String(all, Charsets.ISO_8859_1)
        val e = s.indexOf("\r\n\r\n"); if (e < 0) return null
        val code = Regex("^HTTP/1\\.\\d (\\d{3})").find(s)?.groupValues?.get(1)?.toInt() ?: return null
        return Reply(code, String(all, e + 4, all.size - e - 4, Charsets.UTF_8))
    }

    const val TITLE = "<title>$APP"
    fun isPlayer(r: Reply?) = r != null && r.code == 200 && r.body.contains(TITLE)

    fun info(json: String): Info? = runCatching {
        val o = JSONObject(json)
        Info(o.optString("release"), o.optJSONArray("outputs")?.length() ?: 0)
    }.getOrNull()

    /** /basic/state: a página inicial sem password dos players recentes. Nulo se a resposta não for dessas. */
    fun basicOutputs(r: Reply?): Int? = if (r?.code != 200) null else runCatching { JSONObject(r.body).getJSONArray("outs").length() }.getOrNull()

    /** O nome .local que vem dentro do anúncio mDNS: "Multi-Monitor Player regie (2)" -> "regie". */
    fun announcedHost(service: String) = mdnsName(service).removePrefix(APP).removePrefix("MMP ").trim().replace(Regex(" \\(\\d+\\)$"), "")

    /** Nome .local e todos os IPs que o próprio player anuncia: servem para não repetir um computador com duas placas. */
    fun urls(json: String): Pair<String, List<String>> = runCatching {
        val a = JSONObject(json).optJSONArray("urls") ?: return@runCatching "" to emptyList<String>()
        val h = (0 until a.length()).mapNotNull { address(a.getString(it))?.first }
        (h.firstOrNull { toInt(it) == null } ?: "") to h.filter { toInt(it) != null }
    }.getOrDefault("" to emptyList())

    /** Alguns Androids entregam os nomes mDNS com os espaços escritos como "\032". */
    fun mdnsName(s: String) = Regex("\\\\(\\d{3})").replace(s) { it.groupValues[1].toInt().toChar().toString() }
    fun announced(service: String) = mdnsName(service).let { it.startsWith(APP) || it.startsWith("MMP ") }

    /** Pergunta NetBIOS "quem és?", a que os computadores Windows respondem com o seu nome. */
    fun nbQuery() = byteArrayOf(0x4d, 0x4d, 0, 0, 0, 1, 0, 0, 0, 0, 0, 0, 0x20) + "CKAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA".toByteArray() + byteArrayOf(0, 0, 0x21, 0, 1)
    fun nbName(b: ByteArray, len: Int): String? {
        if (len < 57) return null
        val n = b[56].toInt() and 255
        for (k in 0 until n) {
            val o = 57 + k * 18; if (o + 18 > len) return null
            val group = b[o + 16].toInt() and 0x80 != 0
            if (b[o + 15].toInt() == 0 && !group) return String(b, o, 15, Charsets.ISO_8859_1).trim().filter { it.code >= 32 }.ifEmpty { null }
        }
        return null
    }
}
