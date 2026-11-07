package com.atube

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.util.zip.ZipFile
import java.net.InetSocketAddress
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLServerSocket
import javax.net.ssl.SSLSocket
import javax.net.ssl.X509ExtendedKeyManager
import javax.net.ssl.X509ExtendedTrustManager
import javax.security.auth.x500.X500Principal
import kotlin.concurrent.thread

/*
 * Sync between your own devices (the phone and the 12.3-inch monitor), with no cloud: on the same network (Wi-Fi or
 * the phone's hotspot) they share watch history and resume points, the subscriptions and playlists kept on the phone,
 * groups, feed rules, bells and reminders, and each one's watch time; and one can send a video to the other.
 *
 * Trust: each device has its own EC key in AndroidKeyStore (never exportable, never in a backup). Connections are
 * TLS 1.3 with both sides' certificates checked against the paired fingerprints, so nothing on the network reaches
 * the app's code without the key of a device the user paired. Pairing compares a 6-digit code on both screens; the
 * second device commits to its nonce first, so a man in the middle can't try certificates until the codes match.
 * ponytail: a connection per exchange rather than one kept open, and only while Atube runs on both (no service).
 */

const val SYNC_PORT = 47812
const val MAX_FRAME = 8 shl 20

fun sha256(vararg parts: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").run { parts.forEach(::update); digest() }
fun hex(b: ByteArray): String = b.joinToString("") { "%02x".format(it) }
fun unhex(s: String): ByteArray = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

/** The 6 digits both screens show while pairing, from both certificates and both nonces (fixed lengths, so no ambiguity). */
fun pairingCode(fpServer: String, fpClient: String, nA: ByteArray, nB: ByteArray): String {
    val d = sha256("atube-pair-v1".toByteArray(), fpServer.toByteArray(), fpClient.toByteArray(), nA, nB)
    val n = ((d[0].toLong() and 0xff) shl 24) or ((d[1].toLong() and 0xff) shl 16) or ((d[2].toLong() and 0xff) shl 8) or (d[3].toLong() and 0xff)
    return "%06d".format(n % 1_000_000)
}

/** The second device's commitment to its nonce, sent before it sees the first one's. */
fun commitment(n: ByteArray): String = hex(sha256(n))
fun opens(commit: String, n: ByteArray): Boolean = MessageDigest.isEqual(commitment(n).toByteArray(), commit.toByteArray())

/** Only a real YouTube id becomes a link: what another device sends is data, never an address. */
fun validVideoId(id: String?) = id != null && Regex("^[A-Za-z0-9_-]{11}$").matches(id)

/** ponytail: Atube is about 100 MB; a bigger "update" isn't one. */
const val MAX_APK = 256L shl 20

/** Whether an update a paired device offers (`h`: its size, versionCode and ABI) can be installed here: null if so, else why not. */
fun apkOk(h: JsonNode, abis: List<String>, myVersionCode: Int): String? {
    val size = h.path("size").asLong()
    val abi = h.path("abi").asText()
    return when {
        h.path("versionCode").asInt() <= myVersionCode -> "That's not newer"
        abi !in abis -> "Built for $abi, not this device"
        size <= 0 || size > MAX_APK -> "Bad size"
        else -> null
    }
}

/** A remote control's message from a paired phone: a player action (seek by `ms`) or a search. */
data class Remote(val a: String, val ms: Long = 0, val q: String = "")

private val REMOTE_ACTIONS = setOf("playPause", "play", "pause", "next", "prev", "seek")

fun remoteMessage(r: Remote): ObjectNode =
    if (r.a == "search") syncJson.createObjectNode().put("t", "search").put("q", r.q)
    else syncJson.createObjectNode().put("t", "ctl").put("a", r.a).put("ms", r.ms)

/** The remote message in `m`, or null for anything else (unknown actions, seeks over 10 minutes, blank or long searches). */
fun parseRemote(m: JsonNode): Remote? = when (m.path("t").asText()) {
    "search" -> m.path("q").asText().trim().takeIf { it.isNotEmpty() && it.length <= 200 }?.let { Remote("search", q = it) }
    "ctl" -> Remote(m.path("a").asText(), m.path("ms").asLong()).takeIf { it.a in REMOTE_ACTIONS && kotlin.math.abs(it.ms) <= 600_000 }
    else -> null
}

/** One message: its length, then JSON; at most 8 MB, the larger is refused before it's read. */
fun writeFrame(out: DataOutputStream, n: JsonNode) {
    val b = syncJson.writeValueAsBytes(n)
    if (b.size > MAX_FRAME) throw IOException("Too much to send at once")
    out.writeInt(b.size)
    out.write(b)
    out.flush()
}

fun readFrame(inp: DataInputStream): JsonNode {
    val n = inp.readInt()
    if (n < 0 || n > MAX_FRAME) throw IOException("Refused a message of $n bytes")
    return syncJson.readTree(ByteArray(n).also(inp::readFully))
}

private val syncJson = ObjectMapper()

/**
 * Last writer wins, with deletions: per key, the newest of the two entries and the two tombstones (`gone`, when it
 * was deleted) is kept. The same in either order and when repeated, so two devices end up the same. Equal times
 * pick by content (`tie`), and a deletion wins a tie.
 */
fun <T> lww(
    a: Map<String, T>, b: Map<String, T>, at: (T) -> Long, goneA: Map<String, Long>, goneB: Map<String, Long>, tie: (T) -> String = { it.toString() },
): Pair<Map<String, T>, Map<String, Long>> {
    val out = HashMap<String, T>()
    val gone = HashMap<String, Long>()
    for (k in a.keys + b.keys + goneA.keys + goneB.keys) {
        val best = listOfNotNull(a[k], b[k]).maxWithOrNull(compareBy(at).thenBy(tie))
        val dead = listOfNotNull(goneA[k], goneB[k]).maxOrNull()
        if (best != null && (dead == null || at(best) > dead)) out[k] = best else if (dead != null) gone[k] = dead
    }
    return out to gone
}

/** A section kept whole (groups, feed rules, bells, reminders): when it changed and its JSON. */
data class Section(val at: Long, val data: String)

fun newer(a: Section?, b: Section?): Section? = listOfNotNull(a, b).maxWithOrNull(compareBy<Section> { it.at }.thenBy { it.data })

/**
 * The first sync: a playlist of the same name (any case) on both, under ids the other side doesn't have, becomes one:
 * the smaller id, the videos of both (the smaller id's first), the later time.
 */
fun matchByName(a: List<Playlist>, b: List<Playlist>): Pair<List<Playlist>, List<Playlist>> {
    val aIds = a.mapTo(HashSet()) { it.id }
    val bIds = b.mapTo(HashSet()) { it.id }
    var aa = a
    var bb = b
    for (pa in a) {
        val pb = b.firstOrNull { it.name.equals(pa.name, ignoreCase = true) && it.id !in aIds && pa.id !in bIds } ?: continue
        val (first, second) = if (pa.id < pb.id) pa to pb else pb to pa
        val merged = first.copy(items = (first.items + second.items).distinctBy { it.id }, at = maxOf(pa.at, pb.at), autoClear = pa.autoClear || pb.autoClear)
        aa = aa.map { if (it.id == pa.id) merged else it }
        bb = bb.map { if (it.id == pb.id) merged else it }
    }
    return aa to bb
}

/** Each device's own watch time: per device, the copy that reaches the later day, then the bigger total. */
fun mergeTime(a: Map<String, Map<String, Map<String, Long>>>, b: Map<String, Map<String, Map<String, Long>>>): Map<String, Map<String, Map<String, Long>>> =
    (a.keys + b.keys).associateWith { d ->
        listOfNotNull(a[d], b[d]).maxWith(compareBy<Map<String, Map<String, Long>>>({ it.keys.maxOrNull() ?: "" }, { m -> m.values.sumOf { it[""] ?: 0L } }))
    }

/** A paired device: its certificate's fingerprint, its name, where it was last found, and when it last synced. */
/** A paired device; `ver`, `verName` and `abis`: its Atube and processor, from its last sync (0 = not known yet). */
data class Peer(
    val fp: String, val name: String, val host: String? = null, val port: Int = SYNC_PORT, val synced: Long = 0,
    val ver: Int = 0, val verName: String = "", val abis: String = "",
)

/** Another Atube found on the network (NSD): its name, address, fingerprint's start, and whether it's pairing now. */
data class Found(val name: String, val host: String, val port: Int, val fp: String, val pairing: Boolean)

/** A pairing waiting for "Codes match" on this screen. */
data class Pending(val fp: String, val name: String, val code: String, val host: String?, val port: Int)

object Sync {
    private const val ALIAS = "atube-sync"
    private const val TYPE = "_atube._tcp"

    val peers = mutableStateListOf<Peer>()
    val found = mutableStateListOf<Found>()
    /** Per peer fingerprint: "Synced 14:02", "Not found"… for Settings. */
    val status = androidx.compose.runtime.mutableStateMapOf<String, String>()
    var pairingUntil by mutableStateOf(0L); private set
    val pairing get() = System.currentTimeMillis() < pairingUntil
    var pending by mutableStateOf<Pending?>(null); private set
    var pairError by mutableStateOf<String?>(null); private set

    /** A Google sign-in sent from a paired device, waiting for "Use it" here. Memory only. */
    data class Offer(val from: String, val cookies: List<String>)
    var offered by mutableStateOf<Offer?>(null)
    private var fails = 0
    private var failedAt = 0L

    private lateinit var app: Context
    private var file: File? = null
    private var server: SSLServerSocket? = null
    private var port = SYNC_PORT
    private var nsd: NsdManager? = null
    private var registered: NsdManager.RegistrationListener? = null
    private var discovering: NsdManager.DiscoveryListener? = null
    private var later: Job? = null
    /** While a merge is applied: its own saves aren't changes to sync back. */
    private var merging = false

    // ---- identity ----

    private val keys: KeyStore by lazy { KeyStore.getInstance("AndroidKeyStore").apply { load(null) } }

    @Synchronized private fun ensureKey() {
        if (keys.containsAlias(ALIAS)) return
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
            initialize(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY)
                    .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                    .setDigests(KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_NONE)
                    .setCertificateSubject(X500Principal("CN=Atube"))
                    .setCertificateNotBefore(Date(0)).setCertificateNotAfter(Date(4_102_444_800_000L)) // 2100
                    .build(),
            )
        }.generateKeyPair()
    }

    private val cert: X509Certificate get() = ensureKey().let { keys.getCertificate(ALIAS) as X509Certificate }
    private val key: PrivateKey get() = ensureKey().let { keys.getKey(ALIAS, null) as PrivateKey }
    val fingerprint: String by lazy { hex(sha256(cert.encoded)) }

    private object KeyManager : X509ExtendedKeyManager() {
        override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
        override fun chooseEngineClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
        override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
        override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
        override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
        override fun getCertificateChain(alias: String?) = arrayOf(cert)
        override fun getPrivateKey(alias: String?) = key
    }

    /** Only paired devices get through; while pairing (2 minutes, started on this screen), any device, which the code then checks. */
    private object TrustManager : X509ExtendedTrustManager() {
        private fun check(chain: Array<out X509Certificate>?) {
            val fp = chain?.firstOrNull()?.let { hex(sha256(it.encoded)) } ?: throw CertificateException("No certificate")
            if (peers.none { it.fp == fp } && !pairing) throw CertificateException("Not a paired device")
        }
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) = check(chain)
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = check(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, socket: Socket?) = check(chain)
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = check(chain)
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?, engine: SSLEngine?) = check(chain)
        override fun getAcceptedIssuers() = arrayOf<X509Certificate>()
    }

    private val tls: SSLContext by lazy { SSLContext.getInstance("TLSv1.3").apply { init(arrayOf(KeyManager), arrayOf(TrustManager), SecureRandom()) } }

    private fun peerFp(s: SSLSocket) = hex(sha256((s.session.peerCertificates.first() as X509Certificate).encoded))

    // ---- start, stop, storage ----

    fun init(ctx: Context) {
        app = ctx.applicationContext
        file = File(ctx.filesDir, "sync.json")
        runCatching { syncJson.readTree(file) }.getOrNull()?.forEach { p ->
            peers += Peer(
                p.path("fp").asText(), p.path("name").asText(), p.path("host").textValue(), p.path("port").asInt(SYNC_PORT), p.path("synced").asLong(),
                p.path("ver").asInt(), p.path("verName").asText(), p.path("abis").asText(),
            )
        }
        if (App.prefs.sync) start()
    }

    private fun savePeers() {
        val arr = syncJson.createArrayNode()
        peers.forEach {
            arr.addObject().put("fp", it.fp).put("name", it.name).put("host", it.host).put("port", it.port).put("synced", it.synced)
                .put("ver", it.ver).put("verName", it.verName).put("abis", it.abis)
        }
        file?.let { f -> App.scope.launch(disk) { writeAtomically(f, syncJson.writeValueAsString(arr)) } }
    }

    /** Turned on in Settings: Android 17 asks for local-network access first (Settings requests it). */
    fun needsPermission(ctx: Context) = Build.VERSION.SDK_INT >= 37 && ctx.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED

    fun start() {
        if (server != null) return
        App.scope.launch(Dispatchers.IO) {
            runCatching {
                val s = (tls.serverSocketFactory.createServerSocket() as SSLServerSocket).apply {
                    reuseAddress = true
                    runCatching { bind(InetSocketAddress(SYNC_PORT)) }.getOrElse { bind(InetSocketAddress(0)) } // the port taken: any
                    needClientAuth = true
                    enabledProtocols = arrayOf("TLSv1.3")
                }
                server = s
                port = s.localPort
                thread(name = "atube-sync", isDaemon = true) {
                    while (!s.isClosed) {
                        val c = runCatching { s.accept() as SSLSocket }.getOrNull() ?: break
                        App.scope.launch(Dispatchers.IO) { runCatching { serve(c) }.onFailure { Log.i("Atube", "sync: refused a connection (${it.message})") } }
                    }
                }
                withContext(Dispatchers.Main) {
                    advertise()
                    discover()
                }
                delay(5_000)
                syncAll()
            }.onFailure { Log.w("Atube", "sync: no server", it) }
        }
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
        nsd?.let { n -> registered?.let { runCatching { n.unregisterService(it) } }; discovering?.let { runCatching { n.stopServiceDiscovery(it) } } }
        registered = null
        discovering = null
    }

    // ---- discovery ----

    private fun name() = App.prefs.deviceName.ifBlank { Build.MODEL }

    private fun advertise() {
        val n = nsd ?: app.getSystemService(NsdManager::class.java).also { nsd = it } ?: return
        registered?.let { runCatching { n.unregisterService(it) } }
        val info = NsdServiceInfo().apply {
            serviceName = "Atube on ${name()}"
            serviceType = TYPE
            port = this@Sync.port
            setAttribute("fp", fingerprint.take(16))
            if (pairing) setAttribute("pair", "1")
        }
        registered = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) {}
            override fun onRegistrationFailed(info: NsdServiceInfo, code: Int) { Log.w("Atube", "sync: not advertised ($code)") }
            override fun onServiceUnregistered(info: NsdServiceInfo) {}
            override fun onUnregistrationFailed(info: NsdServiceInfo, code: Int) {}
        }
        runCatching { n.registerService(info, NsdManager.PROTOCOL_DNS_SD, registered) }
    }

    /** Looks for other Atubes for 30 s (at start, and while pairing or Settings › Devices & sync is open). */
    fun discover() {
        val n = nsd ?: app.getSystemService(NsdManager::class.java).also { nsd = it } ?: return
        if (discovering != null) return
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(type: String) {}
            override fun onDiscoveryStopped(type: String) {}
            override fun onStartDiscoveryFailed(type: String, code: Int) { discovering = null }
            override fun onStopDiscoveryFailed(type: String, code: Int) {}
            override fun onServiceLost(info: NsdServiceInfo) {}
            @Suppress("DEPRECATION")
            override fun onServiceFound(info: NsdServiceInfo) {
                n.resolveService(info, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, code: Int) {}
                    override fun onServiceResolved(r: NsdServiceInfo) {
                        val fp = r.attributes["fp"]?.let { String(it) } ?: return
                        val host = r.host?.hostAddress ?: return
                        if (fp == fingerprint.take(16)) return // this device
                        val f = Found(r.serviceName.removePrefix("Atube on "), host, r.port, fp, r.attributes["pair"]?.let { String(it) } == "1")
                        App.scope.launch {
                            found.removeAll { it.fp == f.fp }
                            found += f
                        }
                    }
                })
            }
        }
        discovering = l
        runCatching { n.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { discovering = null }
        App.scope.launch {
            delay(30_000)
            discovering?.let { runCatching { n.stopServiceDiscovery(it) } }
            discovering = null
        }
    }

    /** The network's gateway: on the phone's hotspot, that's the phone (and on an emulator, the computer). */
    private fun gateway(): String? = runCatching {
        val cm = app.getSystemService(ConnectivityManager::class.java)
        val routes = cm.getLinkProperties(cm.activeNetwork)?.routes.orEmpty().filter { it.isDefaultRoute && it.gateway != null }
        // IPv4 first; an IPv6 gateway is link-local (fe80::…) and only reachable through its interface
        routes.firstOrNull { it.gateway is java.net.Inet4Address }?.gateway?.hostAddress
            ?: routes.firstOrNull()?.let { r -> "${r.gateway!!.hostAddress}%${r.`interface`}" }
    }.getOrNull()

    /** Where a peer may be: found now, where it was last, the gateway. */
    private fun addresses(p: Peer): List<Pair<String, Int>> = listOfNotNull(
        found.firstOrNull { p.fp.startsWith(it.fp) }?.let { it.host to it.port },
        p.host?.let { it to p.port },
        gateway()?.let { it to SYNC_PORT },
    ).distinct()

    private fun connect(host: String, port: Int): SSLSocket = (tls.socketFactory.createSocket() as SSLSocket).apply {
        connect(InetSocketAddress(host, port), 5_000)
        soTimeout = 15_000
        enabledProtocols = arrayOf("TLSv1.3")
        startHandshake()
    }

    /** A paired peer's connection: the first address that answers with its certificate. */
    private fun reach(p: Peer): Pair<SSLSocket, String>? {
        for ((h, pt) in addresses(p)) {
            val s = runCatching { connect(h, pt) }.getOrNull() ?: continue
            if (peerFp(s) == p.fp) return s to h
            s.close()
        }
        return null
    }

    // ---- what's synced ----

    private fun snapshot(): ObjectNode = syncJson.createObjectNode().apply {
        put("t", "state").put("device", Device.id).put("name", name()).put("now", System.currentTimeMillis())
        put("ver", ver()).put("verName", BuildConfig.VERSION_NAME).put("abis", Build.SUPPORTED_ABIS.joinToString(","))
        putArray("watched").apply { Watched.all().filter { validVideoId(it.id) }.forEach { addObject().putWatch(it) } }
        putObject("gone").apply { Local.gone.forEach { (k, v) -> put(k, v) } }
        putArray("subs").apply { App.subs.list.forEach { addObject().put("id", it.id).put("name", it.name).put("avatar", it.avatar).put("at", App.subs.addedAt[it.id] ?: 0L) } }
        putArray("playlists").apply {
            Local.playlists.forEach { addObject().putPlaylist(it) }
        }
        putObject("sections").apply { Local.sections().forEach { (k, s) -> putObject(k).put("at", s.at).put("data", s.data) } }
        putObject("time").apply { Local.time.forEach { (dev, days) -> putObject(dev).apply { days.forEach { (d, ch) -> putObject(d).apply { ch.forEach { (c, ms) -> put(c, ms) } } } } } }
    }

    /** Merges another device's state into this one's (the rules: lww, matchByName, newer, mergeTime). Main thread. */
    private fun merge(r: JsonNode) {
        merging = true
        try { mergeIn(r) } finally { merging = false }
    }

    private fun mergeIn(r: JsonNode) {
        fun gone(n: JsonNode, prefix: String) = n.path("gone").fields().asSequence().filter { it.key.startsWith(prefix) }.associate { it.key.drop(prefix.length) to it.value.asLong() }
        val mineGone = Local.gone.toMap()
        fun goneMine(prefix: String) = mineGone.filterKeys { it.startsWith(prefix) }.mapKeys { it.key.drop(prefix.length) }
        val allGone = HashMap<String, Long>()
        // watch history and resume points
        val theirs = r.path("watched").map(::watchNode).filter { validVideoId(it.id) }.associateBy { it.id }
        val (w, gw) = lww(Watched.all().filter { validVideoId(it.id) }.associateBy { it.id }, theirs, Watch::at, goneMine("w:"), gone(r, "w:"))
        Watched.replaceVideos(w.values)
        gw.forEach { (k, v) -> allGone["w:$k"] = v }
        // subscriptions kept on the phone
        val subsTheirs = r.path("subs").associate { it.path("id").asText() to (Sub(it.path("id").asText(), it.path("name").asText(), it.path("avatar").textValue()) to it.path("at").asLong()) }
        val subsMine = App.subs.list.associate { it.id to (it to (App.subs.addedAt[it.id] ?: 0L)) }
        val (s, gs) = lww(subsMine, subsTheirs.filterKeys { it.startsWith("UC") }, { it.second }, goneMine("s:"), gone(r, "s:"))
        App.subs.replaceAll(s.values.map { it.first }, s.mapValues { it.value.second })
        gs.forEach { (k, v) -> allGone["s:$k"] = v }
        // playlists on the phone
        val plTheirs = r.path("playlists").map { p -> playlistOf(p).let { it.copy(items = it.items.filter { w -> validVideoId(w.id) }) } }
        val (pa, pb) = matchByName(Local.playlists.toList(), plTheirs)
        val (pl, gp) = lww(pa.associateBy { it.id }, pb.associateBy { it.id }, Playlist::at, goneMine("p:"), gone(r, "p:"))
        Local.setPlaylists(pl.values.sortedBy { it.name.lowercase() })
        gp.forEach { (k, v) -> allGone["p:$k"] = v }
        // the sections kept whole, and watch time
        val sec = r.path("sections").fields().asSequence().associate { it.key to Section(it.value.path("at").asLong(), it.value.path("data").asText()) }
        Local.useSections(Local.sections().keys.associateWith { k -> newer(Local.sections()[k], sec[k])!! })
        val time = r.path("time").fields().asSequence().associate { (dev, days) ->
            dev to days.fields().asSequence().associate { (d, ch) -> d to ch.fields().asSequence().associate { (c, ms) -> c to ms.asLong() } }
        }
        Local.useTime(mergeTime(Local.time, time))
        Local.useGone(allGone)
        Log.i("Atube", "sync: merged ${theirs.size} videos, ${subsTheirs.size} channels, ${plTheirs.size} playlists from ${r.path("name").asText()}") // e2e sync checks this
    }

    // ---- the exchanges ----

    /** A connection to this device: a sync, a video sent here, or pairing. */
    private suspend fun serve(c: SSLSocket) = c.use {
        c.soTimeout = 15_000
        c.startHandshake()
        val fp = peerFp(c)
        val inp = DataInputStream(c.inputStream.buffered())
        val out = DataOutputStream(c.outputStream.buffered())
        val m = readFrame(inp)
        val paired = peers.firstOrNull { it.fp == fp }
        when (m.path("t").asText()) {
            "pair1" -> pairServe(m, inp, out, fp, c.inetAddress.hostAddress)
            "state" -> {
                paired ?: throw IOException("Not paired")
                skew(m.path("now").asLong(), paired.name)
                withContext(Dispatchers.Main) { merge(m) }
                val mine = withContext(Dispatchers.Main) { snapshot() }
                writeFrame(out, mine)
                synced(paired, c.inetAddress.hostAddress, m)
            }
            "play" -> {
                paired ?: throw IOException("Not paired")
                val id = m.path("id").asText().takeIf(::validVideoId) ?: throw IOException("Not a video")
                writeFrame(out, syncJson.createObjectNode().put("t", "ok"))
                withContext(Dispatchers.Main) { played(id, m.path("ms").asLong(), paired.name, m.path("title").asText()) }
            }
            "ctl", "search" -> {
                paired ?: throw IOException("Not paired")
                val r = parseRemote(m) ?: throw IOException("Unknown message")
                val why = when {
                    !Playback.phoneScreen -> "Atube isn't open on ${name()}"
                    r.a != "search" && !Playback.active -> "Nothing is playing on ${name()}"
                    else -> null
                }
                writeFrame(out, why?.let(::err) ?: ok())
                if (why == null) withContext(Dispatchers.Main) { remoteHere(r) }
            }
            "session" -> {
                paired ?: throw IOException("Not paired")
                // ponytail: signing out never travels; nothing is kept until the person here says "Use it"
                val lines = handoffCookies(m.path("cookies").asText()) ?: throw IOException("Not a session")
                if (!Playback.phoneScreen) return@use writeFrame(out, err("Atube isn't open on ${name()}"))
                withContext(Dispatchers.Main) { offered = Offer(paired.name, lines) }
                writeFrame(out, ok())
            }
            "apk" -> {
                paired ?: throw IOException("Not paired")
                val why = if (!Playback.phoneScreen) "Atube isn't open on ${name()}"
                else apkOk(m, Build.SUPPORTED_ABIS.toList(), ver())
                    ?: if (!app.packageManager.canRequestPackageInstalls()) "Allow Atube to install apps on ${name()}, then send it again" else null
                if (why != null) {
                    if (why.startsWith("Allow")) withContext(Dispatchers.Main) {
                        runCatching { app.startActivity(Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${app.packageName}".toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }
                    return@use writeFrame(out, err(why))
                }
                writeFrame(out, ok())
                c.soTimeout = 60_000
                install(inp, m.path("size").asLong(), paired.name)
                writeFrame(out, ok())
            }
            else -> throw IOException("Unknown message")
        }
    }

    private fun ok(): ObjectNode = syncJson.createObjectNode().put("t", "ok")
    private fun err(why: String): ObjectNode = syncJson.createObjectNode().put("t", "err").put("why", why)

    /** The other device said no, and why. */
    class Refused(why: String) : Exception(why)

    /** The other device's answer; a refusal throws with its reason. */
    private fun answer(inp: DataInputStream): JsonNode =
        readFrame(inp).also { if (it.path("t").asText() == "err") throw Refused(it.path("why").asText("It said no")) }

    /** This Atube's versionCode (a debug build can pretend to be old, for the update e2e). */
    fun ver() = if (BuildConfig.DEBUG && App.prefs.oldVersion) 1 else BuildConfig.VERSION_CODE

    /** What an update from here says about itself: size, version and the processor its native code is for. */
    private val apkHead: ObjectNode by lazy {
        val apk = File(app.applicationInfo.sourceDir)
        // the APK's own ABI (a 32-bit build can sit on a 64-bit phone)
        val abi = runCatching { ZipFile(apk).use { z -> z.entries().asSequence().map { it.name }.first { it.startsWith("lib/") }.split('/')[1] } }.getOrElse { Build.SUPPORTED_ABIS[0] }
        syncJson.createObjectNode().put("t", "apk").put("size", apk.length()).put("versionCode", BuildConfig.VERSION_CODE).put("versionName", BuildConfig.VERSION_NAME).put("abi", abi)
    }

    /** Whether this Atube can update the one on `p` (it's older there, and built for its processor). */
    fun canUpdate(p: Peer) = p.ver > 0 && apkOk(apkHead, p.abis.split(','), p.ver) == null

    /** Sends this Atube to `p`; it installs there once the person there confirms. Progress shows as the device's status. */
    fun installOn(p: Peer) {
        status[p.fp] = "Sending Atube ${BuildConfig.VERSION_NAME}…"
        App.scope.launch(Dispatchers.IO) {
            val (s, _) = reach(p) ?: return@launch withContext(Dispatchers.Main) { status[p.fp] = "Not found on this network" }
            runCatching {
                s.use {
                    s.soTimeout = 120_000
                    val out = DataOutputStream(s.outputStream.buffered())
                    val inp = DataInputStream(s.inputStream.buffered())
                    writeFrame(out, apkHead)
                    answer(inp)
                    val apk = File(app.applicationInfo.sourceDir)
                    val buf = ByteArray(64 shl 10)
                    var sent = 0L
                    var shown = -1
                    apk.inputStream().use { f ->
                        while (true) {
                            val n = f.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            sent += n
                            val pct = (sent * 100 / apk.length()).toInt()
                            if (pct != shown) { shown = pct; withContext(Dispatchers.Main) { status[p.fp] = "Sending $pct %" } }
                        }
                    }
                    out.flush()
                    answer(inp)
                }
            }.onSuccess { withContext(Dispatchers.Main) { status[p.fp] = "Sent: confirm the update on ${p.name}" } }
                .onFailure { e -> withContext(Dispatchers.Main) { status[p.fp] = "Couldn't send it: ${message(e)}" } }
        }
    }

    /** Streams `size` bytes of an APK into the system installer, which then asks the person here to confirm (Installed). */
    private fun install(inp: DataInputStream, size: Long, from: String) {
        val pi = app.packageManager.packageInstaller
        val id = pi.createSession(PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply { setSize(size) })
        try {
            pi.openSession(id).use { session ->
                session.openWrite("atube.apk", 0, size).use { o ->
                    val buf = ByteArray(64 shl 10)
                    var left = size
                    while (left > 0) {
                        val n = inp.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                        if (n < 0) throw IOException("The update stopped short")
                        o.write(buf, 0, n)
                        left -= n
                    }
                    session.fsync(o)
                }
                // explicit, so it may be mutable: the installer fills in its answer
                session.commit(PendingIntent.getBroadcast(app, id, Intent(app, Installed::class.java), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT).intentSender)
            }
            Log.i("Atube", "sync: update from $from handed to the installer")
        } catch (e: Exception) {
            pi.abandonSession(id)
            throw e
        }
    }

    /** One message to a paired device; `done` runs here once it said yes. */
    private fun ask(p: Peer, msg: ObjectNode, what: String, done: () -> Unit) {
        App.scope.launch(Dispatchers.IO) {
            val (s, _) = reach(p) ?: return@launch withContext(Dispatchers.Main) { Snack.show("${p.name} isn't on this network") }
            runCatching { s.use { writeFrame(DataOutputStream(s.outputStream.buffered()), msg); answer(DataInputStream(s.inputStream.buffered())) } }
                .onSuccess { withContext(Dispatchers.Main) { done() } }
                .onFailure { e -> withContext(Dispatchers.Main) { Snack.show("Couldn't $what: ${message(e)}") } }
        }
    }

    /** The phone as `p`'s remote: a player action, or a search that opens there. */
    fun remote(p: Peer, r: Remote) =
        ask(p, remoteMessage(r), if (r.a == "search") "search on ${p.name}" else "reach ${p.name}") { if (r.a == "search") Snack.show("Searching on ${p.name}") }

    /** Offers this phone's Google sign-in to `p`; nothing changes there until the person there accepts. */
    fun sendSession(p: Peer) {
        App.scope.launch {
            val cookies = Session.cookieHeader() ?: return@launch Snack.show("Sign in first")
            ask(p, syncJson.createObjectNode().put("t", "session").put("cookies", cookies), "send it") { Snack.show("${p.name} is asking to use it") }
        }
    }

    /** A remote action from a paired phone, done here. */
    private fun remoteHere(r: Remote) {
        Log.i("Atube", "sync: remote ${r.a}")
        val pl = Playback.player
        when (r.a) {
            "search" -> app.startActivity(Intent(app, Main::class.java).setAction(Intent.ACTION_SEARCH).putExtra("q", r.q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            "playPause" -> if (pl.isPlaying) pl.pause() else pl.play()
            "play" -> pl.play()
            "pause" -> pl.pause()
            "next" -> Playback.next()
            "prev" -> Playback.previous()
            "seek" -> pl.seekTo((pl.currentPosition + r.ms).coerceIn(0, pl.duration.coerceAtLeast(0)))
        }
        if (r.a != "search" && !pl.playWhenReady) Playback.controlsShown = true // paused from afar: the screen shows it
    }

    private fun skew(their: Long, name: String) {
        val off = kotlin.math.abs(System.currentTimeMillis() - their)
        if (off > 120_000) App.scope.launch { Snack.show("$name's clock is ${off / 60_000} min off: the newest changes may not win") }
    }

    private suspend fun synced(p: Peer, host: String?, info: JsonNode) = withContext(Dispatchers.Main) {
        val i = peers.indexOfFirst { it.fp == p.fp }
        if (i >= 0) peers[i] = peers[i].copy(
            host = host ?: peers[i].host, synced = System.currentTimeMillis(),
            ver = info.path("ver").asInt(), verName = info.path("verName").asText(), abis = info.path("abis").asText(),
        )
        status[p.fp] = "Synced " + android.text.format.DateFormat.getTimeFormat(app).format(Date())
        savePeers()
    }

    /** With every paired device that can be reached (start, Main coming back, 5 s after a change, Sync now). */
    fun syncAll() {
        if (!App.prefs.sync || Incognito.on) return
        peers.toList().forEach { p ->
            App.scope.launch(Dispatchers.IO) {
                val (s, host) = reach(p) ?: return@launch withContext(Dispatchers.Main) { status[p.fp] = "Not found on this network" }
                runCatching {
                    val back = s.use {
                        val out = DataOutputStream(s.outputStream.buffered())
                        writeFrame(out, withContext(Dispatchers.Main) { snapshot() })
                        readFrame(DataInputStream(s.inputStream.buffered())).also { back ->
                            skew(back.path("now").asLong(), p.name)
                            withContext(Dispatchers.Main) { merge(back) }
                        }
                    }
                    synced(p, host, back)
                }.onFailure { e -> withContext(Dispatchers.Main) { status[p.fp] = "Couldn't sync: ${message(e)}" } }
            }
        }
    }

    /** Something synced changed here: sync in 5 s (more changes meanwhile wait with it). */
    fun changed() {
        if (merging || !::app.isInitialized || !App.prefs.sync || peers.isEmpty()) return
        later?.cancel()
        later = App.scope.launch {
            delay(5_000)
            syncAll()
        }
    }

    /** Sends a video to a paired device, at this moment of it; it opens there (or notifies), and this one pauses. */
    fun playOn(p: Peer, id: String, ms: Long, title: String) {
        App.scope.launch(Dispatchers.IO) {
            val (s, _) = reach(p) ?: return@launch withContext(Dispatchers.Main) { Snack.show("${p.name} isn't on this network") }
            runCatching {
                s.use {
                    writeFrame(DataOutputStream(s.outputStream.buffered()), syncJson.createObjectNode().put("t", "play").put("id", id).put("ms", ms).put("title", title))
                    readFrame(DataInputStream(s.inputStream.buffered()))
                }
            }.onSuccess {
                withContext(Dispatchers.Main) {
                    Playback.player.pause()
                    Snack.show("Playing on ${p.name}", "Undo") { Playback.player.play() }
                }
            }.onFailure { e -> withContext(Dispatchers.Main) { Snack.show("Couldn't send it: ${message(e)}") } }
        }
    }

    /** A video sent from another device: it opens here (Atube on screen), or a notification offers it. */
    private fun played(id: String, ms: Long, from: String, title: String) {
        Log.i("Atube", "sync: play $id from $from")
        val url = withTime("https://www.youtube.com/watch?v=$id", ms / 1000)
        val open = Intent(Intent.ACTION_VIEW, url.toUri(), app, Main::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Playback.phoneScreen) app.startActivity(open)
        else {
            val n = Notification.Builder(app, CHANNEL_NEW)
                .setSmallIcon(R.drawable.ic_play_arrow_fill)
                .setContentTitle(tr("From $from"))
                .setContentText(title.ifBlank { tr("A video") })
                .setContentIntent(PendingIntent.getActivity(app, id.hashCode(), open, PendingIntent.FLAG_IMMUTABLE))
                .setAutoCancel(true)
                .build()
            app.getSystemService(NotificationManager::class.java).notify("play-$id".hashCode(), n)
        }
    }

    /** The paired devices found on this network lately: "Play on …". */
    fun nearby(): List<Peer> = peers.filter { p -> found.any { p.fp.startsWith(it.fp) } || status[p.fp]?.let { it.startsWith("Synced") || it.startsWith("Sen") } == true }

    // ---- pairing ----

    /** Opens this device to pairing for 2 minutes (both devices do it), and looks for the other one. */
    fun startPairing() {
        if (System.currentTimeMillis() - failedAt < 60_000 && fails >= 3) return run { pairError = "Too many tries: wait a minute" }
        pairingUntil = System.currentTimeMillis() + 120_000
        pending = null
        pairError = null
        found.clear()
        if (server == null) start() else advertise()
        discover()
    }

    fun stopPairing() {
        val was = pairingUntil > 0
        pairingUntil = 0
        pending = null
        if (was && server != null) advertise() // without "pair=1" again
    }

    private fun failed(why: String) {
        fails++
        failedAt = System.currentTimeMillis()
        pairError = why
    }

    /** This device starts it, with a device found pairing (or the gateway, for a phone's hotspot). */
    fun pairWith(host: String, port: Int, name: String?) {
        App.scope.launch(Dispatchers.IO) {
            runCatching {
                connect(host, port).use { s ->
                    val fpServer = peerFp(s)
                    val inp = DataInputStream(s.inputStream.buffered())
                    val out = DataOutputStream(s.outputStream.buffered())
                    val nB = ByteArray(32).also(SecureRandom()::nextBytes)
                    writeFrame(out, syncJson.createObjectNode().put("t", "pair1").put("commit", commitment(nB)).put("name", name()))
                    val two = readFrame(inp)
                    val nA = unhex(two.path("nA").asText()).takeIf { it.size == 32 } ?: throw IOException("Pairing broke off")
                    writeFrame(out, syncJson.createObjectNode().put("t", "pair3").put("nB", hex(nB)))
                    readFrame(inp) // "pair4": the other side checked our commitment
                    val code = pairingCode(fpServer, fingerprint, nA, nB)
                    withContext(Dispatchers.Main) { pending = Pending(fpServer, two.path("name").asText().ifBlank { name ?: "Atube" }, code, host, port) }
                }
            }.onFailure { e -> withContext(Dispatchers.Main) { failed("Couldn't pair: ${message(e)}") } }
        }
    }

    /** Pairing through the gateway: on the phone's hotspot, the phone; on an emulator, the computer (adb forward). */
    fun pairWithGateway() = gateway()?.let { pairWith(it, SYNC_PORT, null) } ?: run { pairError = "No gateway on this network" }

    /** The other device started it: answer, check its commitment, and show the same code. */
    private suspend fun pairServe(m: JsonNode, inp: DataInputStream, out: DataOutputStream, fpClient: String, host: String?) {
        if (!pairing) throw IOException("Not pairing")
        val commit = m.path("commit").asText()
        val nA = ByteArray(32).also(SecureRandom()::nextBytes)
        writeFrame(out, syncJson.createObjectNode().put("t", "pair2").put("nA", hex(nA)).put("name", name()))
        val nB = unhex(readFrame(inp).path("nB").asText()).takeIf { it.size == 32 } ?: throw IOException("Pairing broke off")
        if (!opens(commit, nB)) return withContext(Dispatchers.Main) { failed("The other device's answer didn't match: try again") }
        writeFrame(out, syncJson.createObjectNode().put("t", "pair4"))
        val code = pairingCode(fingerprint, fpClient, nA, nB)
        withContext(Dispatchers.Main) { pending = Pending(fpClient, m.path("name").asText().ifBlank { "Atube" }, code, host, SYNC_PORT) }
    }

    /** "Codes match" on this screen: that device is paired here (it does the same there), and the first sync follows. */
    fun confirm() {
        val p = pending ?: return
        peers.removeAll { it.fp == p.fp }
        peers += Peer(p.fp, p.name, p.host, p.port)
        savePeers()
        fails = 0
        stopPairing()
        App.scope.launch {
            delay(3_000) // the other screen's tap
            syncAll()
        }
    }

    fun reject() {
        failed("The codes didn't match, so nothing was paired")
        pending = null
    }

    fun forget(p: Peer) {
        peers.removeAll { it.fp == p.fp }
        status.remove(p.fp)
        savePeers()
    }
}

/** The installer's answer to an update sent from a paired device: its confirm screen, or why it failed. (Success replaces this process: no answer.) */
class Installed : android.content.BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        when (i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else @Suppress("DEPRECATION") i.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> Snack.show("Couldn't install the update: ${i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "unknown reason"}")
        }
    }
}
