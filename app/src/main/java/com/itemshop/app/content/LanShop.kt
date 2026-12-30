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
import org.json.JSONObject

private const val TAG_LAN = "ItemShopLan"

const val SHOP_HTTP_PORT = 8765
const val SHOP_UDP_PORT = 8766
private const val MAGIC = "ITEMSHP1"

/**
 * 头显本机后台网页：和电脑端后台对齐同一套事（上架/下架、改名改价改介绍、真实尺寸、朝向、删除、店铺信息），
 * 排版按头显 2D 窗口重排过（一列到底、按钮大）。头显里打字走网页输入法，比在 3D 面板里敲字稳。
 */
private val ADMIN_HTML = """
<!doctype html><html lang="zh"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1">
<title>店主后台 · 头显</title>
<style>
body{margin:0;padding:12px 12px 84px;background:#0d1622;color:#eaf2fa;font:16px/1.55 -apple-system,"PingFang SC","Microsoft YaHei",sans-serif}
h1{font-size:19px;margin:0 0 10px;color:#3ddca5}
.card{background:#16202e;border-radius:14px;padding:12px 12px 6px;margin:0 0 12px}
.tt{display:flex;justify-content:space-between;align-items:center;font-weight:700;margin-bottom:4px}
.st{font-size:13px;color:#3ddca5}.st.off{color:#ff9aa8}
label{display:block;font-size:12px;color:#8da2b8;margin:8px 0 4px}
input,textarea{width:100%;box-sizing:border-box;background:#0a1420;border:1px solid #24344a;color:#eaf2fa;border-radius:9px;padding:9px 10px;font-size:16px}
textarea{min-height:64px}
.row{display:flex;gap:8px}.row>div{flex:1;min-width:0}
button{border:0;border-radius:10px;padding:11px 12px;font-size:15px;font-weight:700;background:#243448;color:#fff;margin:8px 6px 2px 0}
button.p{background:#38e1b0;color:#06251c}button.r{background:#7d2233}
.bar{position:fixed;left:0;right:0;bottom:0;background:#101c2a;border-top:1px solid #24344a;padding:10px 12px}
.bar button{margin:0;width:100%}
#msg{color:#8cf0ce;font-size:13px;min-height:18px;margin-top:6px}
</style></head><body>
<h1>店主后台 · 头显本机</h1>
<div class="card" id="shopBox"></div>
<div id="items"></div>
<div class="bar"><button class="p" onclick="saveAll()">保存全部</button><div id="msg"></div></div>
<script>
var D={shop:{},items:[]};
function esc(s){return String(s==null?'':s).replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;');}
function val(it,k){var v=it[k];return (v==null||v==='')?'':v;}
function msg(t){document.getElementById('msg').textContent=t||'';}
function f(label,id,v){return '<label>'+label+'</label><input id="'+id+'" value="'+esc(v)+'">';}
function load(){fetch('/api/admin').then(function(r){return r.json();}).then(function(d){
  D=d||{};D.shop=D.shop||{};D.items=D.items||[];render();msg('已载入 '+D.items.length+' 件');
}).catch(function(e){msg('读失败：'+e);});}
function render(){
  var s=D.shop;
  document.getElementById('shopBox').innerHTML='<div class="tt"><span>店铺</span><span class="st">本机后台</span></div>'
    +f('店名','sname',s.name)+f('微信','swechat',s.wechat)
    +f('闲鱼店铺网址','sxianyu',s.xianyu)+f('B站店铺网址','sbili',s.bili);
  var h='';
  for(var i=0;i<D.items.length;i++){
    var it=D.items[i]||{};
    if(it.del) continue;
    h+='<div class="card"><div class="tt"><span>第 '+(i+1)+' 件</span><span class="st '+(it.off?'off':'')+'">'+(it.off?'已下架 · 留在软件里，只是客人看不到':'上架中 · 会进店')+'</span></div>'
      +f('商品名','t'+i,it.title)+f('价格','p'+i,it.price)
      +'<label>商品介绍</label><textarea id="d'+i+'">'+esc(it.desc)+'</textarea>'
      +f('闲鱼链接（这件）','l'+i,it.link)+f('B站链接（这件）','lb'+i,it.linkB)
      +'<div class="row"><div>'+f('预览尺寸 scaleK（越小越迷你）','k'+i,val(it,'scaleK'))+'</div><div>'+f('朝向 rotY（度）','r'+i,val(it,'rotY'))+'</div></div>'
      +'<div class="row"><div>'+f('实际宽 m','w'+i,val(it,'realW'))+'</div><div>'+f('实际高 m','h'+i,val(it,'realH'))+'</div><div>'+f('实际厚 m','wz'+i,val(it,'realD'))+'</div></div>'
      +'<button class="'+(it.off?'p':'')+'" onclick="toggleOff('+i+')">'+(it.off?'⬆ 上架这件':'⬇ 下架这件')+'</button>'
      +'<span class="sub" style="margin-left:10px">下架 = 留在店里收着，随时再上架</span>'
      +'<div style="margin-top:10px;border-top:1px dashed #3a3f47;padding-top:8px">'
      +'<button class="r" style="opacity:.75;font-size:13px" onclick="delItem('+i+')">🗑 彻底删除这件</button>'
      +'<span class="sub" style="margin-left:10px">删了商品就从店里消失了，不能恢复</span></div></div>';
  }
  if(!h) h='<div class="card">还没有商品。商品先在电脑后台加，加完打包进 APP，这里就能编辑和上下架。</div>';
  document.getElementById('items').innerHTML=h;
}
function gather(){
  var g=function(id){var e=document.getElementById(id);return e?e.value:null;};
  var s=D.shop;
  s.name=g('sname');s.wechat=g('swechat');s.xianyu=g('sxianyu');s.bili=g('sbili');
  for(var i=0;i<D.items.length;i++){
    var it=D.items[i];if(!it||it.del)continue;
    var v;
    if((v=g('t'+i))!==null)it.title=v;
    if((v=g('p'+i))!==null)it.price=v;
    if((v=g('d'+i))!==null)it.desc=v;
    if((v=g('l'+i))!==null)it.link=v;
    if((v=g('lb'+i))!==null)it.linkB=v;
    if((v=g('k'+i))!==null)it.scaleK=v;
    if((v=g('r'+i))!==null)it.rotY=v;
    if((v=g('w'+i))!==null)it.realW=v;
    if((v=g('h'+i))!==null)it.realH=v;
    if((v=g('wz'+i))!==null)it.realD=v;
  }
}
function saveAll(cb){
  gather();
  fetch('/api/admin',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({shop:D.shop,items:D.items})})
    .then(function(r){return r.json();}).then(function(r){
      if(r&&r.ok){msg('已保存，店里正在重摆货架…');setTimeout(load,700);}else{msg('保存失败：'+((r&&r.err)||''));}
      if(cb)cb();
    }).catch(function(e){msg('保存失败：'+e);});
}
function toggleOff(i){gather();D.items[i].off=!D.items[i].off;saveAll();}
function delItem(i){if(!confirm('彻底删除第 '+(i+1)+' 件？\n\n只是暂时不给人看，请点「下架」，商品会留在店里。\n点「确定」才真删，删了不能恢复。'))return;gather();D.items[i].del=true;saveAll();}
load();
</script></body></html>
"""

/** 小店主机：在本机开一个很小的 HTTP 服务，把商品目录和模型文件发给同一 WiFi 下的其他人 */
class LanHost(private val ctx: Context) {
    @Volatile private var shopName = ""
    private val running = AtomicBoolean(false)
    private var server: ServerSocket? = null
    private var udp: DatagramSocket? = null

    val isRunning: Boolean get() = running.get()

    /** 后台网页保存完，通知店里立刻重读清单、重摆货架（不存盘就要杀 App 才生效，那太难受） */
    @Volatile var onSaved: (() -> Unit)? = null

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
                // 端口没绑上（被占/权限）：把 running 放回去，不然以后永远「看着在开、其实没开」
                running.set(false)
                runCatching { udp?.close() }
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
                val ins = s.getInputStream()
                val buf = ByteArray(8192)
                val head = java.io.ByteArrayOutputStream()
                var end = -1
                while (end < 0 && head.size() < 256 * 1024) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    head.write(buf, 0, n)
                    end = headerEnd(head.toByteArray())
                }
                val all = head.toByteArray()
                if (end < 0) return
                val headText = String(all, 0, end, Charsets.UTF_8)
                val lines = headText.split("\r\n")
                val reqParts = lines.firstOrNull().orEmpty().trim().split(" ")
                val method = (reqParts.getOrNull(0) ?: "GET").uppercase()
                val path = reqParts.getOrNull(1) ?: "/"
                var len = 0
                for (h in lines.drop(1)) {
                    if (h.startsWith("content-length:", true)) len = h.substringAfter(':').trim().toIntOrNull() ?: 0
                }
                // 请求头和请求体可能一起到：先把跟头一起到的那截收下，再按 Content-Length 补齐
                val bodyOut = java.io.ByteArrayOutputStream()
                val extra = all.size - (end + 4)
                if (extra > 0) bodyOut.write(all, end + 4, extra)
                while (bodyOut.size() < len) {
                    val n = ins.read(buf)
                    if (n <= 0) break
                    bodyOut.write(buf, 0, n)
                }
                val body = String(bodyOut.toByteArray(), Charsets.UTF_8)
                Log.i(TAG_LAN, "来访 ${s.inetAddress?.hostAddress} -> $method $path")
                val (status, type, bytes) = route(method, path, body)
                val headOut = "HTTP/1.1 $status\r\nContent-Type: $type\r\nContent-Length: ${bytes.size}\r\n" +
                    "Access-Control-Allow-Origin: *\r\nAccess-Control-Allow-Methods: GET,POST,OPTIONS\r\n" +
                    "Access-Control-Allow-Headers: Content-Type\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
                s.getOutputStream().apply {
                    write(headOut.toByteArray())
                    write(bytes)
                    flush()
                }
            } catch (e: Exception) {
                Log.w(TAG_LAN, "请求处理失败: ${e.message}")
            }
        }
    }

    /** 头部结束位置（\r\n\r\n），找不到返回 -1 */
    private fun headerEnd(b: ByteArray): Int {
        for (i in 0..b.size - 4) {
            if (b[i] == 13.toByte() && b[i + 1] == 10.toByte() && b[i + 2] == 13.toByte() && b[i + 3] == 10.toByte()) return i
        }
        return -1
    }

    private fun shopDir(): File = File(ctx.getExternalFilesDir(null), "shop").apply { mkdirs() }

    private fun route(method: String, path: String, body: String): Triple<String, String, ByteArray> {
        if (method == "OPTIONS") return Triple("204 No Content", "text/plain", ByteArray(0))
        if (path == "/" || path.startsWith("/admin")) {
            return Triple("200 OK", "text/html; charset=utf-8", ADMIN_HTML.toByteArray(Charsets.UTF_8))
        }
        if (path.startsWith("/api/admin")) {
            if (method == "POST") return saveAdmin(body)
            return Triple("200 OK", "application/json; charset=utf-8", adminJson().toByteArray(Charsets.UTF_8))
        }
        if (path.startsWith("/api/reload")) {
            runCatching { onSaved?.invoke() }
            return Triple("200 OK", "application/json; charset=utf-8", "{\"ok\":true}".toByteArray())
        }
        if (path.startsWith("/shop.json")) {
            val f = File(shopDir(), "shop.json")
            return if (f.isFile) {
                Triple("200 OK", "application/json; charset=utf-8", f.readBytes())
            } else {
                Triple("404 Not Found", "text/plain", "no shop".toByteArray())
            }
        }
        if (path.startsWith("/catalog.json")) {
            val f = File(shopDir(), "catalog.json")
            return if (f.isFile) {
                // 顾客端只给「上架」的货：后台点了下架的，外人（和别家头显）看不到
                val shown = runCatching {
                    val arr = JSONArray(f.readText())
                    val out = JSONArray()
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        if (!o.optBoolean("off", false)) out.put(o)
                    }
                    out.toString()
                }.getOrElse { f.readText() }
                Triple("200 OK", "application/json; charset=utf-8", shown.toByteArray(Charsets.UTF_8))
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

    /** 后台要的东西：店铺信息 + 完整商品清单（含已下架的，后台得看得见才好再上架） */
    private fun adminJson(): String = runCatching {
        val out = JSONObject()
        val shopF = File(shopDir(), "shop.json")
        val shop = if (shopF.isFile) JSONObject(shopF.readText()) else JSONObject()
        out.put(
            "shop",
            JSONObject().apply {
                put("name", shop.optString("name"))
                put("city", shop.optString("city"))
                put("wechat", shop.optString("wechat"))
                put("xianyu", shop.optString("xianyu").ifBlank { shop.optString("link") })
                put("bili", shop.optString("bili"))
            },
        )
        val catF = File(shopDir(), "catalog.json")
        out.put("items", if (catF.isFile) JSONArray(catF.readText()) else JSONArray())
        out.toString()
    }.getOrElse { "{\"shop\":{},\"items\":[]}" }

    /**
     * 后台保存：按下标合并进 catalog.json / shop.json。
     * 只动网页上列出来的字段（名/价/介绍/链接/上下架/尺寸/朝向/旋转/动作），
     * parts、combo、media、cover、audio、path 这些一个都不许丢，否则一保存模型就没了。
     */
    private fun saveAdmin(body: String): Triple<String, String, ByteArray> = runCatching {
        val o = JSONObject(body)
        val dir = shopDir()
        val catF = File(dir, "catalog.json")
        val arr = if (catF.isFile) JSONArray(catF.readText()) else JSONArray()
        val posted = o.optJSONArray("items") ?: JSONArray()
        val kept = JSONArray()
        var n = 0
        var dropped = 0
        for (i in 0 until arr.length()) {
            val dst = arr.getJSONObject(i)
            val src = if (i < posted.length()) posted.optJSONObject(i) else null
            if (src != null && src.optBoolean("del", false)) {
                dropped++
                continue
            }
            if (src != null) {
                for (k in listOf("title", "price", "desc", "link", "linkB", "seller")) {
                    if (src.has(k)) dst.put(k, src.optString(k))
                }
                for (k in listOf("off", "spin", "anim")) {
                    if (src.has(k)) dst.put(k, src.optBoolean(k, false))
                }
                for (k in listOf("scaleK", "rotY", "realW", "realH", "realD")) {
                    if (!src.has(k)) continue
                    val v = src.optString(k).trim()
                    if (v.isEmpty()) dst.remove(k) else v.toDoubleOrNull()?.let { dst.put(k, it) }
                }
                // 打过「本地编辑」记号：下次 APK 里带的样例再同步时，不能把这里改的东西盖回去
                dst.put("edited", true)
                n++
            }
            kept.put(dst)
        }
        // 落盘前先留一份上一版：万一点错删除，还能从 catalog.bak.json 找回来
        runCatching { if (catF.isFile && catF.readText().isNotBlank()) File(dir, "catalog.bak.json").writeText(catF.readText()) }
        catF.writeText(kept.toString())
        val shopF = File(dir, "shop.json")
        val cur = if (shopF.isFile) JSONObject(shopF.readText()) else JSONObject()
        val s = o.optJSONObject("shop") ?: JSONObject()
        for (k in listOf("name", "city", "wechat", "xianyu", "bili")) {
            if (s.has(k)) cur.put(k, s.optString(k))
        }
        if (s.has("xianyu")) cur.put("link", s.optString("xianyu"))
        shopF.writeText(cur.toString())
        Log.i(TAG_LAN, "后台保存：改了 $n 件，删了 $dropped 件，店名=${cur.optString("name")}")
        runCatching { onSaved?.invoke() }
        Triple(
            "200 OK",
            "application/json; charset=utf-8",
            JSONObject().apply { put("ok", true); put("items", n); put("dropped", dropped) }
                .toString().toByteArray(Charsets.UTF_8),
        )
    }.getOrElse {
        Log.w(TAG_LAN, "后台保存失败: ${it.message}")
        Triple(
            "500 Internal Server Error",
            "application/json; charset=utf-8",
            JSONObject().apply { put("ok", false); put("err", it.message ?: "") }
                .toString().toByteArray(Charsets.UTF_8),
        )
    }

    private fun mimeOf(name: String): String = when (name.substringAfterLast('.', "").lowercase()) {
        "glb" -> "model/gltf-binary"
        "gltf" -> "model/gltf+json"
        "vrm" -> "model/gltf-binary"
        "ply" -> "application/octet-stream"
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "bmp" -> "image/bmp"
        "mp3" -> "audio/mpeg"
        "wav" -> "audio/wav"
        "m4a" -> "audio/mp4"
        "aac" -> "audio/aac"
        "ogg" -> "audio/ogg"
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

    /** 这家店的图标（找店列表里显示那张图），没传图标返回 null */
    suspend fun fetchShopIcon(host: HostInfo): ByteArray? = withContext(Dispatchers.IO) {
        val base = baseOf(host)
        val j = httpGet("$base/api/shopicon") ?: return@withContext null
        val name = runCatching { org.json.JSONObject(String(j)).optString("icon", "") }.getOrDefault("")
        if (name.isBlank()) return@withContext null
        httpGet("$base/icon?f=" + java.net.URLEncoder.encode(name, "UTF-8"))
    }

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
            if (i >= 18) break
            val o = arr.optJSONObject(i) ?: continue
            // 可拼装商品：零件逐个下载，头显里点「拼装」就能拼
            val partsArr = o.optJSONArray("parts")
            val partFiles = ArrayList<String>()
            if (partsArr != null) {
                for (k in 0 until minOf(12, partsArr.length())) {
                    val rel = partsArr.optString(k)
                    if (rel.isBlank()) continue
                    downloadModel(ctx, base, rel)?.let { partFiles.add(it.absolutePath) }
                }
            }
            // 组合商品：一页并排 3 个人，各自下载成员模型
            val comboArr = o.optJSONArray("combo")
            val comboFiles = ArrayList<String>()
            if (comboArr != null) {
                for (k in 0 until minOf(5, comboArr.length())) {
                    val rel = comboArr.optString(k)
                    if (rel.isBlank()) continue
                    downloadModel(ctx, base, rel)?.let { comboFiles.add(it.absolutePath) }
                }
            }
            val remote = o.optString("path")
            val file = if (remote.isNotBlank()) downloadModel(ctx, base, remote) else null
            if (file == null && comboFiles.size < 2 && partFiles.size < 2) continue
            val audioRemote = o.optString("audio")
            val audioFile = if (audioRemote.isNotBlank()) downloadModel(ctx, base, audioRemote) else null
            out.add(
                Rec(
                    o.optString("title"),
                    o.optString("price"),
                    o.optString("desc"),
                    o.optString("link"),
                    file?.absolutePath ?: "",
                    o.optInt("idx", i),
                    audioFile?.absolutePath ?: audioRemote,
                    o.optDouble("posX", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
                    o.optDouble("posY", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
                    o.optDouble("posZ", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
                    o.optDouble("scaleK", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
                    o.optDouble("rotY", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
                    combo = if (comboFiles.size >= 2) comboFiles else emptyList(),
                    parts = if (partFiles.size >= 2) partFiles else emptyList(),
                    spin = o.optBoolean("spin", false),
                    comboRotY = floatsOf(o, "comboRotY"),
                    comboX = floatsOf(o, "comboX"),
                    comboScale = floatsOf(o, "comboScale"),
                    comboH = floatsOf(o, "comboH"),
                    comboY = floatsOf(o, "comboY"),
                    comboZ = floatsOf(o, "comboZ"),
                ),
            )
        }
        Log.i(TAG_LAN, "进店 ${host.name} 拉到 ${out.size} 件商品")
        out
    }

    private fun floatsOf(o: org.json.JSONObject, key: String): List<Float> = runCatching {
        val a = o.optJSONArray(key) ?: return@runCatching emptyList<Float>()
        (0 until a.length()).map { k -> a.optDouble(k, Double.NaN).toFloat() }
    }.getOrDefault(emptyList())

    private fun downloadModel(ctx: Context, base: String, remotePath: String): File? {
        if (remotePath.isBlank()) return null
        val dir = File(ctx.cacheDir, "lan").apply { mkdirs() }
        val out = File(dir, File(remotePath).name)
        val done = File(dir, out.name + ".ok")
        // 只有带"完整"标记的缓存才算数：以前半截文件被当成下载好，模型在头显里直接烂掉
        if (out.isFile && done.isFile && out.length() > 0) return out
        out.delete()
        done.delete()
        val enc = java.net.URLEncoder.encode(remotePath, "UTF-8")
        val url = "$base/model?f=$enc"
        val part = File(dir, out.name + ".part")
        part.delete()
        var have = 0L
        var total = -1L
        var fails = 0
        // 每次只讨 768KB：公网隧道经常一口气传不完就掐断，切小块一段一段补齐最稳
        while (fails < 8) {
            if (total > 0 && have >= total) break
            val to = if (total > 0) minOf(have + 786432, total - 1) else have + 786432
            val seg = fetchRange(url, have, to, part)
            have += seg.written            // 断在中途也把已经落盘的算上，不丢不重
            if (seg.total > 0) total = seg.total
            if (seg.ok) fails = 0 else fails++
            if (total <= 0 && seg.written < 786432) break   // 服务器没报总长，说明一次就整份
        }
        if (have <= 0 || (total > 0 && have < total)) {
            Log.w(TAG_LAN, "模型没搬全：$remotePath 拿到 $have/${if (total > 0) total else "?"} 字节")
            part.delete()
            return null
        }
        if (!part.renameTo(out)) {
            part.delete()
            return null
        }
        runCatching { done.writeText(have.toString()) }
        Log.i(TAG_LAN, "模型搬好了：$remotePath $have 字节")
        return out
    }

    private class Seg(val written: Long, val total: Long, val ok: Boolean)

    /** 从 from 到大 to 取一段，追加进 part；断线也把已写入的字节数返回，方便续传 */
    private fun fetchRange(url: String, from: Long, to: Long, part: File): Seg {
        var written = 0L
        var total = -1L
        var ok = false
        var c: HttpURLConnection? = null
        try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 8000
                readTimeout = 40000
                setRequestProperty("Range", "bytes=$from-$to")
                setRequestProperty("Accept-Encoding", "identity")
            }
            val code = c.responseCode
            if (code == 200 || code == 206) {
                val cr = c.getHeaderField("Content-Range")
                if (cr != null && cr.contains('/')) {
                    total = cr.substringAfter('/').trim().toLongOrNull() ?: -1L
                } else if (code == 200) {
                    total = c.getHeaderField("Content-Length")?.toLongOrNull() ?: -1L
                }
                val buf = ByteArray(64 * 1024)
                java.io.FileOutputStream(part, true).use { fos ->
                    c.inputStream.use { ins ->
                        while (true) {
                            val n = ins.read(buf)
                            if (n <= 0) break
                            fos.write(buf, 0, n)
                            written += n
                        }
                    }
                }
                ok = true
            }
        } catch (e: Exception) {
            Log.w(TAG_LAN, "取模型段失败 @$from：${e.javaClass.simpleName}")
        } finally {
            c?.disconnect()
        }
        return Seg(written, total, ok)
    }

    private fun httpGet(url: String): ByteArray? {
        repeat(2) {
            val r = runCatching {
                val c = URL(url).openConnection() as HttpURLConnection
                c.connectTimeout = 6000
                c.readTimeout = 20000
                c.inputStream.use { it.readBytes() }
            }.getOrNull()
            if (r != null && r.isNotEmpty()) return r
        }
        return null
    }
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