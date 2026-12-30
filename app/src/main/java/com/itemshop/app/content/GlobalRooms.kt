package com.itemshop.app.content

import android.content.Context
import android.provider.Settings
import android.util.Log
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URL
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.URLEncoder
import kotlin.concurrent.thread

private const val TAG_ROOM = "ItemShopRoom"

/**
 * 全世界的小店目录。
 *
 * 没有自己的服务器，所以借 ntfy.sh（公开的 HTTP 消息总线）当"公告栏"：
 *  - 谁按下"开小店"，就把「店名 + 公网地址 + 端口」贴到这个公告栏，每 50 秒续一次；
 *  - 谁点"进别人的店"，就把公告栏最近 10 分钟的帖子拉下来，凑成一张全世界的店列表。
 * 帖子不删也没关系：只看最近 10 分钟的，超过就当房间关了。
 */
object GlobalRooms {

    private const val TOPIC = "itemshop_rooms_v1"
    private const val BASE = "https://ntfy.sh"
    private const val FRESH_MS = 10 * 60 * 1000L

    data class Room(val id: String, val name: String, val ip: String, val port: Int, val ts: Long, val url: String = "")

    /** 设备唯一 id，用来在不同帖子里认出"同一家店" */
    fun deviceId(ctx: Context): String = runCatching {
        Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ANDROID_ID) ?: "dev"
    }.getOrDefault("dev")

    /** 拿自己的公网地址（优先 IPv4，没有再退回 IPv6） */
    fun publicIp(): String? {
        val probes = listOf(
            "https://ifconfig.me/ip",
            "https://api64.ipify.org",
            "http://ip.3322.net",
            "https://ipv4.icanhazip.com",
        )
        var v6: String? = null
        for (u in probes) {
            val t = httpText(u, 3500)?.trim()?.trim('\n', '\r', ' ') ?: continue
            if (t.isEmpty() || t.length > 45) continue
            if (!t.contains('.')) {
                if (v6 == null && t.contains(':')) v6 = t
                continue
            }
            if (t.matches(Regex("^\\d{1,3}(\\.\\d{1,3}){3}$"))) return t
        }
        return v6
    }

    /** 把"我这家店"贴到公告栏上 */
    fun announce(id: String, name: String, ip: String, port: Int, url: String = "") {
        val body = "{\"id\":\"$id\",\"name\":\"${esc(name)}\",\"ip\":\"$ip\",\"port\":$port," +
            "\"url\":\"${esc(url)}\",\"ts\":${System.currentTimeMillis()}}"
        httpPost("$BASE/$TOPIC", body)
    }

    /** 拉全世界的店（最近 10 分钟还在续期的） */
    fun list(): List<Room> {
        val raw = httpText("$BASE/$TOPIC/json?poll=1&since=15m", 6000) ?: return emptyList()
        val now = System.currentTimeMillis()
        val out = LinkedHashMap<String, Room>()
        raw.lineSequence().forEach { line ->
            val s = line.trim()
            if (s.isEmpty() || !s.startsWith("{")) return@forEach
            val env = runCatching { org.json.JSONObject(s) }.getOrNull() ?: return@forEach
            val msg = env.optString("message", "")
            if (!msg.startsWith("{")) return@forEach
            val o = runCatching { org.json.JSONObject(msg) }.getOrNull() ?: return@forEach
            // 用公告栏服务器的时间判断新鲜度：各家设备本地时钟差几分钟也不会把人误判成"已关店"
            val srv = env.optLong("time", 0L) * 1000L
            val ts = if (srv > 0) srv else o.optLong("ts", 0L)
            if (now - ts > FRESH_MS) return@forEach
            val ip = o.optString("ip", "")
            val port = o.optInt("port", SHOP_HTTP_PORT)
            val id = o.optString("id", "")
            if (ip.isBlank() || id.isBlank()) return@forEach
            out["$id|$ip"] = Room(id, o.optString("name", "小店"), ip, port, ts, o.optString("url", ""))
        }
        // IPv6 走直连不经 NAT，最容易真的连上，所以排在前面；同类型里按时间新的在上
        return out.values.sortedWith(
            compareByDescending<Room> { it.url.isNotBlank() }
                .thenByDescending { it.ip.contains(':') }
                .thenByDescending { it.ts },
        )
    }

    /** IPv6 地址放进 URL 要加方括号 */
    fun hostForUrl(ip: String): String = if (ip.contains(':')) "[$ip]" else ip

    /** 是不是局域网地址：这种地址只有在同一个 WiFi 里才连得上，标成"公网"会骗人 */
    fun isLanIp(ip: String): Boolean {
        val a = ip.substringBefore('.').toIntOrNull() ?: return false
        val b = ip.split(".").getOrNull(1)?.toIntOrNull() ?: return false
        return a == 10 || a == 127 || (a == 192 && b == 168) ||
            (a == 172 && b in 16..31) || (a == 169 && b == 254)
    }

    /** 家里路由器开了 UPnP 就自动开个端口，外面的人才能连进来（失败就算了） */
    fun tryUpnpMapping(port: Int, localIp: String) {
        runCatching {
            val location = ssdpFind(localIp) ?: run {
                Log.w(TAG_ROOM, "UPnP：路由器没回应 SSDP 发现（$localIp）")
                return
            }
            Log.i(TAG_ROOM, "UPnP：找到网关 $location")
            val xml = httpText(location, 3000) ?: run {
                Log.w(TAG_ROOM, "UPnP：拿不到网关描述文件 $location")
                return
            }
            val base = runCatching { URL(location) }.getOrNull() ?: return
            // 描述文件里第一个 controlURL 属于别的服务，必须从 WANIPConnection 那一段往后找
            val idx = xml.indexOf("WANIPConnection:1")
            val controlPath = if (idx >= 0) {
                Regex("<controlURL>([^<]+)</controlURL>").find(xml.substring(idx))?.groupValues?.get(1)
            } else null
            if (controlPath == null) {
                Log.w(TAG_ROOM, "UPnP：描述文件里没有 WANIPConnection 的控制地址（len=${xml.length}）")
                return
            }
            val serviceType = Regex("<serviceType>([^<]*WANIPConnection:1[^<]*)</serviceType>").find(xml)
                ?.groupValues?.get(1)
                ?: "urn:schemas-upnp-org:service:WANIPConnection:1"
            val controlUrl = if (controlPath.startsWith("http")) controlPath
            else "${base.protocol}://${base.host}:${base.port}${if (controlPath.startsWith("/")) controlPath else "/$controlPath"}"
            Log.i(TAG_ROOM, "UPnP：控制地址 $controlUrl")
            val inner = """<NewRemoteHost></NewRemoteHost><NewExternalPort>$port</NewExternalPort><NewProtocol>TCP</NewProtocol><NewInternalPort>$port</NewInternalPort><NewInternalClient>$localIp</NewInternalClient><NewEnabled>1</NewEnabled><NewPortMappingDescription>ItemShopXR</NewPortMappingDescription><NewLeaseDuration>0</NewLeaseDuration>"""
            var (code, body) = soapPost(controlUrl, serviceType, "AddPortMapping", inner)
            if (code == 718) {
                // 端口被上一次留下的映射占着：先删再建
                soapPost(
                    controlUrl, serviceType, "DeletePortMapping",
                    """<NewRemoteHost></NewRemoteHost><NewExternalPort>$port</NewExternalPort><NewProtocol>TCP</NewProtocol>""",
                )
                val again = soapPost(controlUrl, serviceType, "AddPortMapping", inner)
                code = again.first; body = again.second
            }
            if (code in 200..299) {
                Log.i(TAG_ROOM, "UPnP 端口映射成功：外部 $port -> $localIp:$port，外面的人能直接进来了")
            } else {
                Log.w(TAG_ROOM, "UPnP 端口映射失败 HTTP $code ${body.take(120).replace("\n", " ")}")
            }
        }.onFailure { Log.w(TAG_ROOM, "UPnP 映射失败: ${it.message}") }
    }

    /** 一次 SOAP 调用，返回 HTTP 码和回包 */
    private fun soapPost(controlUrl: String, serviceType: String, action: String, inner: String): Pair<Int, String> {
        var code = -1
        var body = ""
        runCatching {
            val env = """<?xml version="1.0"?>
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
<s:Body><u:$action xmlns:u="$serviceType">$inner</u:$action></s:Body></s:Envelope>"""
            val c = URL(controlUrl).openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.connectTimeout = 3000
            c.readTimeout = 3000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            c.setRequestProperty("SOAPAction", "\"$serviceType#$action\"")
            c.outputStream.use { it.write(env.toByteArray()) }
            code = c.responseCode
            body = runCatching {
                val s = if (code in 200..299) c.inputStream else c.errorStream
                s?.use { String(it.readBytes()) } ?: ""
            }.getOrDefault("")
            c.disconnect()
        }
        return code to body
    }

    private fun ssdpFind(localIp: String?): String? {
        val msg = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\n" +
            "MAN: \"ssdp:discover\"\r\nMX: 2\r\nST: urn:schemas-upnp-org:device:InternetGatewayDevice:1\r\n\r\n"
        // 组播经常被家用网络拦掉，所以再单播问一遍网关（同一网段 .1 / .254）
        val targets = mutableListOf("239.255.255.250")
        localIp?.split(".")?.let { p ->
            if (p.size == 4) {
                targets += "${p[0]}.${p[1]}.${p[2]}.1"
                targets += "${p[0]}.${p[1]}.${p[2]}.254"
            }
        }
        for ((i, target) in targets.withIndex()) {
            val found = runCatching {
                DatagramSocket().use { s ->
                    s.soTimeout = if (i == 0) 1500 else 900
                    val addr = InetAddress.getByName(target)
                    s.send(DatagramPacket(msg.toByteArray(), msg.length, addr, 1900))
                    val buf = ByteArray(2048)
                    val end = System.currentTimeMillis() + (if (i == 0) 1600 else 1000)
                    while (System.currentTimeMillis() < end) {
                        val p = DatagramPacket(buf, buf.size)
                        if (runCatching { s.receive(p) }.isFailure) continue
                        val text = String(p.data, 0, p.length)
                        Regex("(?i)location:\\s*(\\S+)").find(text)?.groupValues?.get(1)?.let { return@use it }
                    }
                    null
                }
            }.getOrNull()
            if (found != null) {
                Log.i(TAG_ROOM, "UPnP：SSDP 命中 $target")
                return found
            }
        }
        return null
    }

    private fun esc(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")

    fun httpText(url: String, timeout: Int): String? = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = timeout
        c.readTimeout = timeout
        c.setRequestProperty("User-Agent", "ItemShop/1.0")
        c.inputStream.use { String(it.readBytes()) }
    }.getOrNull()

    private fun httpPost(url: String, body: String): Boolean = runCatching {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.connectTimeout = 4000
        c.readTimeout = 4000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "text/plain; charset=utf-8")
        c.outputStream.use { it.write(body.toByteArray()) }
        val ok = c.responseCode in 200..299
        c.disconnect()
        ok
    }.getOrDefault(false)


    /** 本机的公网 IPv6（中国宽带基本都有，走 IPv6 就不用路由器做端口映射） */
    fun localIpv6(): String? = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<java.net.Inet6Address>()
            .mapNotNull { it.hostAddress?.substringBefore('%') }
            .firstOrNull { a ->
                a.contains(':') && !a.startsWith("fe80") && !a.startsWith("fd") && !a.startsWith("fc") && a != "::1"
            }
    }.getOrNull()
    /** 本机在 WiFi 里的地址（UPnP 映射要用） */
    fun localIp(): String? = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback && !it.isVirtual }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { !it.isLoopbackAddress && it is java.net.Inet4Address && it.isSiteLocalAddress }
            ?.hostAddress
    }.getOrNull()
}

/** 主机端：开小店时把自己挂到全世界目录上，并尽量把端口打通 */
class RoomAnnouncer(private val ctx: Context) {
    private var running = false
    private var worker: Thread? = null

    fun start(name: String) {
        if (running) return
        running = true
        val id = GlobalRooms.deviceId(ctx)
        worker = thread(name = "room-announce") {
            var ip: String? = null
            var tries = 0
            while (running) {
                if (ip == null || tries % 20 == 0) {
                    ip = GlobalRooms.publicIp()
                    if (ip != null) {
                        Log.i(TAG_ROOM, "公网地址 = $ip")
                        GlobalRooms.localIp()?.let { GlobalRooms.tryUpnpMapping(SHOP_HTTP_PORT, it) }
                        // 把公网地址写一份到本地，方便电脑端看
                        runCatching {
                            File(ctx.getExternalFilesDir(null), "shop/public.txt").writeText(ip + "\n")
                        }
                    }
                }
                val cur = ip
                val v6 = GlobalRooms.localIpv6()
                if (cur != null) {
                    GlobalRooms.announce(id + "-v4", name, cur, SHOP_HTTP_PORT)
                    Log.i(TAG_ROOM, "已把店挂上公网目录(IPv4)：$name @ $cur")
                }
                if (v6 != null) {
                    GlobalRooms.announce(id + "-v6", name + " · IPv6", v6, SHOP_HTTP_PORT)
                    Log.i(TAG_ROOM, "已把店挂上公网目录(IPv6)：$name @ $v6")
                }
                if (cur == null && v6 == null) {
                    Log.w(TAG_ROOM, "拿不到公网地址，只能同 WiFi 搜")
                }
                tries++
                Thread.sleep(50_000)
            }
        }
    }

    fun stop() {
        running = false
        runCatching { worker?.interrupt() }
        worker = null
    }
}
