package com.itemshop.app.content

import android.content.Context
import android.util.Log
import java.io.File
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

private const val TAG_LAN = "ItemShopLan"

const val SHOP_HTTP_PORT = 8765
const val SHOP_UDP_PORT = 8766
private const val MAGIC = "ITEMSHP1"

/** 小店主机：在本机开一个很小的 HTTP 服务，把商品目录和模型文件发给同一 WiFi 下的其他人 */
class LanHost(private val ctx: Context) {
    @Volatile private var shopName = ""
    private val running = AtomicBoolean(false)
    private var server: ServerSocket? = null
    private var udp: DatagramSocket? = null

    val isRunning: Boolean get() = running.get()

    fun start(name: String) {
        shopName = name
        if (running.getAndSet(true)) return
        thread(name = "shop-http") {
            try {
                val ss = ServerSocket(SHOP_HTTP_PORT)
                server = ss
                while (running.get()) {
                    val c = ss.accept()
                    thread { handle(c) }
                }
            } catch (e: Exception) {
                Log.w(TAG_LAN, "http 停止: ${e.message}")
            }
        }
        thread(name = "shop-udp") {
            try {
                val ds = DatagramSocket(SHOP_UDP_PORT)
                ds.broadcast = true
                udp = ds
                val buf = ByteArray(256)
                while (running.get()) {
                    val p = DatagramPacket(buf, buf.size)
                    ds.receive(p)
                    val msg = String(p.data, 0, p.length).trim()
                    if (msg == "$MAGIC DISCOVER") {
                        val reply = "$MAGIC|${shopName.ifBlank { "我的小店" }}|$SHOP_HTTP_PORT"
                        val bytes = reply.toByteArray()
                        ds.send(DatagramPacket(bytes, bytes.size, p.address, p.port))
                    }
                }
            } catch (e: Exception) {
                Log.w(TAG_LAN, "udp 停止: ${e.message}")
            }
        }
        Log.i(TAG_LAN, "小店已开启 端口=$SHOP_HTTP_PORT 店名=$shopName")
    }

    fun setShopName(n: String) {
        shopName = n
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        runCatching { server?.close() }
        runCatching { udp?.close() }
        server = null
        udp = null
        Log.i(TAG_LAN, "小店已关闭")
    }

    private fun handle(c: Socket) {
        c.use { s ->
            try {
                val remote = runCatching { s.inetAddress?.hostAddress ?: "?" }.getOrDefault("?")
                val reader = s.getInputStream().bufferedReader()
                val line = reader.readLine() ?: return
                val path = line.split(" ").getOrNull(1) ?: "/"
                Log.i(TAG_LAN, "来访 $remote -> $path")
                val (status, type, body) = route(path)
                val head = "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
                    "Access-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n"
                s.getOutputStream().apply {
                    write(head.toByteArray())
                    write(body)
                    flush()
                }
            } catch (e: Exception) {
                Log.w(TAG_LAN, "请求处理失败: ${e.message}")
            }
        }
    }

    private fun route(path: String): Triple<String, String, ByteArray> {
        if (path.startsWith("/shop.json")) {
            val f = File(ctx.getExternalFilesDir(null), "shop/shop.json")
            return if (f.isFile) {
                Triple("200 OK", "application/json; charset=utf-8", f.readBytes())
            } else {
                Triple("404 Not Found", "text/plain", "no shop".toByteArray())
            }
        }
        if (path.startsWith("/catalog.json")) {
            val f = File(ctx.getExternalFilesDir(null), "shop/catalog.json")
            return if (f.isFile) {
                Triple("200 OK", "application/json; charset=utf-8", f.readBytes())
            } else {
                Triple("404 Not Found", "text/plain", "no catalog".toByteArray())
            }
        }
        if (path.startsWith("/model")) {
            val q = path.substringAfter('?', "")
            val raw = q.split("&").firstOrNull { it.startsWith("f=") }?.substring(2) ?: ""
            val name = runCatching { java.net.URLDecoder.decode(raw, "UTF-8") }.getOrDefault("")
            val f = File(name)
            val root = ctx.getExternalFilesDir(null)?.absolutePath ?: ""
            if (f.isFile && f.absolutePath.startsWith(root)) {
                return Triple("200 OK", mimeOf(f.name), f.readBytes())
            }
            return Triple("404 Not Found", "text/plain", "no model".toByteArray())
        }
        return Triple("404 Not Found", "text/plain", "not found".toByteArray())
    }

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "glb" -> "model/gltf-binary"
        "gltf" -> "model/gltf+json"
        "ply" -> "application/octet-stream"
        else -> "application/octet-stream"
    }
}

data class HostInfo(val ip: String, val port: Int, val name: String, val pc: Boolean = false, val url: String = "")

/** 访客端：在局域网里找开着的小店，并把商品目录 + 模型拉下来 */
object LanClient {

    suspend fun discover(timeoutMs: Long = 1600): List<HostInfo> = withContext(Dispatchers.IO) {
        val found = LinkedHashMap<String, HostInfo>()
        runCatching {
            DatagramSocket().use { s ->
                s.broadcast = true
                s.soTimeout = 300
                val bytes = "$MAGIC DISCOVER".toByteArray()
                val targets = listOf(
                    InetAddress.getByName("255.255.255.255"),
                    InetAddress.getByName("127.0.0.1"),
                )
                targets.forEach { a ->
                    runCatching { s.send(DatagramPacket(bytes, bytes.size, a, SHOP_UDP_PORT)) }
                }
                val end = System.currentTimeMillis() + timeoutMs
                val buf = ByteArray(256)
                while (System.currentTimeMillis() < end) {
                    val p = DatagramPacket(buf, buf.size)
                    val ok = runCatching { s.receive(p) }.isSuccess
                    if (!ok) continue
                    if (p.length >= 3) {
                        val parts = String(p.data, 0, p.length).split("|")
                        if (parts.size >= 3 && parts[0] == MAGIC) {
                            val ip = p.address.hostAddress ?: continue
                            val port = parts[2].toIntOrNull() ?: continue
                            found["$ip:$port"] = HostInfo(ip, port, parts[1], parts.getOrNull(3) == "PC")
                        }
                    }
                }
            }
        }
        found.values.toList()
    }


    data class ShopLinks(val xianyu: String = "", val bili: String = "")

    /** 店的根地址：有公网隧道就用 https 那个，否则走局域网 ip:port */
    private fun baseOf(host: HostInfo): String =
        host.url.trimEnd('/').ifBlank { "http://${GlobalRooms.hostForUrl(host.ip)}:${host.port}" }

    suspend fun fetchShop(ctx: Context, host: HostInfo): ShopLinks = withContext(Dispatchers.IO) {
        val json = httpGet(baseOf(host) + "/shop.json") ?: return@withContext ShopLinks()
        runCatching {
            val o = org.json.JSONObject(String(json))
            ShopLinks(o.optString("xianyu", ""), o.optString("bili", ""))
        }.getOrDefault(ShopLinks())
    }
    suspend fun fetchCatalog(ctx: Context, host: HostInfo): List<Rec> = withContext(Dispatchers.IO) {
        val base = baseOf(host)
        val json = httpGet("$base/catalog.json") ?: return@withContext emptyList()
        val arr = runCatching { JSONArray(String(json)) }.getOrNull() ?: return@withContext emptyList()
        val out = ArrayList<Rec>()
        for (i in 0 until arr.length()) {
            if (i >= 6) break
            val o = arr.optJSONObject(i) ?: continue
            val remote = o.optString("path")
            val file = downloadModel(ctx, base, remote) ?: continue
            out.add(
                Rec(
                    o.optString("title"),
                    o.optString("price"),
                    o.optString("desc"),
                    o.optString("link"),
                    file.absolutePath,
                    o.optInt("idx", i),
                    o.optDouble("posX", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
                    o.optDouble("posY", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
                    o.optDouble("posZ", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
                    o.optDouble("scaleK", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
                    o.optDouble("rotY", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
                ),
            )
        }
        Log.i(TAG_LAN, "进店 ${host.name} 拉到 ${out.size} 件商品")
        out
    }

    private fun downloadModel(ctx: Context, base: String, remotePath: String): File? {
        if (remotePath.isBlank()) return null
        val dir = File(ctx.cacheDir, "lan").apply { mkdirs() }
        val out = File(dir, File(remotePath).name)
        if (out.isFile && out.length() > 0) return out
        val enc = java.net.URLEncoder.encode(remotePath, "UTF-8")
        val bytes = httpGet("$base/model?f=$enc") ?: return null
        out.writeBytes(bytes)
        return out
    }

    private fun httpGet(url: String): ByteArray? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 4000
        c.readTimeout = 20000
        c.inputStream.use { it.readBytes() }
    }.getOrNull()
}

const val VOICE_PORT = 8767
private const val VOICE_TOKEN = "SHOPVOICE"

/** 两个人对着说话：16kHz 单声道 PCM，走 UDP 点对点，主机和访客互发给对方 */
class VoiceChat(private val ctx: android.content.Context) {
    @Volatile var muted = false
    @Volatile var peer: java.net.InetSocketAddress? = null
        private set
    private val running = java.util.concurrent.atomic.AtomicBoolean(false)
    private var socket: DatagramSocket? = null
    private var record: android.media.AudioRecord? = null
    private var track: android.media.AudioTrack? = null
    private var greeted = false

    val isRunning: Boolean get() = running.get()

    fun start(peerIp: String?) {
        if (running.getAndSet(true)) return
        val ds = runCatching { DatagramSocket(VOICE_PORT) }.getOrNull()
        if (ds == null) {
            running.set(false)
            Log.w(TAG_LAN, "语音端口被占用")
            return
        }
        socket = ds
        if (!peerIp.isNullOrBlank()) {
            peer = java.net.InetSocketAddress(peerIp, VOICE_PORT)
            greet(ds)
        }
        thread(name = "voice-rx") { receiveLoop(ds) }
        thread(name = "voice-tx") { captureLoop(ds) }
        Log.i(TAG_LAN, "语音已开 对端=${peerIp ?: "等对方加入"}")
    }

    fun stop() {
        if (!running.getAndSet(false)) return
        runCatching { socket?.close() }
        runCatching { record?.stop(); record?.release() }
        runCatching { track?.stop(); track?.release() }
        socket = null
        record = null
        track = null
        peer = null
        greeted = false
        Log.i(TAG_LAN, "语音已关")
    }

    private fun greet(ds: DatagramSocket) {
        val p = peer ?: return
        runCatching {
            ds.send(DatagramPacket(VOICE_TOKEN.toByteArray(), VOICE_TOKEN.length, p))
            greeted = true
        }
    }

    private fun receiveLoop(ds: DatagramSocket) {
        val buf = ByteArray(2048)
        ensureTrack()
        while (running.get()) {
            val p = DatagramPacket(buf, buf.size)
            val ok = runCatching { ds.receive(p) }.isSuccess
            if (!ok) continue
            val text = String(p.data, 0, minOf(p.length, VOICE_TOKEN.length))
            if (text == VOICE_TOKEN) {
                val from = java.net.InetSocketAddress(p.address, p.port)
                peer = from
                if (!greeted) {
                    peer = from
                    greet(ds)
                }
                continue
            }
            if (p.length >= 320) {
                track?.write(p.data, 0, p.length)
            }
        }
    }

    private fun ensureTrack() {
        if (track != null) return
        runCatching {
            val minBuf = android.media.AudioTrack.getMinBufferSize(
                16000,
                android.media.AudioFormat.CHANNEL_OUT_MONO,
                android.media.AudioFormat.ENCODING_PCM_16BIT,
            )
            val t = android.media.AudioTrack.Builder()
                .setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build(),
                )
                .setAudioFormat(
                    android.media.AudioFormat.Builder()
                        .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(16000)
                        .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO)
                        .build(),
                )
                .setBufferSizeInBytes(maxOf(minBuf, 6400))
                .setTransferMode(android.media.AudioTrack.MODE_STREAM)
                .build()
            t.play()
            track = t
        }.onFailure { Log.w(TAG_LAN, "播放器失败: ${it.message}") }
    }

    private fun captureLoop(ds: DatagramSocket) {
        val ok = runCatching {
            if (androidx.core.content.ContextCompat.checkSelfPermission(
                    ctx,
                    android.Manifest.permission.RECORD_AUDIO,
                ) != android.content.pm.PackageManager.PERMISSION_GRANTED
            ) {
                Log.w(TAG_LAN, "没有麦克风权限")
                return
            }
            val minBuf = android.media.AudioRecord.getMinBufferSize(
                16000,
                android.media.AudioFormat.CHANNEL_IN_MONO,
                android.media.AudioFormat.ENCODING_PCM_16BIT,
            )
            val r = android.media.AudioRecord(
                android.media.MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                16000,
                android.media.AudioFormat.CHANNEL_IN_MONO,
                android.media.AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf, 4096),
            )
            r.startRecording()
            record = r
            val buf = ByteArray(1280)
            while (running.get()) {
                val n = r.read(buf, 0, buf.size)
                if (n <= 0) continue
                val p = peer
                if (muted || p == null) continue
                runCatching { ds.send(DatagramPacket(buf, n, p)) }
            }
        }
        ok.onFailure { Log.w(TAG_LAN, "采集失败: ${it.message}") }
    }
}