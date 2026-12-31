package com.itemshop.app.content

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.ui.res.painterResource
import com.itemshop.app.R
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.GaussianSplattingComponent
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.event.AnimationEvents
import com.pico.spatial.core.ecs.LoadType
import com.pico.spatial.core.ecs.ModelFormat
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.GaussianSplattingResource
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.toColor4
import com.pico.spatial.ui.foundation.gesture.detectSpatialDragGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialRotateGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialScaleGesture
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.platform.LengthUnit
import com.pico.spatial.ui.platform.LocalPhysicalLengthConverter
import java.io.File
import java.util.IdentityHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val TAG = "ItemShop"
// 「人穿的衣服」类关键词：命中就按人对待（1:1 落地、按身高放大、预览也站到地上）
private val DRESS_WORDS = listOf(
    "服装", "模特", "大衣", "开衫", "西裤", "外套", "衬衫", "衬衣",
    "连衣裙", "上衣", "裤子", "裙", "西装", "风衣", "毛衣",
)
// 拼装人偶/手办这类小件实物：后台没填尺寸时按 0.60 米算
private val DOLL_WORDS = listOf("人偶", "拼装", "娃娃", "手办", "关节")
private const val DEFAULT_SHOP_NAME = "乐逛XR"
/** 手动拧/拖动模型后，暂停自动旋转的宽限毫秒数，松手超过这个时间再继续自转 */
private const val MANUAL_GRACE_MS = 3000L

private val Accent = Color(0xFF38E1B0)
private val Muted = Color(0xFF9BB0C9)
private val Card = Color(0xFF16202E)

/** 橱窗里的小货架尺寸（米） */
private const val POD_W = 2.2f
private const val POD_D = 1.6f
private const val POD_WALL_H = 2.0f
/** 地面放到视线以下，免得相机正好贴地 */
private const val FLOOR_Y = -0.75f
/** 「实际大小」放大后挪到左前空地（别压着右边面板和翻页键），并只留一根窄柱当抓手 */
private const val REAL_SIDE_X = -1.05f
private const val REAL_SIDE_Z = 0.30f
private const val REAL_GRAB_W = 0.20f
/** 碗盘/托盘这类「上桌的东西」按实际大小摆放时，落在桌面高度而不是地板：
 *  掉到 2 米多以下的地板上，一只正常大小的碗看着只剩指甲盖大，没法判断尺寸。
 *  注意这是房间坐标，地板在 FLOOR_Y=-0.75，所以 0.15 大约等于离地 0.9 米——
 *  真实饭桌的高度，看的时候略微低头就够，别抬到 1.5 米那种脑袋顶上（原来 0.75 就是这么高的）。 */
private const val REAL_TABLE_Y = 0.15f
/** 高度低于这个数（米）就当是上桌的扁东西（碗、盘、托盘、套餐） */
private const val REAL_TABLE_MAX_H = 0.25f

private fun shopFile(ctx: Context, sub: String, name: String): File? {
    val dir = File(ctx.getExternalFilesDir(null), sub).apply { mkdirs() }
    return File(dir, name).takeIf { it.isFile }
}

/** 一件商品在本地目录里的存档记录（重启后按它还原） */
class Rec(
    var title: String,
    var price: String,
    var desc: String,
    var link: String,
    var path: String,
    var idx: Int,
    // 商品自带的语音介绍（mp3 路径/网址）；空 = 用文字合成语音
    var audio: String = "",
    // 电脑后台可调的摆放（相对展架格位的偏移，单位米）
    var posX: Float? = null,
    var posY: Float? = null,
    var posZ: Float? = null,
    var scaleK: Float? = null,
    var rotY: Float? = null,
    // 官方样例的展示设定：自动旋转 / 播放自带动作
    var spin: Boolean = false,
    var anim: Boolean = true,
    // 所属店铺（店长）的 id；空 = 没归属
    var seller: String = "",
    // 正片（歌/台词 mp3）+ 逐字歌词 .wlrc + 逐字音高 .pitch.json + 频谱 .wave.json：齐了就能开立体歌词舞台
    var media: String = "",
    var wlrc: String = "",
    var pitch: String = "",
    var wave: String = "",
    // 歌曲/台词这类没有模型的商品：封面图，用来立一张「歌曲」牌
    var cover: String = "",
    // 语音介绍（intro.wav）：点「语音介绍这件商品」先播它
    var intro: String = "",
    // 这件商品自己的 B站链接（后台填；空 = 走店铺的 B站页）
    var linkB: String = "",
    // 可拼装商品：后台传上来的各部件模型（绝对路径）；空 = 不是可拼装
    var parts: List<String> = emptyList(),
    // 组合商品：一页并排站 3 个人（各自带动作）；空 = 不是组合
    var combo: List<String> = emptyList(),
    // 组合里每个人的朝向 / 左右偏移（米，叠加在默认间距上）/ 大小倍数，空 = 用默认
    var comboRotY: List<Float> = emptyList(),
    var comboX: List<Float> = emptyList(),
    var comboScale: List<Float> = emptyList(),
    // 每个人/每件东西的目标高度（米）；填了就按它，不填按 0.44×大小 倍
    var comboH: List<Float> = emptyList(),
    // 组合里每个人的上下 / 前后偏移（米）
    var comboY: List<Float> = emptyList(),
    var comboZ: List<Float> = emptyList(),
    // 这件东西的真实尺寸（米）：宽 / 高 / 厚。填了「实际大小」键就按它 1:1 放大，
    // 空 = 按模型自身的原始尺寸（模型本来多大就多大）
    var realW: Float? = null,
    var realH: Float? = null,
    var realD: Float? = null,
    // 头显里自己攒出来的商品（组套）：不跟着后台样例清单同步，不会被「后台没有就撤掉」误删
    var local: Boolean = false,
    // 后台/样例里标了「这是人」（手办、雕像这类 glb 没骨骼也不含服装词）：
    // 标了就按人摆——预览 0.8 米、实际大小=真人高、站正前方居中
    var human: Boolean = false,
)

/** 一个店铺（店长）：名称、城市、闲鱼 / B站 链接、头像 */
class Seller(
    var id: String,
    var name: String,
    var city: String = "",
    var avatar: String = "",
    var xianyu: String = "",
    var bili: String = "",
)

private fun floatsOf(o: org.json.JSONObject, key: String): List<Float> = runCatching {
    // 位置要对齐：后台没填的那一位留 NaN（占位），调用处按「没填」处理
    val a = o.optJSONArray(key) ?: return@runCatching emptyList<Float>()
    (0 until a.length()).map { k -> a.optDouble(k, Double.NaN).toFloat() }
}.getOrDefault(emptyList())

private fun sellerFile(ctx: Context): File {
    val dir = File(ctx.getExternalFilesDir(null), "shop").apply { mkdirs() }
    return File(dir, "sellers.json")
}

private fun loadSellers(ctx: Context): List<Seller> = runCatching {
    val f = sellerFile(ctx)
    if (!f.isFile) return emptyList()
    val arr = org.json.JSONArray(f.readText())
    (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        Seller(
            o.optString("id", "s$i"),
            o.optString("name"),
            o.optString("city"),
            o.optString("avatar"),
            o.optString("xianyu"),
            o.optString("bili"),
        )
    }
}.getOrElse { emptyList() }

private fun loadShopName(ctx: Context): String = runCatching {
    val f = shopFile(ctx, "shop", "shop.json") ?: return ""
    org.json.JSONObject(f.readText()).optString("name")
}.getOrElse { "" }

/** 六个摆放位：下层三个、上层三个（x, 落板高度） */
private val SLOTS = listOf(
    -0.44f to -0.243f,
    0f to -0.243f,
    0.44f to -0.243f,
    -0.44f to 0.147f,
    0f to 0.147f,
    0.44f to 0.147f,
)

/** 一页摆几件（一页 1 件，翻页再加载下一个；16G 内存一屏 2 个也卡） */
private const val PAGE_SIZE = 1

/**
 * 价签（商品介绍那条牌子）统一挂在这个高度：全部商品一个位置，
 * 高过展厅里所有模型（人偶头顶约 1.05），模型挡不住字、字也压不到模型。
 */
private const val PRICE_LABEL_Y = 1.20f
/** 人形商品（VRM / 带人的 glb）后台没填真实身高时，按等身真人 1.66 米算——和你差不多高 */
private const val PERSON_H = 1.66f
// 人形会往前走做动作（VRM 自带动画）：放大到实际大小时先往后退这么多米，
// 保证整套动作演完也不叠到人身上、不会挡住视线
private const val PERSON_BACK = 1.30f

/** 扁模型（整盘套餐、托盘这类）踩在台面太靠下，统一往上抬这么多，抬到视平线附近 */
private const val FLAT_LIFT = 0.30f

/**
 * 食物类（扁的、上桌的）不放展台，放「餐桌高」：真实地板往上 0.75 米。
 * 站在/坐在桌前看，都能俯视看见碗里装的是什么，而不是跟眼睛齐平只看到碗边。
 */
private const val DESK_Y = 0.75f

/** 食物比展台摆位再近这么多米：它是「端到你面前给你吃」的东西，不该离得跟宠物一样远 */
private const val FOOD_NEAR = 0.08f

/**
 * 眼到地的近似高度，用来从「当前眼高」倒推真实地板。
 * 站着玩和坐着玩差 0.42 米，整套商品的高度基准都要跟着变，所以要分成两套。
 */
private const val EYE_SIT = 1.20f
private const val EYE_STAND = 1.62f

/** 最多能摆的件数：货架 6 件 + 前面地台 12 件 */
private const val SHELF_MAX = 18

/** 第 i 件商品的落位：货架两层各 3 位，第 7 件起摆到前面的地台上（3 排 × 4 位） */
private fun slotOf(i: Int): Triple<Float, Float, Float> {
    if (i < 6) {
        val (x, y) = SLOTS[i]
        return Triple(x, y, -0.30f)
    }
    val k = i - 6
    val row = k / 4
    val col = k % 4
    val xs = floatArrayOf(-0.57f, -0.19f, 0.19f, 0.57f)
    return Triple(xs[col], -0.42f, 0.05f + row * 0.25f)
}

private fun catalogFile(ctx: Context): File {
    val dir = File(ctx.getExternalFilesDir(null), "shop").apply { mkdirs() }
    return File(dir, "catalog.json")
}

private fun loadCatalog(ctx: Context): List<Rec> = runCatching {
    val f = catalogFile(ctx)
    if (!f.isFile) return emptyList()
    // 电脑端只写零件/组合成员的文件名（跟 path 一样），这里补成头显里的绝对路径，File(it).isFile 才认
    val shopDir = f.parentFile ?: File(ctx.getExternalFilesDir(null), "shop")
    fun devPath(s: String): String =
        if (s.startsWith("/")) s else File(shopDir, File(s).name).absolutePath
    val arr = org.json.JSONArray(f.readText())
    (0 until arr.length()).mapNotNull { i ->
        val o = arr.getJSONObject(i)
        // 下架的商品（后台点了「下架」）不进店，顾客在头显里看不到，但后台还留着好编辑
        if (o.optBoolean("off", false)) return@mapNotNull null
        Rec(
            o.optString("title"),
            o.optString("price"),
            o.optString("desc"),
            o.optString("link"),
            o.optString("path"),
            o.optInt("idx", i),
            o.optString("audio"),
            o.optDouble("posX", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
            o.optDouble("posY", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
            o.optDouble("posZ", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
            o.optDouble("scaleK", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
            o.optDouble("rotY", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
            o.optBoolean("spin", false),
            o.optBoolean("anim", true),
            o.optString("seller"),
            o.optString("media"),
            o.optString("wlrc"),
            o.optString("pitch"),
            o.optString("wave"),
            o.optString("cover"),
            o.optString("intro"),
            o.optString("linkB"),
            parts = runCatching {
                val a = o.optJSONArray("parts") ?: return@runCatching emptyList<String>()
                (0 until a.length()).map { k -> a.optString(k) }.filter { it.isNotBlank() }.map { devPath(it) }
            }.getOrDefault(emptyList()),
            combo = runCatching {
                val a = o.optJSONArray("combo") ?: return@runCatching emptyList<String>()
                (0 until a.length()).map { k -> a.optString(k) }.filter { it.isNotBlank() }.map { devPath(it) }
            }.getOrDefault(emptyList()),
            comboRotY = floatsOf(o, "comboRotY"),
            comboX = floatsOf(o, "comboX"),
            comboScale = floatsOf(o, "comboScale"),
            comboH = floatsOf(o, "comboH"),
            comboY = floatsOf(o, "comboY"),
            comboZ = floatsOf(o, "comboZ"),
            realW = o.optDouble("realW", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
            realH = o.optDouble("realH", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
            realD = o.optDouble("realD", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
            human = o.optBoolean("human", false),
        )
    }.sortedBy { it.idx }
    // 「模型 + 正片」挤在同一件商品里的，摊成两件：模型归模型，歌归歌（歌那件不挂模型、不选动作）
    .flatMap { r ->
        if (r.path.isNotBlank() && r.media.isNotBlank()) {
            listOf(
                Rec(
                    title = r.title, price = r.price, desc = r.desc, link = r.link,
                    path = r.path, idx = r.idx, audio = r.audio,
                    posX = r.posX, posY = r.posY, posZ = r.posZ, scaleK = r.scaleK, rotY = r.rotY,
                    spin = r.spin, anim = r.anim, seller = r.seller, cover = r.cover, intro = r.intro,
                    parts = r.parts, human = r.human,
                ),
                Rec(
                    title = r.title, price = r.price, desc = r.desc, link = r.link,
                    path = "", idx = r.idx, audio = "",
                    posX = r.posX, posY = r.posY, posZ = r.posZ, scaleK = r.scaleK, rotY = r.rotY,
                    spin = r.spin, anim = r.anim, seller = r.seller,
                    media = r.media, wlrc = r.wlrc, pitch = r.pitch, wave = r.wave, cover = r.cover, intro = r.intro,
                ),
            )
        } else {
            listOf(r)
        }
    }
}.getOrElse { emptyList() }

/** 只改一件的上/下架状态：catalog.json 里打 off 记号，条目、模型、封面、语音全留着。下架不是删除。 */
private fun setCatalogOff(ctx: Context, title: String, off: Boolean) {
    runCatching {
        val f = catalogFile(ctx)
        if (!f.isFile) return
        val oldText = f.readText()
        val arr = org.json.JSONArray(oldText)
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optString("title") != title) continue
            if (off) o.put("off", true) else o.remove("off")
            o.put("edited", true)
        }
        runCatching { java.io.File(f.parentFile, "catalog.bak.json").writeText(oldText) }
        f.writeText(arr.toString())
        Log.i(TAG, "上下架：$title -> ${if (off) "下架（留档）" else "上架"}")
    }.onFailure { Log.w(TAG, "上下架写盘失败: ${it.message}") }
}

private fun saveCatalog(ctx: Context, list: List<Rec>) {
    runCatching {
        // 存盘前先把老清单读回来：下架（off）、后台改过的记号（edited）、本机自己加的（local）
        // 这些不在 Rec 里的字段要跟着留住，不然店里一存盘，下架的商品就整条消失、后台的尺寸也丢
        val old = runCatching {
            val f = catalogFile(ctx)
            if (f.isFile) org.json.JSONArray(f.readText()) else org.json.JSONArray()
        }.getOrDefault(org.json.JSONArray())
        val oldByTitle = HashMap<String, org.json.JSONObject>()
        for (i in 0 until old.length()) {
            val o = old.optJSONObject(i) ?: continue
            val t = o.optString("title")
            if (t.isNotBlank() && !oldByTitle.containsKey(t)) oldByTitle[t] = o
        }
        val arr = org.json.JSONArray()
        val seen = HashSet<String>()
        list.forEach { r ->
            seen.add(r.title)
            val base = oldByTitle[r.title]?.let { org.json.JSONObject(it.toString()) } ?: org.json.JSONObject()
            arr.put(
                base.apply {
                    put("title", r.title)
                    put("price", r.price)
                    put("desc", r.desc)
                    put("link", r.link)
                    put("path", r.path)
                    put("idx", r.idx)
                    if (r.audio.isNotBlank()) put("audio", r.audio)
                    if (r.media.isNotBlank()) put("media", r.media)
                    if (r.wlrc.isNotBlank()) put("wlrc", r.wlrc)
                    if (r.pitch.isNotBlank()) put("pitch", r.pitch)
                    if (r.wave.isNotBlank()) put("wave", r.wave)
                    if (r.cover.isNotBlank()) put("cover", r.cover)
                    if (r.intro.isNotBlank()) put("intro", r.intro)
                    r.posX?.let { put("posX", it) }
                    r.posY?.let { put("posY", it) }
                    r.posZ?.let { put("posZ", it) }
                    r.scaleK?.let { put("scaleK", it) }
                    r.rotY?.let { put("rotY", it) }
                    put("spin", r.spin)
                    put("anim", r.anim)
                    if (r.seller.isNotBlank()) put("seller", r.seller)
                    if (r.linkB.isNotBlank()) put("linkB", r.linkB)
                    if (r.parts.isNotEmpty()) put("parts", org.json.JSONArray(r.parts))
                    if (r.combo.isNotEmpty()) put("combo", org.json.JSONArray(r.combo))
                    if (r.comboRotY.isNotEmpty()) put("comboRotY", org.json.JSONArray(r.comboRotY))
                    if (r.comboX.isNotEmpty()) put("comboX", org.json.JSONArray(r.comboX))
                    if (r.comboScale.isNotEmpty()) put("comboScale", org.json.JSONArray(r.comboScale))
                    if (r.comboH.isNotEmpty()) put("comboH", org.json.JSONArray(r.comboH))
                    if (r.comboY.isNotEmpty()) put("comboY", org.json.JSONArray(r.comboY))
                    if (r.comboZ.isNotEmpty()) put("comboZ", org.json.JSONArray(r.comboZ))
                    r.realW?.let { put("realW", it) }
                    r.realH?.let { put("realH", it) }
                    r.realD?.let { put("realD", it) }
                    if (r.local) put("local", true)
                    if (r.human) put("human", true)
                },
            )
        }
        // 已经下架的商品不在这一批里（loadCatalog 会跳过它们），但清单里得留着，不然一存盘就真删了
        for (i in 0 until old.length()) {
            val o = old.optJSONObject(i) ?: continue
            if (!o.optBoolean("off", false)) continue
            if (seen.contains(o.optString("title"))) continue
            arr.put(o)
        }
        // 落盘前留一份上一版清单（catalog.bak.json）：点错删除还能捞回来
        runCatching {
            val cf = catalogFile(ctx)
            if (cf.isFile && cf.readText().isNotBlank()) {
                java.io.File(cf.parentFile, "catalog.bak.json").writeText(cf.readText())
            }
        }
        catalogFile(ctx).writeText(arr.toString())
        Log.i(TAG, "已保存 ${list.size} 件商品（另保留下架 ${arr.length() - list.size} 件）")
    }.onFailure { Log.w(TAG, "保存商品失败: ${it.message}") }
}

private suspend fun loadFit(
    ctx: Context,
    f: File,
    target: Float,
    byHeight: Boolean,
    baseY: Float,
    pos: Vector3,
): Pair<Entity, Vector3>? = withContext(Dispatchers.Main.immediate) {
    runCatching {
        val e = loadModelEntity(ctx, f)
        if (e.components[TransformComponent::class.java] == null) {
            e.components.set(TransformComponent())
        }
        val bb = e.getVisualBounds(e, true, true)
        val size = bb.size
        val dim = if (byHeight) size.y else maxOf(size.x, size.y, size.z)
        val s = if (dim > 0.0001f) target / dim else 1f
        val c = bb.center
        e.components[TransformComponent::class.java]?.apply {
            scaleVector = Vector3(s)
            setPosition(Vector3(pos.x - c.x * s, baseY - bb.min.y * s, pos.z - c.z * s))
        }
        fitScaleMap[e] = s
        e to Vector3(size.x * s, size.y * s, size.z * s)
    }.onFailure { Log.w(TAG, "load ${f.name} 失败: ${it.message}") }.getOrNull()
}

/** loadFit 把模型缩到目标尺寸时用的系数：有了它才能反算出模型自己的原始尺寸（「实际大小」靠它）*/
private val fitScaleMap = java.util.IdentityHashMap<Entity, Float>()

/**
 * 摆好之后实测出来的真实高度。VRM 带骨骼动画的模型，loadFit 缩到 0.38 米只是「静止姿势」的量法，
 * 动画一播、骨骼伸开，实际会长到两倍多 —— 所以要按实测高来定「头顶落在眼睛下方」。
 */
private val realHE = java.util.IdentityHashMap<Entity, Float>()

/** 立体歌词舞台（PitchStar 音准星）是否自动搭出来。默认关：那块大面板会把商品挡死。 */
@Volatile
private var lyricAuto = false

/**
 * 按「目标长度 / 目标粗细」把一件部件立起来，底边落在 bottomY 上、水平位置放在 x、
 * 深度放在 z。自动看模型哪条轴最长（胳膊有的是 Z 向躺着、有的是 Y 向立着），
 * 把最长轴转到 Y 轴朝上，再缩放到目标长度。给可拼装商品把零件一件件排开展示用。
 */
private suspend fun loadPartAt(
    ctx: Context,
    f: File,
    tLen: Float,
    tThick: Float,
    x: Float,
    bottomY: Float,
    z: Float,
): Pair<Entity, Vector3>? = withContext(Dispatchers.Main.immediate) {
    runCatching {
        val e = loadModelEntity(ctx, f)
        if (e.components[TransformComponent::class.java] == null) e.components.set(TransformComponent())
        val bb = e.getVisualBounds(e, true, true)
        val sz = bb.size
        val c = bb.center
        val ax = when {
            // 只有「明显躺着的细长件」（胳膊这种）才转；躯干/臀部本来立着，别把它们的宽度转成高度
            sz.y >= sz.x && sz.y >= sz.z -> 1
            sz.z >= sz.x && sz.z > 2f * sz.y -> 2
            sz.x > sz.z && sz.x > 2f * sz.y -> 0
            else -> 1
        }
        // 最长轴 → Y：Z 向躺着的绕 X 转 -90°；X 向躺着的绕 Z 转 +90°
        val rotX = if (ax == 2) -90f else 0f
        val rotZ = if (ax == 0) 90f else 0f
        // 转完之后的宽 / 高 / 厚
        val w = when (ax) { 1 -> sz.x; 2 -> sz.x; else -> sz.y }
        val h = when (ax) { 1 -> sz.y; 2 -> sz.z; else -> sz.x }
        val d = when (ax) { 1 -> sz.z; 2 -> sz.y; else -> sz.z }
        val s = minOf(
            tLen / h.coerceAtLeast(0.0001f),
            tThick / w.coerceAtLeast(0.0001f),
            tThick / d.coerceAtLeast(0.0001f),
        )
        // 圆心跟着转：Z→Y 时 (y,z)→(z,-y)；X→Y 时 (x,y)→(-y,x)
        val cxr = when (ax) { 0 -> -c.y; else -> c.x }
        val cyr = when (ax) { 0 -> c.x; 2 -> c.z; else -> c.y }
        val czr = when (ax) { 2 -> -c.y; else -> c.z }
        e.components[TransformComponent::class.java]?.apply {
            scaleVector = Vector3(s)
            setEulerAngles(EulerAngles(rotX, 0f, rotZ))
            // bottomY 是「底边要落在的高度」：立起来后高 h*s，圆心就在底边往上半个高
            setPosition(Vector3(x - cxr * s, bottomY + h * s / 2f - cyr * s, z - czr * s))
        }
        e to Vector3(w * s, h * s, d * s)
    }.onFailure { Log.w(TAG, "部件 ${f.name} 摆放失败: ${it.message}") }.getOrNull()
}

/** VRM 只是 glTF 的扩展：另存一份 .glb 再喂给加载器 */
private fun vrmToGlb(ctx: Context, f: File): File {
    val dir = File(ctx.cacheDir, "vrm").apply { mkdirs() }
    val out = File(dir, f.nameWithoutExtension + ".glb")
    runCatching {
        if (!out.isFile || out.length() != f.length()) f.copyTo(out, overwrite = true)
    }.onFailure { Log.w(TAG, "VRM 转 glb 失败: ${it.message}") }
    return if (out.isFile) out else f
}

/**
 * 按扩展名选加载方式：PICO 的 Entity.loadSuspend(File) 只认 .glb / .usdz，
 * obj / fbx / stl / gltf 这类必须用 inputStream + ModelFormat 显式告诉它是什么格式，否则加载不出来。
 */
private suspend fun loadModelEntity(ctx: Context, f: File): Entity {
    val name = f.name.lowercase()
    if (name.endsWith(".vrm")) return Entity.loadSuspend(vrmToGlb(ctx, f))
    val fmt = when {
        name.endsWith(".glb") || name.endsWith(".usdz") || name.endsWith(".usda") || name.endsWith(".usdc") -> null
        name.endsWith(".gltf") -> ModelFormat.GLTF
        name.endsWith(".obj") -> ModelFormat.OBJ
        name.endsWith(".fbx") -> ModelFormat.FBX
        name.endsWith(".stl") -> ModelFormat.STL
        name.endsWith(".ply") -> ModelFormat.PLY
        name.endsWith(".spz") -> ModelFormat.SPZ
        else -> null
    }
    if (fmt == null) return Entity.loadSuspend(f)
    Log.i(TAG, "按格式加载 ${f.name} -> $fmt")
    return f.inputStream().use { Entity.loadSuspend(it, fmt) }
}

/**
 * 模型自带骨骼动画（烘进 glb/vrm 的舞蹈）就循环播起来；没有动画返回 false。
 * 播放前要把"每帧把手臂放下来"的旧逻辑关掉，否则会和动画抢骨骼。
 */
private val animCtl = java.util.IdentityHashMap<Entity, com.pico.spatial.core.ecs.animation.AnimationPlaybackController>()

private fun playEmbeddedClip(e: Entity): Boolean = runCatching {
    for (root in e.findSkeletonRootEntity()) {
        val clips = root.getAnimationResources()
        if (clips.isEmpty()) continue
        val clip = clips[0].repeat(9999)
        runCatching { animCtl[e] = root.playAnimation(clip) }
        Log.i(TAG, "播放自带动画 ${clip.getName()}（共 ${clips.size} 段，循环）")
        return true
    }
    false
}.onFailure { Log.w(TAG, "播放自带动画失败: ${it.message}") }.getOrDefault(false)

/** 动作开关：on=true 继续播 / 重新播；false 暂停在当前姿势 */
private fun setMotion(e: Entity, on: Boolean): Boolean = runCatching {
    val ctl = animCtl[e]
    if (ctl == null) {
        if (on) playEmbeddedClip(e) else false
    } else {
        if (on) ctl.resume() else ctl.pause()
        Log.i(TAG, if (on) "动作：继续播" else "动作：暂停")
        true
    }
}.onFailure { Log.w(TAG, "动作开关失败: ${it.message}") }.getOrDefault(false)

/** 手边的转/翻：只改这个模型自己的朝向，不动位置 */
private fun turnModel(e: Entity?, dYaw: Float, dRoll: Float) {
    if (e == null) return
    runCatching {
        val t = e.components[TransformComponent::class.java] ?: return
        val eu = t.eulerAngles
        t.setEulerAngles(EulerAngles(eu.pitch, eu.yaw + dYaw, eu.roll + dRoll))
        Log.i(TAG, "模型转向 yaw=${eu.yaw + dYaw} roll=${eu.roll + dRoll}")
    }.onFailure { Log.w(TAG, "模型转向失败: ${it.message}") }
}

/** 模型绕「身体中轴」翻转时，身体中心相对脚底的位置（pitch 绕 X、roll 绕 Z；yaw 不动这个向量） */
private fun pivotOffset(halfHeight: Float, pitchDeg: Float, rollDeg: Float): Vector3 {
    val p = Math.toRadians(pitchDeg.toDouble()).toFloat()
    val r = Math.toRadians(rollDeg.toDouble()).toFloat()
    return Vector3(
        -halfHeight * kotlin.math.cos(p) * kotlin.math.sin(r),
        halfHeight * kotlin.math.cos(p) * kotlin.math.cos(r),
        halfHeight * kotlin.math.sin(p),
    )
}

/** 高斯泼溅（3DGS）模型：.ply / .spz / .spz4 / .sog */
private suspend fun loadSplat(f: File, target: Float, baseY: Float, pos: Vector3): Pair<Entity, Vector3>? {
    val res = withContext(Dispatchers.IO) {
        runCatching { GaussianSplattingResource(f.absolutePath, LoadType.FROM_STORAGE) }
            .onFailure { Log.w(TAG, "泼溅加载 ${f.name} 失败: ${it.message}") }
            .getOrNull()
    } ?: return null
    return withContext(Dispatchers.Main.immediate) {
        runCatching {
            val e = Entity()
            val comp = GaussianSplattingComponent().apply { gaussianSplattingResource = res }
            e.components.set(comp)
            e.components.set(TransformComponent())
            val bb = runCatching { e.getVisualBounds(e, true, true) }.getOrNull()
            val dim = bb?.let { maxOf(it.size.x, it.size.y, it.size.z) } ?: 0f
            val s = if (dim > 0.0001f) target / dim else 0.20f
            val c = bb?.center ?: Vector3(0f, 0f, 0f)
            val minY = bb?.min?.y ?: 0f
            e.components[TransformComponent::class.java]?.apply {
                scaleVector = Vector3(s)
                setPosition(Vector3(pos.x - c.x * s, baseY - minY * s, pos.z - c.z * s))
            }
            val size = bb?.let { Vector3(it.size.x * s, it.size.y * s, it.size.z * s) }
                ?: Vector3(0.28f, 0.28f, 0.28f)
            Log.i(TAG, "泼溅就绪 ${f.name} 尺寸=${size.x}x${size.y}x${size.z} 缩放=$s")
            e to size
        }.getOrNull()
    }
}

private fun Entity.hitbox(size: Vector3) {    val h = Vector3(
        (size.x * 0.92f).coerceAtLeast(0.10f),
        (size.y * 0.92f).coerceAtLeast(0.10f),
        (size.z * 0.92f).coerceAtLeast(0.10f),
    )
    components.set(
        CollisionComponent(
            collisionShape = listOf(ShapeResource.createBox(Vector3(h.x * 2, h.y * 2, h.z * 2))),
            physicsMaterial = PhysicsMaterialResource(),
        ),
    )
    components.set(InteractableComponent())
    components.set(HoverEffectComponent())
}

/** 声音商品浮板：带播放按钮的小板，点一下播/停语音介绍 */
private fun addAudioCard(
    ctx: Context,
    content: SpatialViewContent,
    at: Vector3,
    title: String,
    price: String,
    desc: String,
    audioPath: String,
): Entity? = runCatching {
    val panel = AttachmentPanelComponent(ctx, 1100, 620, AttachmentPanelComponent.Alignment.CENTER)
    val col = android.widget.LinearLayout(ctx).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        setPadding(28, 28, 28, 28)
        setBackgroundColor(0xE8F4F5F7.toInt())
    }
    val tv = android.widget.TextView(ctx).apply {
        text = "♪ ${title}\n${price}\n${desc.take(46)}"
        setTextColor(0xFF15181C.toInt())
        textSize = 15f
        gravity = android.view.Gravity.CENTER
    }
    val btn = android.widget.Button(ctx).apply {
        text = "▶ 播放语音介绍"
        textSize = 15f
        setBackgroundColor(0xFF2D6BFF.toInt())
        setOnClickListener { VoiceIntro.toggle(ctx, audioPath, "${title}。${desc}") }
    }
    col.addView(tv)
    col.addView(btn)
    panel.content = col
    val e = Entity()
    e.components.set(TransformComponent().apply { setPosition(at) })
    e.components.set(panel)
    e.panelHitbox(0.44f, 0.25f)
    content.addEntity(e)
    Log.i(TAG, "声音商品浮板就绪 $title")
    e
}.onFailure { Log.w(TAG, "声音商品浮板失败: ${it.message}") }.getOrNull()

/** 链接商品浮板：没有本地文件，一块牌子写名字价格，点按钮直接打开闲鱼/B站链接 */
private fun addLinkCard(
    ctx: Context,
    content: SpatialViewContent,
    at: Vector3,
    title: String,
    price: String,
    desc: String,
    link: String,
    openWeb: (String) -> Unit,
): Entity? = runCatching {
    val panel = AttachmentPanelComponent(ctx, 1100, 760, AttachmentPanelComponent.Alignment.CENTER)
    val col = android.widget.LinearLayout(ctx).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        setPadding(32, 32, 32, 32)
        setBackgroundColor(0xE8F4F5F7.toInt())
    }
    val tv = android.widget.TextView(ctx).apply {
        text = "🔗 ${title}\n${price}\n${desc.take(46)}\n（这块牌子按住就能拖着走）"
        setTextColor(0xFF15181C.toInt())
        textSize = 16f
        gravity = android.view.Gravity.CENTER
    }
    col.addView(tv)
    if (link.isNotBlank()) {
        val btn = android.widget.Button(ctx).apply {
            text = "🔗 打开商品链接"
            textSize = 16f
            setBackgroundColor(0xFF2D6BFF.toInt())
            setOnClickListener { openWeb(link) }
        }
        col.addView(
            btn,
            android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 132,
            ),
        )
    } else {
        val hint = android.widget.TextView(ctx).apply {
            text = "（还没填链接）"
            setTextColor(0xFF5F6B7A.toInt())
            textSize = 14f
            gravity = android.view.Gravity.CENTER
        }
        col.addView(hint)
    }
    panel.content = col
    val e = Entity()
    e.components.set(TransformComponent().apply { setPosition(at) })
    e.components.set(panel)
    e.panelHitbox(0.44f, 0.30f)
    content.addEntity(e)
    Log.i(TAG, "链接商品浮板就绪 $title")
    e
}.onFailure { Log.w(TAG, "链接商品浮板失败: ${it.message}") }.getOrNull()

/** 图片商品照片牌：把 jpg/png 立成一张照片（按图片比例定大小），底部带价签，可加语音介绍按钮 */
private fun addImageCard(
    ctx: Context,
    content: SpatialViewContent,
    at: Vector3,
    title: String,
    price: String,
    desc: String,
    imagePath: String,
    audioPath: String,
): Entity? = runCatching {
    val opts = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
    android.graphics.BitmapFactory.decodeFile(imagePath, opts)
    val iw = opts.outWidth.coerceAtLeast(1)
    val ih = opts.outHeight.coerceAtLeast(1)
    val pw = 1024
    val ph = (pw * ih.toFloat() / iw.toFloat()).toInt().coerceIn(512, 1400)
    val ww = pw / 2500f
    val wh = ph / 2500f
    val panel = AttachmentPanelComponent(ctx, pw, ph, AttachmentPanelComponent.Alignment.CENTER)
    val col = android.widget.LinearLayout(ctx).apply {
        orientation = android.widget.LinearLayout.VERTICAL
        setBackgroundColor(0xE8F4F5F7.toInt())
        setPadding(16, 16, 16, 16)
    }
    val so = android.graphics.BitmapFactory.Options().apply {
        val s = maxOf(iw, ih) / 1024
        inSampleSize = if (s > 1) s else 1
    }
    val bmp = android.graphics.BitmapFactory.decodeFile(imagePath, so)
    if (bmp != null) {
        val iv = android.widget.ImageView(ctx).apply {
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            setImageBitmap(bmp)
        }
        col.addView(iv, android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f,
        ))
    } else {
        val fallback = android.widget.TextView(ctx).apply {
            text = "🖼 这张图片显示不出来\n${title}"
            setTextColor(0xFF3C4654.toInt())
            textSize = 20f
            gravity = android.view.Gravity.CENTER
        }
        col.addView(fallback, android.widget.LinearLayout.LayoutParams(
            android.widget.LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f,
        ))
    }
    val bar = android.widget.LinearLayout(ctx).apply {
        orientation = android.widget.LinearLayout.HORIZONTAL
        setPadding(8, 12, 8, 4)
    }
    val tv = android.widget.TextView(ctx).apply {
        text = "$title · $price"
        setTextColor(0xFF15181C.toInt())
        textSize = 15f
    }
    bar.addView(tv, android.widget.LinearLayout.LayoutParams(0, android.widget.LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
    if (audioPath.isNotBlank()) {
        val btn = android.widget.Button(ctx).apply {
            text = "▶ 语音介绍"
            textSize = 13f
            setBackgroundColor(0xFF2D6BFF.toInt())
            setOnClickListener { VoiceIntro.toggle(ctx, audioPath, "${title}。${desc}") }
        }
        bar.addView(btn)
    }
    col.addView(bar)
    panel.content = col
    val e = Entity()
    e.components.set(TransformComponent().apply { setPosition(Vector3(at.x, at.y + wh * 0.5f, at.z)) })
    e.components.set(panel)
    e.panelHitbox(ww, wh)
    content.addEntity(e)
    Log.i(TAG, "图片商品照片牌就绪 $title ${iw}x$ih")
    e
}.onFailure { Log.w(TAG, "图片商品照片牌失败: ${it.message}") }.getOrNull()

/** 给浮板实体加碰撞盒：手柄射线能抓住拖它（和模型一样），不然拖不动 */
private fun Entity.panelHitbox(w: Float, h: Float) {
    components.set(
        CollisionComponent(
            collisionShape = listOf(ShapeResource.createBox(Vector3(w, h, 0.04f))),
            physicsMaterial = PhysicsMaterialResource(),
        ),
    )
    // 触摸/射线命中靠 CollisionComponent 就够；再挂 InteractableComponent 会让「捏合」变成抓取拖拽，
    // 结果捏合一律被当拖动、按钮永远点不中（手指戳能中、捏合不中就是它）
}

/** 价签上的那行字：title + 模型类型（按真实文件后缀，别把 glb 写成 VRM）+ 价格 */
private fun labelText(title: String, price: String, modelFile: String = ""): String {
    val kind = when {
        modelFile.endsWith(".vrm", true) -> "VRM 模型"
        modelFile.endsWith(".glb", true) || modelFile.endsWith(".gltf", true) -> "glb 模型"
        modelFile.endsWith(".fbx", true) || modelFile.endsWith(".obj", true) -> "3D 模型"
        else -> ""
    }
    val sb = StringBuilder(title)
    if (!title.contains("VRM", true) && kind.isNotBlank()) sb.append("  ·  ").append(kind)
    if (price.isNotBlank()) sb.append("  ").append(price)
    return sb.toString()
}

/** 商品头顶的悬空价签（返回实体和文字控件，方便改价/删除时更新） */
private fun addPriceLabel(
    ctx: Context,
    content: SpatialViewContent,
    at: Vector3,
    title: String,
    price: String,
    modelFile: String = "",
): Pair<Entity, android.widget.TextView>? {
    val out = runCatching {
        val d = ctx.resources.displayMetrics.density
        val tv = android.widget.TextView(ctx).apply {
            text = labelText(title, price, modelFile)
            setTextColor(0xFF15181C.toInt())
            textSize = 18f
            gravity = android.view.Gravity.CENTER
            setPadding((12 * d).toInt(), (6 * d).toInt(), (12 * d).toInt(), (6 * d).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 14 * d
                setColor(0xF2FFFFFF.toInt())
                setStroke((1.5f * d).toInt(), 0x1F000000.toInt())
            }
        }
        val panel = AttachmentPanelComponent(
            ctx,
            (380 * d).toInt(),
            (96 * d).toInt(),
            AttachmentPanelComponent.Alignment.TOP_CENTER,
        )
        panel.content = tv
        val e = Entity()
        e.components.set(TransformComponent().apply { setPosition(at) })
        e.components.set(panel)
        content.addEntity(e)
        e to tv
    }.onFailure { Log.w(TAG, "价签失败: ${it.message}") }.getOrNull()
    return out
}

private fun moveBy(e: Entity, dx: Float, dy: Float, dz: Float) {
    e.components[TransformComponent::class.java]?.let { t ->
        val p = t.position
        t.setPosition(Vector3(p.x + dx, p.y + dy, p.z + dz))
    }
}

private class ShopGroup {
    var shelf: Entity? = null
    private val entries = mutableListOf<Entity>()
    private val home = IdentityHashMap<Entity, Vector3>()
    private var zOffset = 0f

    fun add(e: Entity) {
        entries.add(e)
        e.components[TransformComponent::class.java]?.let { home[e] = it.position }
    }

    fun isShelf(e: Entity) = e === shelf

    fun remove(e: Entity) {
        entries.remove(e)
        home.remove(e)
    }

    fun shift(dx: Float, dy: Float, dz: Float) {
        val next = zOffset + dz
        if (next < -0.60f || next > 1.20f) return
        zOffset = next
        entries.forEach { moveBy(it, dx, dy, dz) }
    }

    fun reset() {
        entries.forEach { e ->
            home[e]?.let { h -> e.components[TransformComponent::class.java]?.setPosition(h) }
        }
        zOffset = 0f
    }

    /** 拼装台期间把整店挪到脚下视野外（贴面板实体删不掉，只能挪走） */
    fun park() {
        entries.forEach { e ->
            e.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -80f, 0f))
        }
    }

    fun unpark() = reset()
}

private class ShopContentHolder {
    var content: SpatialViewContent? = null
}

/** 立体歌词舞台的持有者（离场时好回收播放器与每帧订阅） */
private class LyricStageHolder {
    // 歌词舞台（PitchStar 音准星）默认不搭：那块面板很大，搭在商品旁会把商品全挡住。
    // 想看时用调试广播 lyric 打开，或者后台另开页面。
    var stage: LyricStage? = null
}

private class ShopHandTracker {
    var active = false
    var ts = 0L
    var pitch = 0f
    var yaw = 0f
    var roll = 0f
}

private fun buildPod(
    ctx: Context,
    content: SpatialViewContent,
    group: ShopGroup,
    shopName: String,
): android.widget.TextView? {
    // 招牌
    val sign = runCatching {
        val d = ctx.resources.displayMetrics.density
        val tv = android.widget.TextView(ctx).apply {
            text = "$shopName · 点商品看详情"
            setTextColor(0xFF15181C.toInt())
            textSize = 20f
            gravity = android.view.Gravity.CENTER
            setPadding((18 * d).toInt(), (8 * d).toInt(), (18 * d).toInt(), (8 * d).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 16 * d
                setColor(0xE6101927.toInt())
                setStroke((2f * d).toInt(), 0xFF38E1B0.toInt())
            }
        }
        val panel = AttachmentPanelComponent(
            ctx,
            (720 * d).toInt(),
            (120 * d).toInt(),
            AttachmentPanelComponent.Alignment.BOTTOM_CENTER,
        )
        panel.content = tv
        val e = Entity()
        e.components.set(TransformComponent().apply { setPosition(Vector3(0f, 1.43f, -1.12f)) })
        e.components.set(panel)
        // 招牌不再挂进场景：那块「乐铺 XR · 点商品看详情」的牌子看着像按钮却点不动，用户要求去掉
        tv
    }.getOrNull()
    // 地面已去掉：不再有底板横在前面挡手
    // 灰色后墙已去掉：右侧信息卡不再被挡
    return sign
}
@Composable
fun ShopWindow() {
    val context = LocalContext.current
    val converter = LocalPhysicalLengthConverter.current
    val density = LocalDensity.current
    val tracker = remember { ShopHandTracker() }
    val productMap = remember { IdentityHashMap<Entity, ProductInfo>() }
    // 整店的高度基准（0.39 台面按当前眼高校准出来的偏移）与你本人的大致眼高：
    // 提前声明，摆商品和「实际大小」都要用
    // 上次进店时的眼高：头显没戴在头上时拿不到位姿，先用这个兜底把店摆出来（戴上后再校正）
    val lastEyeY = remember {
        context.getSharedPreferences("shop", Context.MODE_PRIVATE).getFloat("last_eye_y", 0f)
    }
    var stageDy by remember { mutableStateOf(if (lastEyeY > 0.5f) lastEyeY - 0.74f else 0f) }
    var stageAligned by remember { mutableStateOf(lastEyeY > 0.5f) }
    // 这一件是不是「人形」（VRM/带人的 glb）：人形的实际大小按 1:1 真人身高算，脚踩真实地板
    val humanE = remember { IdentityHashMap<Entity, Boolean>() }
    // 真实地板的微调量（米）：坐着看和站着看眼高不一样，地板高度要能对一下，存进 prefs 下次还在
    val floorPrefs0 = remember { context.getSharedPreferences("shop", Context.MODE_PRIVATE) }
    // 站/坐两套高度：进店**先问**「你现在是坐着还是站着」，商品一件都不上，选完再摆。
    // 选择会存下来当下次的默认，但每次进店还是问一次（可能是不同的人戴）
    var postureMode by remember { mutableStateOf(floorPrefs0.getString("posture", "sit") ?: "sit") }
    // 门闸：true = 还没选姿势，所有摆货都要等。用原子布尔，不依赖 Compose 快照（state 在协程里读不牢）
    val pickGate = remember { java.util.concurrent.atomic.AtomicBoolean(true) }
    var floorAdj by remember { mutableStateOf(floorPrefs0.getFloat("floor_adj", 0f)) }
    // 人形后退量的再微调（米）
    var backAdj by remember { mutableStateOf(floorPrefs0.getFloat("person_back_adj", 0f)) }
    // 真实地板的绝对高度：台面基准是「眼高 - 0.35」，所以地板要按「你现在坐着还是站着」倒推。
    // 坐着眼到地约 1.20 米、站着约 1.62 米，差的那 0.42 米只影响地板，不该把整个台面一起抬起来
    val eyeFloorNow = if (postureMode == "stand") EYE_STAND else EYE_SIT
    fun floorBase(): Float = stageDy + 0.74f - eyeFloorNow + floorAdj

    /** 选完站/坐：存下来，并让等在门口没摆货的那段流程继续走 */
    // 选择屏期间：除了「我坐着 / 我站着」，别的面板（翻页条、右侧信息卡）一律不出现
    var pickDone by remember { mutableStateOf(!pickGate.get()) }
    fun pickPosture(m: String) {
        postureMode = m
        floorPrefs0.edit().putString("posture", m).putFloat("floor_adj", 0f).apply()
        pickGate.set(false)
        pickDone = true
        Log.i(TAG, "进店选姿势 -> $m（商品开始摆）")
    }

    // 头显位姿（提到前面：定位/后退这些要按「你站在哪儿」算方向）
    val hmdProv = remember { com.pico.spatial.tracking.hmd.HMDTrackingProvider() }
    val hmdRef = remember {
        java.util.concurrent.atomic.AtomicReference<com.pico.spatial.tracking.hmd.HMDPose?>(null)
    }
    // 商品件数：productMap 是普通 Map 不会触发重组，用轮询把真实件数喂给界面
    var itemCount by remember { mutableStateOf(0) }
    val labelMap = remember { IdentityHashMap<Entity, Entity>() }
    val group = remember { ShopGroup() }
    val contentHolder = remember { ShopContentHolder() }
    val stageHolder = remember { LyricStageHolder() }
    DisposableEffect(Unit) {
        onDispose {
            runCatching { stageHolder.stage?.release() }
            stageHolder.stage = null
        }
    }
    var showAdd by remember { mutableStateOf(false) }
    var focusEntity by remember { mutableStateOf<Entity?>(null) }
    val pulled = remember { java.util.Collections.newSetFromMap(IdentityHashMap<Entity, Boolean>()) }
    val rigMap = remember { IdentityHashMap<Entity, com.pico.spatial.core.ecs.SkeletonPoseComponent>() }
    val rootOf = remember { IdentityHashMap<Entity, Entity>() }
    val rigIdx = remember { IdentityHashMap<Entity, Int>() }
    val rigRest = remember { IdentityHashMap<Entity, List<com.pico.spatial.core.math.Transform>>() }
    var rigTick by remember { mutableIntStateOf(0) }
    var rooms by remember { mutableStateOf<List<HostInfo>>(emptyList()) }
    // 「进别人的店」列表开着没（面板上是一列店名按钮）
    var roomsOpen by remember { mutableStateOf(false) }
    // 「组套」：把同一套的几件模型（同套的几件）选出来，一起并排摆成一个造型，存成一条组合商品
    var groupOpen by remember { mutableStateOf(false) }
    val groupSel = remember { mutableStateListOf<Rec>() }
    var groupPage by remember { mutableIntStateOf(0) }
    var groupTick by remember { mutableIntStateOf(0) }
    // 每家店的图标（店老板在电脑后台传的那张），找店列表里显示
    var roomIcons by remember { mutableStateOf<Map<String, ImageBitmap>>(emptyMap()) }
    val allRecs = remember { mutableListOf<Rec>() }
    // 店铺（店长）列表与当前选中：空串 = 看全部
    val sellers = remember { mutableStateListOf<Seller>() }
    var shopSel by remember { mutableStateOf("") }
    var page by remember { mutableIntStateOf(0) }
    var pageTick by remember { mutableIntStateOf(0) }
    var loadBusy by remember { mutableStateOf(false) }
    // 当前看这一批：选了店铺就只看这个店的
    fun shownRecs(): List<Rec> = when {
        shopSel.isBlank() -> allRecs.toList()
        // 只有一家店时，老商品（没有归属字段）也算这家店的
        sellers.size <= 1 -> allRecs.toList()
        else -> allRecs.filter { it.seller == shopSel }
    }
    fun sellerName(id: String): String = sellers.firstOrNull { it.id == id }?.name ?: ""
    var armHold by remember { mutableStateOf<com.pico.spatial.core.lifecycle.Cancellable?>(null) }
    // 样例「自动旋转」的每帧订阅，换页/清架时要一起停
    val spinHolds = remember { mutableListOf<com.pico.spatial.core.lifecycle.Cancellable>() }
    // 每个模型最后一次被手动拧/拖动的时间戳：这段时间内自动旋转让位，不覆盖用户摆的角度
    val lastManual = remember { IdentityHashMap<Entity, Long>() }
    // 每件模型的高度一半：手动翻转时以「身体中轴（肚子）」为圆心，而不是脚底板
    val modelHalf = remember { IdentityHashMap<Entity, Float>() }
    // 每件模型「刚摆好」时的位置/朝向/缩放：复位键一键回到这里
    val spawnT = remember { IdentityHashMap<Entity, FloatArray>() }
    // 「恢复实际大小」要用的三样：摆好时的世界尺寸、脚下锚点(x,z,底面高)、放大到实际的倍数
    val sizeE = remember { IdentityHashMap<Entity, Vector3>() }
    val hitE = remember { IdentityHashMap<Entity, Vector3>() }
    val anchorE = remember { IdentityHashMap<Entity, FloatArray>() }
    val realK = remember { IdentityHashMap<Entity, Float>() }
    // 模型自己原来的尺寸（米），「实际大小」的提示按「原尺寸 × 当前缩放」算，别拿摆位前的数当实际
    val natSizeE = remember { IdentityHashMap<Entity, Vector3>() }
    // 现在正按实际大小摆着的那几件（再点一下缩回去）
    val realOn = remember { java.util.Collections.newSetFromMap(IdentityHashMap<Entity, Boolean>()) }
    var realTick by remember { mutableIntStateOf(0) }
    // 组合/组套里除「排头第一件」以外的那几件实体：清台时要一起撤，不然翻页后还赖在台上
    val comboExtras = remember { mutableListOf<Entity>() }
    // 动作是不是正在播（一个键切换用的状态）；motionTick 只为让界面重组刷新文字
    // 卡片按键：碰撞片实体 -> 动作 id
    val cardBtns = remember { IdentityHashMap<Entity, String>() }
    val motionOn = remember { IdentityHashMap<Entity, Boolean>() }
    var motionTick by remember { mutableStateOf(0) }
    fun resetModel(e: Entity) {
        val s = spawnT[e] ?: run { Log.w(TAG, "复位：这件没有记录原位"); return }
        runCatching {
            val tc = e.components[TransformComponent::class.java] ?: return
            tc.setPosition(Vector3(s[0], s[1], s[2]))
            tc.scaleVector = Vector3(s[3], s[4], s[5])
            tc.setEulerAngles(EulerAngles(0f, s[6], 0f))
            Log.i(TAG, "复位完成 pos=${tc.position} yaw=${s[6]}")
        }.onFailure { Log.w(TAG, "复位失败: ${it.message}") }
    }
    // 「恢复实际大小」：以脚下中心为基准放大到真实尺寸（手办就是真手办那么大、沙发就是真沙发那么大），
    // 再点一下缩回橱窗里的预览大小。缩放倍数在摆货时按真实尺寸算好放在 realK 里。
    fun toggleRealSize(e: Entity): String {
        val m = realK[e]
        val a = anchorE[e]
        val sp = spawnT[e]
        if (m == null || a == null || sp == null) {
            Log.w(TAG, "实际大小：没有尺寸记录")
            return "这件还没量到真实尺寸"
        }
        val on = !realOn.contains(e)
        val k = if (on) m else 1f
        var msg = ""
        runCatching {
            val tc = e.components[TransformComponent::class.java] ?: return@runCatching
            // 位置按「锚点 + 偏移×倍数」重算；按实际大小摆时：
            // 家具/大件落地（FLOOR_Y）；碗盘托盘这类扁的**就留在原来的高度长大**——
            // 抬到桌面高度试过两版，用户都嫌太高/看着没变，原地同高度最直观。
            val natHNow = natSizeE[e]?.y ?: 1f
            val flat = natHNow < REAL_TABLE_MAX_H
            // 真实地板的高度：房间原点不是地板（每次开店都会飘），用「你的眼高 - 1.62 米」倒推出来
            val floorY = floorBase()
            val humanoid = humanE[e] == true
            val baseNow = if (on && !flat) floorY else a[2]
            // 扁东西（碗盘/套餐）就在原地看着它长大：不横挪、不前后挪。
            // 挪走以后「远处变大」在视觉上很难对比，人会以为没变化；沙发这类大件才挪开，免得挡住面板。
            // 人形也不挪：它要站在你面前跟你一样高，挪到左前方就变成远处看人了。
            val sideX = if (on && !flat && !humanoid) REAL_SIDE_X else 0f
            val sideZ = if (on && !flat && !humanoid) REAL_SIDE_Z else 0f
            // 人形放大后：脚底贴真实地板。这批模型的原点就在脚底（预览时也是按台面高度直接放的），
            // 所以直接把位置放到地板高度，不要再加半身高——加了就悬空半米多。
            // 食物（扁件）：预览和实际大小都放在「餐桌高度」，位置就用它自己摆好的那个点，
            // 不跟着放大倍数往外推——以前 x/z 也乘 k，放大 2 倍就把盘子推到两倍远，看着像掉在远处地上
            val isFood = flat
            val yNow = if (on && humanoid) {
                floorY
            } else if (isFood) {
                floorY + DESK_Y
            } else {
                baseNow + (sp[1] - a[2]) * k
            }
            // 人形会往前走做动作：按「你的正前方」再退一截，动作演到最前面也碰不到你
            var nx = if (isFood) sp[0] else a[0] + (sp[0] - a[0]) * k + sideX
            var nz = if (isFood) sp[2] else a[1] + (sp[2] - a[1]) * k + sideZ
            if (on && humanoid) {
                // 放成人等高的时候必须站到「店中央、你正前方」，不能原地放大——
                // 服装那两件预览时排在左边半格，原地放大就变成站在你左边侧身，看着是"躲一边去了"
                // 横向固定用店铺中轴 x=0：以前是照你站位/朝向算的，你坐在房间原点右边 0.5 米，
                // 人形就跟着落到右前方（真机日志实测 x=+0.51），在你眼里就是「躲到右边去了」。
                // 纵向只按店铺纵深往你前方推，不再跟着你偏头旋转，免得点按钮时头一歪人也偏到一侧。
                val p0 = hmdRef.get()
                val back = PERSON_BACK + backAdj
                nx = 0f
                nz = if (p0 != null) p0.position.z - back else -1.0f - backAdj
            }
            tc.setPosition(Vector3(nx, yNow, nz))
            tc.scaleVector = Vector3(sp[3] * k, sp[4] * k, sp[5] * k)
            Log.i(TAG, "实际大小落位 x=$nx z=$nz y=$yNow 地板=$floorY 人形=$humanoid 后退=${PERSON_BACK + backAdj} 缩放=${sp[4] * k}")
            tc.setEulerAngles(EulerAngles(0f, sp[6], 0f))
            if (on) {
                // 放大后只留一根窄柱当抓手：体积小、不挡别的按钮，手碰到这件中间还能拖着走
                val hh = ((natSizeE[e]?.y ?: 0.6f) * sp[4] * k).coerceAtLeast(0.3f)
                e.components.set(
                    CollisionComponent(
                        collisionShape = listOf(
                            ShapeResource.createBox(Vector3(REAL_GRAB_W, hh * 0.92f, REAL_GRAB_W)),
                        ),
                        physicsMaterial = PhysicsMaterialResource(),
                    ),
                )
                e.components.set(InteractableComponent())
                e.components.set(HoverEffectComponent())
            } else {
                // 缩回预览大小：恢复成整件的碰撞，和普通商品一样好捏
                // 用摆好时量得的那块（hitE），不用可能虚大的 sizeE，免得又出现「看不见的墙」挡住面板
                hitE[e]?.let { s -> e.hitbox(s) } ?: sizeE[e]?.let { s -> e.hitbox(s) }
            }
            modelHalf[e] = sp[4] * k / 2f
            if (on) realOn.add(e) else realOn.remove(e)
            realTick++
            val nat = natSizeE[e]
            val w = (nat?.x ?: 0f) * sp[3] * k
            val h = (nat?.y ?: 0f) * sp[4] * k
            msg = if (on)
                if (flat) "实际大小：%.2f 米宽 / %.2f 米高 · 就摆在原处、还是这个高度（再点一下缩回去）".format(w, h)
                else if (humanoid) "实际大小：%.2f 米高 · 1:1 真人高，脚踩真实地板（再点一下缩回去）".format(h)
                else "实际大小：%.2f 米宽 / %.2f 米高 · 已挪到左前方、落在地面（再点一下缩回去）".format(w, h)
            else "回到橱窗预览大小"
            Log.i(TAG, "实际大小 on=$on 倍数=$m 宽=$w 高=$h 原尺寸=$nat")
        }.onFailure { Log.w(TAG, "实际大小切换失败: ${it.message}") }
        return msg
    }
    // 原地自转：一件一个订阅，按钮可随时开/停
    val spinSubs = remember { IdentityHashMap<Entity, com.pico.spatial.core.lifecycle.Cancellable>() }
    fun startSpin(e: Entity) {
        if (spinSubs.containsKey(e)) return
        runCatching {
            val scene = e.scene ?: return
            val tc = e.components[TransformComponent::class.java] ?: return
            spinSubs[e] = scene.subscribe(AnimationEvents.PostSystemUpdate::class.java) {
                val now = System.currentTimeMillis()
                if (now - (lastManual[e] ?: 0L) < MANUAL_GRACE_MS) return@subscribe
                runCatching {
                    val eu = tc.eulerAngles
                    tc.setEulerAngles(EulerAngles(eu.pitch, (eu.yaw + 0.5f) % 360f, eu.roll))
                }
            }
            Log.i(TAG, "原地旋转：开 ${productMap[e]?.title}")
        }.onFailure { Log.w(TAG, "原地旋转开失败: ${it.message}") }
    }
    fun stopSpin(e: Entity) {
        spinSubs.remove(e)?.let { runCatching { it.cancel() } }
        Log.i(TAG, "原地旋转：停 ${productMap[e]?.title}")
    }
    var pcHost by remember { mutableStateOf<HostInfo?>(null) }
    suspend fun attachRig(e: Entity) {
        runCatching {
            val meshes = e.findSkinnedMeshEntity()
            if (meshes.isEmpty()) return@runCatching
            val pose = com.pico.spatial.core.ecs.SkeletonPoseComponent()
            meshes.first().components.set(pose)
            meshes.forEach { rootOf[it] = e }
            val n = pose.getJointCount()
            if (n > 0) {
                rigMap[e] = pose
                rigRest[e] = pose.getJointTransforms()
                val names = pose.getJointNames()
                var pick = names.indexOfFirst { it.contains("UpperArm", true) }
                if (pick < 0) pick = 0
                rigIdx[e] = pick
                Log.i(TAG, "可动模型：关节 $n 个，当前=${names.getOrNull(pick)}")
            }
        }.onFailure { Log.w(TAG, "挂骨骼失败: ${it.message}") }
    }

    fun bendJoint(pose: com.pico.spatial.core.ecs.SkeletonPoseComponent, idx: Int, deg: Float) {
        val name = pose.getJointName(idx) ?: return
        val cur = pose.getJointTransform(name) ?: return
        val delta = com.pico.spatial.core.math.EulerAngles(roll = deg).toQuat()
        pose.setJointRotation(name, cur.quaternion * delta)
    }
    /** 按名字找常用关节：左臂 / 右臂 / 左腿 / 右腿 / 头 / 腰 */
    fun pickJoint(pose: com.pico.spatial.core.ecs.SkeletonPoseComponent, vararg keys: String): Int {
        val names = pose.getJointNames()
        for (k in keys) {
            val i = names.indexOfFirst { it.contains(k, ignoreCase = true) }
            if (i >= 0) return i
        }
        return 0
    }

    var addSlot by remember { mutableIntStateOf(0) }
    val prefs = remember { context.getSharedPreferences("shop", Context.MODE_PRIVATE) }
    var shopName by remember {
        // 默认店名「乐逛XR」；老装机里存的旧名（文竹的虚拟小铺 / 乐铺XR / 乐铺空间小店 / 乐玩XR）自动升级成新名
        val saved = prefs.getString("shop_name", DEFAULT_SHOP_NAME) ?: DEFAULT_SHOP_NAME
        mutableStateOf(if (saved == "文竹的虚拟小铺" || saved == "乐铺XR" || saved == "乐铺空间小店" || saved == "乐玩XR") DEFAULT_SHOP_NAME else saved)
    }
    var linkXy by remember { mutableStateOf(prefs.getString("link_xianyu", "") ?: "") }
    var linkBl by remember { mutableStateOf(prefs.getString("link_bili", "") ?: "") }
    var guestXy by remember { mutableStateOf("") }
    var guestBl by remember { mutableStateOf("") }
    var signTv by remember { mutableStateOf<android.widget.TextView?>(null) }
    val labelViews = remember { IdentityHashMap<Entity, android.widget.TextView>() }
    val recOf = remember { IdentityHashMap<Entity, Rec>() }
    val orderList = remember { mutableListOf<Entity>() }
    var priceEdit by remember { mutableStateOf<String?>(null) }
    var linkEdit by remember { mutableStateOf("") }
    // 本机后台网页保存一次就 +1，店里跟着重读清单、重摆货架
    var adminTick by remember { mutableIntStateOf(0) }
    val lanHost = remember { LanHost(context) }
    // 后台网页保存完是在 HTTP 线程里回调的：回主线程再加 tick，别在后台线程动 Compose 状态
    LaunchedEffect(Unit) {
        lanHost.onSaved = {
            android.os.Handler(android.os.Looper.getMainLooper()).post { adminTick++ }
        }
    }
    val announcer = remember { RoomAnnouncer(context) }
    var hosting by remember { mutableStateOf(false) }
    var visiting by remember { mutableStateOf(false) }
    var guestOwner by remember { mutableStateOf<String?>(null) }
    var lanMsg by remember { mutableStateOf("") }
    val voice = remember { VoiceChat(context) }
    var micState by remember { mutableIntStateOf(0) }   // 0 关 / 1 开麦 / 2 闭麦
    var guestIp by remember { mutableStateOf<String?>(null) }
    val peopleEntities = remember { mutableListOf<Entity>() }
    var peopleShown by remember { mutableStateOf(false) }
    val files = remember { listModelFiles(context) }
    val scope = rememberCoroutineScope()
    // 不跟着界面重组销毁的长寿命协程域：模型慢慢加载也不会被打断
    val appScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Main) }

    fun bringClose(e: Entity) {
        val t = e.components[TransformComponent::class.java] ?: return
        // 留在窗口内部（别贴到前面板，否则会被窗口裁掉）
        val z = -0.62f
        val y = 0.78f
        pulled.add(e)
        t.setPosition(Vector3(0f, y, z))
        labelMap[e]?.let { le ->
            val size = e.getVisualBounds(e, true, true).size
            val s = t.scaleVector.y
            le.components[TransformComponent::class.java]
                ?.setPosition(Vector3(0f, y + size.y * s * 0.5f + 0.07f, z))
        }
        Log.i(TAG, "拉到眼前 z=$z")
    }

    fun persist() {
        orderList.forEach { e ->
            val p = productMap[e] ?: return@forEach
            val r = recOf[e] ?: return@forEach
            r.price = p.price
            r.link = p.link
        }
        saveCatalog(context, allRecs.toList())
    }

    // 链接商品卡上的「打开链接」按钮：复用 openXianyu 打开手机面板（在 openXianyu 定义之后赋值）
    var openWebLink: ((String) -> Unit)? = null

    // 新品上架后的「单独摆好」回调：清掉当前这批、把新品摆到它那一页，避免新旧商品叠在同一个位置拖不动
    // （在 clearShelf/buildShelf 定义之后赋值，见 goPage 下方）
    var onShowNewProduct: ((Rec) -> Unit)? = null

    fun addProduct(name: String, price: String, desc: String, link: String, file: File?, audio: String = "") {
        val content = contentHolder.content ?: return
        if (orderList.size >= SHELF_MAX) {
            Log.w(TAG, "展架已满")
            return
        }
        val idx = orderList.size
        addSlot = idx + 1
        val x = 0f
        val baseY = 0.39f + stageDy
        val z = -0.98f
        val shrink = 1f
        val human = file != null && (file.name.endsWith(".vrm", true) || file.name.endsWith(".glb", true))
        scope.launch {
            if (file == null) {
                // 链接/文字商品：只记一条数据，再由回调把它单独摆上展架（不跟当前商品叠在一起）
                val newRec = Rec(name, price, desc, link, "", idx, audio)
                allRecs.add(newRec)
                persist()
                onShowNewProduct?.invoke(newRec)
                Log.i(TAG, "上架链接商品 $name")
                return@launch
            }
            if (isAudioFile(file)) {
                val newRec = Rec(name, price, desc, link, file.absolutePath, idx, audio)
                allRecs.add(newRec)
                persist()
                onShowNewProduct?.invoke(newRec)
                Log.i(TAG, "上架声音商品 $name")
                return@launch
            }
            if (isImageFile(file)) {
                val newRec = Rec(name, price, desc, link, file.absolutePath, idx, audio)
                allRecs.add(newRec)
                persist()
                onShowNewProduct?.invoke(newRec)
                Log.i(TAG, "上架图片商品 $name")
                return@launch
            }
            val at = Vector3(x, 0f, z)
            val r = (if (isSplatFile(file)) {
                loadSplat(file, 0.26f * shrink, baseY, at)
            } else if (human) {
                loadFit(context, file, 0.62f * shrink, byHeight = true, baseY = baseY, pos = at)
            } else {
                loadFit(context, file, 0.24f * shrink, byHeight = false, baseY = baseY, pos = at)
            }) ?: return@launch
            val (e, size) = r
            e.hitbox(size)
                    attachRig(e)
            val label = addPriceLabel(
                context,
                content,
                Vector3(x, stageDy + 0.98f, z),
                name,
                price,
                file.name,
            )
            productMap[e] = ProductInfo(name, price, desc, link, audio)
            val newRec = Rec(name, price, desc, link, file.absolutePath, idx, audio)
            recOf[e] = newRec
            allRecs.add(newRec)
            orderList.add(e)
            group.add(e)
            label?.let { (le, tv) ->
                labelMap[e] = le
                labelViews[e] = tv
                group.add(le)
            }
            content.addEntity(e)
            persist()
            Log.i(TAG, "上架 $name")
        }
    }

    fun deleteProduct(e: Entity) {
        val content = contentHolder.content ?: return
        val gone = recOf[e]
        val p = productMap.remove(e) ?: return
        labelMap.remove(e)?.let { le ->
            runCatching { content.removeEntity(le) }
            group.remove(le)
        }
        labelViews.remove(e)
        runCatching { content.removeEntity(e) }
        group.remove(e)
        pulled.remove(e)
        if (focusEntity === e) focusEntity = null
        if (ShopBasket.current.title == p.title) ShopBasket.current = ProductInfo()
        orderList.remove(e)
        recOf.remove(e)
        gone?.let { allRecs.remove(it) }
        persist()
        Log.i(TAG, "删除商品 ${p.title}")
    }

    suspend fun clearShelf(c: SpatialViewContent) {
        runCatching { spinHolds.forEach { it.cancel() }; spinHolds.clear() }
        runCatching { spinSubs.values.forEach { it.cancel() }; spinSubs.clear() }
        // 组合/组套里「除第一件以外」的那几件：以前没登记，翻页后锅碗还留在台上
        comboExtras.toList().forEach { e ->
            runCatching { c.removeEntity(e) }
            group.remove(e)
            productMap.remove(e)
            recOf.remove(e)
            pulled.remove(e)
            lastManual.remove(e)
        }
        Log.i(TAG, "清台：组合成员 ${comboExtras.size} 件")
        comboExtras.clear()
        // 价签是「贴面板」的独立实体：先把它们从场景里删掉，再把里面的 TextView 藏掉兜底
        val labels = labelMap.values.toList()
        val labelTvs = labelViews.values.toList()
        orderList.toList().forEach { e ->
            runCatching { c.removeEntity(e) }
            group.remove(e)
            productMap.remove(e)
            recOf.remove(e)
            pulled.remove(e)
            lastManual.remove(e)
            // 换页时把「正按实际大小摆着」的记号也清掉：不然新一页会以为那件还大着，按钮一直显示「↩ 预览大小」
            realOn.remove(e)
            realK.remove(e)
            sizeE.remove(e)
            hitE.remove(e)
            natSizeE.remove(e)
            anchorE.remove(e)
            spawnT.remove(e)
        }
        realTick++
        labels.forEach { le ->
            runCatching { c.removeEntity(le) }
            group.remove(le)
        }
        labels.forEach { le ->
            runCatching {
                le.components[AttachmentPanelComponent::class.java]?.content =
                    android.view.View(context).apply {
                        layoutParams = android.view.ViewGroup.LayoutParams(1, 1)
                    }
            }
        }
        labelTvs.forEach { tv ->
            runCatching {
                tv.visibility = android.view.View.GONE
                tv.text = ""
            }
        }
        Log.i(TAG, "清台：商品 ${orderList.size} 件，价签 ${labels.size} 张")
        labelMap.clear()
        labelViews.clear()
        orderList.clear()
    }

    suspend fun buildShelf(c: SpatialViewContent, recs: List<Rec>) {
        // 门口先问「坐着还是站着」：没选之前一件都不摆（所有摆货路径都从这里过，堵一处就够）
        while (pickGate.get()) kotlinx.coroutines.delay(60)
        // 等「高度基准」按当前眼高校准好再摆：不然模型会先在下面站三四秒，再跳上去
        var waitedMs = 0
        while (!stageAligned && waitedMs < 3000) {
            kotlinx.coroutines.delay(30)
            waitedMs += 30
        }
        var placed = 0
        // 同一页的商品并排站开（以前都摆 x=0，第二件正好叠在第一件身上，看着像“少了一件”）
        val span = if (recs.size <= 1) 0f else 0.62f
        recs.take(SHELF_MAX).forEachIndexed { i, item ->
            val xv = (i - (recs.size - 1) / 2f) * span
            val mf = File(item.path)
            // ---- 组合商品：一页并排站多个人/摆多件东西（最多 5 个），各播各的动作 ----
            if (item.combo.size >= 2) {
                val cfiles = item.combo.take(5).map { File(it) }.filter { it.isFile }
                if (cfiles.size >= 2) {
                    val n = cfiles.size
                    val cBaseY = 0.39f + stageDy
                    val cZ = -0.98f
                    val gapX = 0.30f
                    var firstE: Entity? = null
                    var topY = 0f
                    cfiles.forEachIndexed { ci, cf ->
                        // 每个人自己的左右 / 大小 / 朝向（后台没填 = NaN，用默认排队）
                        val ownX = item.comboX.getOrNull(ci)?.takeIf { !it.isNaN() } ?: 0f
                        val ownK = item.comboScale.getOrNull(ci)?.takeIf { !it.isNaN() } ?: 1f
                        val ownH = item.comboH.getOrNull(ci)?.takeIf { !it.isNaN() && it > 0f }
                        val ownY = item.comboY.getOrNull(ci)?.takeIf { !it.isNaN() } ?: 0f
                        val ownZ = item.comboZ.getOrNull(ci)?.takeIf { !it.isNaN() } ?: 0f
                        val cx = xv + (ci - (n - 1) / 2f) * gapX + ownX
                        val target = (ownH ?: (0.44f * (if (ownK <= 0f) 1f else ownK))).coerceIn(0.02f, 1.6f)
                        val loaded = loadFit(context, cf, target, byHeight = true, baseY = cBaseY + ownY, pos = Vector3(cx, 0f, cZ + ownZ))
                        loaded?.let { (e, size) ->
                            e.hitbox(size)
                            modelHalf[e] = size.y / 2f
                            attachRig(e)
                            runCatching {
                                val yaw0 = item.comboRotY.getOrNull(ci)?.takeIf { !it.isNaN() }
                                    ?: item.rotY
                                    ?: if (cf.name.endsWith(".vrm", true)) 180f else 0f
                                e.components[TransformComponent::class.java]?.setEulerAngles(EulerAngles(0f, yaw0, 0f))
                            }
                            c.addEntity(e)
                            comboExtras.add(e)
                            runCatching {
                                val tc = e.components[TransformComponent::class.java]
                                if (tc != null) spawnT[e] = floatArrayOf(
                                    tc.position.x, tc.position.y, tc.position.z,
                                    tc.scaleVector.x, tc.scaleVector.y, tc.scaleVector.z,
                                    tc.eulerAngles.yaw,
                                )
                            }
                            val dancing = if (item.anim) playEmbeddedClip(e) else false
                            motionOn[e] = dancing
                            productMap[e] = ProductInfo(item.title, item.price, item.desc, item.link, item.audio, item.intro)
                            recOf[e] = item
                            group.add(e)
                            if (firstE == null) firstE = e
                            if (size.y > topY) topY = size.y
                            Log.i(TAG, "组合件 ${ci + 1}/$n 就位 ${cf.name} x=$cx 高=${size.y} 动作=$dancing")
                        }
                    }
                    val fe = firstE
                    if (fe != null) {
                        orderList.add(fe)
                        addPriceLabel(
                            context,
                            c,
                            Vector3(
                                xv + (item.posX ?: 0f),
                                stageDy + 0.98f,
                                cZ + (item.posZ ?: 0f),
                            ),
                            item.title,
                            run {
                                val sn = sellerName(item.seller)
                                when {
                                    sn.isBlank() -> item.price
                                    item.price.isBlank() -> sn
                                    else -> "${item.price} · $sn"
                                }
                            },
                            item.path,
                        )?.let { (le, tv) -> labelMap[fe] = le; labelViews[fe] = tv; group.add(le) }
                        Log.i(TAG, "组合商品就位 ${item.title}：$n 个人并排")
                    }
                    return@forEachIndexed
                }
            }
            // ---- 可拼装商品：一上台就把零件横着依次排开（头、身子、臀部、左右臂、左右腿），
            //      一眼看出「这是一套零件、要自己拼」，不要预先拼成一整只；想动手点面板上的「拼装模型」 ----
            if (item.parts.size >= 2) {
                val pfiles = item.parts.map { File(it) }.filter { it.isFile }
                if (pfiles.size >= 2) {
                    // 拼装件是「一堆小零件」，摆在地上只有十几厘米高、蹲下去才看得见；
                    // 摆到桌面高度（真实地板 + 0.75 米）像摊在桌上，坐着扫一眼就能看清 7 件
                    // 7 件一行要能一眼看全：退到 1.32 米、台面在桌子高度，别贴着脸上、也别掉到脚下
                    val bY = floorBase() + DESK_Y
                    val zc = -1.32f
                    fun pick(vararg keys: String): File? = pfiles.firstOrNull { f ->
                        val nm = f.nameWithoutExtension.lowercase()
                        keys.any { nm.contains(it) }
                    }
                    // 零件槽位：目标长度 / 目标粗细（件越大排得越靠前）
                    class PSlot(val f: File?, val len: Float, val thick: Float)
                    val slots = listOf(
                        PSlot(pick("head"), 0.16f, 0.17f),
                        // 身子要用「光一个身子」那版（没有肩膀、没有胳膊、没有臀部）
                        PSlot(pick("torso_mid", "torsomid", "torso", "body", "chest"), 0.26f, 0.24f),
                        PSlot(pick("pelvis", "hip", "waist"), 0.11f, 0.19f),
                        PSlot(pick("arml", "leftarm", "arm_left"), 0.28f, 0.09f),
                        PSlot(pick("armr", "rightarm", "arm_right"), 0.28f, 0.09f),
                        PSlot(pick("legl", "leftleg", "leg_left"), 0.34f, 0.10f),
                        PSlot(pick("legr", "rightleg", "leg_right"), 0.34f, 0.10f),
                    )
                    // 没认出来的部件（名字里没有 head/arm/leg…）也排进去，别漏件
                    val rest = pfiles.filter { f -> slots.none { it.f === f } }
                        .map { PSlot(it, 0.16f, 0.17f) }
                    val row = (slots + rest).filter { it.f != null }
                    // 7 件高矮不一（腿 0.34、头 0.16），一律从台面往上长就会「高的顶到眼睛、矮的掉到脚边」，
                    // 看着像散了一地。改成按整排最高件算，每件垂直居中，一排部件才有「同一排」的样子
                    val maxLen = row.maxOfOrNull { it.len } ?: 0f
                    // 7 件一行：间距按件数算，整行控制在 1.0 米左右，居中在 xv
                    val gap = if (row.size <= 1) 0f else minOf(0.135f, 0.86f / (row.size - 1))
                    val total = gap * (row.size - 1)
                    var firstE: Entity? = null
                    var placedAny = 0
                    row.forEachIndexed { k, sl ->
                        val f = sl.f ?: return@forEachIndexed
                        val cx = xv + (k - (row.size - 1) / 2f) * gap
                        val by = bY + (maxLen - sl.len) / 2f
                        val loaded = loadPartAt(context, f, sl.len, sl.thick, cx, by, zc) ?: return@forEachIndexed
                        val (e, size) = loaded
                        e.hitbox(size)
                        modelHalf[e] = size.y / 2f
                        c.addEntity(e)
                        comboExtras.add(e)
                        productMap[e] = ProductInfo(item.title, item.price, item.desc, item.link, item.audio, item.intro)
                        recOf[e] = item
                        group.add(e)
                        placedAny++
                        if (firstE == null) firstE = e
                        Log.i(TAG, "可拼装零件排开 ${k + 1}/${row.size} ${f.name} x=$cx 尺寸=${size.x}x${size.y}x${size.z}")
                    }
                    val fe = firstE
                    if (fe != null) {
                        orderList.add(fe)
                        comboExtras.remove(fe)
                        // 可拼装的一组也要能点「实际大小」：7 件按整组同一个倍数放大，
                        // 间距跟着拉开（锚点用整排中心），否则只放大一件、其余不动，看着就乱了。
                        // 成品高度按 0.60 米（拼好的关节人偶大约是这么大一尊）
                        runCatching {
                            val hMax = comboExtras.map { (modelHalf[it] ?: 0f) * 2f }.maxOrNull() ?: 0f
                            if (hMax > 0.01f) {
                                val gk = (0.60f / hMax).coerceIn(0.3f, 6f)
                                comboExtras.forEach { p ->
                                    realK[p] = gk
                                    anchorE[p] = floatArrayOf(xv, zc, bY)
                                    p.components[TransformComponent::class.java]?.let { tc ->
                                        spawnT[p] = floatArrayOf(tc.position.x, tc.position.y, tc.position.z)
                                    }
                                }
                                Log.i(TAG, "拼装组实际大小 K=%.2f 件高上限=%.2f 件数=%d".format(gk, hMax, comboExtras.size))
                            }
                        }.onFailure { Log.w(TAG, "拼装组实际大小注册失败: ${it.message}") }
                        addPriceLabel(
                            context, c,
                            Vector3(xv + (item.posX ?: 0f), stageDy + 0.98f, zc + (item.posZ ?: 0f)),
                            item.title,
                            run {
                                val sn = sellerName(item.seller)
                                when {
                                    sn.isBlank() -> item.price
                                    item.price.isBlank() -> sn
                                    else -> "${item.price} · $sn"
                                }
                            },
                            item.path,
                        )?.let { (le, tv) -> labelMap[fe] = le; labelViews[fe] = tv; group.add(le) }
                        Log.i(TAG, "可拼装商品就位 ${item.title}：$placedAny 件横着排开 行宽=${total}")
                    }
                    return@forEachIndexed
                }
            }
            if (item.path.isBlank()) {
                // 歌曲/台词商品（没有模型，只有正片+逐字歌词）：立一张封面牌，播放和逐字歌词交给旁边的立体歌词舞台
                if (item.media.isNotBlank() && item.cover.isNotBlank() && File(item.cover).isFile) {
                    val e = addImageCard(
                        context, c, Vector3(xv, 0.51f, -0.98f), item.title, item.price,
                        item.desc.ifBlank { "▶ 旁边就是歌词舞台：波纹 + 逐字字幕 + 音高条" },
                        item.cover, "",
                    )
                    e?.let {
                        productMap[it] = ProductInfo(item.title, item.price, item.desc, item.link, item.audio, item.intro)
                        recOf[it] = item
                        orderList.add(it)
                        group.add(it)
                    }
                    return@forEachIndexed
                }
                // 链接/文字商品：没有本地文件，立一块牌子（有链接就带打开按钮，没链接就是纯文字牌）
                val e = addLinkCard(context, c, Vector3(xv, 0.51f, -0.98f), item.title, item.price, item.desc, item.link) { l ->
                    openWebLink?.invoke(l)
                }
                e?.let {
                    productMap[it] = ProductInfo(item.title, item.price, item.desc, item.link, item.audio, item.intro)
                    recOf[it] = item
                    orderList.add(it)
                    group.add(it)
                }
                return@forEachIndexed
            }
            if (isAudioFile(mf)) {
                // 声音商品：一块带播放按钮的浮板，点一下播/停语音介绍
                val x = xv
                val baseY = 0.39f + stageDy
                val z = -0.98f
                val e = addAudioCard(context, c, Vector3(x, baseY + 0.12f, z), item.title, item.price, item.desc, item.audio.ifBlank { item.path })
                e?.let {
                    productMap[it] = ProductInfo(item.title, item.price, item.desc, item.link, item.audio, item.intro)
                    recOf[it] = item
                    orderList.add(it)
                    group.add(it)
                }
                return@forEachIndexed
            }
            if (isImageFile(mf)) {
                // 图片商品：立成一张照片牌，能拖能点，底部带价签
                val x = xv
                val baseY = 0.39f + stageDy
                val z = -0.98f
                val e = addImageCard(context, c, Vector3(x, baseY, z), item.title, item.price, item.desc, item.path, item.audio)
                e?.let {
                    productMap[it] = ProductInfo(item.title, item.price, item.desc, item.link, item.audio, item.intro)
                    recOf[it] = item
                    orderList.add(it)
                    group.add(it)
                }
                return@forEachIndexed
            }
            if (mf.isFile) {
                // 直接摆在窗口地上的左右两位，前面不放货架，脸不会被挡
                val x = xv
                val baseY = 0.39f + stageDy
                Log.i(TAG, "摆台基准 dy=${stageDy} 已校准=$stageAligned")
                // 1.4 米前摆：青蛇这类自带舞蹈的商品往前跳时也不会顶到脸上（原来 0.98 米，一跳舞就贴脸）
                val shrink = 1f
                val human = mf.name.endsWith(".vrm", true) || mf.name.endsWith(".glb", true)
                // 服装模特：glb、没骨骼，但就是「人穿着这身衣服」——按人摆，站到真实地板上，
                // 身高 1.20 米（头顶刚好齐眼，坐着不用仰头，脚也不再悬在半空）
                val dressHuman = DRESS_WORDS.any { item.title.contains(it) || mf.name.contains(it) }
                val isVrmPreview = mf.name.endsWith(".vrm", true)
                val humanPreview = dressHuman || isVrmPreview || item.human
                // 家具（沙发这类一米多宽的大件）不能摆在 1.3 米的台面上悬着，要落地站到真实地板
                val bigFurnPreview = !humanPreview && (item.realW ?: 0f) >= 1.2f
                // 1.4 米前摆：青蛇这类自带舞蹈的商品往前跳时也不会顶到脸上（原来 0.98 米，一跳舞就贴脸）
                // 大件家具（沙发等）宽度一米多，1.4 米处会占满整个视野、左右还溢出，退到 1.9 米才看得全
                var z = -1.40f
                if (bigFurnPreview) z = -1.90f
                // 预览统一摆在「你眼前」：模型中心略低于视线（-0.20 米），不用低头去地上找、
                // 也不用仰头看脑袋 —— 身高、中心都按当前坐/站姿势的眼高算，站姿自动放大一点
                val eyeY0 = floorBase() + eyeFloorNow
                val prevCenter = eyeY0 - 0.20f
                // 这件想在眼里看到多高。glb 的包围盒有时不认实体缩放（量出来是没缩过的原尺寸），
                // 所以摆位时以这里的目标为准，只有 VRM（骨骼动画会把模型拉长）才用实测高
                var wantH = 0f
                val loaded = if (isSplatFile(mf)) {
                    loadSplat(mf, 0.26f * shrink, baseY, Vector3(x, 0f, z))
                } else if (humanPreview) {
                    // 人形预览：统一 1.0 米高，顶落在眼睛下方（不用仰头）
                    val hWant = 0.80f * shrink
                    wantH = hWant
                    loadFit(context, mf, hWant, byHeight = true, baseY = floorBase(), pos = Vector3(x, 0f, z))
                } else if (bigFurnPreview) {
                    // 家具（沙发）：0.55 米高，除以后台 scaleK 免得再缩一次
                    val hWant = 0.38f * shrink /
                        (item.scaleK?.takeIf { it > 0f } ?: 1f)
                    wantH = 0.38f * shrink
                    loadFit(context, mf, hWant, byHeight = true, baseY = floorBase(), pos = Vector3(x, 0f, z))
                } else if (human) {
                    loadFit(context, mf, 0.56f * shrink, byHeight = true, baseY = baseY - 0.10f, pos = Vector3(x, 0f, z))
                } else {
                    loadFit(context, mf, 0.28f * shrink, byHeight = false, baseY = baseY, pos = Vector3(x, 0f, z))
                }
                loaded?.let { (e, size) ->
                    // 「人形」不能拿「是不是 glb」当判据：整盘套餐也是 glb，会被误当成人，放大时
                    // 落到地板、还被推出去 0.9 米（看着在地下、特别远）。只有真带骨骼能动的角色才算人形：
                    // VRM 一定是人；glb 必须「有骨架 + 有动画」才算
                    val isVrmFile = mf.name.endsWith(".vrm", true)
                    val animatedChar = runCatching {
                        e.findSkeletonRootEntity().isNotEmpty() && e.getAnimationResources().isNotEmpty()
                    }.getOrDefault(false)
                    // 服装模特（glb 无骨骼但明显是「人穿衣服」的高瘦模型）也要按人对待：
                    // 否则「实际大小」按包围盒最大轴折算，等于放大 1 倍 —— 点了跟没点一样
                    val tallThin = size.y > 1.6f * maxOf(size.x, size.z)
                    val dressChar = tallThin && DRESS_WORDS.any { item.title.contains(it) || mf.name.contains(it) }
                    humanE[e] = isVrmFile || animatedChar || dressChar || item.human
                    Log.i(
                        TAG,
                        "人形判定 ${item.title} 是VRM=$isVrmFile 有骨骼动画=$animatedChar 服装模特=$dressChar 高瘦=$tallThin 标人形=${item.human}",
                    )
                    // 盘子、托盘、矮家具这类「扁」的模型，按「人高 0.62m」去撑会变得巨大（整盘套餐被撑到 2.7 米宽），
                    // 所以扁的（高不到最长边 1/3）改成按最长边 0.30m 摆；再乘上后台填的 scaleK
                    val flatK = if (human && size.y < 0.35f * maxOf(size.x, size.z)) {
                        (0.30f / maxOf(size.x, size.z)).coerceIn(0.02f, 1f)
                    } else {
                        1f
                    }
                    // 是不是「扁的」单独记一个：flatK 有可能正好等于 1（本来就 0.30 宽），不能拿它当判据
                    val isFlat = human && size.y < 0.35f * maxOf(size.x, size.z)
                    val kAll = (item.scaleK?.takeIf { it > 0f } ?: 1f) * flatK
                    val hb = Vector3(size.x * kAll, size.y * kAll, size.z * kAll)
                    // 碰撞片不能比看得见的模型大太多：模型文件内部带节点缩放时，量出来的 size 会虚大
                    // （整盘套餐量出 2.7 米，实际只有 0.3 米），这种「看不见的墙」会把右边面板的字全挡住，看得见点不中
                    val cap = if (isFlat) 0.45f else 3f
                    val hbUse = Vector3(
                        hb.x.coerceAtMost(cap),
                        hb.y.coerceAtMost(cap),
                        hb.z.coerceAtMost(cap),
                    )
                    e.hitbox(hbUse)
                    hitE[e] = hbUse
                    Log.i(
                        TAG,
                        "碰撞片 %s 量得=%s 实际用=%s".format(
                            item.title,
                            "%.2f×%.2f×%.2f".format(hb.x, hb.y, hb.z),
                            "%.2f×%.2f×%.2f".format(
                                hb.x.coerceAtMost(cap), hb.y.coerceAtMost(cap), hb.z.coerceAtMost(cap),
                            ),
                        ),
                    )
                    modelHalf[e] = size.y * kAll / 2f
                    attachRig(e)
                    // 朝向完全以后台写好的为准；后台没填就按 180 度（这批模型正面朝 -Z，转半圈才正脸对人）
                    runCatching {
                        val isVrm = item.path.endsWith(".vrm", true)
                        val yaw0 = item.rotY ?: if (isVrm) 180f else 0f
                        e.components[TransformComponent::class.java]?.setEulerAngles(EulerAngles(0f, yaw0, 0f))
                        Log.i(TAG, "初始朝向 ${item.title} yaw=$yaw0")
                    }
                    // 电脑后台设定的摆放：偏移 / 缩放 / 朝向
                    runCatching {
                        val tc = e.components[TransformComponent::class.java]
                        if (tc != null) {
                            val p0 = tc.position
                            tc.setPosition(
                                Vector3(
                                    p0.x + (item.posX ?: 0f),
                                    p0.y + (item.posY ?: 0f),
                                    p0.z + (item.posZ ?: 0f),
                                ),
                            )
                            if (kAll != 1f) {
                                val s0 = tc.scaleVector
                                tc.scaleVector = Vector3(s0.x * kAll, s0.y * kAll, s0.z * kAll)
                            }
                            item.rotY?.let { ry -> tc.setEulerAngles(EulerAngles(0f, ry, 0f)) }
                            Log.i(TAG, "商品就位 ${item.title} pos=${tc.position} scale=${tc.scaleVector}")
                        }
                    }
                    // 摆完再量一次「真的有多大」，用来核对价签高度够不够、模型会不会压到字
                    runCatching {
                        val b = e.getVisualBounds(e, true, true)
                        val p = e.components[TransformComponent::class.java]?.position
                        realHE[e] = b.size.y
                        Log.i(
                            TAG,
                            "摆好实测 %s 世界尺寸=%.2f×%.2f×%.2f 中心y=%.2f 顶=%.2f".format(
                                item.title, b.size.x, b.size.y, b.size.z, p?.y ?: 0f,
                                (p?.y ?: 0f) + b.size.y / 2f,
                            ),
                        )
                    }.onFailure { Log.w(TAG, "摆好实测失败 ${item.title}: ${it.message}") }
                    // 盘子、托盘这类扁模型光踩在 0.39 的台面上，看着吊在视线下边太靠下；
                    // 抬到视平线附近（只抬扁的，人高/竖高的模型不动）
                    // 食物类（盘子、托盘、整盘套餐）：不踩展台，放到「餐桌高度」——真实地板往上 0.75 米，
                    // 并往前挪一点。原来踩 0.39 台面再抬 0.30 后正好跟眼睛齐平，坐着只看得见碗边、看不见里面装的什么
                    if (isFlat) {
                        val floorNeed = floorBase()
                        // 食物预览：之前放到 0.75 的餐桌高度，她坐着看比原来自觉地高了一截，
                        // 这里压回 0.65（真实桌面下沿），碗口刚好在她视线下方一点，看得见碗里内容
                        val foodY = floorNeed + DESK_Y - 0.10f
                        e.components[TransformComponent::class.java]?.let { tc ->
                            val p0 = tc.position
                            tc.setPosition(
                                Vector3(p0.x, foodY, p0.z + FOOD_NEAR),
                            )
                            Log.i(
                                TAG,
                                "食物放桌面 ${item.title} y=%.2f→%.2f z=%.2f→%.2f（地板%.2f+%.2f-0.10）".format(
                                    p0.y, foodY, p0.z, p0.z + FOOD_NEAR, floorNeed, DESK_Y,
                                ),
                            )
                        }
                    }
                    // 价签跟着商品一起偏移，否则电脑端挪了位置价签还留在地面上
                    // 盘子、托盘这类扁件被抬到 0.69 以后，价签离模型太近、字会被模型头顶压住，
                    // 所以扁件的价签单独抬高一截（1.20 → 1.55），别的件还是统一 1.20
                    // 价签跟着商品一起偏移，否则电脑端挪了位置价签还留在地面上。
                    // 食物在桌面高度上，价签就挂在碗上方 0.42 米；别的件还是统一 1.20（相对整店基准）
                    val labelY = if (isFlat) {
                        (floorBase()) + DESK_Y - 0.10f + 0.42f
                    } else {
                        stageDy + 1.04f
                    }
                    if (isFlat) Log.i(TAG, "食物价签 ${item.title} y=${labelY}")
                    addPriceLabel(
                        context,
                        c,
                        Vector3(
                            x + (item.posX ?: 0f),
                            labelY,
                            z + (item.posZ ?: 0f) + 0.22f,
                        ),
                        item.title,
                        run {
                            val sn = sellerName(item.seller)
                            when {
                                sn.isBlank() -> item.price
                                item.price.isBlank() -> sn
                                else -> "${item.price} · $sn"
                            }
                        },
                        item.path,
                    )?.let { (le, tv) -> labelMap[e] = le; labelViews[e] = tv; group.add(le) }
                    productMap[e] = ProductInfo(item.title, item.price, item.desc, item.link, item.audio, item.intro)
                    recOf[e] = item
                    orderList.add(e)
                    group.add(e)
                    c.addEntity(e)
                    // 记下「刚摆好」的位置/朝向/缩放，复位键回这里
                    runCatching {
                        val tc = e.components[TransformComponent::class.java]
                        if (tc != null) {
                            spawnT[e] = floatArrayOf(
                                tc.position.x, tc.position.y, tc.position.z,
                                tc.scaleVector.x, tc.scaleVector.y, tc.scaleVector.z,
                                tc.eulerAngles.yaw,
                            )
                        }
                    }
                    // 记「实际大小」的账：模型自身原始尺寸 = 摆好后的世界尺寸 ÷ kAll；
                    // 后台填了真实尺寸就按真实尺寸，没填就按模型的原始尺寸（原模型多大就多大）
                    runCatching {
                        val sK = if (kAll > 0.0001f) kAll else 1f
                        // 摆好后的世界尺寸 = 原始尺寸 × 摆位缩放(loadFit) × kAll，
                        // 要还原「模型自己多大」得把这两个缩放都除掉
                        val sFit = (fitScaleMap[e] ?: 1f).let { if (it > 0.0001f) it else 1f }
                        val sTot = sFit * sK
                        val natW = size.x / sFit
                        val natH = size.y / sFit
                        val natD = size.z / sFit
                        val rw = item.realW?.takeIf { it > 0f } ?: natW
                        // 人形（VRM/带人的 glb）后台没填真实尺寸时，按「等身真人」算：1.66 米，和你差不多高
                        val humanoid0 = humanE[e] == true
                        val rh0 = item.realH?.takeIf { it > 0f }
                        // 后台没填真实尺寸时不能用 natH（= 放大 1 倍，点了跟没点一样）：
                        // 人形/服装按真人 1.66 米；拼装人偶这类按 0.60 米的实物
                        val dollLike = DOLL_WORDS.any { item.title.contains(it) || mf.name.contains(it) }
                        val rh = rh0 ?: when {
                            humanoid0 -> PERSON_H
                            dollLike -> 0.60f
                            else -> natH
                        }
                        val rd = item.realD?.takeIf { it > 0f } ?: natD
                        // 放大倍数按「模型最大那一轴」对齐真实尺寸：三轴比例不一致时（扫描件不是 1:1、
                        // 或者填的数只是量了外轮廓），用最大轴最靠谱。以前取三轴最大倍数，
                        // 会把托盘这类「宽高比差很大」的东西放大成 1 米宽。
                        val axes = if (humanoid0 && rh0 == null) {
                            // 人：只按身高对齐，不然窄高的人形会被「宽/厚」轴带偏
                            listOf(Triple(natH, rh, "高"))
                        } else {
                            listOf(
                                Triple(natW, rw, "宽"),
                                Triple(natH, rh, "高"),
                                Triple(natD, rd, "厚"),
                            )
                        }
                        val mainAxis = axes.maxByOrNull { it.first } ?: axes[0]
                        val m = ((if (mainAxis.first > 0.0001f) mainAxis.second / mainAxis.first else 1f) / sTot)
                        realK[e] = m.coerceIn(0.01f, 200f)
                        natSizeE[e] = Vector3(natW, natH, natD)
                        sizeE[e] = Vector3(natW * sTot, natH * sTot, natD * sTot)
                        anchorE[e] = floatArrayOf(x, z, baseY)
                        Log.i(
                            TAG,
                            "实际大小登记 ${item.title} 原尺寸=(%.3f,%.3f,%.3f) 实际=(%.3f,%.3f,%.3f) 按%s轴 倍数=%.2f"
                                .format(natW, natH, natD, rw, rh, rd, mainAxis.third, m),
                        )
                        // 摆到「你眼前」：不管这个模型的原点在脚底、中心还是头顶，一律让它的
                        // **顶（不是中心）落在眼睛下方 8 厘米** —— 坐着既不低头去地上找、也不仰头
                        // 看商品脑袋。吃的（isFlat）已经放到桌面高度，不动它
                        if (!isFlat) {
                            runCatching {
                                val tc = e.components[TransformComponent::class.java] ?: return@runCatching
                                val hh = when {
                                    // VRM：骨骼动画一播模型会长高，按实测高摆，头顶才真的在眼睛下方
                                    mf.name.endsWith(".vrm", true) -> realHE[e] ?: wantH
                                    wantH > 0.05f -> wantH
                                    else -> realHE[e] ?: sizeE[e]?.y ?: 0f
                                }
                                val wasY = tc.position.y
                                val want = eyeY0 - 0.08f - hh / 2f
                                val dy = want - wasY
                                if (kotlin.math.abs(dy) > 0.02f) {
                                    tc.setPosition(Vector3(tc.position.x, wasY + dy, tc.position.z))
                                    Log.i(
                                        TAG,
                                        "摆到视线中心 ${item.title} 中心=%.2f→%.2f 顶=%.2f 眼=%.2f 姿势=%s".format(
                                            wasY, want, want + hh / 2f, eyeY0, postureMode,
                                        ),
                                    )
                                }
                            }.onFailure { Log.w(TAG, "摆到视线中心失败 ${item.title}: ${it.message}") }
                        }
                        // 体检：尺寸/人形/落位一次打全，方便批量核对「哪件悬空、哪件点了实际大小没变化」
                        runCatching {
                            val hh = when {
                                mf.name.endsWith(".vrm", true) -> realHE[e] ?: wantH
                                wantH > 0.05f -> wantH
                                else -> realHE[e] ?: sizeE[e]?.y ?: 0f
                            }
                            val cy = e.components[TransformComponent::class.java]?.position?.y ?: 0f
                            val foot = cy - hh / 2f
                            val fl = floorBase()
                            Log.i(
                                TAG,
                                "体检 %s 人形=%s 预览高=%.2f 中心=%.2f 脚=%.2f 地板=%.2f 离地=%.2f 实际倍数=%.2f".format(
                                    item.title, humanE[e] == true, hh, cy, foot, fl, foot - fl, realK[e] ?: 1f,
                                ),
                            )
                        }.onFailure { Log.w(TAG, "体检失败 ${item.title}: ${it.message}") }
                    }
                    // 进场景之后再订阅：放下手臂（每帧在动画之后重写，才不会被覆盖）
                    // 但模型自带舞蹈动画时不能这么干，两套骨骼驱动会打架
                    val dancing = if (item.anim) playEmbeddedClip(e) else false
                    motionOn[e] = dancing
                    if (!dancing) runCatching {
                        val pose = rigMap[e] ?: return@runCatching
                        val scene = e.scene ?: return@runCatching
                        armHold?.cancel()
                        val restPairs = pose.getJointNames()
                            .filter { it.contains("UpperArm", true) }
                            .mapNotNull { jn ->
                                pose.getJointTransform(jn)?.quaternion?.let { rq -> jn to rq }
                            }
                        val degOf: (String) -> Float = { jn ->
                            if (jn.contains("_L_", true) || jn.contains("Left", true)) -76f else 76f
                        }
                        armHold = scene.subscribe(AnimationEvents.PostSystemUpdate::class.java) {
                            restPairs.forEach { (jn, rq) ->
                                pose.setJointRotation(jn, EulerAngles(roll = degOf(jn)).toQuat() * rq)
                            }
                        }
                        Log.i(TAG, "摆臂订阅 ${restPairs.size} 根")
                    }.onFailure { Log.w(TAG, "摆臂订阅失败: ${it.message}") }
                    // 样例「模型可旋转」：平时慢速自转；被手动拧/拖动时让位，松手宽限后从当前角度继续
                    // 订阅同时记进 spinSubs，信息卡上「开始/停止原地旋转」可以随时停或再开
                    if (item.spin) startSpin(e)
                    placed++
                }
            }
        }
        Log.i(TAG, "摆好 $placed 件（地中央一位）")
    }

    /** 翻页调试日志：头显 logcat 常被刷掉，落到 files/shop/pager.log，adb 能直接 pull 出来看 */
    fun pagerLog(s: String) {
        runCatching {
            java.io.File(java.io.File(context.getExternalFilesDir(null), "shop"), "pager.log")
                .appendText(
                    java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(java.util.Date()) + " " + s + "\n"
                )
        }
    }

    /** 翻到第 p 页：卸掉当前这批，再加载下一页；force = 换了店铺要强制重摆 */
    suspend fun goPage(c: SpatialViewContent, p: Int, force: Boolean = false) {
        if (AssemblyBus.req != null) {
            pagerLog("goPage p=$p 拒绝：拼装台开着")
            Log.i(TAG, "拼装台开着，先不摆商品")
            return
        }
        if (loadBusy) {
            pagerLog("goPage p=$p 拒绝：loading")
            Log.i(TAG, "还在加载，忽略这次翻页")
            return
        }
        val list = shownRecs()
        val pages = maxOf(1, (list.size + PAGE_SIZE - 1) / PAGE_SIZE)
        val np = p.coerceIn(0, pages - 1)
        pagerLog("goPage p=$p -> np=$np page=$page 共${list.size}件/${pages}页")
        if (!force && np == page && orderList.isNotEmpty()) {
            pagerLog("goPage 原地不动（np==page）")
            return
        }
        loadBusy = true
        try {
            page = np
            clearShelf(c)
            buildShelf(c, list.drop(page * PAGE_SIZE).take(PAGE_SIZE))
            pageTick++
            Log.i(TAG, "翻到第 ${page + 1}/${pages} 页，摆了 ${orderList.size} 件")
        } finally {
            loadBusy = false
        }
    }

    /** 选店铺：空串 = 全部，其余 = 只看这个店长的商品 */
    fun pickShop(sid: String) {
        shopSel = sid
        page = 0
        val nm = if (sid.isBlank()) "全部" else sellerName(sid)
        Log.i(TAG, "切店铺：$nm（${shownRecs().size} 件）")
        contentHolder.content?.let { c ->
            appScope.launch {
                // 上一批还在加载就等它摆完，再强制重摆，否则会被「加载中」挡掉
                var tries = 0
                while (loadBusy && tries < 40) {
                    kotlinx.coroutines.delay(250)
                    tries++
                }
                goPage(c, 0, force = true)
            }
        }
    }

    // 新品上架：清掉当前这批，把新品单独摆到它那一页（不跟旧商品叠在同一个位置，叠在一起就拖不动、看着也突兀）
    onShowNewProduct = { rec ->
        scope.launch {
            val c = contentHolder.content ?: return@launch
            runCatching {
                clearShelf(c)
                page = allRecs.indexOf(rec).coerceAtLeast(0) / PAGE_SIZE
                buildShelf(c, listOf(rec))
                pageTick++
                Log.i(TAG, "新品单独摆好（第 ${page + 1} 页）")
            }.onFailure { Log.w(TAG, "新品摆架失败: ${it.message}") }
        }
    }

    // 「组套」成组：把选中的几件并排摆成一套（默认间距比组合默认宽一倍），存成一条组合商品
    fun makeGroup(): String {
        val members = groupSel.toList()
        if (members.size < 2) return "至少选 2 件才能成组"
        if (members.size > 5) return "最多 5 件"
        val n = members.size
        val gap = 0.62f      // 想让它们站开的间距
        val baseGap = 0.30f  // 组合摆放的默认间距
        val newRec = Rec(
            title = "组套 · " + members.joinToString(" + ") { it.title.substringBefore(" ·").take(8) },
            price = "演示",
            desc = "在头显「组套」里把同一套的 ${n} 件并排摆成一个造型：" +
                members.joinToString("、") { it.title } + "。各自的朝向/左右位置都按这套记住。",
            link = "",
            path = "",
            idx = allRecs.size,
            combo = members.map { it.path },
            comboX = (0 until n).map { ci -> (ci - (n - 1) / 2f) * (gap - baseGap) },
            comboScale = (0 until n).map { 1f },
            comboH = (0 until n).map { 0.44f },
            comboY = (0 until n).map { 0f },
            comboZ = (0 until n).map { 0f },
            comboRotY = members.map { (it.rotY ?: if (it.path.endsWith(".vrm", true)) 180f else 0f) },
            local = true,
        )
        allRecs.add(newRec)
        persist()
        onShowNewProduct?.invoke(newRec)
        groupSel.clear()
        groupOpen = false
        groupTick++
        Log.i(TAG, "组套成功：${newRec.title}（$n 件）")
        return "已成组：${n} 件并排摆好了，翻页就能看到"
    }

    DisposableEffect(Unit) {
        onDispose {
            armHold?.cancel()
            voice.stop()
            lanHost.stop()
        }
    }

    suspend fun showPeople(c: SpatialViewContent, names: List<String>) {
        if (peopleShown || names.isEmpty()) return
        val f = shopFile(context, "shop", "host.glb") ?: return
        val xs = if (names.size >= 2) listOf(-0.78f, 0.78f) else listOf(0.78f)
        names.take(2).forEachIndexed { i, nm ->
            loadFit(context, f, 0.62f, byHeight = true, baseY = 0.47f, pos = Vector3(xs[i], 0f, -0.10f))?.let { (e, size) ->
                e.hitbox(size)
                attachRig(e)
                addPriceLabel(context, c, Vector3(xs[i], -0.34f + size.y + 0.06f, -0.10f), nm, "在线")
                    ?.let { (le, _) -> peopleEntities.add(le) }
                c.addEntity(e)
                peopleEntities.add(e)
            }
        }
        peopleShown = true
        Log.i(TAG, "人物已就位 ${names.size} 个")
    }

    suspend fun hidePeople(c: SpatialViewContent) {
        peopleEntities.forEach { runCatching { c.removeEntity(it) } }
        peopleEntities.clear()
        peopleShown = false
    }

    LaunchedEffect(hosting, shopName) {
        if (hosting) {
            lanHost.setShopName(shopName)
            if (!lanHost.isRunning) lanHost.start(shopName)
            val granted = androidx.core.content.ContextCompat.checkSelfPermission(
                context,
                android.Manifest.permission.RECORD_AUDIO,
            ) == android.content.pm.PackageManager.PERMISSION_GRANTED
            if (granted && !voice.isRunning) {
                voice.start(null)
                micState = 1
            }
        }
        val act = context as? android.app.Activity
        act?.window?.let { w ->
            if (hosting) {
                w.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            } else {
                w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    fun micAllowed(): Boolean {
        val ok = androidx.core.content.ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.RECORD_AUDIO,
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
        if (!ok) {
            (context as? android.app.Activity)
                ?.requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 704)
            lanMsg = "请点“允许”给麦克风权限，然后重新点一次“语音”"
        }
        return ok
    }

    fun startHosting() {
        hosting = true
        lanHost.setShopName(shopName)
        lanHost.start(shopName)
        announcer.start(shopName)
        lanMsg = "小店开着：全世界的用户都能搜到（路由器不开端口映射时只有同一 WiFi 能进）"
    }
    fun stopHosting() {
        hosting = false
        lanHost.stop()
        announcer.stop()
        voice.stop()
        micState = 0
        contentHolder.content?.let { ctx -> scope.launch { hidePeople(ctx) } }
        lanMsg = "小店已关门"
    }

    fun backToMine() {
        val c = contentHolder.content ?: return
        visiting = false
        guestOwner = null
        scope.launch {
            hidePeople(c)
            clearShelf(c)
            lanMsg = "回到自己的店"
        }
    }

    fun visitOthers() {
        scope.launch {
            lanMsg = "正在找店…（本地 + 公网）"
            val lan = LanClient.discover()
            val net = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { GlobalRooms.list() }.getOrDefault(emptyList())
            }
            val lanIds = lan.map { "${it.ip}:${it.port}" }.toSet()
            val netRooms = net.filter {
                it.url.isNotBlank() || it.ip.contains(':') || GlobalRooms.isLanIp(it.ip).not() ||
                    lanIds.contains("${it.ip}:${it.port}")
            }
            val netHosts = netRooms.map {
                val tag = when {
                    it.url.isNotBlank() -> " · 公网"
                    it.ip.contains(':') -> " · 公网v6"
                    GlobalRooms.isLanIp(it.ip) -> " · 同WiFi"
                    else -> " · 公网IP"
                }
                HostInfo(it.ip, it.port, it.name + tag, url = it.url)
            }
            // 排序：同一个 WiFi 最快 → IPv6 直连（公网、大模型也搬得动）→ 隧道地址（哪都能进，大文件容易被掐断）
            val order = { h: HostInfo ->
                when {
                    h.url.isBlank() && h.ip.contains(':') -> 1
                    h.url.isNotBlank() -> 2
                    else -> 0
                }
            }
            val hosts = (netHosts + lan)
                .distinctBy { if (it.url.isNotBlank()) it.url else "${it.ip}:${it.port}" }
                .sortedBy { order(it) }
            if (hosts.isEmpty()) {
                rooms = emptyList()
                lanMsg = "没找到开着的店（本地 ${lan.size} 家 / 公网 ${net.size} 家）"
                return@launch
            }
            rooms = hosts
            lanMsg = "找到 ${hosts.size} 家店（本地 ${lan.size} / 公网 ${net.size}），点名字进去"
        }
    }

    fun enterRoom(h: HostInfo) {
        val c = contentHolder.content ?: return
        scope.launch {
            visiting = true
            guestOwner = h.name
            lanMsg = "进店：${h.name}，正在搬他的货…"
            val recs = LanClient.fetchCatalog(context, h)
            val links = LanClient.fetchShop(context, h)
            guestXy = links.xianyu
            guestBl = links.bili
            rooms = emptyList()
            if (recs.isEmpty()) {
                visiting = false
                guestOwner = null
                lanMsg = "进不去「${h.name}」：他的公网地址没应答（隧道断了或网慢），过会儿点「↻ 再找一次」"
                return@launch
            }
            hidePeople(c)
            clearShelf(c)
            // 一页只摆一件：把拉到的货全部记进商品表，只摆第 0 页，翻页条再换下一件
            allRecs.clear()
            allRecs.addAll(recs)
            page = 0
            buildShelf(c, recs.take(PAGE_SIZE))
            pageTick++
            pagerLog("进店 ${h.name} 共${recs.size}件，先摆第1页")
            lanMsg = "这是 ${h.name} 的店（只是看，不能改）"
            showPeople(c, listOf("店主 · ${h.name}"))
        }
    }

    // 自动找找自己电脑上开着的店
    LaunchedEffect(visiting) {
        if (visiting) return@LaunchedEffect
        pcHost = runCatching { LanClient.discover().firstOrNull { it.pc } }.getOrNull()
        if (pcHost != null) lanMsg = "电脑上的店开着：${pcHost!!.name}"
    }
    // 卡片显示的这件：选中了就显示选中的；一次都没点过就显示第一件（避免出现默认占位文案，看着像「后台白填了」）
    val info = recOf[focusEntity]?.let { r ->
        ProductInfo(r.title, r.price, r.desc, r.link, r.audio, r.intro)
    } ?: orderList.firstOrNull()?.let { e ->
        recOf[e]?.let { ProductInfo(it.title, it.price, it.desc, it.link, it.audio, it.intro) }
    } ?: ShopBasket.current
    var webUrl by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<android.webkit.WebView?>(null) }
    // 面板是纹理合成，AndroidView 的 WebView 画不进去（白屏）；
    // 所以离屏渲染成位图，再用 Image 贴到面板上，一定看得见
    var webShot by remember { mutableStateOf<ImageBitmap?>(null) }
    var webTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(webUrl, webTick) {
        val u = webUrl
        if (u.isNullOrBlank()) { webShot = null; return@LaunchedEffect }
        webShot = null
        val wv = runCatching { android.webkit.WebView(context) }.getOrNull() ?: return@LaunchedEffect
        webViewRef = wv
        runCatching {
            wv.setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
            wv.setBackgroundColor(0xFFFFFFFF.toInt())
            wv.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                useWideViewPort = false
                loadWithOverviewMode = true
                mediaPlaybackRequiresUserGesture = false
                userAgentString =
                    "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"
            }
            wv.webViewClient = object : android.webkit.WebViewClient() {
                override fun onPageFinished(v: android.webkit.WebView?, url: String?) {
                    Log.i(TAG, "网页面板加载完成: $url  title=${v?.title}")
                }
            }
        }
        val wvW = 680
        val wvH = 1290
        runCatching {
            wv.measure(
                android.view.View.MeasureSpec.makeMeasureSpec(wvW, android.view.View.MeasureSpec.EXACTLY),
                android.view.View.MeasureSpec.makeMeasureSpec(wvH, android.view.View.MeasureSpec.EXACTLY),
            )
            wv.layout(0, 0, wvW, wvH)
        }
        wv.loadUrl(u)
        Log.i(TAG, "网页面板离屏加载: $u")
        repeat(300) { round ->
            kotlinx.coroutines.delay(700)
            runCatching {
                val bmp = android.graphics.Bitmap.createBitmap(
                    wvW, wvH, android.graphics.Bitmap.Config.ARGB_8888,
                )
                wv.draw(android.graphics.Canvas(bmp))
                webShot = bmp.asImageBitmap()
                if (round == 3) Log.i(TAG, "网页面板首帧已出 title=${wv.title}")
                if (round == 8) {   // 存一张给调试看：面板上贴的就是这张
                    runCatching {
                        java.io.File(context.getExternalFilesDir(null), "webshot.png")
                            .outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 90, it) }
                        Log.i(TAG, "网页面板位图已存 webshot.png")
                    }
                }
            }.onFailure { Log.w(TAG, "网页面板截图失败: ${it.message}") }
        }
    }
    // 弹窗浮板可手动调位置/大小（用户说总被裁一半）
    var popX by remember { mutableStateOf(-0.28f) }
    var popY by remember { mutableStateOf(1.42f) }
    var popZ by remember { mutableStateOf(-1.00f) }
    var popScale by remember { mutableStateOf(1f) }
    // 手机面板（闲鱼/B站）自己一套位置，由手/手柄直接拖着走
    val webHomeX = -0.62f; val webHomeY = 0.92f; val webHomeZ = -1.05f
    var webX by remember { mutableStateOf(webHomeX) }
    var webY by remember { mutableStateOf(webHomeY) }
    var webZ by remember { mutableStateOf(webHomeZ) }
    var webScale by remember { mutableStateOf(1f) }
    var webYaw by remember { mutableStateOf(0f) }
    // 头显位姿：用来把手机面板直接放到你眼前、正对着你
    // 头显位姿：用来把手机面板直接放到你眼前、正对着你（hmdProv/hmdRef 已提前声明）
    LaunchedEffect(Unit) {
        runCatching {
            hmdProv.start()
            hmdProv.dataFlow.collect {
                if (hmdRef.get() == null) {
                    Log.i(TAG, "头显位姿就绪: ${it.hmdPose.position}")
                }
                hmdRef.set(it.hmdPose)
            }
        }.onFailure { Log.w(TAG, "头显位姿不可用: ${it.message}") }
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose { runCatching { hmdProv.stop() } }
    }



    // 把手机面板摆到你正前方 1.05m、略偏左，并正对你（不再歪着看）
    fun snapWebToFront() {
        val p = hmdRef.get() ?: run {
            Log.w(TAG, "拿不到头显位姿，用默认位置")
            return
        }
        val eu = p.rotation.toEulerAngles()
        val yaw = Math.toRadians(eu.yaw.toDouble())
        val d = 1.00f
        val fx = (-kotlin.math.sin(yaw)).toFloat()
        val fz = (-kotlin.math.cos(yaw)).toFloat()
        val rx = kotlin.math.cos(yaw).toFloat()
        val rz = (-kotlin.math.sin(yaw)).toFloat()
        // 正前方 1.00m、正中（不偏左，免得一点出来在视野外），比眼睛低一点点
        webX = p.position.x + fx * d
        webZ = p.position.z + fz * d
        webY = p.position.y - 0.02f
        webYaw = Math.toDegrees(
            kotlin.math.atan2((p.position.x - webX).toDouble(), (p.position.z - webZ).toDouble())
        ).toFloat()
        Log.i(TAG, "手机面板摆到眼前: head=(${p.position.x},${p.position.y},${p.position.z}) yaw=${eu.yaw} -> (${webX},${webY},${webZ}) yaw=$webYaw")
    }

    // 默认摆到左手边：前方 1.05m、向左 0.32m，整块手机完整落在视野里
    fun placeWebLeft() {
        val p = hmdRef.get() ?: run {
            Log.w(TAG, "拿不到头显位姿，手机面板用默认位置")
            webX = webHomeX; webY = webHomeY; webZ = webHomeZ; webYaw = 0f
            return
        }
        val eu = p.rotation.toEulerAngles()
        val yaw = Math.toRadians(eu.yaw.toDouble())
        val d = 0.78f
        val fx = (-kotlin.math.sin(yaw)).toFloat()
        val fz = (-kotlin.math.cos(yaw)).toFloat()
        val rx = kotlin.math.cos(yaw).toFloat()
        val rz = (-kotlin.math.sin(yaw)).toFloat()
        webX = p.position.x + fx * d - rx * 0.26f
        webZ = p.position.z + fz * d - rz * 0.26f
        webY = p.position.y + 0.02f
        webYaw = Math.toDegrees(
            kotlin.math.atan2((p.position.x - webX).toDouble(), (p.position.z - webZ).toDouble())
        ).toFloat()
        Log.i(TAG, "手机面板摆到左手边: head=(${p.position.x},${p.position.y},${p.position.z}) -> (${webX},${webY},${webZ}) yaw=$webYaw")
    }

    /** 竖屏 9:19.5 的网页窗口（真 WebView，能点能输验证码） */
    fun openWebPage(u: String, label: String): Boolean = runCatching {
        context.startActivity(
            android.content.Intent(context, com.itemshop.app.platform.WebActivity::class.java)
                .putExtra("url", u)
                .putExtra("label", label)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        Log.i(TAG, "网页窗口：$label -> $u")
        true
    }.getOrElse {
        Log.w(TAG, "网页窗口打不开：${it.message}")
        false
    }

    fun openXianyu(link: String) {
        val u = link.ifBlank { (if (visiting) guestXy else linkXy) }.ifBlank { "https://www.goofish.com/personal?userId=49376208" }
        // 有商品链接就开那一件，没有就用店铺首页链接（样例展示用的就是这种）
        if (!openWebPage(u, if (link.isBlank()) "闲鱼 · 店铺首页" else "闲鱼 · 这件商品")) {
            // 兜底：退回浮板手机面板（只能看，不能点）
            snapWebToFront()
            webScale = 1.15f
            webUrl = u
        }
        Log.i(TAG, "点闲鱼：链接='$link' -> 竖屏网页窗口 $u")
    }

    fun openBili() {
        // 只用电脑后台里填的那个 B站店铺网址；没填就明说，不再自作主张跳个人空间/视频首页
        val u = (if (visiting) guestBl else linkBl).ifBlank {
            Log.w(TAG, "B站：后台没填店铺网址")
            ""
        }
        if (u.isBlank()) return
        if (!openWebPage(u, "B站小店")) {
            snapWebToFront()
            webScale = 1.15f
            webUrl = u
        }
        Log.i(TAG, "点B站小店：竖屏网页窗口 $u")
    }

    // 链接商品卡的「打开链接」按钮：复用 openXianyu 打开手机面板
    openWebLink = { l -> openXianyu(l) }

    fun writeShopJson() {
        runCatching {
            val d = File(context.getExternalFilesDir(null), "shop")
            d.mkdirs()
            val f = File(d, "shop.json")
            // 已存在的先读回来再改三项：微信（wechat）、城市、头像这些是后台填的，别被这里写成空
            val o = runCatching { if (f.isFile) org.json.JSONObject(f.readText()) else org.json.JSONObject() }
                .getOrDefault(org.json.JSONObject())
            o.put("name", shopName)
            o.put("xianyu", linkXy)
            o.put("bili", linkBl)
            f.writeText(o.toString())
        }
    }

    // 以前这里有一圈「所有模型每 60ms 转 0.7°」的老自转：不管后台开没开自动旋转都在转，
    // 所以后台取消勾选也停不下来。现在自转只由 startSpin()/stopSpin() 按每件商品的 spin 决定。
    LaunchedEffect(Unit) {
        // 头显上第一次跑：把后台 shop.json 里的闲鱼/B站店铺网址读进来（本地没存过才读）
        runCatching {
            val f = File(context.getExternalFilesDir(null), "shop/shop.json")
            if (f.isFile) {
                val o = org.json.JSONObject(f.readText())
                val xy = o.optString("xianyu")
                val bl = o.optString("bili")
                if (linkXy.isBlank() && xy.isNotBlank()) linkXy = xy
                if (linkBl.isBlank() && bl.isNotBlank()) linkBl = bl
                Log.i(TAG, "店铺链接读入：闲鱼=$linkXy B站=$linkBl")
            }
        }.onFailure { Log.w(TAG, "读 shop.json 失败: ${it.message}") }
        // 再退一步：从后台同步来的 sellers.json 里取这家店的闲鱼/B站（后台「店铺」那栏填的就是它）
        runCatching {
            if (linkBl.isBlank() || linkXy.isBlank()) {
                val f = File(context.getExternalFilesDir(null), "shop/sellers.json")
                if (f.isFile) {
                    val arr = org.json.JSONArray(f.readText())
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        if (o.optString("id") != shopSel && i != 0) continue
                        if (linkXy.isBlank()) linkXy = o.optString("xianyu")
                        if (linkBl.isBlank()) linkBl = o.optString("bili")
                    }
                    Log.i(TAG, "店铺链接（取自 sellers.json）：闲鱼=$linkXy B站=$linkBl")
                }
            }
        }.onFailure { Log.w(TAG, "读 sellers.json 失败: ${it.message}") }
    }

    LaunchedEffect(shopName, linkXy, linkBl) { writeShopJson() }

    // 商品件数轮询同步（productMap 不是快照状态，靠它把真实件数显示出来）
    LaunchedEffect(Unit) {
        while (true) {
            if (itemCount != productMap.size) itemCount = productMap.size
            kotlinx.coroutines.delay(400)
        }
    }

    // 调试用：adb am start --es openweb <网址> 可以直接把手机面板打开（平时不影响）
    LaunchedEffect(Unit) {
        val act = context as? android.app.Activity
        val w = act?.intent?.getStringExtra("openweb")
        if (!w.isNullOrBlank()) {
            kotlinx.coroutines.delay(1800)   // 等头显位姿就绪
            placeWebLeft()
            webUrl = w
            Log.i(TAG, "调试：直接打开网页面板 $w")
        }
        // 调试用：adb am start --es clickweb xy|bl 模拟按钮点击，验证按钮路径也能出面板
        val cw = act?.intent?.getStringExtra("clickweb")
        if (!cw.isNullOrBlank()) {
            kotlinx.coroutines.delay(1800)
            when (cw) {
                "xy" -> { Log.i(TAG, "调试：模拟点击去闲鱼交易"); openXianyu("") }
                "bl" -> { Log.i(TAG, "调试：模拟点击去B站小店"); openBili() }
            }
        }
        // 调试用：adb am start --es host 1 直接开小店（验证头显当主机这条链路）
        val hst = act?.intent?.getStringExtra("host")
        if (!hst.isNullOrBlank()) {
            kotlinx.coroutines.delay(2200)
            Log.i(TAG, "调试：开小店")
            startHosting()
        }
        // 调试用：adb am start --es clickadd 1 模拟点「＋ 添加商品」，验证添加面板能打开
        val ca = act?.intent?.getStringExtra("clickadd")
        if (!ca.isNullOrBlank()) {
            kotlinx.coroutines.delay(1800)
            Log.i(TAG, "调试：模拟点击添加商品")
            showAdd = true
        }
        // 调试用：adb am start --es room <公网网址> 直接拿公网地址进别人的店（验收公网进店链路）
        val rm = act?.intent?.getStringExtra("room")
        if (!rm.isNullOrBlank()) {
            kotlinx.coroutines.delay(2600)
            Log.i(TAG, "调试：直接进公网店 $rm")
            enterRoom(HostInfo("", 8765, "调试店", url = rm))
        }
        // 调试用：adb am start --es shop idea 模拟点某个店铺按钮（验证按店筛选）
        val sh = act?.intent?.getStringExtra("shop")
        if (!sh.isNullOrBlank()) {
            kotlinx.coroutines.delay(3200)
            Log.i(TAG, "调试：模拟点店铺 $sh")
            pickShop(sh)
        }
        // 调试用：adb am start --es page 1 直接翻到第 N 页（验收歌曲卡/服装卡）
        val pg = act?.intent?.getStringExtra("page")
        if (!pg.isNullOrBlank()) {
            kotlinx.coroutines.delay(2900)
            val p0 = pg.toIntOrNull() ?: 0
            Log.i(TAG, "调试：翻到第 $p0 页（共 ${shownRecs().size} 件）")
            contentHolder.content?.let { c ->
                appScope.launch {
                    var tries = 0
                    while (loadBusy && tries < 40) { kotlinx.coroutines.delay(250); tries++ }
                    goPage(c, p0, force = true)
                }
            }
        }
        // 调试用：adb am start --es websnap 1 把手机面板摆到正前方（方便截图验收比例）
        val ws = act?.intent?.getStringExtra("websnap")
        if (!ws.isNullOrBlank()) {
            kotlinx.coroutines.delay(2400)
            snapWebToFront()
            Log.i(TAG, "调试：手机面板摆到正前方")
        }
    }
    var popEntity by remember { mutableStateOf<Entity?>(null) }
    var webEntity by remember { mutableStateOf<Entity?>(null) }
    var cardEntity by remember { mutableStateOf<Entity?>(null) }
    // 信息卡底下的「托盘把手」：卡本身只用来「捏合点内容」，要挪面板就抓这个小托
    var cardHandle by remember { mutableStateOf<Entity?>(null) }
    // 面板前方一大块「看不见的捏合面」：手不必正好戳到某个按钮，只要在面板前方这片空气里
    // 捏合，就用「眼睛注视到的那个键」当点击。她手被桌子挡着够不精确，靠它兜住
    var cardGrab by remember { mutableStateOf<Entity?>(null) }
    // 面板交互状态机（见 PanelInput2.kt）：捏合到底算什么，只有它说了算
    val panelIn2 = remember { PanelInput2() }
    var dragLogT by remember { mutableStateOf(0L) }
    // 一次捏合手势 SDK 会持续发上百个 drag 事件（实测持续半秒以上），
    // 只看时间锁会「捏一下执行两三次」：切换类按钮等于变大又缩回，看着就是没反应。
    // 所以按实体认锁：同一片被连续捏住期间只执行一次
    var pinchKey by remember { mutableStateOf<String?>(null) }
    var pinchT by remember { mutableStateOf(0L) }
    // 捏合在 PICO 里会先变成「抓取拖动」：抓到按钮片时，手几乎没动就当一次点击（下面 drag 里用）
    var nudgeAcc by remember { mutableStateOf(0f) }
    var nudgeT by remember { mutableStateOf(0L) }
    var nudgeFire by remember { mutableStateOf(0L) }
    // 托盘把手：手抓着不动也算一次「拉过来」，累计位移与上次触发时间
    var hAcc by remember { mutableStateOf(0f) }
    var hFire by remember { mutableStateOf(0L) }
    var hLast by remember { mutableStateOf(0L) }
    // 这一次「按下」期间有没有拖过托盘底座（拖过就不算点击，免得挪面板时误触发按钮）
    var pressOnHandle by remember { mutableStateOf(false) }
    // 眼睛盯住托盘把手时它变亮（只在高亮状态真的变了才换组件，避免每帧重设）
    var handleHiOn by remember { mutableStateOf(false) }
    // 信息卡位置：放到「跟你齐胸、右手一伸就够」的位置。以前 0.62/0.95(+整店基准)/-1.10 →
    // 中心被抬到 1.86 米、离你 1.1 米，隔空捏根本没反应，必须走过去用手碰才中
    var infoX by remember { mutableStateOf(0.44f) }   // 右手边，伸手就能碰到（不靠隔空捏）
    var infoY by remember { mutableStateOf(0.49f + (if (lastEyeY > 0.5f) lastEyeY - 0.74f else 0f)) }   // 和人物齐平（含启动时用的上次眼高，校准后只补差值）
    var infoZ by remember { mutableStateOf(-0.66f) }  // 收到 0.66 米：手一伸就到
    // 托盘把手「捏一下」：面板朝她靠近一小步（0.10 米），同时往视线中线收一点。
    // 之前一步 0.18 米、x 不动，两下就把面板挪到右前方 0.34 米、出了视野，看着像"消失"
    fun pullCardNear() {
        val hp0 = hmdRef.get()
        val eyeYa = hp0?.position?.y ?: infoY
        infoZ = (infoZ + 0.10f).coerceIn(-1.9f, -0.50f)     // 朝她挪 0.10 米，最近到 0.50 米
        infoX *= 0.6f                                      // 横向往中间收，别越挪越偏右
        val wantY = (eyeYa - 0.18f).coerceIn(0.10f, 2.60f)  // 高度慢慢往她眼下 0.18 米靠
        infoY += (wantY - infoY) * 0.6f
        cardEntity?.components?.get(TransformComponent::class.java)
            ?.setPosition(Vector3(infoX, infoY, infoZ))
        cardHandle?.components?.get(TransformComponent::class.java)
            ?.setPosition(Vector3(infoX, infoY - 0.305f, infoZ + 0.006f))
        Log.i(TAG, "抓手点一下 -> 面板靠近 (%.2f,%.2f,%.2f) 眼高=%.2f".format(infoX, infoY, infoZ, eyeYa))
    }
    // ★ 重做版：整块面板的按键都在这张表里，画和碰撞片共用同一组 dp 坐标
    var wxOpen by remember { mutableStateOf(false) }
    // ★ 拼装台：跑在同一个场景里（另开一个 SpatialView 会把整个舞台拆掉，实测直接退出去）
    val asm = remember { Assembler() }
    var asmOpen by remember { mutableStateOf(false) }
    var asmMsg by remember { mutableStateOf("拖到想接的位置，点「固定」") }
    var asmTick by remember { mutableIntStateOf(0) }
    var asmTitle by remember { mutableStateOf("拼装模型") }
    val cardBtnEntities = remember { mutableListOf<Entity>() }
    val cardBtnIds = remember { mutableListOf<String>() }
    var pagerEntity by remember { mutableStateOf<Entity?>(null) }
    // 一拿到眼高就定下整店的高度基准 stageDy：商品一摆出来就在正确高度，不会先低三四秒再跳上去
    LaunchedEffect(Unit) {
        var fixed = false
        var tries = 0
        while (!fixed && tries < 900) {   // 最多等 90 秒（她可能还没把头显戴上）
            val p0 = hmdRef.get()
            if (p0 == null) {
                kotlinx.coroutines.delay(100)
                tries++
                continue
            }
            val dy = (p0.position.y - 0.74f).coerceIn(-1.5f, 1.5f)
            floorPrefs0.edit().putFloat("last_eye_y", p0.position.y).apply()
            val delta = dy - stageDy
            stageDy = dy
            infoY += delta
            cardEntity?.components?.get(TransformComponent::class.java)?.let { ct ->
                ct.setPosition(Vector3(infoX, infoY, infoZ))
            }
            if (orderList.isNotEmpty() && kotlin.math.abs(delta) > 0.001f) {
                fun shiftY(e: Entity?) {
                    val tt = e?.components?.get(TransformComponent::class.java) ?: return
                    val q = tt.position
                    tt.setPosition(Vector3(q.x, q.y + delta, q.z))
                }
                orderList.toList().forEach { shiftY(it) }
                labelMap.values.toList().forEach { shiftY(it) }
                shiftY(pagerEntity)
                orderList.toList().forEach { e ->
                    spawnT[e]?.let { s -> s[1] += delta }
                    anchorE[e]?.let { s -> s[2] += delta }
                }
                Log.i(TAG, "高度基准补挪 ${delta}（按刚拿到的真位姿）")
            }
            stageAligned = true
            fixed = true
            Log.i(TAG, "高度基准校准 stageDy=$dy 眼高=${p0.position.y} 站坐=${postureMode}")
        }
    }
    val pagerHits = remember { mutableListOf<Entity>() }
    val pagerBtns = remember { IdentityHashMap<Entity, String>() }
    val wechatId = remember {
        runCatching {
            val f = java.io.File(context.getExternalFilesDir(null), "shop/shop.json")
            if (f.isFile) org.json.JSONObject(f.readText()).optString("wechat") else ""
        }.getOrDefault("")
    }
    val wechatOverlay = if (wechatId.isBlank()) {
        "联系店主\n\n（还没填微信号，去电脑后台填）"
    } else {
        "联系店主 · 微信\n\n$wechatId\n\n在手机上搜这个号就能加"
    }
    val feCard = focusEntity ?: orderList.firstOrNull()
    val itemIdxCard = orderList.indexOf(feCard).let { if (it < 0) 0 else it }
    @Suppress("UNUSED_EXPRESSION") motionTick
    val motionPlaying = feCard != null && motionOn[feCard] == true
    val voicePlaying = VoiceIntro.isPlaying()
    val modelIdx = 0
    val modelCount = 1
    // 进店第一屏：先问「坐着还是站着」。商品一件都不上，选完再摆——
    // 坐着眼到地 1.20 米、站着 1.62 米，地板差 0.42 米，搞错了整店都会偏高偏低
    val pickPanel = com.pico.spatial.ui.foundation.content.attachmentPanelComponent(
        size = com.pico.spatial.ui.foundation.content.panelSize(0.64f, 0.32f),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xE8F4F5F7), RoundedCornerShape(28.dp))
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            BasicText(
                text = "先选一下：你现在是坐着还是站着？",
                style = TextStyle(color = Color(0xFF15181C), fontSize = 20.sp, fontWeight = FontWeight.Bold),
            )
            Row(
                modifier = Modifier.fillMaxWidth().weight(1f),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(Color(0xFF2D6BFF), RoundedCornerShape(26.dp))
                        .clickable { pickPosture("sit") },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = "我坐着",
                        style = TextStyle(color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold),
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .background(Color(0x14000000), RoundedCornerShape(26.dp))
                        .clickable { pickPosture("stand") },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = "我站着",
                        style = TextStyle(color = Color(0xFF15181C), fontSize = 22.sp, fontWeight = FontWeight.Bold),
                    )
                }
            }
        }
    }

    // 把选择面板摆到你眼前，选完自动收起
    LaunchedEffect(Unit) {
        if (!pickGate.get()) return@LaunchedEffect
        // content 有可能比这行协程晚就绪，先等它（最多等 10 秒）
        var waited = 0
        while (contentHolder.content == null && waited < 200) {
            kotlinx.coroutines.delay(50)
            waited++
        }
        val c = contentHolder.content ?: return@LaunchedEffect
        // 位姿可能还没来（头显刚戴上）：最多等 3 秒，等不到就按「上次进店的眼高」把面板摆到正前方，
        // 绝不能让「选坐着还是站着」这一屏根本不出现
        var w2 = 0
        while (hmdRef.get() == null && w2 < 60) {
            kotlinx.coroutines.delay(50)
            w2++
        }
        val p = hmdRef.get()
        val ex = p?.position?.x ?: 0f
        val eyRaw = p?.position?.y ?: (if (lastEyeY > 0.5f) lastEyeY else 1.62f)
        val ez = (p?.position?.z ?: 0f) - 1.05f
        Log.i(TAG, "进店选择面板定位：位姿=${if (p == null) "未就绪(用上次眼高)" else "已就绪"} x=$ex y=${eyRaw - 0.10f} z=$ez")
        val e = Entity()
        e.components.set(
            TransformComponent().apply {
                setPosition(Vector3(ex, eyRaw - 0.10f, ez))
            },
        )
        e.components.set(pickPanel)
        c.addEntity(e)
        Log.i(TAG, "进店选择面板已挂出（我坐着 / 我站着）")
        while (pickGate.get()) kotlinx.coroutines.delay(120)
        runCatching { c.removeEntity(e) }
        Log.i(TAG, "进店选择面板已收起，开始摆商品")
    }

    // 头顶翻页条：◀ 上一页 / 下一页 ▶，比模型头顶高一点点，不挡右边面板
    val pagerPanel = com.pico.spatial.ui.foundation.content.attachmentPanelComponent(
        size = com.pico.spatial.ui.foundation.content.panelSize(0.30f, 0.064f),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(Color(0xE8F4F5F7), RoundedCornerShape(26.dp)),
                contentAlignment = Alignment.Center,
            ) { BasicText(text = "◀ 上一件", style = TextStyle(color = Color(0xFF15181C), fontSize = 17.sp, fontWeight = FontWeight.Bold)) }
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(Color(0xE8F4F5F7), RoundedCornerShape(26.dp)),
                contentAlignment = Alignment.Center,
            ) { BasicText(text = "下一件 ▶", style = TextStyle(color = Color(0xFF15181C), fontSize = 17.sp, fontWeight = FontWeight.Bold)) }
        }
    }

    @Suppress("UNUSED_EXPRESSION") asmTick
    val asmSelName = asm.parts.getOrNull(asm.sel)?.name ?: "-"
    val asmKeys: List<BKey> = listOf(
        BKey("asmBack", 8f, 8f, 140f, 44f, "‹ 回店铺", tone = 3),
        BKey("asmSave", 156f, 8f, 140f, 44f, "存盘"),
        BKey("asmSpread", 304f, 8f, 148f, 44f, "全部摊开"),
        BKey("asmPrev", 8f, 124f, 108f, 40f, "◀ 上一件"),
        BKey("asmNext", 124f, 124f, 108f, 40f, "下一件 ▶"),
        BKey("asmWeld", 240f, 124f, 212f, 40f, "🔗 固定到最近的一件", tone = 1),
        BKey("asmRotL", 8f, 168f, 222f, 44f, "转 −90°"),
        BKey("asmRotR", 230f, 168f, 222f, 44f, "转 +90°"),
        BKey("asmFlip", 8f, 218f, 222f, 46f, "翻过来（脚朝上）"),
        BKey("asmUp", 230f, 218f, 222f, 46f, "立正"),
        BKey("asmBig", 8f, 268f, 140f, 44f, "放大"),
        BKey("asmSmall", 156f, 268f, 140f, 44f, "缩小"),
        BKey("asmDump", 304f, 268f, 148f, 44f, "打印当前姿势"),
        BKey("asmUndo", 8f, 318f, 148f, 44f, "↶ 撤销"),
        BKey("asmRedo", 164f, 318f, 148f, 44f, "↷ 重做"),
        BKey("asmUnweld", 320f, 318f, 132f, 44f, "拆开这俩", tone = 3),
    )

    // 页码：一页一件，第几件 / 共几件（面板和头顶翻页条都用这两个数）
    val pagesNow = maxOf(1, (shownRecs().size + PAGE_SIZE - 1) / PAGE_SIZE)
    val pageNow = page

    // 本机后台网页点了「保存全部」：重读清单、重摆货架（下架的不进店；改过的价 / 介绍 / 尺寸立刻生效）
    LaunchedEffect(adminTick) {
        if (adminTick == 0) return@LaunchedEffect
        runCatching {
            val c = contentHolder.content ?: return@runCatching
            val fresh = loadCatalog(context)
            allRecs.clear()
            allRecs.addAll(fresh)
            runCatching {
                val f = File(context.getExternalFilesDir(null), "shop/shop.json")
                if (f.isFile) {
                    val o = org.json.JSONObject(f.readText())
                    val n = o.optString("name")
                    if (n.isNotBlank()) shopName = n
                    val xy = o.optString("xianyu").ifBlank { o.optString("link") }
                    if (xy.isNotBlank()) linkXy = xy
                    val bl = o.optString("bili")
                    if (bl.isNotBlank()) linkBl = bl
                }
            }
            page = 0
            clearShelf(c)
            buildShelf(c, shownRecs().take(PAGE_SIZE))
            pageTick++
            lanMsg = "后台已保存 · 货架重摆了（${allRecs.size} 件）"
            Log.i(TAG, "后台保存后刷新货架：${allRecs.size} 件")
        }.onFailure { Log.w(TAG, "后台保存后刷新失败: ${it.message}") }
    }
    // 找店列表：一列「进「店名」」按钮，点哪个进哪个
    val roomsKeys: List<BKey> = listOf(
        BKey("roomsBack", 8f, 8f, 140f, 44f, "‹ 回店铺", tone = 3),
        BKey("roomsScan", 156f, 8f, 150f, 44f, "↻ 再找一次"),
    ) + rooms.take(9).mapIndexed { i, h ->
        BKey("room#$i", 8f, 62f + i * 54f, 456f, 48f,
            "进「${h.name}」" + (if (h.pc) " · 电脑" else ""), tone = 1)
    }

    // ---- 组套面板：候选 = 当前店里能单独摆的模型件（已经是组合的就不再往里套）----
    @Suppress("UNUSED_EXPRESSION") groupTick
    val groupCand = shownRecs().filter { it.path.isNotBlank() && File(it.path).isFile && it.combo.size < 2 }
    val groupChunk = 5
    val groupPages = maxOf(1, (groupCand.size + groupChunk - 1) / groupChunk)
    val gPage = groupPage.coerceIn(0, groupPages - 1)
    val groupView = groupCand.drop(gPage * groupChunk).take(groupChunk)
    val groupKeys: List<BKey> = listOf(
        BKey("grpBack", 8f, 8f, 140f, 44f, "‹ 回店铺", tone = 3),
        BKey("grpPrev", 156f, 8f, 62f, 44f, "◀"),
        BKey("grpInfo", 226f, 8f, 116f, 44f, "第 ${gPage + 1}/$groupPages", tone = 4),
        BKey("grpNext", 350f, 8f, 98f, 44f, "下一页 ▶"),
        BKey("grpHint", 8f, 62f, 456f, 30f, "点一下选中、再点取消：选 2~5 件一起摆", tone = 4),
    ) + groupView.mapIndexed { i, r ->
        val on = groupSel.any { it.path == r.path }
        BKey(
            "grp#$i", 8f, 100f + i * 52f, 456f, 46f,
            (if (on) "✓ " else "○ ") + r.title.take(18), tone = if (on) 1 else 0, on = on,
        )
    } + listOf(
        BKey("grpClear", 8f, 368f, 150f, 46f, "清空重选", tone = 3),
        BKey("grpMake", 166f, 368f, 298f, 46f, "✓ 成组：已选 ${groupSel.size} 件", tone = 1),
    )

    // 当前有没有哪件正按实际大小摆着（有就把按钮显示成「↩ 预览大小」，再点一下就缩回去）
    val realIsOn = realTick.let { _ -> orderList.any { realOn.contains(it) } }

    val boardKeys: List<BKey> = if (asmOpen) {
        asmKeys
    } else if (wxOpen) {
        listOf(BKey("wxClose", 150f, 452f, 160f, 44f, "关闭", tone = 1))
    } else if (roomsOpen) {
        roomsKeys
    } else if (groupOpen) {
        groupKeys
    } else {
        listOf(
            BKey("host", 8f, 8f, 138f, 44f, if (hosting) "● 小店开着" else "开小店", tone = if (hosting) 1 else 0),
            BKey("save", 150f, 8f, 70f, 44f, "存盘"),
            // 头显自己当服务器时，本机也有一套和电脑端对齐的店主后台（网页），上架/下架/改价/改尺寸都在这里
            BKey("admin", 224f, 8f, 124f, 44f, "🏪 店主后台", tone = 1),
            BKey("wx", 352f, 8f, 100f, 44f, "微信"),
            BKey("prevItem", 8f, 124f, 110f, 40f, "◀ 上一件"),
            BKey("pageInfo", 124f, 124f, 118f, 40f, "第 ${pageNow + 1}/$pagesNow 件", tone = 4),
            BKey("nextItem", 248f, 124f, 110f, 40f, "下一件 ▶"),
            BKey("reset", 366f, 124f, 86f, 40f, "复位"),
            BKey("motion", 8f, 168f, 222f, 46f, if (motionPlaying) "⏸ 停动作" else "▶ 播放动作", tone = 2, on = motionPlaying),
            BKey("voice", 230f, 168f, 222f, 46f, if (voicePlaying) "⏸ 停语音介绍" else "▶ 语音介绍", tone = 2, on = voicePlaying),
            BKey("xyHome", 8f, 218f, 222f, 46f, "闲鱼 · 店铺首页", tone = 1),
            BKey("xyItem", 230f, 218f, 222f, 46f, "闲鱼 · 这件商品"),
            BKey("blHome", 8f, 268f, 222f, 46f, "B站 · 店铺首页"),
            BKey("blItem", 230f, 268f, 222f, 46f, "B站 · 这件商品"),
            BKey("flip", 8f, 318f, 116f, 42f, "掉头 180°"),
            BKey("asm", 132f, 318f, 110f, 42f, "拼装模型"),
            // 组套：把同一套的几件模型（同套的几件）并排摆成一个造型，存成一条组合商品
            BKey("group", 250f, 318f, 110f, 42f, "🧩 组套", tone = 1),
            // 「退出」：直接关掉应用，不用摘头显去摸系统键
            BKey("quitApp", 360f, 318f, 92f, 42f, "⏻ 退出", tone = 3),
            BKey("add", 8f, 364f, 108f, 46f, "＋ 添加"),
            // 下架 ≠ 删除：只把商品收起来（留在软件里，随时在店主后台上架），文件一个不动
            BKey("pub", 124f, 364f, 108f, 46f, "⬇ 下架这件", tone = 3),
            // 实际大小：这件东西真多大就摆多大（手办/家具都靠它看真实体量），再点一下缩回复预览
            BKey(
                "realSize", 240f, 364f, 108f, 46f,
                if (realIsOn) "↩ 预览大小" else "📏 实际大小",
                tone = 5,
                on = realIsOn,
            ),
            // 面板够不着：点一下就把整张卡挪到眼前（54cm）/推回原位（1m）
            // 放第三行，别压到下面的商品介绍文字（介绍从 y=474 起）
            BKey("cardNear", 356f, 364f, 52f, 46f, "⇤ 拉近", tone = 2),
            BKey("cardFar", 412f, 364f, 40f, 46f, "⇥", tone = 2),
            if (visiting) {
                BKey("backMine", 8f, 420f, 340f, 48f, "‹ 回自己的店", tone = 3)
            } else if (rooms.isNotEmpty()) {
                BKey("visit", 8f, 420f, 340f, 48f, "🌐 进别人的店（${rooms.size} 家）", tone = 1)
            } else {
                BKey("visit", 8f, 420f, 340f, 48f, "🌐 进别人的店 · 找店", tone = 1)
            },
            // 「最小化」：把店收到后台、回到 PICO 主界面；任务不杀，点图标就回店里
            BKey("minApp", 348f, 420f, 104f, 48f, "— 最小化", tone = 2),
        )
    }

    val boardSig = boardKeys.joinToString("|") { "${it.id}:${it.text}:${it.on}" } +
        "@%.2f,%.2f,%.2f".format(infoX, infoY, infoZ)
    // 语音介绍默认开着：进店和翻到下一件时自动播一遍（点了「停语音介绍」就停，不再自动重播）
    var autoVoiceOff by remember { mutableStateOf(false) }
    LaunchedEffect(pageTick, focusEntity) {
        if (autoVoiceOff) return@LaunchedEffect
        kotlinx.coroutines.delay(900)
        val e = focusEntity ?: orderList.firstOrNull() ?: return@LaunchedEffect
        val r = recOf[e]
        val p = productMap[e]
        val introPath = r?.intro?.takeIf { it.isNotBlank() } ?: p?.intro?.takeIf { it.isNotBlank() }
        val audioPath = r?.audio?.takeIf { it.isNotBlank() } ?: p?.audio
        val path = (introPath ?: audioPath).orEmpty()
        val text = "${r?.title ?: p?.title ?: ""}。${r?.desc ?: p?.desc ?: ""}"
        // 商品自带的是「背景音乐」：转圈看货时循环放；语音介绍只读一遍
        val isBgm = introPath == null && audioPath != null
        Log.i(TAG, "自动语音介绍 文件=$path 背景音乐=$isBgm")
        VoiceIntro.play(context, path, text, loop = isBgm)
    }


    // 翻页条摆到「当前这件商品的头顶」：比头顶高 0.09m，稍微往前一点，绝不压右边面板
    LaunchedEffect(pageTick, focusEntity, orderList.size, cardEntity, asmOpen, pagerEntity, stageDy, pickDone) {
        // 高度基准还没校准好时先别摆，免得翻页条先出现在 0.78 米、再跳到眼前
        var pw0 = 0
        while (!stageAligned && pw0 < 60) {
            kotlinx.coroutines.delay(30)
            pw0++
        }
        val cc = contentHolder.content ?: return@LaunchedEffect
        val pe = pagerEntity ?: return@LaunchedEffect
        // 进店选择屏期间：翻页条一律不出现，只在「我坐着 / 我站着」选完之后才摆
        if (!pickDone) {
            pe.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -3.70f, -0.70f))
            pagerHits.forEach { runCatching { cc.removeEntity(it) } }
            pagerHits.clear()
            return@LaunchedEffect
        }
        if (asmOpen) {
            // 拼装台里没有「上一页/下一页」，翻页条藏到脚下，别压着零件
            pe.components[TransformComponent::class.java]?.setPosition(Vector3(0f, -3.70f, -0.70f))
            pagerHits.forEach { runCatching { cc.removeEntity(it) } }
            pagerHits.clear()
            return@LaunchedEffect
        }
        val focal = focusEntity ?: orderList.firstOrNull()
        val ft = focal?.components[TransformComponent::class.java]
        val half = focal?.let { modelHalf[it] } ?: 0.55f
        val baseX = ft?.position?.x ?: 0f
        val baseZ = ft?.position?.z ?: -0.98f
        // 翻页条也要统一高度：不许压在价签上，也不许跟着每件模型高矮乱跑
        // 扁件（盘子这类）的价签已经抬到 1.55，翻页条再往上让一格，别和价签叠在一起
        val focalIsFlat = focal?.let { natSizeE[it]?.y ?: 1f }?.let { it < 0.25f } ?: false
        val labelsFloor = if (focalIsFlat) floorBase() + DESK_Y + 0.60f else stageDy + 0.98f
        // 翻页条固定在你眼睛上方 4 厘米，不跟着模型高矮跑：原来按「模型顶 + 价签统一高度」取最大，
        // 结果被抬到 2.18 米，坐着举手够不到、怎么也捏不动
            // 翻页条挂在「价签正上方」：价签本来就已经挪到 0.8 米预览框之外，
            // 这样上一件/下一件绝不会落进模型那个立方体范围里挡着模型
            val lbp = focal?.let { labelMap[it] }?.components?.get(TransformComponent::class.java)?.position
            val pagerY = (lbp?.y ?: (stageDy + 1.04f)) + 0.13f
            val pagerZ = lbp?.z ?: (baseZ + 0.22f)
            val topY = pagerY
        val t = pe.components[TransformComponent::class.java] ?: return@LaunchedEffect
        t.setPosition(Vector3(baseX, pagerY, pagerZ))
        t.setEulerAngles(EulerAngles(0f, -16f, 0f))
        // 两个键的碰撞片：跟着一起摆（左半 = 上一页，右半 = 下一页）
        pagerHits.forEach { runCatching { cc.removeEntity(it) } }
        pagerHits.clear()
        val yaw = Math.toRadians(-16.0).toFloat()
        val cs = kotlin.math.cos(yaw)
        val sn = kotlin.math.sin(yaw)
        listOf(-0.076f to "prevItem", 0.076f to "nextItem").forEach { (dx, kid) ->
            runCatching {
                val be = Entity()
                be.components.set(
                    CollisionComponent(
                        collisionShape = listOf(ShapeResource.createBox(Vector3(0.146f, 0.062f, 0.05f))),
                        physicsMaterial = PhysicsMaterialResource(),
                    ),
                )
                // 翻页键也要「可抓」，捏合才有 drag 信号，再由上层把手没动的捏合判成点击
                be.components.set(InteractableComponent())
                cc.addEntity(be)
                val bt = be.components[TransformComponent::class.java] ?: TransformComponent()
                // 碰撞片整体前移到面板前 3.5cm，射线先打到片、不会被面板平面吃掉
                bt.setPosition(Vector3(baseX + dx * cs + 0.035f * sn, topY, pagerZ + 0.035f * cs - dx * sn))
                bt.setEulerAngles(EulerAngles(0f, -16f, 0f))
                be.components.set(bt)
                pagerHits.add(be)
                cardBtns[be] = kid
            }
        }
        Log.i(TAG, "翻页条摆到头顶 y=%.2f 模型=$focal 片=${pagerHits.size}".format(topY))
    }

    // 店铺遥控口：adb 广播就能点「实际大小」、把当前页的尺寸账打出来（不用手点也能验）
    DisposableEffect(Unit) {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                runCatching {
                val cmdText = i?.getStringExtra("cmd")
                when (cmdText) {
                    "onshelfAll" -> {
                        // 把所有「下架」的商品重新上架（店里只显示上架的货）：
                        // 直接改 catalog.json 里的 off 标记再重摆，不用开店、不用重启
                        runCatching {
                            val cf = File(context.getExternalFilesDir(null), "shop/catalog.json")
                            val arr = org.json.JSONArray(cf.readText())
                            var n = 0
                            for (k in 0 until arr.length()) {
                                val o = arr.getJSONObject(k)
                                if (o.optBoolean("off", false)) {
                                    o.put("off", false)
                                    n++
                                }
                            }
                            // 顺手按后台的 idx 排回原来的先后：之前「下架的排到末尾」把顺序打乱了，
                            // 套餐和沙发跑到最后，店里第一件就不再是套餐
                            val sorted = (0 until arr.length())
                                .map { arr.getJSONObject(it) }
                                .sortedBy { it.optInt("idx", 999) }
                            val out = org.json.JSONArray()
                            sorted.forEach { out.put(it) }
                            cf.writeText(out.toString())
                            Log.i(TAG, "全部上架：改回 $n 条")
                            lanMsg = "已恢复上架 $n 件"
                            contentHolder.content?.let { cc ->
                                scope.launch { runCatching { goPage(cc, page, force = true) } }
                            }
                        }.onFailure {
                            Log.w(TAG, "全部上架失败: ${it.message}")
                            lanMsg = "上架失败: ${it.message}"
                        }
                    }
                    "realSize" -> {
                        val e = orderList.firstOrNull { realK.containsKey(it) }
                        lanMsg = if (e != null) toggleRealSize(e) else "这件还没量到真实尺寸"
                        Log.i(TAG, "遥控实际大小 -> $lanMsg")
                    }
                    "dumpSizes" -> orderList.forEach { e ->
                        Log.i(
                            TAG,
                            "尺寸账 %s realK=%s size=%s scale=%s".format(
                                productMap[e]?.title ?: "?",
                                realK[e],
                                sizeE[e],
                                e.components[TransformComponent::class.java]?.scaleVector,
                            ),
                        )
                    }
                    "lyric" -> {
                        lyricAuto = !lyricAuto
                        lanMsg = if (lyricAuto) "歌词舞台：开（重进店生效）" else "歌词舞台：关（重进店生效）"
                        Log.i(TAG, "歌词舞台开关 -> $lyricAuto")
                    }
                    "page" -> {
                        val p1 = i.getIntExtra("p", 0)
                        contentHolder.content?.let { cc1 -> scope.launch { runCatching { goPage(cc1, p1, force = true) } } }
                        Log.i(TAG, "遥控翻页 -> $p1")
                    }
                    // 验后台用：遥控把「小店」开起来，从电脑 curl 本机 /admin 就能验；reload = 模拟后台保存后的刷新
                    "host" -> {
                        runCatching { lanHost.start(shopName) }
                        hosting = lanHost.isRunning
                        Log.i(TAG, "遥控开小店 -> ${lanHost.isRunning}")
                    }
                    // 把「整间店」挪到你当前的正前方（商品摆到眼睛下方 0.35 米、前方 1.15 米）：
                    // App 是拿「启动那一刻的头显位置」当原点的，重装/重启以后如果当时坐姿不一样，
                    // 整间店就会整体偏高偏低；一条广播就能重新对齐，不用改任何坐标
                    "align" -> {
                        val p0 = hmdRef.get()
                        val fe = focusEntity ?: orderList.firstOrNull()
                        val t0 = fe?.components?.get(TransformComponent::class.java)
                        if (p0 == null || fe == null || t0 == null) {
                            Log.w(TAG, "遥控对齐：没有头显位姿或没有商品")
                        } else {
                            val eu0 = p0.rotation.toEulerAngles()
                            val hy0 = Math.toRadians(eu0.yaw.toDouble())
                            val fX = -kotlin.math.sin(hy0)
                            val fZ = -kotlin.math.cos(hy0)
                            val tx = p0.position.x + (fX * 1.15).toFloat()
                            val tz = p0.position.z + (fZ * 1.15).toFloat()
                            val ty = p0.position.y - 0.35f
                            val d = Vector3(tx - t0.position.x, ty - t0.position.y, tz - t0.position.z)
                            fun shiftE(e: Entity?) {
                                val tt = e?.components?.get(TransformComponent::class.java) ?: return
                                val q = tt.position
                                tt.setPosition(Vector3(q.x + d.x, q.y + d.y, q.z + d.z))
                            }
                            orderList.toList().forEach { shiftE(it) }
                            labelMap.values.toList().forEach { shiftE(it) }
                            shiftE(pagerEntity)
                            infoX += d.x
                            infoY += d.y
                            infoZ += d.z
                            cardEntity?.components?.get(TransformComponent::class.java)?.let { ct ->
                                ct.setPosition(Vector3(infoX, infoY, infoZ))
                            }
                            orderList.toList().forEach { e ->
                                spawnT[e]?.let { s -> s[0] += d.x; s[1] += d.y; s[2] += d.z }
                                anchorE[e]?.let { s -> s[0] += d.x; s[1] += d.y }
                            }
                            Log.i(TAG, "遥控对齐整间店 位移=(${d.x},${d.y},${d.z})")
                        }
                    }
                    // 真实地板上下微调（5 厘米一步）：坐姿/站姿眼高不一样时，人形落地的地板要对一下
                    "floorUp", "floorDown" -> {
                        val step = if (cmdText == "floorUp") 0.05f else -0.05f
                        floorAdj = (floorAdj + step).coerceIn(-0.8f, 0.8f)
                        floorPrefs0.edit().putFloat("floor_adj", floorAdj).apply()
                        // 正在按实际大小摆着的人形，立刻按新地板重新落一次
                        realOn.toList().forEach { e ->
                            if (humanE[e] == true) {
                                runCatching { toggleRealSize(e) }   // 先收回
                                runCatching { toggleRealSize(e) }   // 再按新地板放大
                            }
                        }
                        Log.i(TAG, "地板微调 floorAdj=$floorAdj")
                    }
                    // 人形后退量微调（20 厘米一步）：动作演到最前面还是叠人，就再退一点
                    "backMore", "backLess" -> {
                        val step = if (cmdText == "backMore") 0.2f else -0.2f
                        backAdj = (backAdj + step).coerceIn(-0.8f, 1.5f)
                        floorPrefs0.edit().putFloat("person_back_adj", backAdj).apply()
                        realOn.toList().forEach { e ->
                            if (humanE[e] == true) {
                                runCatching { toggleRealSize(e) }
                                runCatching { toggleRealSize(e) }
                            }
                        }
                        Log.i(TAG, "人形后退微调 backAdj=$backAdj 合计=${PERSON_BACK + backAdj}")
                    }
                    // 站/坐两套高度：坐着玩眼高只有 1.2 米，站着 1.6 米，整套商品的高度基准差 0.42 米。
                    // 切完把当前页重建一遍（recreate），所有件按新的地板重摆，不用重装
                    "posture" -> {
                        val mode = i?.getStringExtra("mode")?.lowercase() ?: ""
                        if (mode == "sit" || mode == "stand") {
                            floorPrefs0.edit()
                                .putString("posture", mode)
                                .putFloat("floor_adj", 0f)
                                .apply()
                            // 面板点不动时用这条兜底：等于替你点了那个按钮，商品开始摆
                            postureMode = mode
                            pickGate.set(false)
                            pickDone = true
                            Log.i(TAG, "站坐模式 -> $mode（遥控代点，开始摆商品）")
                        } else {
                            Log.w(TAG, "站坐模式参数不对：$mode")
                        }
                    }
                    "reload" -> {
                        adminTick++
                        Log.i(TAG, "遥控刷新货架 tick=$adminTick")
                    }
                }
                }.onFailure { Log.w(TAG, "遥控命令失败: ${it.message}") }
            }
        }
        val f = IntentFilter("com.itemshop.app.SHOP_DEBUG")
        val okReg = runCatching {
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(r, f, Context.RECEIVER_EXPORTED)
            else context.registerReceiver(r, f)
        }
        Log.i(TAG, "遥控口注册 ${if (okReg.isSuccess) "ok" else "失败:${okReg.exceptionOrNull()?.message}"}")
        onDispose { runCatching { context.unregisterReceiver(r) }; Log.i(TAG, "遥控口注销") }
    }

    // 整店对齐改成「摆之前就算好」（stageDy），不再事后搬一次：原来那样商品会先低三四秒再跳上去。
    // 需要实战里再对一次的时候，adb 广播 cmd=align 还是能把整间店挪到眼前。

    // 拼装台遥控口：adb 广播就能开/选/挪/固定/转，模拟器没有空间射线也能验
    DisposableEffect(Unit) {
        val rec = asm.attachDebug(context, scope) {
            val req = autoAsmRequest(context) ?: AssemblyBus.req
            val cc = contentHolder.content
            if (req != null && cc != null && !asmOpen) {
                asmTitle = req.title
                AssemblyBus.req = req
                asmOpen = true
                scope.launch {
                    runCatching { clearShelf(cc) }
                    asm.loadAll(cc, context, req.files.map { java.io.File(it) }.filter { it.isFile })
                    asm.loadPose(req.title)
                    asmTick++
                }
            }
        }
        onDispose { runCatching { context.unregisterReceiver(rec) } }
    }

    // 调试入口：模拟器上放了 asm_debug.json 就直接进拼装台（真机不放假文件，不会触发）
    LaunchedEffect(Unit) {
        val req = autoAsmRequest(context) ?: return@LaunchedEffect
        var cc: SpatialViewContent? = null
        repeat(40) {
            if (cc == null) {
                kotlinx.coroutines.delay(250)
                cc = contentHolder.content
            }
        }
        val c0 = cc ?: return@LaunchedEffect
        // 等店铺这一页真的摆完（价签是摆完之后才建的），再去清台，否则会残留一张价签
        var tries = 0
        while ((orderList.isEmpty() || loadBusy) && tries < 60) { kotlinx.coroutines.delay(250); tries++ }
        kotlinx.coroutines.delay(400)
        asmTitle = req.title
        AssemblyBus.req = req
        asmOpen = true
        runCatching { clearShelf(c0) }
        runCatching { group.park() }
        asm.loadAll(c0, context, req.files.map { java.io.File(it) }.filter { it.isFile })
        asm.loadPose(req.title)
        asmTick++
        if (asmSelfTestWanted(context)) {
            Log.i(TAG, "检测到 asm_selftest.json：跑一遍撤销/重做/拆开自检")
            scope.launch { asm.selfTestUndoRedo() }
        }
    }

    LaunchedEffect(boardSig) {
        val ce = cardEntity ?: return@LaunchedEffect
        val cc = contentHolder.content ?: return@LaunchedEffect
        rebuildBoardColliders(cc, ce, boardKeys, cardBtns, cardBtnEntities, cardBtnIds)
        Log.i(TAG, "按键层已贴到卡片：${boardKeys.size} 键")
    }

    // 找店列表打开时，顺手把每家店的图标拉下来（店没传图标就只显示文字）
    LaunchedEffect(roomsOpen, rooms) {
        if (!roomsOpen) {
            roomIcons = emptyMap()
            return@LaunchedEffect
        }
        val m = HashMap<String, ImageBitmap>()
        rooms.take(9).forEachIndexed { i, h ->
            val bytes = runCatching { LanClient.fetchShopIcon(h) }.getOrNull()
            if (bytes != null && bytes.isNotEmpty()) {
                val bmp = runCatching {
                    android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                }.getOrNull()
                if (bmp != null) {
                    m["room#$i"] = bmp.asImageBitmap()
                    roomIcons = HashMap(m)
                    Log.i(TAG, "店图标到位：room#$i ${bmp.width}x${bmp.height}")
                }
            }
        }
    }

    // 右侧信息卡：一块 3D 浮板，浮在模型右前方
    // 面板排版密度：用第一次量到的像素宽度反推，保证内容始终按 460dp 宽排版
    var panelDensity by remember { mutableStateOf(0f) }
    // 注视高亮：眼睛（头）看向哪个键，那个键就套一圈亮框
    var gazeKey by remember { mutableStateOf<String?>(null) }
    val boardKeysLive = androidx.compose.runtime.rememberUpdatedState(boardKeys)
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60)
            runCatching {
                val p = hmdRef.get() ?: return@runCatching
                val ce = cardEntity ?: return@runCatching
                val keysNow = boardKeysLive.value
                if (keysNow.isEmpty()) return@runCatching
                val tc = ce.components[TransformComponent::class.java] ?: return@runCatching
                val c0 = tc.position
                // 托盘把手永远贴在卡片下沿，卡片被挪到哪它跟到哪。
                // 但只在真的偏了才写位置：每 60ms 无条件重设会把「正抓着它」的锚点顶掉，抓着就挪不动了
                runCatching {
                    val htc = cardHandle?.components?.get(TransformComponent::class.java)
                    if (htc != null) {
                        val wantX = c0.x
                        val wantY = c0.y - 0.305f
                        val wantZ = c0.z + 0.006f
                        val hp1 = htc.position
                        if (kotlin.math.abs(hp1.x - wantX) + kotlin.math.abs(hp1.y - wantY) + kotlin.math.abs(hp1.z - wantZ) > 0.003f) {
                            htc.setPosition(Vector3(wantX, wantY, wantZ))
                        }
                    }
                    // 捏合面跟着卡片走（同样只在偏了才写，避免顶掉正在抓着的手）
                    val gtc = cardGrab?.components?.get(TransformComponent::class.java)
                    if (gtc != null) {
                        val gx2 = c0.x + 0.02f
                        val gy2 = c0.y + 0.06f
                        val gz2 = c0.z + 0.010f
                        val gp1 = gtc.position
                        if (kotlin.math.abs(gp1.x - gx2) + kotlin.math.abs(gp1.y - gy2) + kotlin.math.abs(gp1.z - gz2) > 0.003f) {
                            gtc.setPosition(Vector3(gx2, gy2, gz2))
                        }
                    }
                }
                // 头显朝前的方向（世界）
                val eu = p.rotation.toEulerAngles()
                val hy = Math.toRadians(eu.yaw.toDouble())
                val hp = Math.toRadians(eu.pitch.toDouble())
                val fx = -kotlin.math.sin(hy) * kotlin.math.cos(hp)
                val fy = kotlin.math.sin(hp)
                val fz = -kotlin.math.cos(hy) * kotlin.math.cos(hp)
                // 转到卡片本地坐标（绕 Y 反旋）
                val sy2 = Math.toRadians(tc.eulerAngles.yaw.toDouble())
                val cch = Math.cos(sy2); val ssh = Math.sin(sy2)
                val dx0 = p.position.x - c0.x; val dz0 = p.position.z - c0.z
                val hlx = dx0 * cch - dz0 * ssh
                val hly = p.position.y - c0.y
                val hlz = dx0 * ssh + dz0 * cch
                val flx = fx * cch - fz * ssh
                val flz = fx * ssh + fz * cch
                if (flz > -0.05) { gazeKey = null; return@runCatching }
                val t = (0.028f - hlz) / flz
                if (t < 0.15f || t > 2.6f) { gazeKey = null; return@runCatching }
                val hx = hlx + flx * t
                val hyy = hly + fy * t
                // 面板 0.44×0.555 米、内容按 460×580dp 排版
                val dpx = (hx + 0.22f) / 0.44f * 460f
                val dpy = (0.2775f - hyy) / 0.555f * 580f
                val k = keysNow.firstOrNull {
                    dpx >= it.x - 8f && dpx <= it.x + it.w + 8f &&
                        dpy >= it.y - 8f && dpy <= it.y + it.h + 8f
                }
                gazeKey = k?.id
                // 眼睛盯到卡底托盘把手 → 记下要不要高亮，由下面的 effect 真的换组件
                val onH = kotlin.math.abs(hx) < 0.19f && kotlin.math.abs(hyy + 0.305f) < 0.058f
                if (onH != handleHiOn) {
                    handleHiOn = onH
                    Log.i(TAG, "抓手高亮 -> $onH")
                }
            }
        }
    }
    // 信息卡底下的托盘把手：捏一下就把整块面板拉到眼前，捏住不放拖一拖可以上下左右微调
    val cardHandlePanel = com.pico.spatial.ui.foundation.content.attachmentPanelComponent(
        size = com.pico.spatial.ui.foundation.content.panelSize(0.32f, 0.062f),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF2FFFFFF), RoundedCornerShape(12.dp)),
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                text = "⇕  捏我 · 把面板拉到眼前",
                style = TextStyle(color = Color(0xFF15181C), fontSize = 11.sp),
            )
        }
    }
    val infoPanel = com.pico.spatial.ui.foundation.content.attachmentPanelComponent(
        // 信息卡：PICO 面板内容最多只显示上方 0.56m，超过必被裁掉，
        // 所以整卡卡在 0.44×0.555，多出来的内容用滚动看
        size = com.pico.spatial.ui.foundation.content.panelSize(0.44f, 0.555f),
    ) {
        val outerD = LocalDensity.current
        if (panelDensity <= 0.1f) {
            Box(
                modifier = Modifier.fillMaxSize().onGloballyPositioned { cc ->
                    panelDensity = cc.size.width / BOARD_W
                    Log.i(TAG, "信息卡面板 px=${cc.size.width}x${cc.size.height} 密度=$panelDensity")
                },
            )
        } else {
            CompositionLocalProvider(LocalDensity provides Density(panelDensity, outerD.fontScale)) {
                if (asmOpen) {
                    BoardView(
                        keys = boardKeys,
                        title = asmTitle,
                        price = "选中：$asmSelName（第 ${asm.sel + 1}/${asm.parts.size} 件）",
                        desc = "点部件 = 选中，手拖 = 移动；「固定」焊到最近的一件；拼错就点「拆开这俩」只断这一件和它焊着的那件，或「↶ 撤销」退回上一步。$asmMsg",
                        gazeId = gazeKey,
                    )
                } else {
                    BoardView(
                        keys = boardKeys,
                        title = info.title,
                        price = info.price,
                        desc = info.desc,
                        overlay = if (wxOpen) wechatOverlay else "",
                        icons = roomIcons,
                        gazeId = gazeKey,
                    )
                }
            }
        }
    }

    // 闲鱼 / B站网页面板：PICO 面板内容最多只显示上方 0.56m，超出必被截断。
    // 所以手机做成 0.258×0.555（正好 9:19.5），并靠前 0.78m 补偿观感大小
    val phoneShape = RoundedCornerShape(30.dp)
    val webPanel = com.pico.spatial.ui.foundation.content.attachmentPanelComponent(
        size = com.pico.spatial.ui.foundation.content.panelSize(0.258f, 0.555f),
    ) {
        val outerW = LocalDensity.current
        CompositionLocalProvider(
            // 提高密度，让网页按「约 390dp 宽的手机」排版，字看起来像真机而不是平板
            LocalDensity provides Density((if (panelDensity > 0.1f) panelDensity else 2f) * 1.32f, outerW.fontScale),
        ) {
            val cur = webUrl
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val reserveH = 0.dp
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { cc ->
                        Log.i(
                            TAG,
                            "手机面板内容 px=${cc.size.width}x${cc.size.height} 比例=${cc.size.width.toFloat() / cc.size.height}（目标 9/19.5=${9f / 19.5f}）",
                        )
                    }
                    .padding(bottom = reserveH)
                    .clip(phoneShape)
                    .background(Color(0xE8F4F5F7))
                    .border(2.dp, Color(0x33000000), phoneShape)
                    .padding(4.dp),
            ) {
                // 顶部一条：现在开的是哪个站，网页万一白屏也看得出按钮有没有生效
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0x14000000))
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val u = cur ?: ""
                    BasicText(
                        text = when {
                            u.isBlank() -> "没开网页"
                            u.contains("goofish") -> "闲鱼"
                            u.contains("bilibili") -> "B站"
                            else -> u.take(30)
                        },
                        style = TextStyle(color = Color(0xFF2D6BFF), fontSize = 12.sp, fontWeight = FontWeight.SemiBold),
                    )
                    // 右上角关掉：点一下就收起这块虚拟手机（面板里的网页位图本身点不动）
                    Box(modifier = Modifier.weight(1f))
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .background(Color(0x2EFF3B30), RoundedCornerShape(15.dp))
                            .clickable {
                                Log.i(TAG, "按钮：关掉手机面板（叉子）")
                                webUrl = null
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(text = "✕", style = TextStyle(color = Color(0xFFFF3B30), fontSize = 15.sp, fontWeight = FontWeight.Bold))
                    }
                }
                // 屏幕本体：占满整块面板（面板本身就是 9:19.5），边框只留 4dp
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .onGloballyPositioned { cc ->
                            Log.i(TAG, "手机屏幕区 px=${cc.size.width}x${cc.size.height}")
                        },
                    contentAlignment = Alignment.Center,
                ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize(),
                ) {
                    if (cur != null) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(26.dp))
                                .background(Color.White),
                        ) {
                            // 离屏 WebView 画好的位图贴上来（面板里 AndroidView 白屏）
                            val shotNow = webShot
                            if (shotNow != null) {
                                Image(
                                    bitmap = shotNow,
                                    contentDescription = null,
                                    modifier = Modifier.fillMaxSize(),
                                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                )
                            } else {
                                BasicText(
                                    text = "正在打开网页…（白屏就一直停在这，点右下「浏」用浏览器看）",
                                    style = TextStyle(color = Color(0xFF6E8096), fontSize = 13.sp),
                                )
                            }
                        }
                    }
                }
                }
                // 工具条：贴着面板底部，四角由整块面板统一裁圆，四角一致
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xE8F4F5F7))
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onDoubleTap = { snapWebToFront() },
                            )
                        }
                        .padding(horizontal = 4.dp, vertical = 3.dp)
                        .onGloballyPositioned { cc ->
                            Log.i(TAG, "手机工具条 px=${cc.size.width}x${cc.size.height}")
                        },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    @androidx.compose.runtime.Composable
                    fun mini(label2: String, w: Dp = 22.dp, onTap: () -> Unit) {
                        Box(
                            modifier = Modifier
                                .width(w)
                                .height(28.dp)
                                .background(Color(0xF2FFFFFF), RoundedCornerShape(10.dp))
                                .clickable { onTap() },
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                text = label2,
                                style = TextStyle(color = Color(0xFF15181C), fontSize = 12.sp),
                            )
                        }
                    }
                    mini("刷", 26.dp) { webTick++ }
                    mini("浏", 26.dp) {
                        val u = webUrl
                        if (!u.isNullOrBlank()) {
                            runCatching {
                                context.startActivity(
                                    android.content.Intent(
                                        android.content.Intent.ACTION_VIEW,
                                        android.net.Uri.parse(u),
                                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                                Log.i(TAG, "点「浏」：改用系统浏览器打开 $u")
                            }.onFailure { Log.w(TAG, "打开系统浏览器失败: ${it.message}") }
                        }
                    }
                    mini("▲") { webViewRef?.scrollBy(0, -420) }
                    mini("▼") { webViewRef?.scrollBy(0, 420) }
                    mini("近") { webZ -= 0.10f }
                    mini("远") { webZ += 0.10f }
                    mini("大") { webScale = (webScale * 1.12f).coerceIn(0.45f, 2.2f) }
                    mini("小") { webScale = (webScale * 0.89f).coerceIn(0.45f, 2.2f) }
                    Box(modifier = Modifier.weight(1f)) {}
                    mini("＋", 28.dp) {
                        Log.i(TAG, "手机面板工具条点添加商品")
                        showAdd = true
                    }
                    mini("×", 44.dp) {
                        runCatching { webViewRef?.stopLoading() }
                        webUrl = null
                        Log.i(TAG, "手机面板：点了关闭")
                    }
                }
            }
            }
        }
    }


    // 改价 / 添加商品 / 闲鱼网页：共用一块 3D 浮板，用不到就挪到看不见的地方
    val popupPanel = com.pico.spatial.ui.foundation.content.attachmentPanelComponent(
        // 弹窗浮板：受 0.65m 高度上限约束，做成 0.45m 宽的表单板
        size = com.pico.spatial.ui.foundation.content.panelSize(0.46f, 0.555f),
    ) {
        val outerP = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(1.7f, outerP.fontScale),
        ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xE8F4F5F7), RoundedCornerShape(24.dp))
                .padding(10.dp),
        ) {
    val pe = priceEdit
    if (pe != null) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color(0x00000000)),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .width(420.dp)
                    .background(Color(0xF7FFFFFF), RoundedCornerShape(22.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                BasicText(
                    text = "编辑商品 · 价格和图链接",
                    style = TextStyle(color = Color(0xFF15181C), fontSize = 26.sp, fontWeight = FontWeight.Bold),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .background(Color(0x14000000), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = pe,
                        onValueChange = { priceEdit = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color(0xFF15181C), fontSize = 22.sp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                BasicText(
                    text = "这件商品自己的链接（闲鱼商品页 / B站商品页，可不填）",
                    style = TextStyle(color = Color(0xFF5F6B7A), fontSize = 15.sp),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .background(Color(0x14000000), RoundedCornerShape(14.dp))
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = linkEdit,
                        onValueChange = { linkEdit = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color(0xFF2D6BFF), fontSize = 15.sp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(60.dp)
                            .background(Color(0x14000000), RoundedCornerShape(30.dp))
                            .clickable { priceEdit = null },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("取消", style = TextStyle(color = Color(0xFF15181C), fontSize = 20.sp))
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(60.dp)
                            .background(Accent, RoundedCornerShape(30.dp))
                            .clickable {
                                val e2 = focusEntity
                                e2?.let { productMap[it] }?.let { p ->
                                    p.price = pe.trim()
                                    p.link = linkEdit.trim()
                                    labelViews[e2]?.text = labelText(p.title, p.price, recOf[e2]?.path ?: "")
                                    ShopBasket.current = p
                                    persist()
                                    Log.i(TAG, "保存商品：${p.title} 价格=${p.price} 链接=${p.link}")
                                }
                                priceEdit = null
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            "保存",
                            style = TextStyle(color = Color(0xFFFFFFFF), fontSize = 20.sp, fontWeight = FontWeight.Bold),
                        )
                    }
                }
            }
        }
    }

    if (showAdd) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x00000000))
                .padding(20.dp),
        ) {
            AddProductPanel(
                files = files,
                onAdd = { n, p, d, l, ff, a -> addProduct(n, p, d, l, ff, a) },
                onClose = { showAdd = false },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

        }
        }
    }

    // 有弹窗就把它挪到眼前，没有就藏到脚下
    // 手机面板 / 弹窗：开哪个挪哪个到眼前，没开就藏到脚下
    LaunchedEffect(priceEdit, showAdd, webUrl, popX, popY, popZ, popScale, webX, webY, webZ, webScale, webYaw, popEntity, webEntity, cardEntity, infoX, infoY, infoZ, pickDone) {
        val editOn = priceEdit != null || showAdd
        val webOn = webUrl != null
        cardEntity?.components?.get(TransformComponent::class.java)?.let { t ->
            if (webOn || !pickDone) {
                // 手机面板开着、或还在「选坐着/站着」那一屏时，信息卡藏到脚下
                t.setPosition(Vector3(0f, -3.50f, -0.70f))
                // 按键片也得一起藏：卡片藏了、23 个片还留在原地的话，谁伸手谁点中
                // 一片看不见的按钮（实测点「我坐着」会命中 blHome 打开 B 站主页）
                runCatching {
                    cardBtns.keys.forEach { e ->
                        e.components[TransformComponent::class.java]
                            ?.setPosition(Vector3(0f, -3.50f, -0.70f))
                    }
                }
            } else {
                t.setPosition(Vector3(infoX, infoY, infoZ))
                t.setEulerAngles(EulerAngles(0f, -16f, 0f))
            }
        }
        popEntity?.components?.get(TransformComponent::class.java)?.let { t ->
            if (editOn) {
                t.setPosition(Vector3(popX, popY, popZ))
                t.scaleVector = Vector3(popScale)
            } else {
                t.setPosition(Vector3(0f, -3.60f, -0.70f))
            }
        }
        webEntity?.components?.get(TransformComponent::class.java)?.let { t ->
            if (webOn) {
                t.setPosition(Vector3(webX, webY, webZ))
                t.setEulerAngles(EulerAngles(0f, webYaw, 0f))
                t.scaleVector = Vector3(webScale)
            } else {
                t.setPosition(Vector3(0f, -3.80f, -0.70f))
            }
        }

        Log.i(TAG, if (webOn) "手机面板：显示 (${webX}, ${webY}, ${webZ}) x${webScale}" else if (editOn) "弹窗浮板：显示" else "面板：全部藏起")
    }

    // 射线打在卡片上 → 换算成卡片里的 dp 坐标 → 反查该按哪个键（碰撞片没命中时的兜底）
    fun pickKeyByPoint(px: Float, py: Float, pz: Float): String? {
        val rad = Math.toRadians(-16.0)
        val dx0 = px - infoX
        val dz0 = pz - infoZ
        val lx = (dx0 * Math.cos(rad) - dz0 * Math.sin(rad)).toFloat()
        val ly = py - infoY
        val dpx = (lx + 0.22f) / 0.44f * BOARD_W
        val dpy = (0.2775f - ly) / 0.555f * BOARD_H
        val k = boardKeys.firstOrNull { dpx >= it.x && dpx <= it.x + it.w && dpy >= it.y && dpy <= it.y + it.h }
        Log.i(TAG, "卡片内 dp=(%.0f,%.0f) -> ${k?.id ?: "空白"}".format(dpx, dpy))
        return k?.id
    }

    // 面板上的键统一走这里：手指点击和「捏合当点击」共用同一套动作
    fun runBoardKey(id: String) {
                                Log.i(TAG, "卡片键命中：$id")
                                // 店列表里的「进「某某店」」：room#序号
                                if (id.startsWith("room#")) {
                                    val ri = id.removePrefix("room#").toIntOrNull()
                                    roomsOpen = false
                                    if (ri != null) rooms.getOrNull(ri)?.let { enterRoom(it) }
                                    return
                                }
                                val tg = focusEntity ?: orderList.firstOrNull()
                                // 组套候选清单的第几项：grp#序号
                                if (id.startsWith("grp#")) {
                                    val gi = id.removePrefix("grp#").toIntOrNull()
                                    val r = gi?.let { groupView.getOrNull(it) }
                                    if (r == null) {
                                        lanMsg = "这件选不中，换一页看看"
                                    } else if (groupSel.any { it.path == r.path }) {
                                        groupSel.removeAll { it.path == r.path }
                                        groupTick++
                                        lanMsg = "取消：${r.title.take(12)}（已选 ${groupSel.size} 件）"
                                    } else if (groupSel.size >= 5) {
                                        lanMsg = "最多 5 件，先成组或清空"
                                    } else {
                                        groupSel.add(r)
                                        groupTick++
                                        lanMsg = "选中：${r.title.take(12)}（已选 ${groupSel.size} 件）"
                                    }
                                    Log.i(TAG, "组套选择 -> ${groupSel.size} 件")
                                    return
                                }
                                when (id) {
                                    "group" -> {
                                        val cnt = shownRecs().count {
                                            it.path.isNotBlank() && File(it.path).isFile && it.combo.size < 2
                                        }
                                        if (cnt < 2) {
                                            lanMsg = "店里得先有 2 件以上单独的模型才能组套"
                                        } else {
                                            groupOpen = true
                                            groupSel.clear()
                                            groupPage = 0
                                            groupTick++
                                            lanMsg = "组套：挑 2~5 件，点「成组」"
                                        }
                                    }
                                    "grpBack" -> {
                                        groupOpen = false
                                        groupTick++
                                    }
                                    "grpPrev" -> {
                                        groupPage = (gPage - 1).coerceAtLeast(0)
                                        groupTick++
                                    }
                                    "grpNext" -> {
                                        groupPage = (gPage + 1).coerceAtMost(groupPages - 1)
                                        groupTick++
                                    }
                                    "grpClear" -> {
                                        groupSel.clear()
                                        groupTick++
                                        lanMsg = "已清空选择"
                                    }
                                    "grpMake" -> {
                                        if (groupSel.size < 2) {
                                            lanMsg = "至少选 2 件才能成组"
                                        } else {
                                            lanMsg = makeGroup()
                                        }
                                    }
                                    "grpHint", "grpInfo" -> Unit
                                    "add" -> {
                                        if (visiting) lanMsg = "逛店模式不能添加商品" else {
                                            // 头显里打字靠网页输入法：直接开电脑后台，加完点打包/刷新就同步
                                            val host = pcHost?.ip ?: "192.168.31.160"
                                            openWebPage("http://$host:8765/admin", "添加商品 · 电脑后台")
                                        }
                                    }
                                    "host" -> if (hosting) stopHosting() else startHosting()
                                    "save" -> if (!visiting) {
                                        persist()
                                        lanMsg = "已存到这台头显上"
                                    }
                                    // 本机店主后台：和电脑端后台同一套事（上下架 / 改名改价改介绍 / 真实尺寸 / 删除 / 店铺信息）
                                    "admin" -> {
                                        if (visiting) lanMsg = "逛店模式不能改自己的店" else {
                                            if (!lanHost.isRunning) runCatching { lanHost.start(shopName) }
                                            hosting = lanHost.isRunning
                                            val url = "http://127.0.0.1:$SHOP_HTTP_PORT/admin"
                                            if (!openWebPage(url, "店主后台 · 本机")) {
                                                lanMsg = "打不开本机后台：先点「开小店」再试"
                                            } else {
                                                lanMsg = "店主后台已打开（改完点保存全部，货架自动重摆）"
                                            }
                                        }
                                    }
                                    "edit" -> lanMsg = "价格/链接请在店主后台改"
                                    // 下架：catalog 里打 off 记号，条目和模型文件都留着
                                    "pub" -> {
                                        val r = tg?.let { recOf[it] }
                                        if (visiting) {
                                            lanMsg = "逛店模式不能改别人的店"
                                        } else if (r == null) {
                                            Unit
                                        } else {
                                            setCatalogOff(context, r.title, true)
                                            lanMsg = "已下架「${r.title}」：留在店里收着，客人看不到；要再上架去「店主后台」"
                                            adminTick++
                                        }
                                    }
                                    "xyHome" -> openXianyu("")
                                    "xyItem" -> openXianyu(info.link)
                                    "blHome" -> openBili()
                                    "blItem" -> {
                                        val bl = tg?.let { recOf[it]?.linkB } ?: ""
                                        if (bl.isBlank()) openBili() else openWebPage(bl, "B站 · 这件商品")
                                    }
                                    "voice" -> {
                                        if (VoiceIntro.isPlaying()) autoVoiceOff = true
                                        val r = tg?.let { recOf[it] }
                                        val a = (r?.intro?.takeIf { it.isNotBlank() } ?: r?.audio).orEmpty()
                                        Log.i(TAG, "语音介绍 文件=$a")
                                        VoiceIntro.toggle(context, a, "${r?.title ?: info.title}。${r?.desc ?: info.desc}")
                                    }
                                    "motion" -> if (tg != null) {
                                        val on = motionOn[tg] == true
                                        val ok = setMotion(tg, !on)
                                        motionOn[tg] = !on && ok
                                        motionTick++
                                        Log.i(TAG, "动作切换 -> ${!on} ok=$ok")
                                    }
                                    "reset" -> tg?.let { resetModel(it) }
                                    // 点到价签/面板上时 tg 会落到不是模型的那一件，别让它把「实际大小」吞掉：
                                    // 已经放大的那件优先（这样第二下一定是「缩回去」，不管视线落在哪）
                                    "realSize" -> {
                                        val e = orderList.firstOrNull { realOn.contains(it) }
                                            ?: orderList.firstOrNull { comboExtras.contains(it) && realK.containsKey(it) }
                                            ?: tg?.takeIf { realK.containsKey(it) }
                                            ?: orderList.firstOrNull { realK.containsKey(it) }
                                        lanMsg = if (e != null) {
                                            // 可拼装的人偶是 7 件一组：整组一起放大/收回，只放一个头看不出效果
                                            val mates = comboExtras.filter { realK.containsKey(it) }
                                                .let { if (it.isEmpty()) listOf(e) else it }
                                            mates.forEach { p -> lanMsg = toggleRealSize(p) }
                                            lanMsg
                                        } else {
                                            "这件还没量到真实尺寸"
                                        }
                                        Log.i(TAG, "实际大小按钮 tg=${tg?.let { productMap[it]?.title }} 用=${e?.let { productMap[it]?.title }} 结果=$lanMsg")
                                    }
                                    "cardNear", "cardFar" -> {
                                        val p = hmdRef.get()
                                        if (p == null) lanMsg = "还没拿到头显位置，等一下再点" else {
                                            val d = if (id == "cardNear") 0.54f else 0.95f
                                            val hy2 = Math.toRadians(p.rotation.toEulerAngles().yaw.toDouble())
                                            infoX = p.position.x - kotlin.math.sin(hy2).toFloat() * d
                                            infoZ = p.position.z - kotlin.math.cos(hy2).toFloat() * d
                                            infoY = p.position.y - 0.10f
                                            lanMsg = if (id == "cardNear") "面板拉到眼前了" else "面板推回去了"
                                            Log.i(TAG, "信息卡 $id -> (${infoX}, ${infoY}, ${infoZ})")
                                        }
                                    }
                                    "flip" -> if (tg != null) {
                                        val tc = tg.components[TransformComponent::class.java]
                                        val eu = tc?.eulerAngles
                                        if (tc != null && eu != null) {
                                            // 掉头要「归一化」：连续点两次就转回来了，不会累加成 360° 越转越偏
                                            var ny = eu.yaw + 180f
                                            while (ny > 180f) ny -= 360f
                                            while (ny < -180f) ny += 360f
                                            tc.setEulerAngles(EulerAngles(0f, ny, 0f))
                                            recOf[tg]?.let { r -> r.rotY = ny }
                                            spawnT[tg]?.let { s2 -> s2[6] = ny }
                                            persist()
                                        }
                                    }
                                    "prevItem", "nextItem" -> {
                                        pagerLog("点击 $id（page=$page/$pagesNow）")
                                        val cc = contentHolder.content
                                        if (cc == null) {
                                            lanMsg = "场景还没好，等一下再点"
                                        } else {
                                            val dir = if (id == "nextItem") 1 else -1
                                            lanMsg = if (dir > 0) "看下一件…" else "看上一件…"
                                            scope.launch { goPage(cc, page + dir) }
                                        }
                                    }
                                    "prevModel", "nextModel" -> {
                                        lanMsg = "这件目前只有 1 个模型（多模型在电脑后台加）"
                                    }
                                    "asmBack" -> {
                                        asm.close()
                                        asmOpen = false
                                        AssemblyBus.req = null
                                        asmMsg = "已回店铺"
                                        runCatching { group.unpark() }
                                        val cc0 = contentHolder.content
                                        if (cc0 != null) scope.launch { goPage(cc0, page, force = true) }
                                    }
                                    "asmSave" -> { asmMsg = asm.savePose(asmTitle); asmTick++ }
                                    "asmSpread" -> { asm.spread(); asmMsg = "全部摊开"; asmTick++ }
                                    "asmPrev" -> {
                                        if (asm.parts.isNotEmpty()) asm.sel = (asm.sel - 1 + asm.parts.size) % asm.parts.size
                                        asmTick++
                                    }
                                    "asmNext" -> {
                                        if (asm.parts.isNotEmpty()) asm.sel = (asm.sel + 1) % asm.parts.size
                                        asmTick++
                                    }
                                    "asmWeld" -> { asmMsg = asm.weld(); asmTick++ }
                                    "asmUnweld" -> { asmMsg = asm.unweld(); asmTick++ }
                                    "asmUndo" -> { asmMsg = asm.undo(); asmTick++ }
                                    "asmRedo" -> { asmMsg = asm.redo(); asmTick++ }
                                    "asmRotL" -> { asm.rotateGroup(Vector3(0f, 1f, 0f), -90f); asmMsg = "左转 90°"; asmTick++ }
                                    "asmRotR" -> { asm.rotateGroup(Vector3(0f, 1f, 0f), 90f); asmMsg = "右转 90°"; asmTick++ }
                                    "asmFlip" -> { asm.rotateGroup(Vector3(1f, 0f, 0f), 90f); asmMsg = "翻过来"; asmTick++ }
                                    "asmUp" -> { asm.rotateGroup(Vector3(1f, 0f, 0f), -90f); asmMsg = "立正"; asmTick++ }
                                    "asmBig" -> { asm.scaleGroup(1.15f); asmMsg = "放大"; asmTick++ }
                                    "asmSmall" -> { asm.scaleGroup(0.87f); asmMsg = "缩小"; asmTick++ }
                                    "asmDump" -> { asm.dump(); asmMsg = "姿势已打进日志"; asmTick++ }
                                    "asm" -> {
                                        val r0 = tg?.let { recOf[it] }
                                        val list = (r0?.parts ?: emptyList())
                                            .ifEmpty { listOfNotNull(r0?.path).filter { it.isNotBlank() } }
                                        Log.i(TAG, "卡片键：拼装台 ${r0?.title} 部件=${list.size} 件")
                                        if (list.isEmpty()) {
                                            lanMsg = "这件没有模型，拼不了"
                                        } else {
                                            val cc0 = contentHolder.content
                                            if (cc0 == null) {
                                                lanMsg = "场景还没好，等一下再点"
                                            } else {
                                                asmTitle = r0?.title ?: info.title
                                                asmMsg = "拖到想接的位置，点「固定」"
                                                asmOpen = true
                                                AssemblyBus.req = AsmReq(asmTitle, list)
                                                Log.i(TAG, "进拼装台：${list.size} 件 " + list.joinToString("、") { java.io.File(it).name })
                                                scope.launch {
                                                    runCatching { clearShelf(cc0) }
                                                    runCatching { group.park() }
                                                    asm.loadAll(cc0, context, list.map { java.io.File(it) }.filter { it.isFile })
                                                    asm.loadPose(asmTitle)
                                                    asmTick++
                                                }
                                            }
                                        }
                                    }
                                    "wx" -> wxOpen = true
                                    "wxClose" -> wxOpen = false
                                    "visit" -> { roomsOpen = true; visitOthers() }
                                    "roomsBack" -> roomsOpen = false
                                    "roomsScan" -> visitOthers()
                                    "backMine" -> { roomsOpen = false; backToMine() }
                                    "spinOn" -> tg?.let { startSpin(it) }
                                    "spinOff" -> tg?.let { stopSpin(it) }
                                    // 面板上的「退出」：先停语音，再把应用关干净
                                    "quitApp" -> {
                                        Log.i(TAG, "面板键：退出应用")
                                        runCatching { VoiceIntro.stop() }
                                        lanMsg = "正在退出…"
                                        val act = context as? android.app.Activity
                                        if (act != null) {
                                            runCatching { act.finishAffinity() }
                                            // 空间应用有时候 finish 完还挂在后台，再补一刀真退出
                                            runCatching {
                                                android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({
                                                    runCatching { android.os.Process.killProcess(android.os.Process.myPid()) }
                                                }, 500)
                                            }
                                        }
                                    }
                                    // 面板上的「最小化」：把店收到后台，回到 PICO 主界面，任务还留着
                                    "minApp" -> {
                                        Log.i(TAG, "面板键：最小化到 PICO 主界面")
                                        runCatching { VoiceIntro.stop() }
                                        val act = context as? android.app.Activity
                                        val ok = runCatching { act?.moveTaskToBack(true) }.getOrNull() == true
                                        if (!ok) {
                                            runCatching {
                                                context.startActivity(
                                                    Intent(Intent.ACTION_MAIN)
                                                        .addCategory(Intent.CATEGORY_HOME)
                                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                                )
                                            }
                                        }
                                        lanMsg = "已最小化：回到 PICO 主界面，店还开着"
                                    }
                                }
                                return
    }

    Box(modifier = Modifier.fillMaxSize()) {
            SpatialView(
                modifier = Modifier
                    .fillMaxSize()
                    // 诊断 + 点击判定：PICO 的捏合不产生 tap，只有原始指针 Press/Release 每回都到。
                    // 所以在这里判：按下时记住「正看着的那个键」，松开时手没怎么动就执行它
                    .pointerInput(Unit) {
                        awaitPointerEventScope {
                            var pressKey: String? = null
                            var pressT = 0L
                            while (true) {
                                val ev = awaitPointerEvent()
                                when (ev.type) {
                                    androidx.compose.ui.input.pointer.PointerEventType.Press -> {
                                        pressKey = gazeKey
                                        pressT = System.currentTimeMillis()
                                        pressOnHandle = false
                                        Log.i(TAG, "原始指针 Press 注视键=${pressKey}")
                                    }
                                    androidx.compose.ui.input.pointer.PointerEventType.Release -> {
                                        val now = System.currentTimeMillis()
                                        // 空间里指针坐标跨度很大（实测一次捏合两百多像素），位移不能用来判点击；
                                        // 只排除「这次按下期间拖过托盘底座」的那一下
                                        val k = pressKey ?: gazeKey
                                        if (k != null && now - pressT < 2000 && !pressOnHandle && now - nudgeFire > 400 && now - pinchT > 900) {
                                            nudgeFire = now
                                            Log.i(TAG, "指针捏合点击：$k")
                                            runBoardKey(k)
                                        } else {
                                            Log.i(TAG, "原始指针 Release 未触发 k=$k 抓手=${pressOnHandle}")
                                        }
                                        pressKey = null
                                    }
                                    else -> {}
                                }
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectSpatialTapGesture(context) { value ->
                            Log.i(
                                TAG,
                                "根手势 tap kind=${value.interactionKind} target=${value.targetEntity} pos=${value.position} " +
                                    "card=$cardEntity gaze=$gazeKey",
                            )
                            runCatching {
                                val tgt = value.targetEntity
                                val who = when {
                                    tgt == null -> "空"
                                    cardHandle != null && tgt === cardHandle -> "底座"
                                    cardGrab != null && tgt === cardGrab -> "捏合面"
                                    cardEntity != null && tgt === cardEntity -> "卡片本体"
                                    webEntity != null && tgt === webEntity -> "网页板"
                                    cardBtns[tgt] != null -> "键片:" + cardBtns[tgt]
                                    pagerBtns[tgt] != null -> "翻页片:" + pagerBtns[tgt]
                                    productMap[tgt] != null -> "模型"
                                    else -> "未登记实体"
                                }
                                Log.i(TAG, "tap 命中=$who 注视=$gazeKey")
                            }
                            // 空捏（射线什么都没打到）也当一次点：先认卡片，再按注视/坐标兜底
                            val hitRaw = value.targetEntity ?: cardEntity ?: return@detectSpatialTapGesture
                            // 点到卡片上的按键碰撞片：直接执行那个键
                            val directKey = cardBtns[hitRaw] ?: pagerBtns[hitRaw]
                            // 她说「眼睛注视到按钮、按钮也高亮了，但捏合就是点不中，非要手指戳上去」：
                            // 捏合的射线命中哪个实体并不可靠（常打到卡片背后或模型），
                            // 所以只要有注视高亮的键，就优先按她「看着的那个键」执行
                            val fallbackKey = if (directKey == null && !asmOpen && cardEntity != null) {
                                gazeKey ?: if (value.targetEntity == null) {
                                    null
                                } else {
                                    (rootOf[hitRaw] ?: hitRaw).takeIf { it === cardEntity }
                                        ?.let { pickKeyByPoint(value.position.x, value.position.y, value.position.z) }
                                }
                            } else null
                            val finalKey = directKey ?: fallbackKey
                            if (finalKey != null) {
                                // 记一下时间：同一次捏合如果同时产生 tap + drag，别执行两遍
                                nudgeFire = System.currentTimeMillis()
                                runBoardKey(finalKey)
                            }
                            if (asmOpen) {
                                val pi = asm.modelToPart[hitRaw]
                                if (pi != null) {
                                    asm.sel = pi
                                    asmMsg = "选中「${asm.parts[pi].name}」"
                                    asmTick++
                                    Log.i(TAG, "拼装台点中部件 ${pi + 1}")
                                    return@detectSpatialTapGesture
                                }
                            }
                            val hit0 = rootOf[hitRaw] ?: hitRaw
                            // 卡片面板里的 Compose 收不到头显射线（面板窗口不吃 Stage 的指针），
                            // 所以自己算：射线打在卡片上的 3D 点 → 卡片内 dp 坐标 → 查表决定按了哪个键
                            if (cardEntity != null && hit0 === cardEntity) {
                                // 拼装台的面板布局和商品面板完全不同：射线直接打在卡片本体上时，
                                // 不要拿商品面板那张坐标表去猜（会把「撤销」当成「语音介绍」），一律忽略，
                                // 真正的按键靠卡片前面那层碰撞片命中
                                if (asmOpen) {
                                    Log.i(TAG, "拼装台：点卡片本体，忽略（按键走碰撞片）")
                                    return@detectSpatialTapGesture
                                }
                                runCatching {
                                    // 按键层（卡片前面那层碰撞片）已经按同一张表覆盖了所有键位，
                                    // 且现在片更厚、注视会高亮，点卡片本体一律不再按旧坐标表去猜
                                    // （旧表和老版面早就对不上了，会把「存盘」猜成「开小店」）
                                    Log.i(TAG, "点卡片本体：按键走碰撞片 + 注视高亮")
                                    return@detectSpatialTapGesture
                                    @Suppress("UNREACHABLE_CODE")
                                    val p3 = value.position
                                    val rad = Math.toRadians(-16.0)
                                    val dx0 = p3.x - infoX
                                    val dz0 = p3.z - infoZ
                                    val lx = (dx0 * Math.cos(rad) - dz0 * Math.sin(rad)).toFloat()
                                    val ly = p3.y - infoY
                                    // 面板 0.44×0.555 米、内容按 460×580dp 排版，中心对齐实体原点
                                    val dpx = (lx + 0.22f) / 0.44f * 460f
                                    val dpy = (0.2775f - ly) / 0.555f * 580f
                                    Log.i(TAG, "点卡片 dp=($dpx, $dpy)")
                                    val inRect = { x0: Float, y0: Float, x1: Float, y1: Float ->
                                        dpx >= x0 && dpx <= x1 && dpy >= y0 && dpy <= y1
                                    }
                                    val tg = focusEntity ?: orderList.firstOrNull()
                                    when {
                                        inRect(154f, 8f, 288f, 54f) -> {
                                            if (!visiting) showAdd = true
                                            Log.i(TAG, "卡片键：添加商品")
                                        }
                                        inRect(292f, 8f, 388f, 54f) -> {
                                            Log.i(TAG, "卡片键：开/关小店")
                                            if (hosting) stopHosting() else startHosting()
                                        }
                                        inRect(392f, 8f, 452f, 54f) -> {
                                            Log.i(TAG, "卡片键：存盘")
                                            if (!visiting) persist()
                                        }
                                        inRect(312f, 94f, 380f, 138f) -> {
                                            lanMsg = "价格和链接请在电脑后台改"
                                            Log.i(TAG, "卡片键：编辑")
                                        }
                                        inRect(384f, 94f, 452f, 138f) -> {
                                            Log.i(TAG, "卡片键：删除")
                                            tg?.let { deleteProduct(it) }
                                        }
                                        inRect(8f, 138f, 230f, 206f) -> {
                                            Log.i(TAG, "卡片键：闲鱼店铺首页")
                                            openXianyu("")
                                        }
                                        inRect(232f, 138f, 452f, 206f) -> {
                                            Log.i(TAG, "卡片键：闲鱼这件商品 link=${info.link}")
                                            openXianyu(info.link)
                                        }
                                        inRect(8f, 206f, 230f, 274f) -> {
                                            Log.i(TAG, "卡片键：B站店铺")
                                            openBili()
                                        }
                                        inRect(232f, 206f, 452f, 274f) -> {
                                            val bl = recOf[tg]?.linkB ?: ""
                                            Log.i(TAG, "卡片键：B站这件商品 linkB=$bl")
                                            if (bl.isBlank()) openBili() else openWebPage(bl, "B站 · 这件商品")
                                        }
                                        inRect(8f, 274f, 452f, 324f) -> {
                                            val r = tg?.let { recOf[it] }
                                            val a = (r?.intro?.takeIf { it.isNotBlank() } ?: r?.audio).orEmpty()
                                            Log.i(TAG, "卡片键：语音介绍 file=$a")
                                            VoiceIntro.toggle(context, a, "${r?.title ?: info.title}。${r?.desc ?: info.desc}")
                                        }
                                        inRect(8f, 324f, 222f, 374f) -> {
                                            if (tg != null) {
                                                val on = motionOn[tg] == true
                                                val ok = setMotion(tg, !on)
                                                motionOn[tg] = !on && ok
                                                motionTick++
                                                Log.i(TAG, "卡片键：动作切换 -> ${!on} ok=$ok")
                                            }
                                        }
                                        inRect(224f, 324f, 314f, 374f) -> {
                                            tg?.let { resetModel(it) }
                                            Log.i(TAG, "卡片键：复位")
                                        }
                                        inRect(316f, 324f, 452f, 374f) -> {
                                            if (tg != null) {
                                                val tc = tg.components[TransformComponent::class.java]
                                                val eu = tc?.eulerAngles
                                                if (tc != null && eu != null) {
                                                    val ny = eu.yaw + 180f
                                                    tc.setEulerAngles(EulerAngles(0f, ny, 0f))
                                                    recOf[tg]?.let { r -> r.rotY = ny }
                                                    spawnT[tg]?.let { s -> s[6] = ny }
                                                    persist()
                                                }
                                            }
                                            Log.i(TAG, "卡片键：掉头180")
                                        }
                                        inRect(8f, 374f, 230f, 424f) -> {
                                            tg?.let { startSpin(it) }
                                            Log.i(TAG, "卡片键：开启原地旋转")
                                        }
                                        inRect(232f, 374f, 452f, 424f) -> {
                                            tg?.let { stopSpin(it) }
                                            Log.i(TAG, "卡片键：停止原地旋转")
                                        }
                                        else -> Log.i(TAG, "卡片键：空白处")
                                    }
                                }.onFailure { Log.w(TAG, "点卡片处理失败: ${it.message}") }
                                return@detectSpatialTapGesture
                            }
                            // 手机面板（闲鱼/B站）里的网页是位图，点不进去；所以点它任意一处就当「关闭」
                            if (webEntity != null && (hit0 === webEntity || hitRaw === webEntity)) {
                                webUrl = null
                                Log.i(TAG, "点手机面板 -> 关闭面板")
                                return@detectSpatialTapGesture
                            }
                            // 点到价签也算点到这件商品（价签挡在模型前面时会吞掉点击）
                            var hitE: Entity? = if (productMap.containsKey(hit0)) hit0 else null
                            if (hitE == null) {
                                val itr = labelMap.entries.iterator()
                                while (itr.hasNext()) {
                                    val en = itr.next()
                                    if (en.value == hit0) {
                                        hitE = en.key
                                        break
                                    }
                                }
                            }
                            val hit = hitE ?: run {
                                // 面板开着时，点到面板内容/空处一律当「关掉面板」——位图网页点不进去，但必须关得掉
                                if (webUrl != null) {
                                    webUrl = null
                                    Log.i(TAG, "点面板/空处 -> 关闭面板")
                                }
                                return@detectSpatialTapGesture
                            }
                            val found = productMap[hit] ?: return@detectSpatialTapGesture
                            ShopBasket.current = found
                            ShopBasket.tapped = true
                            focusEntity = hit
                            bringClose(hit)
                            Log.i(TAG, "选中并拉到眼前 ${found.title}")
                        }
                    }
                    .pointerInput(Unit) {
                        detectSpatialDragGesture(context) { value ->
                            // 抓住网页/弹窗浮板本身：拖它（不改模型）
                            val hitP = value.targetEntity
                            // 诊断：她捏合时到底打到了谁（限流 400ms，免得刷屏）
                            val nowDL = System.currentTimeMillis()
                            if (nowDL - dragLogT > 400) {
                                dragLogT = nowDL
                                val who = when {
                                    hitP == null -> "空气"
                                    cardHandle != null && hitP === cardHandle -> "底座"
                                    cardGrab != null && hitP === cardGrab -> "捏合面"
                                    cardEntity != null && hitP === cardEntity -> "卡片本体"
                                    webEntity != null && hitP === webEntity -> "网页板"
                                    popEntity != null && hitP === popEntity -> "弹窗板"
                                    cardBtns[hitP] != null -> "键片:" + cardBtns[hitP]
                                    pagerBtns[hitP] != null -> "翻页片:" + pagerBtns[hitP]
                                    productMap[hitP] != null -> "模型:" + (productMap[hitP]?.title ?: "")
                                    else -> "未登记实体"
                                }
                                Log.i(TAG, "drag 命中=$who 注视=$gazeKey")
                            }
                            // —— 面板交互一律交给 PanelInput2：只会有「拖面板 / 点击 / 吞掉」三种结果 ——
                            val pAct = panelIn2.onDrag(
                                nowDL, hitP,
                                PanelSnap2(cardHandle, cardGrab, cardEntity, webEntity, cardBtns, pagerBtns, gazeKey),
                            )
                            if (pAct is PanelAct2.DragPanel) {
                                // 抓的是卡底托盘：卡片、托盘、捏合面三块一起走，托盘永远在、永不换色
                                val cdd = value.dragAmount
                                val gx = with(density) { converter.dpToLength(cdd.x.toDp(), LengthUnit.Meters) }
                                val gy = with(density) { converter.dpToLength(cdd.y.toDp(), LengthUnit.Meters) }
                                val gz = with(density) { converter.dpToLength(cdd.z.toDp(), LengthUnit.Meters) }
                                pressOnHandle = true
                                if (kotlin.math.abs(gx) + kotlin.math.abs(gy) + kotlin.math.abs(gz) > 0.0004f) {
                                    infoX = (infoX + gx * 1.3f).coerceIn(-1.2f, 1.2f)
                                    infoY = (infoY - gy * 1.3f).coerceIn(0.10f, 2.60f)
                                    infoZ = (infoZ + gz * 1.3f).coerceIn(-1.9f, -0.35f)
                                    cardEntity?.components?.get(TransformComponent::class.java)
                                        ?.setPosition(Vector3(infoX, infoY, infoZ))
                                    cardHandle?.components?.get(TransformComponent::class.java)
                                        ?.setPosition(Vector3(infoX, infoY - 0.305f, infoZ + 0.006f))
                                    cardGrab?.components?.get(TransformComponent::class.java)
                                        ?.setPosition(Vector3(infoX + 0.02f, infoY + 0.06f, infoZ + 0.010f))
                                }
                                return@detectSpatialDragGesture
                            }
                            if (pAct is PanelAct2.Click) {
                                nudgeFire = nowDL
                                Log.i(TAG, "捏合当点击：${pAct.key}（${pAct.from}）")
                                runBoardKey(pAct.key)
                                return@detectSpatialDragGesture
                            }
                            if (pAct is PanelAct2.Swallow) return@detectSpatialDragGesture
                            if (hitP != null && popEntity != null && hitP === popEntity) {
                                val ddp = value.dragAmount
                                val mx = with(density) { converter.dpToLength(ddp.x.toDp(), LengthUnit.Meters) }
                                val my = with(density) { converter.dpToLength(ddp.y.toDp(), LengthUnit.Meters) }
                                val mz = with(density) { converter.dpToLength(ddp.z.toDp(), LengthUnit.Meters) }
                                popX += mx
                                popY -= my
                                popZ += mz
                                Log.i(TAG, "拖面板 -> (${popX}, ${popY}, ${popZ})")
                                return@detectSpatialDragGesture
                            }
                            if (asmOpen) {
                                val pi = value.targetEntity?.let { asm.modelToPart[it] } ?: -1
                                if (pi >= 0) {
                                    val adx = with(density) { converter.dpToLength(value.dragAmount.x.toDp(), LengthUnit.Meters) }
                                    val ady = with(density) { converter.dpToLength(value.dragAmount.y.toDp(), LengthUnit.Meters) }
                                    val adz = with(density) { converter.dpToLength(value.dragAmount.z.toDp(), LengthUnit.Meters) }
                                    if (kotlin.math.abs(adx) + kotlin.math.abs(ady) + kotlin.math.abs(adz) > 0.002f) {
                                        asm.sel = pi
                                        asm.moveBy(adx, -ady, adz)
                                        asmTick++
                                    }
                                    return@detectSpatialDragGesture
                                }
                            }
                            val entityRaw = value.targetEntity
                            val entity = entityRaw
                                ?.let { rootOf[it] ?: it }
                                ?.takeIf { productMap.containsKey(it) || group.isShelf(it) }
                                ?: focusEntity?.takeIf { productMap.containsKey(it) }
                                ?: productMap.keys.firstOrNull()
                                ?: return@detectSpatialDragGesture
                            val isShelf = group.isShelf(entity)
                            if (!isShelf && !productMap.containsKey(entity)) return@detectSpatialDragGesture
                            val t = entity.components[TransformComponent::class.java]
                                ?: return@detectSpatialDragGesture
                            val dx = with(density) {
                                converter.dpToLength(value.dragAmount.x.toDp(), LengthUnit.Meters)
                            }
                            val dy = with(density) {
                                converter.dpToLength(value.dragAmount.y.toDp(), LengthUnit.Meters)
                            }
                            val dz = with(density) {
                                converter.dpToLength(value.dragAmount.z.toDp(), LengthUnit.Meters)
                            }
                            // 抓模型 = 只把这个模型拎起来走（价签跟着走）；抓货架/地面才搬整个空间
                            if (isShelf) {
                                group.shift(dx, -dy, dz)
                            } else {
                                // 拖动事件是 90Hz 连发的，这里只在开始拖的时候记一条，免得日志被刷爆
                                val msNow = System.currentTimeMillis()
                                val msPrev = lastManual[entity] ?: 0L
                                lastManual[entity] = msNow
                                if (msNow - msPrev > 400L) Log.i(TAG, "拎起模型：${productMap[entity]?.title}")
                                val p0 = t.position
                                t.setPosition(Vector3(p0.x + dx, p0.y - dy, p0.z + dz))
                                labelMap[entity]?.components?.get(TransformComponent::class.java)?.let { lt ->
                                    val lp = lt.position
                                    lt.setPosition(Vector3(lp.x + dx, lp.y - dy, lp.z + dz))
                                }
                            }
                            // 手腕转动 -> 模型跟着翻（增量累加，避免一捏就跳）
                            // 只有「真的抓住了模型」才跟着手腕转：手在附近晃时 SDK 也会发 drag，乱转就特别别扭
                            if (!isShelf && entityRaw != null) {
                            val rr = value.inputDevicePose.rawRotation
                            val q = Quat(
                                Vector3(rr.axis.x, rr.axis.y, rr.axis.z),
                                Math.toRadians(rr.degree.toDouble()).toFloat(),
                            )
                            val he = q.toEulerAngles()
                            val now = System.currentTimeMillis()
                            if (!tracker.active || now - tracker.ts > 500L) {
                                tracker.active = true
                            } else {
                                val eu = t.eulerAngles
                                val ne = EulerAngles(
                                    eu.pitch + he.pitch - tracker.pitch,
                                    eu.yaw + he.yaw - tracker.yaw,
                                    eu.roll + he.roll - tracker.roll,
                                )
                                val h2 = modelHalf[entity] ?: 0f
                                if (h2 > 0.01f) {
                                    // 以「肚子」为圆心翻：先把身体中心的世界坐标算出来，转完再把位置补回去
                                    val uOld = pivotOffset(h2, eu.pitch, eu.roll)
                                    val uNew = pivotOffset(h2, ne.pitch, ne.roll)
                                    val p = t.position
                                    val cx = p.x + uOld.x
                                    val cy = p.y + uOld.y
                                    val cz = p.z + uOld.z
                                    t.setEulerAngles(ne)
                                    t.setPosition(Vector3(cx - uNew.x, cy - uNew.y, cz - uNew.z))
                                } else {
                                    t.setEulerAngles(ne)
                                }
                            }
                            tracker.pitch = he.pitch
                            tracker.yaw = he.yaw
                            tracker.roll = he.roll
                            tracker.ts = now
                            }
                        }
                    }
                    .pointerInput(Unit) {
                        detectSpatialRotateGesture(context) { value ->
                            val entityRawR = value.targetEntity
                            val entity = entityRawR
                                ?.let { rootOf[it] ?: it }
                                ?.takeIf { productMap.containsKey(it) }
                                ?: focusEntity?.takeIf { productMap.containsKey(it) }
                                ?: productMap.keys.firstOrNull()
                                ?: return@detectSpatialRotateGesture
                            // 两手拧 = 整个模型转（要掰关节用屏幕上的快捷按钮）
                            rigMap[entity]?.takeIf { false }?.let { pose ->
                                val jidx = rigIdx[entity] ?: 0
                                val jn = pose.getJointName(jidx)
                                val cur = jn?.let { pose.getJointTransform(it) }
                                if (jn != null && cur != null) {
                                    val rr = value.rotation
                                    if (rr.degree != 0f) {
                                        val ax = kotlin.math.abs(rr.axis.x)
                                        val ay = kotlin.math.abs(rr.axis.y)
                                        val az = kotlin.math.abs(rr.axis.z)
                                        val deg = rr.degree
                                        val delta = if (ay >= ax && ay >= az) {
                                            EulerAngles(yaw = deg).toQuat()
                                        } else if (ax >= az) {
                                            EulerAngles(pitch = deg).toQuat()
                                        } else {
                                            EulerAngles(roll = deg).toQuat()
                                        }
                                        pose.setJointRotation(jn, cur.quaternion * delta)
                                        rigTick++
                                    }
                                    return@detectSpatialRotateGesture
                                }
                            }
                            val t = entity.components[TransformComponent::class.java]
                                ?: return@detectSpatialRotateGesture
                            val r = value.rotation
                            if (r.degree == 0f) return@detectSpatialRotateGesture
                            lastManual[entity] = System.currentTimeMillis()
                            val eu = t.eulerAngles
                            val ax = kotlin.math.abs(r.axis.x)
                            val ay = kotlin.math.abs(r.axis.y)
                            val az = kotlin.math.abs(r.axis.z)
                            val d = r.degree
                            t.setEulerAngles(
                                when {
                                    ay >= ax && ay >= az -> EulerAngles(eu.pitch, eu.yaw + d, eu.roll)
                                    ax >= az -> EulerAngles(eu.pitch + d, eu.yaw, eu.roll)
                                    else -> EulerAngles(eu.pitch, eu.yaw, eu.roll + d)
                                },
                            )
                        }
                    }
                    .pointerInput(Unit) {
                        detectSpatialScaleGesture(context) { value ->
                            val entityRawS = value.targetEntity ?: return@detectSpatialScaleGesture
                            val k = value.scaleValue
                            if (k <= 0f) return@detectSpatialScaleGesture
                            // 拼装台里：双手捏住哪一件，就把那一件绕自己中心放大/缩小
                            if (asmOpen) {
                                var pi = asm.modelToPart[entityRawS] ?: -1
                                if (pi < 0) {
                                    // 捏到的是子节点/包壳，往上找到部件模型本身
                                    val r0 = rootOf[entityRawS] ?: entityRawS
                                    pi = asm.modelToPart[entityRawS] ?: asm.modelToPart[r0] ?: -1
                                }
                                if (pi >= 0) {
                                    asm.sel = pi
                                    asm.scalePart(k)
                                    asmTick++
                                    return@detectSpatialScaleGesture
                                }
                                return@detectSpatialScaleGesture
                            }
                            val entity = rootOf[entityRawS] ?: entityRawS
                            if (!productMap.containsKey(entity)) return@detectSpatialScaleGesture
                            val t = entity.components[TransformComponent::class.java]
                                ?: return@detectSpatialScaleGesture
                            val cur = t.scaleVector
                            val s = (cur.x * k).coerceIn(0.02f, 0.9f)
                            t.scaleVector = Vector3(s)
                        }
                    },
                initial = { content, _ ->
                    contentHolder.content = content
                    // 3D 浮板：信息卡挂右前方，弹窗板先藏到脚下
                    runCatching {
                        val cardE = Entity()
                        cardE.components.set(infoPanel)
                        cardE.components.set(
                            TransformComponent().apply {
                                setPosition(Vector3(infoX, infoY, infoZ))
                                setEulerAngles(EulerAngles(0f, -16f, 0f))
                            },
                        )
                        // 碰撞盒要和面板一样大（0.44×0.555）。原来给 1.04 高，
                        // 射线先打到面板外面那块「看不见的墙」，按钮就点不到
                        cardE.panelHitbox(0.44f, 0.555f)
                        content.addEntity(cardE)
                        cardEntity = cardE
                        // 卡底下的托盘把手：只这一小块是「可抓取」，抓住才能把面板拉近拉远
                        runCatching {
                            val hE = Entity()
                            hE.components.set(cardHandlePanel)
                            content.addEntity(hE)
                            hE.components.set(
                                CollisionComponent(
                                    collisionShape = listOf(
                                        ShapeResource.createBox(Vector3(0.34f, 0.08f, 0.07f)),
                                    ),
                                    physicsMaterial = PhysicsMaterialResource(),
                                ),
                            )
                            hE.components.set(InteractableComponent())
                            hE.components.set(
                                TransformComponent().apply {
                                    setPosition(Vector3(infoX, infoY - 0.305f, infoZ + 0.006f))
                                    setEulerAngles(EulerAngles(0f, -16f, 0f))
                                },
                            )
                            cardHandle = hE
                        }.onFailure { Log.w(TAG, "信息卡把手失败: ${it.message}") }
                        // 原来这里挂了一片 0.58×0.64 的「空气捏合面」，位置在卡片前方 1 厘米，
                        // 把整张卡都盖住了 —— 捏合永远先命中它，拿不到按键片，卡片里的按钮
                        // 捏十下也没一个反应（翻页条在别处、没被盖住，所以它一直是好的）。
                        // 面板本体按她的要求本来就不该被抓，这片整块去掉，捏合直接落到按键片上。
                        cardGrab = null
                        // 头顶翻页条（位置由下面的 effect 按当前模型头顶算）
                        runCatching {
                            val pe = Entity()
                            pe.components.set(pagerPanel)
                            content.addEntity(pe)
                            val t = pe.components[TransformComponent::class.java] ?: TransformComponent()
                            t.setPosition(Vector3(0f, -3.70f, -0.70f))
                            t.setEulerAngles(EulerAngles(0f, -16f, 0f))
                            pe.components.set(t)
                            pagerEntity = pe
                            Log.i(TAG, "头顶翻页条就绪")
                        }.onFailure { Log.w(TAG, "头顶翻页条失败: ${it.message}") }
                        runCatching {
                            val bb = cardE.getVisualBounds(cardE, true, true).size
                            Log.i(TAG, "信息卡实体实际尺寸 m = ${bb.x} x ${bb.y} x ${bb.z}")
                        }.onFailure { Log.w(TAG, "量尺寸失败: ${it.message}") }
                        val popE = Entity()
                        popE.components.set(popupPanel)
                        popE.components.set(
                            TransformComponent().apply {
                                setPosition(Vector3(0f, -3.60f, -0.70f))
                            },
                        )
                        popE.panelHitbox(0.52f, 0.92f)
                        content.addEntity(popE)
                        popEntity = popE
                        val webE = Entity()
                        webE.components.set(webPanel)
                        webE.components.set(
                            TransformComponent().apply {
                                setPosition(Vector3(0f, -3.80f, -0.70f))
                            },
                        )
                        webE.panelHitbox(0.44f, 0.98f)
                        content.addEntity(webE)
                        webEntity = webE
                        Log.i(TAG, "3D 浮板就绪：信息卡 + 弹窗板 + 手机")
                    }.onFailure { Log.w(TAG, "浮板挂载失败: ${it.message}") }
                    signTv = buildPod(context, content, group, shopName)

                    // 第一次启动：把打包进 APK 的官方样例摊到 files/shop 并生成清单
                    runCatching { installSamplesIfNeeded(context) }
                    val saved = loadCatalog(context)
                    allRecs.clear()
                    allRecs.addAll(saved)
                    // 店铺（店长）清单：店名/城市/闲鱼/B站
                    sellers.clear()
                    sellers.addAll(loadSellers(context))
                    if (sellers.isEmpty()) {
                        val sn = loadShopName(context)
                        if (sn.isNotBlank()) sellers.add(Seller("shop", sn))
                    }
                    Log.i(TAG, "载入店铺 ${sellers.size} 家：" + sellers.joinToString("、") { it.name })
                    page = 0
                    Log.i(TAG, "载入 ${allRecs.size} 件商品")
                    appScope.launch {
                        // 先在门口等：进店第一屏是「坐着还是站着」，选完才摆商品
                        while (pickGate.get()) kotlinx.coroutines.delay(60)
                        if (!loadBusy) {
                            loadBusy = true
                            try {
                                buildShelf(content, shownRecs().take(PAGE_SIZE))
                                pageTick++
                            } finally {
                                loadBusy = false
                            }
                        }
                    }
                    // 省内存：店里不再生成「我自己」的人物模型

                    content.addEntity(
                        Entity().apply {
                            components.set(DirectionalLightComponent(Color(0xFFFFFFFF).toColor4(), 900f))
                        },
                    )
                    // 立体歌词舞台（PitchStar 音准星）默认不搭：它是一整块大面板，搭在商品旁边会
                    // 把商品全挡住（进店就看到一块「盼与你重逢」）。需要时用调试广播 lyric 打开再重进店。
                    runCatching {
                        if (!lyricAuto) {
                            Log.i(TAG, "歌词舞台默认关闭（需要时广播 lyric 打开）")
                            return@runCatching
                        }
                        val hit = allRecs.firstOrNull { it.media.isNotBlank() && it.wlrc.isNotBlank() }
                        if (hit != null) {
                            val mf = File(hit.media)
                            val lf = File(hit.wlrc)
                            if (mf.isFile && lf.isFile) {
                                // 舞台就搭在这首歌自己的商品位旁边，别串到别的商品上
                                val si = allRecs.indexOf(hit).coerceAtLeast(0)
                                val (sx, sy, sz) = slotOf(si)
                                val st = LyricStage(
                                    ctx = context,
                                    content = content,
                                    media = mf,
                                    wlrc = lf,
                                    pitch = hit.pitch.takeIf { it.isNotBlank() }?.let { File(it) },
                                    wave = hit.wave.takeIf { it.isNotBlank() }?.let { File(it) },
                                    center0 = Vector3(sx, sy + 0.55f, sz + 0.30f),
                                    ringY = sy + 0.03f,
                                    title = hit.title,
                                )
                                st.attach()
                                st.prepareQuiet()          // 进店不自动唱，按下播放才出声
                                stageHolder.stage = st
                                LyricRuntime.onStop = {
                                    runCatching { stageHolder.stage?.stopAudio() }
                                }
                                Log.i(TAG, "立体歌词舞台就绪：${hit.title}")
                            } else {
                                Log.w(TAG, "歌词舞台缺文件: ${mf.absolutePath} / ${lf.absolutePath}")
                            }
                        } else {
                            Log.i(TAG, "没有带逐字歌词的商品，跳过歌词舞台")
                        }
                    }.onFailure { Log.w(TAG, "歌词舞台搭不起来: ${it.message}") }
                    // 模型左腰 / 右腰的悬浮翻页按钮（3D、靠前、尺寸大）
                    fun floatPageBtn(label2: String, x: Float, dir: Int) {
                        runCatching {
                            val d = context.resources.displayMetrics.density
                            val tv = android.widget.TextView(context).apply {
                                text = label2
                                setTextColor(0xFF06251C.toInt())
                                textSize = 34f
                                gravity = android.view.Gravity.CENTER
                                background = android.graphics.drawable.GradientDrawable().apply {
                                    cornerRadius = 18 * d
                                    setColor(0xFF38E1B0.toInt())
                                }
                                setOnClickListener {
                                    val cc = contentHolder.content ?: return@setOnClickListener
                                    appScope.launch { goPage(cc, page + dir) }
                                }
                            }
                            val panel = AttachmentPanelComponent(
                                context,
                                (240 * d).toInt(),
                                (96 * d).toInt(),
                                AttachmentPanelComponent.Alignment.BOTTOM_CENTER,
                            )
                            panel.content = tv
                            val btn = Entity()
                            btn.components.set(TransformComponent().apply { setPosition(Vector3(x * 0.58f, 0.80f, -1.05f)) })
                            btn.components.set(panel)
                            content.addEntity(btn)
                        }.onFailure { Log.w(TAG, "悬浮按钮失败: ${it.message}") }
                    }
                    // 左右那对绿色「上一个 / 下一个」已去掉：翻商品只用模型头顶那条「◀ 上一页 / 下一页 ▶」，避免两套重复
                    Log.i(TAG, "橱窗场景就绪")
                },
            )
    }
}








