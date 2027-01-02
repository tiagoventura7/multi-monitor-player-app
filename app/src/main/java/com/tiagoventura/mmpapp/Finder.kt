package com.tiagoventura.mmpapp

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/** Um computador com a interface web do player ligada. */
class Pc(val ip: String, val port: Int, @Volatile var lan: Finder.Lan?) {
    @Volatile var host = ""            // nome .local, sem o ".local"
    @Volatile var name = ""            // nome do computador, quando ele o diz
    @Volatile var release = ""
    @Volatile var outputs = -1
    @Volatile var needsKey = false
    @Volatile var ips: List<String> = emptyList()
    @Volatile var misses = 0
    val id get() = "$ip:$port"
    val title get() = name.ifEmpty { if (host.isEmpty()) ip else "$host.local" }
}

/**
 * Procura os computadores de três maneiras ao mesmo tempo: o anúncio mDNS do player, os endereços onde já foi
 * encontrado, e um varrimento da rede local (para quando o mDNS não passa no Wi-Fi ou no Windows).
 * Os métodos públicos e os avisos correm na thread principal.
 */
class Finder(ctx: Context, private val changed: () -> Unit) {
    /** Uma rede local do telemóvel. [net] é nulo nas que o Android não expõe (hotspot do telemóvel, cabo USB). */
    class Lan(val ip: String, val prefix: Int, val net: Network?)

    private val c = ctx.applicationContext
    private val cm = c.getSystemService(ConnectivityManager::class.java)
    private val nsd: NsdManager? = c.getSystemService(NsdManager::class.java)
    private val prefs = c.getSharedPreferences("mmp", Context.MODE_PRIVATE)
    private val ui = Handler(Looper.getMainLooper())
    private val pool = Executors.newFixedThreadPool(96) { r -> Thread(r, "scan").apply { isDaemon = true } }
    private val side = Executors.newCachedThreadPool { r -> Thread(r, "probe").apply { isDaemon = true } }
    private val nets = ConcurrentHashMap<Network, LinkProperties>()
    private val busy = ConcurrentHashMap.newKeySet<String>()
    private val found = LinkedHashMap<String, Pc>()
    private val lock: WifiManager.MulticastLock? = c.getSystemService(WifiManager::class.java)?.createMulticastLock("mmp")?.apply { setReferenceCounted(false) }

    var running = false; private set
    var sweeping = false; private set
    var lans: List<Lan> = emptyList(); private set
    private var sweepNo = 0

    val pcs: List<Pc> get() = found.values.sortedWith(compareBy({ it.title.lowercase() }, { Proto.toInt(it.ip)?.toUInt() ?: 0u }))

    fun key(pc: Pc) = prefs.getString("key ${pc.id}", "") ?: ""
    fun setKey(id: String, k: String) = prefs.edit().putString("key $id", k).apply()
    private fun saved() = prefs.getStringSet("seen", emptySet())!!.toSet()
    private fun save(id: String) { val s = saved(); if (id !in s) prefs.edit().putStringSet("seen", (s + id).toList().takeLast(24).toSet()).apply() }

    // ---- redes

    private val watch = object : ConnectivityManager.NetworkCallback() {
        override fun onLinkPropertiesChanged(n: Network, lp: LinkProperties) { val old = nets.put(n, lp); if (old?.linkAddresses != lp.linkAddresses) ui.post { netChanged() } }
        override fun onLost(n: Network) { nets.remove(n); ui.post { netChanged() } }
    }
    private fun netChanged() { if (running) { ui.removeCallbacks(sweepTask); sweepTask.run() } }

    private fun readLans(): List<Lan> {
        val out = ArrayList<Lan>()
        fun ok(a: InetAddress) = a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress
        for ((n, lp) in nets) for (a in lp.linkAddresses) if (ok(a.address)) out += Lan(a.address.hostAddress!!, a.prefixLength, n)
        // Dados móveis e VPN ficam de fora: não são a rede local.
        @Suppress("DEPRECATION")
        val skip = cm.allNetworks.mapNotNull { n ->
            val k = cm.getNetworkCapabilities(n) ?: return@mapNotNull null
            if (k.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) || k.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) cm.getLinkProperties(n)?.interfaceName else null
        }
        runCatching {
            for (i in NetworkInterface.getNetworkInterfaces()) {
                if (!i.isUp || i.isLoopback || i.isPointToPoint || i.name in skip || Regex("^(rmnet|ccmni|pdp|tun|ppp|clat|v4-|dummy|wwan|seth|r_rmnet)").containsMatchIn(i.name)) continue
                for (a in i.interfaceAddresses) { val h = a.address; if (ok(h) && h.isSiteLocalAddress && out.none { it.ip == h.hostAddress }) out += Lan(h.hostAddress!!, a.networkPrefixLength.toInt(), null) }
            }
        }
        return out
    }
    private fun lanOf(ip: String) = lans.firstOrNull { Proto.inside(ip, it.ip, it.prefix) } ?: lans.firstOrNull { it.net != null }

    // ---- ciclo

    fun start() {
        if (running) return
        running = true
        // Sem exigir Internet: em espetáculos a rede do Wi-Fi muitas vezes não a tem.
        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET).build()
        nets.clear(); runCatching { cm.registerNetworkCallback(req, watch) }
        runCatching { lock?.acquire() }
        startNsd()
        // Um instante para o Android dizer que redes há; se não disser nada, procura na mesma.
        ui.postDelayed(sweepTask, 400); ui.postDelayed(checkTask, 5000)
    }

    fun stop() {
        if (!running) return
        running = false; sweeping = false; sweepNo++
        ui.removeCallbacks(sweepTask); ui.removeCallbacks(checkTask); ui.removeCallbacks(nsdRetry)
        runCatching { cm.unregisterNetworkCallback(watch) }
        runCatching { nsd?.stopServiceDiscovery(browse) }
        runCatching { lock?.release() }
    }

    fun close() { stop(); pool.shutdownNow(); side.shutdownNow() }

    fun again() { if (running) { ui.removeCallbacks(sweepTask); sweepTask.run() } }

    private val sweepTask = object : Runnable { override fun run() { sweep(); ui.postDelayed(this, 20_000) } }

    /** De 5 em 5 segundos confirma os que estão na lista; ao fim de duas falhas seguidas, saem. */
    private val checkTask = object : Runnable {
        override fun run() {
            for (pc in found.values.toList()) background {
                val ok = get(pc.ip, pc.port, pc.lan, "/favicon.ico", 1500, 4096) != null
                ui.post {
                    if (ok) pc.misses = 0
                    else if (running && ++pc.misses >= 2 && found[pc.id] === pc) { found.remove(pc.id); known.remove(pc.id); seenUrls.remove(pc.id); changed() }
                }
            }
            ui.postDelayed(this, 5000)
        }
    }

    private fun sweep() {
        lans = readLans(); val no = ++sweepNo
        for (s in saved()) s.split(':').let { if (it.size == 2) probe(it[0], it[1].toInt()) }
        val jobs = lans.flatMap { l -> Proto.hosts(l.ip, l.prefix).map { it to l } }.distinctBy { it.first }
        sweeping = jobs.isNotEmpty(); changed()
        val left = AtomicInteger(jobs.size); val list = lans
        for ((ip, lan) in jobs) pool.execute {
            if (no == sweepNo) runCatching { look(ip, Proto.PORT, lan, 700) }
            if (left.decrementAndGet() == 0) ui.post { if (no == sweepNo) { sweeping = false; Log.i("MMP", "varrimento de ${jobs.size} endereços em ${list.size} rede(s)"); changed() } }
        }
    }

    // ---- mDNS

    private val nsdRetry = Runnable { if (running) startNsd() }
    private fun newBrowse() = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(t: String) {}
        override fun onDiscoveryStopped(t: String) {}
        override fun onStartDiscoveryFailed(t: String, e: Int) { Log.w("MMP", "mDNS $e"); ui.postDelayed(nsdRetry, 5000) }
        override fun onStopDiscoveryFailed(t: String, e: Int) {}
        override fun onServiceLost(i: NsdServiceInfo) {}
        override fun onServiceFound(i: NsdServiceInfo) { if (Proto.announced(i.serviceName ?: "")) ui.post { queue += i; resolveNext() } }
    }
    private var browse = newBrowse()
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false

    private fun startNsd() {
        runCatching { nsd?.stopServiceDiscovery(browse) }
        browse = newBrowse()                      // cada procura precisa de um objeto novo
        runCatching { nsd?.discoverServices("_http._tcp", NsdManager.PROTOCOL_DNS_SD, browse) }.onFailure { Log.w("MMP", "mDNS", it) }
    }

    /** Um de cada vez: os Androids mais antigos recusam dois pedidos em simultâneo. */
    @Suppress("DEPRECATION")
    private fun resolveNext() {
        if (resolving) return
        val i = queue.removeFirstOrNull() ?: return
        resolving = true
        val done = Runnable { resolving = false; resolveNext() }
        val r = object : NsdManager.ResolveListener {
            override fun onResolveFailed(s: NsdServiceInfo, e: Int) { Log.w("MMP", "mDNS: ${s.serviceName} sem resposta ($e)"); ui.post(done) }
            override fun onServiceResolved(s: NsdServiceInfo) {
                val a = if (Build.VERSION.SDK_INT >= 34) s.hostAddresses else listOfNotNull(s.host)
                ui.post {
                    val ips = a.filter { it is Inet4Address && !it.isLoopbackAddress }.map { it.hostAddress!! }; val name = Proto.announcedHost(s.serviceName ?: i.serviceName)
                    for (x in ips) {
                        // O Windows e o player anunciam cada um o seu: fica o que trouxer mais endereços.
                        if (ips.size >= (hints["$x:${s.port}"]?.second?.size ?: 0)) hints["$x:${s.port}"] = name to ips
                        probe(x, s.port)
                    }
                    done.run()
                }
            }
        }
        runCatching { nsd!!.resolveService(i, r) }.onFailure { ui.post(done) }
    }

    // ---- confirmar um endereço

    private fun probe(ip: String, port: Int) { val lan = lanOf(ip); if (running && lans.isNotEmpty()) background { runCatching { look(ip, port, lan, 2000) } } }

    /** Endereço escrito à mão. [done] recebe o computador, ou nulo se não respondeu. */
    fun manual(host: String, port: Int, key: String, done: (Pc?) -> Unit) {
        val lan0 = lans.firstOrNull { it.net != null }
        background {
            val ip = runCatching {
                if (Proto.toInt(host) != null) host
                else ((lan0?.net?.getAllByName(host) ?: InetAddress.getAllByName(host)).firstOrNull { it is Inet4Address })?.hostAddress
            }.getOrNull()
            if (ip != null && key.isNotEmpty()) setKey("$ip:$port", key)
            val pc = if (ip == null) null else runCatching { build(ip, port, lanOf(ip), 3000) }.getOrNull()
            ui.post { done(if (pc == null) null else add(pc)) }
        }
    }

    private fun look(ip: String, port: Int, lan: Lan?, timeout: Int) {
        val id = "$ip:$port"
        if (!busy.add(id)) return
        try {
            // Já na lista: basta atualizar, sem voltar a pedir a página.
            known[id]?.let { it.lan = lan; refresh(it); ui.post { join(it); changed() }; return }
            val pc = build(ip, port, lan, timeout) ?: return
            ui.post { if (running) add(pc) }
        } finally { busy.remove(id) }
    }

    /** Já na lista (mesmo endereço, ou outra placa do mesmo computador)? Então fica o que lá está, atualizado. */
    private fun add(pc: Pc): Pc {
        val old = found[pc.id] ?: found.values.firstOrNull { it.port == pc.port && it.ips.size > 1 && it.ips.toSet() == pc.ips.toSet() }
        val r = if (old != null) old.apply { misses = 0; if (ip == pc.ip) lan = pc.lan; host = pc.host; release = pc.release; outputs = pc.outputs; needsKey = pc.needsKey; ips = pc.ips }
        else { found[pc.id] = pc; known[pc.id] = pc; save(pc.id); Log.i("MMP", "encontrado ${pc.id}"); background { val n = nameOf(pc.ip, pc.lan); if (n.isNotEmpty()) ui.post { pc.name = n; changed() } }; pc }
        changed(); return r
    }

    /** O anúncio pode chegar depois de o varrimento ter encontrado as duas placas do mesmo computador: fica só uma. */
    private fun join(pc: Pc) {
        if (pc.ips.size < 2 || found[pc.id] !== pc) return
        for (o in found.values.toList()) if (o !== pc && o.port == pc.port && o.ips.toSet() == pc.ips.toSet()) { found.remove(o.id); known.remove(o.id) }
    }

    private fun build(ip: String, port: Int, lan: Lan?, timeout: Int): Pc? {
        if (!Proto.isPlayer(get(ip, port, lan, "/", timeout, 300_000))) return null
        return Pc(ip, port, lan).also { refresh(it) }
    }

    /** Versão, outputs, nome .local e se a chave guardada serve. Chamar fora da thread principal. */
    fun refresh(pc: Pc) {
        hints[pc.id]?.let { pc.host = it.first; pc.ips = it.second }
        // Players recentes: a página inicial («Basic Settings») abre sem password. Só as «Advanced Settings» a pedem, e é a própria
        // página que o faz. A app não a pede, não a guarda e não a envia.
        val b = get(pc.ip, pc.port, pc.lan, "/basic/state", 3000, 4_000_000) ?: return
        val outs = Proto.basicOutputs(b)
        if (outs != null) {
            pc.needsKey = false; pc.outputs = outs; pc.release = ""
            if (key(pc).isNotEmpty()) prefs.edit().remove("key ${pc.id}").apply()
            return
        }
        // Players anteriores: uma só página, com uma chave opcional para tudo.
        val k = key(pc)
        val a = get(pc.ip, pc.port, pc.lan, "/api/state", 3000, 4_000_000, k)
        pc.needsKey = a?.code == 403
        if (a?.code != 200) return
        Proto.info(a.body)?.let { pc.release = it.release; pc.outputs = it.outputs }
        // A lista de endereços do player não muda enquanto ele corre: pede-se só uma vez por computador.
        val known = seenUrls[pc.id]
        val u = known ?: get(pc.ip, pc.port, pc.lan, "/web/api/state", 5000, 8_000_000, k)?.takeIf { it.code == 200 }?.let { Proto.urls(it.body) }?.also { seenUrls[pc.id] = it }
        if (u != null && u.second.isNotEmpty()) { pc.host = u.first.removeSuffix(".local"); pc.ips = u.second }
    }
    private val known = ConcurrentHashMap<String, Pc>()
    /** O que o anúncio mDNS disse de cada endereço: nome .local e todos os IPs do computador. */
    private val hints = ConcurrentHashMap<String, Pair<String, List<String>>>()
    private val seenUrls = ConcurrentHashMap<String, Pair<String, List<String>>>()

    fun answers(pc: Pc) = Proto.isPlayer(get(pc.ip, pc.port, pc.lan, "/", 2000, 300_000))
    fun background(f: () -> Unit) { runCatching { side.execute(f) } }

    private fun get(ip: String, port: Int, lan: Lan?, path: String, timeout: Int, max: Int, key: String = ""): Proto.Reply? = try {
        Socket().use { s ->
            lan?.net?.bindSocket(s)
            s.connect(InetSocketAddress(ip, port), timeout); s.soTimeout = 3000
            s.getOutputStream().write(Proto.request(path, "$ip:$port", key))
            Proto.read(s.getInputStream(), max)
        }
    } catch (e: Exception) { null }

    /** Nome do computador: o do Windows (NetBIOS) ou o que o router conhece. */
    private fun nameOf(ip: String, lan: Lan?): String {
        runCatching {
            DatagramSocket().use { s ->
                lan?.net?.bindSocket(s); s.soTimeout = 1200
                val q = Proto.nbQuery(); s.send(DatagramPacket(q, q.size, InetAddress.getByName(ip), 137))
                val p = DatagramPacket(ByteArray(1500), 1500); s.receive(p)
                Proto.nbName(p.data, p.length)?.let { return it }
            }
        }
        val h = runCatching { (lan?.net?.getByName(ip) ?: InetAddress.getByName(ip)).canonicalHostName }.getOrNull() ?: ip
        return if (h == ip || h.contains(ip.replace('.', '-')) || h == "localhost") "" else h.substringBefore('.')
    }
}
