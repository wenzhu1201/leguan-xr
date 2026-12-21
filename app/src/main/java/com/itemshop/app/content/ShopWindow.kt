package com.itemshop.app.content

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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
import com.pico.spatial.core.ecs.ModelComponent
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
private const val DEFAULT_SHOP_NAME = "乐铺XR"

private val Accent = Color(0xFF38E1B0)
private val Muted = Color(0xFF9BB0C9)
private val Card = Color(0xFF16202E)

/** 橱窗里的小货架尺寸（米） */
private const val POD_W = 2.2f
private const val POD_D = 1.6f
private const val POD_WALL_H = 2.0f
/** 地面放到视线以下，免得相机正好贴地 */
private const val FLOOR_Y = -0.75f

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
    // 电脑后台可调的摆放（相对展架格位的偏移，单位米）
    var posX: Float? = null,
    var posY: Float? = null,
    var posZ: Float? = null,
    var scaleK: Float? = null,
    var rotY: Float? = null,
)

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
    val arr = org.json.JSONArray(f.readText())
    (0 until arr.length()).map { i ->
        val o = arr.getJSONObject(i)
        Rec(
            o.optString("title"),
            o.optString("price"),
            o.optString("desc"),
            o.optString("link"),
            o.optString("path"),
            o.optInt("idx", i),
            o.optDouble("posX", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
            o.optDouble("posY", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
            o.optDouble("posZ", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
            o.optDouble("scaleK", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
            o.optDouble("rotY", Double.NaN).takeIf { !it.isNaN() }?.toFloat(),
        )
    }.sortedBy { it.idx }
}.getOrElse { emptyList() }

private fun saveCatalog(ctx: Context, list: List<Rec>) {
    runCatching {
        val arr = org.json.JSONArray()
        list.forEach { r ->
            arr.put(
                org.json.JSONObject().apply {
                    put("title", r.title)
                    put("price", r.price)
                    put("desc", r.desc)
                    put("link", r.link)
                    put("path", r.path)
                    put("idx", r.idx)
                    r.posX?.let { put("posX", it) }
                    r.posY?.let { put("posY", it) }
                    r.posZ?.let { put("posZ", it) }
                    r.scaleK?.let { put("scaleK", it) }
                    r.rotY?.let { put("rotY", it) }
                },
            )
        }
        catalogFile(ctx).writeText(arr.toString())
        Log.i(TAG, "已保存 ${list.size} 件商品")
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
        val src = if (f.name.endsWith(".vrm", true)) vrmToGlb(ctx, f) else f
        val e = Entity.loadSuspend(src)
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
        e to Vector3(size.x * s, size.y * s, size.z * s)
    }.onFailure { Log.w(TAG, "load ${f.name} 失败: ${it.message}") }.getOrNull()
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

/** 商品头顶的悬空价签（返回实体和文字控件，方便改价/删除时更新） */
private fun addPriceLabel(
    ctx: Context,
    content: SpatialViewContent,
    at: Vector3,
    title: String,
    price: String,
): Pair<Entity, android.widget.TextView>? {
    val out = runCatching {
        val d = ctx.resources.displayMetrics.density
        val tv = android.widget.TextView(ctx).apply {
            text = if (title.contains("VRM")) "$title  $price" else "$title  ·  VRM 模型  ·  $price"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 18f
            gravity = android.view.Gravity.CENTER
            setPadding((12 * d).toInt(), (6 * d).toInt(), (12 * d).toInt(), (6 * d).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 12 * d
                setColor(0xE60E1622.toInt())
                setStroke((1.5f * d).toInt(), 0xFF38E1B0.toInt())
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
}

private class ShopContentHolder {
    var content: SpatialViewContent? = null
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
            setTextColor(0xFFEAF6FF.toInt())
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
        content.addEntity(e)
        group.add(e)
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
    val labelMap = remember { IdentityHashMap<Entity, Entity>() }
    val group = remember { ShopGroup() }
    val contentHolder = remember { ShopContentHolder() }
    var showAdd by remember { mutableStateOf(false) }
    var focusEntity by remember { mutableStateOf<Entity?>(null) }
    val pulled = remember { java.util.Collections.newSetFromMap(IdentityHashMap<Entity, Boolean>()) }
    val rigMap = remember { IdentityHashMap<Entity, com.pico.spatial.core.ecs.SkeletonPoseComponent>() }
    val rootOf = remember { IdentityHashMap<Entity, Entity>() }
    val rigIdx = remember { IdentityHashMap<Entity, Int>() }
    val rigRest = remember { IdentityHashMap<Entity, List<com.pico.spatial.core.math.Transform>>() }
    var rigTick by remember { mutableIntStateOf(0) }
    var rooms by remember { mutableStateOf<List<HostInfo>>(emptyList()) }
    val allRecs = remember { mutableListOf<Rec>() }
    var page by remember { mutableIntStateOf(0) }
    var pageTick by remember { mutableIntStateOf(0) }
    var loadBusy by remember { mutableStateOf(false) }
    var armHold by remember { mutableStateOf<com.pico.spatial.core.lifecycle.Cancellable?>(null) }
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
        // 默认店名「乐铺XR」；老装机里存的旧名（文竹的虚拟小铺）自动升级成新名
        val saved = prefs.getString("shop_name", DEFAULT_SHOP_NAME) ?: DEFAULT_SHOP_NAME
        mutableStateOf(if (saved == "文竹的虚拟小铺") DEFAULT_SHOP_NAME else saved)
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
    val lanHost = remember { LanHost(context) }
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

    fun addProduct(name: String, price: String, desc: String, link: String, file: File) {
        val content = contentHolder.content ?: return
        if (orderList.size >= SHELF_MAX) {
            Log.w(TAG, "展架已满")
            return
        }
        val idx = orderList.size
        addSlot = idx + 1
        val x = 0f
        val baseY = 0.39f
        val z = -0.98f
        val shrink = 1f
        val human = file.name.endsWith(".vrm", true) || file.name.endsWith(".glb", true)
        scope.launch {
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
                Vector3(x, baseY + size.y + 0.075f, z),
                name,
                price,
            )
            productMap[e] = ProductInfo(name, price, desc, link)
            val newRec = Rec(name, price, desc, link, file.absolutePath, idx)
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
        orderList.toList().forEach { e ->
            labelMap.remove(e)?.let { le ->
                runCatching { c.removeEntity(le) }
                group.remove(le)
            }
            labelViews.remove(e)
            runCatching { c.removeEntity(e) }
            group.remove(e)
            productMap.remove(e)
            recOf.remove(e)
            pulled.remove(e)
        }
        orderList.clear()
    }

    suspend fun buildShelf(c: SpatialViewContent, recs: List<Rec>) {
        var placed = 0
        recs.take(SHELF_MAX).forEachIndexed { i, item ->
            val mf = File(item.path)
            if (mf.isFile) {
                // 直接摆在窗口地上的左右两位，前面不放货架，脸不会被挡
                val x = 0f
                val baseY = 0.39f
                val z = -0.98f
                val shrink = 1f
                val human = mf.name.endsWith(".vrm", true) || mf.name.endsWith(".glb", true)
                val loaded = if (isSplatFile(mf)) {
                    loadSplat(mf, 0.26f * shrink, baseY, Vector3(x, 0f, z))
                } else if (human) {
                    // 人形：按身高摆 0.72m，站在地上，能看清脸
                    loadFit(context, mf, 0.62f * shrink, byHeight = true, baseY = baseY, pos = Vector3(x, 0f, z))
                } else {
                    loadFit(context, mf, 0.28f * shrink, byHeight = false, baseY = baseY, pos = Vector3(x, 0f, z))
                }
                loaded?.let { (e, size) ->
                    e.hitbox(size)
                    attachRig(e)
                    // 默认正脸朝观众（背面靠里）
                    runCatching {
                        if (item.rotY == null) {
                            e.components[TransformComponent::class.java]?.setEulerAngles(EulerAngles(0f, 180f, 0f))
                        }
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
                            item.scaleK?.let { k ->
                                if (k > 0f) {
                                    val s0 = tc.scaleVector
                                    tc.scaleVector = Vector3(s0.x * k, s0.y * k, s0.z * k)
                                }
                            }
                            item.rotY?.let { ry -> tc.setEulerAngles(EulerAngles(0f, ry, 0f)) }
                        }
                    }
                    addPriceLabel(
                        context,
                        c,
                        Vector3(x, baseY + size.y + 0.075f, z),
                        item.title,
                        item.price,
                    )?.let { (le, tv) -> labelMap[e] = le; labelViews[e] = tv; group.add(le) }
                    productMap[e] = ProductInfo(item.title, item.price, item.desc, item.link)
                    recOf[e] = item
                    orderList.add(e)
                    group.add(e)
                    c.addEntity(e)
                    // 进场景之后再订阅：放下手臂（每帧在动画之后重写，才不会被覆盖）
                    runCatching {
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
                    placed++
                }
            }
        }
        Log.i(TAG, "摆好 $placed 件（地中央一位）")
    }

    /** 翻到第 p 页：卸掉当前这批，再加载下一页的 6 件 */
    suspend fun goPage(c: SpatialViewContent, p: Int) {
        if (loadBusy) {
            Log.i(TAG, "还在加载，忽略这次翻页")
            return
        }
        val pages = maxOf(1, (allRecs.size + PAGE_SIZE - 1) / PAGE_SIZE)
        val np = p.coerceIn(0, pages - 1)
        if (np == page && orderList.isNotEmpty()) return
        loadBusy = true
        try {
            page = np
            clearShelf(c)
            buildShelf(c, allRecs.drop(page * PAGE_SIZE).take(PAGE_SIZE))
            pageTick++
            Log.i(TAG, "翻到第 ${page + 1}/${pages} 页，摆了 ${orderList.size} 件")
        } finally {
            loadBusy = false
        }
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
            }.map {
                val tag = when {
                    it.url.isNotBlank() -> " · 公网"
                    it.ip.contains(':') -> " · 公网v6"
                    else -> " · 公网"
                }
                HostInfo(it.ip, it.port, it.name + tag, url = it.url)
            }
            val hosts = (lan + net).distinctBy { "${it.ip}:${it.port}" }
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
                lanMsg = "${h.name} 的店里没有货"
                return@launch
            }
            hidePeople(c)
            clearShelf(c)
            buildShelf(c, recs)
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
    val info = ShopBasket.current
    var webUrl by remember { mutableStateOf<String?>(null) }
    var webViewRef by remember { mutableStateOf<android.webkit.WebView?>(null) }
    // 弹窗浮板可手动调位置/大小（用户说总被裁一半）
    var popX by remember { mutableStateOf(-0.66f) }
    var popY by remember { mutableStateOf(0.96f) }
    var popZ by remember { mutableStateOf(-1.12f) }
    var popScale by remember { mutableStateOf(1f) }
    // 手机面板（闲鱼/B站）自己一套位置，由手/手柄直接拖着走
    val webHomeX = -0.62f; val webHomeY = 0.92f; val webHomeZ = -1.05f
    var webX by remember { mutableStateOf(webHomeX) }
    var webY by remember { mutableStateOf(webHomeY) }
    var webZ by remember { mutableStateOf(webHomeZ) }
    var webScale by remember { mutableStateOf(1f) }
    var webYaw by remember { mutableStateOf(0f) }
    // 头显位姿：用来把手机面板直接放到你眼前、正对着你
    val hmdProv = remember { com.pico.spatial.tracking.hmd.HMDTrackingProvider() }
    val hmdRef = remember {
        java.util.concurrent.atomic.AtomicReference<com.pico.spatial.tracking.hmd.HMDPose?>(null)
    }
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
        val d = 1.28f
        val fx = (-kotlin.math.sin(yaw)).toFloat()
        val fz = (-kotlin.math.cos(yaw)).toFloat()
        val rx = kotlin.math.cos(yaw).toFloat()
        val rz = (-kotlin.math.sin(yaw)).toFloat()
        // 正前方 1.02m，再往左挪 0.10m，比眼睛低一点点
        webX = p.position.x + fx * d - rx * 0.10f
        webZ = p.position.z + fz * d - rz * 0.10f
        webY = p.position.y - 0.04f
        webYaw = Math.toDegrees(
            kotlin.math.atan2((p.position.x - webX).toDouble(), (p.position.z - webZ).toDouble())
        ).toFloat()
        Log.i(TAG, "手机面板摆到眼前: head=(${p.position.x},${p.position.y},${p.position.z}) yaw=${eu.yaw} -> (${webX},${webY},${webZ}) yaw=$webYaw")
    }

    fun openXianyu(link: String) {
        val u = link.ifBlank { (if (visiting) guestXy else linkXy) }
        snapWebToFront()
        webScale = 1f
        webUrl = u.ifBlank { "https://www.goofish.com/personal?userId=49376208" }
    }

    fun openBili() {
        val u = if (visiting) guestBl else linkBl
        snapWebToFront()
        webScale = 1f
        webUrl = u.ifBlank { "https://mall.bilibili.com/neul-next/detailshop/index.html?smallShopMid=2536961&page=detailshop_detail&noTitleBar=1&outsideMall=yes" }
    }

    fun writeShopJson() {
        runCatching {
            val d = File(context.getExternalFilesDir(null), "shop")
            d.mkdirs()
            val o = org.json.JSONObject()
            o.put("name", shopName)
            o.put("xianyu", linkXy)
            o.put("bili", linkBl)
            File(d, "shop.json").writeText(o.toString())
        }
    }

    // 自动自转：模型自己慢慢转，背面会自动转到你面前
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60)
            productMap.keys.forEach { e ->
                runCatching {
                    val tc = e.components[TransformComponent::class.java] ?: return@forEach
                    val eu = tc.eulerAngles
                    tc.setEulerAngles(EulerAngles(eu.pitch, eu.yaw + 0.7f, eu.roll))
                }
            }
        }
    }

    LaunchedEffect(shopName, linkXy, linkBl) { writeShopJson() }

    // 调试用：adb am start --es openweb <网址> 可以直接把手机面板打开（平时不影响）
    LaunchedEffect(Unit) {
        val act = context as? android.app.Activity
        val w = act?.intent?.getStringExtra("openweb")
        if (!w.isNullOrBlank()) {
            kotlinx.coroutines.delay(1800)   // 等头显位姿就绪
            snapWebToFront()
            webUrl = w
            Log.i(TAG, "调试：直接打开网页面板 $w")
        }
    }

    // ---- Stage 模式：全部改成 3D 浮板，没有窗口底板/地面 ----
    var popEntity by remember { mutableStateOf<Entity?>(null) }
    var webEntity by remember { mutableStateOf<Entity?>(null) }

    // 右侧信息卡：一块 3D 浮板，浮在模型右前方
    // 面板排版密度：用第一次量到的像素宽度反推，保证内容始终按 460dp 宽排版
    var panelDensity by remember { mutableStateOf(0f) }
    val infoPanel = com.pico.spatial.ui.foundation.content.attachmentPanelComponent(
        size = com.pico.spatial.ui.foundation.content.panelSize(0.40f, 1.00f),
    ) {
        val outerD = LocalDensity.current
        if (panelDensity <= 0.1f) {
            Box(
                modifier = Modifier.fillMaxSize().onGloballyPositioned { cc ->
                    panelDensity = cc.size.width / 460f
                    Log.i(TAG, "信息卡面板 px=${cc.size.width}x${cc.size.height} -> 内容密度=$panelDensity")
                },
            )
        } else {
        CompositionLocalProvider(LocalDensity provides Density(panelDensity, outerD.fontScale)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .wrapContentHeight(androidx.compose.ui.Alignment.Top, unbounded = true)
                .onGloballyPositioned { cc ->
                    Log.i(TAG, "信息卡内容高度 px=${cc.size.height} / dp=${cc.size.height / panelDensity}")
                }
                .background(Color(0xF00E1622), RoundedCornerShape(22.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // 店铺名：点一下就改，头顶招牌同步变
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText(
                    text = "店铺名（点这里改）",
                    style = TextStyle(color = Muted, fontSize = 14.sp),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .background(Card, RoundedCornerShape(12.dp))
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = shopName,
                        onValueChange = {
                            shopName = it
                            prefs.edit().putString("shop_name", it).apply()
                            signTv?.text = "${it.ifBlank { "我的小店" }} · 点商品看详情"
                        },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 22.sp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            // 卖货渠道：全店一份链接，商品没单独填就用这个
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                BasicText(
                    text = "闲鱼店铺链接（点这里填，不填就开首页）",
                    style = TextStyle(color = Muted, fontSize = 13.sp),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .background(Card, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = linkXy,
                        onValueChange = { linkXy = it; prefs.edit().putString("link_xianyu", it).apply() },
                        singleLine = true,
                        textStyle = TextStyle(color = Color(0xFFFFD479), fontSize = 14.sp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                BasicText(
                    text = "B站小店链接（原 B站工坊）",
                    style = TextStyle(color = Muted, fontSize = 13.sp),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .background(Card, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = linkBl,
                        onValueChange = { linkBl = it; prefs.edit().putString("link_bili", it).apply() },
                        singleLine = true,
                        textStyle = TextStyle(color = Color(0xFF9FD0FF), fontSize = 14.sp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            pcHost?.let { h ->
                if (!visiting) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .background(Color(0xFF1E5A48), RoundedCornerShape(14.dp))
                            .clickable { enterRoom(h) },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            text = "我的电脑店 · ${h.name} · 一键进",
                            style = TextStyle(color = Color(0xFF8CF0CE), fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
                        )
                    }
                }
            }
            if (allRecs.size > PAGE_SIZE && !visiting) {
                val pages = maxOf(1, (allRecs.size + PAGE_SIZE - 1) / PAGE_SIZE)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(76.dp)
                            .background(Accent, RoundedCornerShape(18.dp))
                            .clickable { contentHolder.content?.let { c -> appScope.launch { goPage(c, page - 1) } } },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            text = "‹ 上一页",
                            style = TextStyle(color = Color(0xFF06251C), fontSize = 26.sp, fontWeight = FontWeight.Bold),
                        )
                    }
                    BasicText(
                        text = "${page + 1}/$pages",
                        style = TextStyle(color = Color(0xFF8CF0CE), fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
                    )
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(76.dp)
                            .background(Accent, RoundedCornerShape(18.dp))
                            .clickable { contentHolder.content?.let { c -> appScope.launch { goPage(c, page + 1) } } },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            text = "下一页 ›",
                            style = TextStyle(color = Color(0xFF06251C), fontSize = 26.sp, fontWeight = FontWeight.Bold),
                        )
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BasicText(
                    text = "我的商品 ${productMap.size} 件",
                    style = TextStyle(color = Muted, fontSize = 15.sp),
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .height(42.dp)
                        .background(Color(0xFF23303F), RoundedCornerShape(12.dp))
                        .clickable { if (!visiting) showAdd = true }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(text = "＋ 添加商品", style = TextStyle(color = Color(0xFF8CF0CE), fontSize = 15.sp))
                }
                Box(
                    modifier = Modifier
                        .height(42.dp)
                        .background(Color(0xFF23303F), RoundedCornerShape(12.dp))
                        .clickable { if (!visiting) { persist(); lanMsg = "已存到这台头显上（重启也在）" } }
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(text = "存盘", style = TextStyle(color = Color(0xFFDCE6F2), fontSize = 15.sp))
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .background(if (hosting) Accent else Card, RoundedCornerShape(14.dp))
                        .clickable { if (hosting) stopHosting() else startHosting() },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = if (hosting) "小店开着 · 点关店" else "开小店（当主机）",
                        style = TextStyle(
                            color = if (hosting) Color(0xFF06251C) else Color.White,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(52.dp)
                        .background(Card, RoundedCornerShape(14.dp))
                        .clickable { if (visiting) backToMine() else visitOthers() },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = if (visiting) "回我的店" else "进别人的店",
                        style = TextStyle(color = Color(0xFFDCE6F2), fontSize = 16.sp),
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .background(
                            if (micState == 0) Card else Color(0xFF1F4A3E),
                            RoundedCornerShape(14.dp),
                        )
                        .clickable {
                            if (micState == 0) {
                                if (micAllowed()) {
                                    voice.start(if (visiting) guestIp else null)
                                    micState = 1
                                }
                            } else {
                                micState = 0
                                voice.muted = false
                                voice.stop()
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = if (micState == 0) "语音：关" else "语音：开",
                        style = TextStyle(
                            color = if (micState == 0) Color(0xFFDCE6F2) else Color(0xFF8CF0CE),
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                        ),
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .background(
                            if (micState == 2) Color(0xFF3A1F26) else Card,
                            RoundedCornerShape(14.dp),
                        )
                        .clickable {
                            when (micState) {
                                1 -> { micState = 2; voice.muted = true }
                                2 -> { micState = 1; voice.muted = false }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = if (micState == 2) "已闭麦 · 点开麦" else "闭麦",
                        style = TextStyle(
                            color = if (micState == 2) Color(0xFFFF8FA3) else Color(0xFFDCE6F2),
                            fontSize = 16.sp,
                        ),
                    )
                }
            }
            if (lanMsg.isNotEmpty()) {
                BasicText(
                    text = lanMsg,
                    style = TextStyle(
                        color = if (visiting) Color(0xFFFFD479) else Muted,
                        fontSize = 14.sp,
                    ),
                )
            }
            if (rooms.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    rooms.forEach { h ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp)
                                .background(Color(0xFF1F4A3E), RoundedCornerShape(12.dp))
                                .clickable { enterRoom(h) },
                            contentAlignment = Alignment.Center,
                        ) {
                            BasicText(
                                text = "进「${h.name}」 · ${h.ip}",
                                style = TextStyle(color = Color(0xFF8CF0CE), fontSize = 15.sp),
                            )
                        }
                    }
                }
            }
            BasicText(
                text = info.title,
                style = TextStyle(color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BasicText(
                    text = info.price,
                    style = TextStyle(color = Accent, fontSize = 26.sp, fontWeight = FontWeight.Bold),
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .background(Card, RoundedCornerShape(12.dp))
                        .clickable { if (!visiting) { priceEdit = info.price; linkEdit = info.link } }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(text = "编辑", style = TextStyle(color = Color(0xFF8CF0CE), fontSize = 17.sp))
                }
                Box(
                    modifier = Modifier
                        .height(44.dp)
                        .background(Color(0xFF3A1F26), RoundedCornerShape(12.dp))
                        .clickable { if (!visiting) focusEntity?.let { deleteProduct(it) } }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(text = "删除", style = TextStyle(color = Color(0xFFFF8FA3), fontSize = 17.sp))
                }
            }
            // 两个卖货入口并排，省下一整行高度，保证最后一个按钮不会被卡片底边切掉
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(70.dp)
                        .background(Accent, RoundedCornerShape(35.dp))
                        .clickable { openXianyu(info.link) },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = "去闲鱼交易",
                        style = TextStyle(color = Color(0xFF06251C), fontSize = 21.sp, fontWeight = FontWeight.Bold),
                    )
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(70.dp)
                        .background(Color(0xFF2B4C86), RoundedCornerShape(35.dp))
                        .clickable { openBili() },
                    contentAlignment = Alignment.Center,
                ) {
                    BasicText(
                        text = "去 B站小店",
                        style = TextStyle(color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold),
                    )
                }
            }



            // 可动模型（VRM/带骨骼的 glb）：掰关节
            val selRig = focusEntity?.let { rigMap[it] }
            if (selRig != null) {
                val rigE = focusEntity!!
                val curIdx = rigIdx[rigE] ?: 0
                val jName = selRig.getJointName(curIdx) ?: "-"
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    BasicText(
                        text = "可动模型 · 共 ${selRig.getJointCount()} 根关节 · 当前 $curIdx：$jName",
                        style = TextStyle(color = Color(0xFF8CF0CE), fontSize = 15.sp),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .background(Card, RoundedCornerShape(12.dp))
                                .clickable {
                                    val c = selRig.getJointCount()
                                    rigIdx[rigE] = (curIdx - 1 + c) % c
                                    rigTick++
                                },
                            contentAlignment = Alignment.Center,
                        ) { BasicText(text = "◀ 上一个关节", style = TextStyle(color = Color(0xFFDCE6F2), fontSize = 15.sp)) }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .background(Card, RoundedCornerShape(12.dp))
                                .clickable {
                                    val c = selRig.getJointCount()
                                    rigIdx[rigE] = (curIdx + 1) % c
                                    rigTick++
                                },
                            contentAlignment = Alignment.Center,
                        ) { BasicText(text = "下一个关节 ▶", style = TextStyle(color = Color(0xFFDCE6F2), fontSize = 15.sp)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .background(Color(0xFF1F4A3E), RoundedCornerShape(12.dp))
                                .clickable { bendJoint(selRig, curIdx, 15f); rigTick++ },
                            contentAlignment = Alignment.Center,
                        ) { BasicText(text = "弯 15°", style = TextStyle(color = Color(0xFF8CF0CE), fontSize = 15.sp)) }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .background(Color(0xFF1F4A3E), RoundedCornerShape(12.dp))
                                .clickable { bendJoint(selRig, curIdx, -15f); rigTick++ },
                            contentAlignment = Alignment.Center,
                        ) { BasicText(text = "直 15°", style = TextStyle(color = Color(0xFF8CF0CE), fontSize = 15.sp)) }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .height(46.dp)
                                .background(Color(0xFF3A1F26), RoundedCornerShape(12.dp))
                                .clickable { rigRest[rigE]?.let { selRig.setJointTransforms(it) }; rigTick++ },
                            contentAlignment = Alignment.Center,
                        ) { BasicText(text = "回正", style = TextStyle(color = Color(0xFFFF8FA3), fontSize = 15.sp)) }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "左臂" to listOf("L_UpperArm", "LeftUpperArm", "UpperArm_L"),
                            "右臂" to listOf("R_UpperArm", "RightUpperArm", "UpperArm_R"),
                            "左腿" to listOf("L_UpperLeg", "LeftUpperLeg", "UpperLeg_L"),
                            "右腿" to listOf("R_UpperLeg", "RightUpperLeg", "UpperLeg_R"),
                            "头" to listOf("Head"),
                            "腰" to listOf("Hips", "Spine"),
                        ).forEach { (label, keys) ->
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(40.dp)
                                    .background(Color(0xFF23303F), RoundedCornerShape(10.dp))
                                    .clickable {
                                        rigIdx[rigE] = pickJoint(selRig, *keys.toTypedArray())
                                        rigTick++
                                    },
                                contentAlignment = Alignment.Center,
                            ) { BasicText(text = label, style = TextStyle(color = Color(0xFFDCE6F2), fontSize = 13.sp)) }
                        }
                    }
                    BasicText(
                        text = "选好关节后，两只手对着模型转，就是拧这根骨头（$rigTick）",
                        style = TextStyle(color = Muted, fontSize = 13.sp),
                    )
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .background(Card, RoundedCornerShape(14.dp))
                    .padding(12.dp),
            ) {
                BasicText(text = info.desc, style = TextStyle(color = Color(0xFFDCE6F2), fontSize = 18.sp))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                listOf("拉近" to 0.12f, "推远" to -0.12f, "复位" to 0f).forEach { (label, dz) ->
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(56.dp)
                            .background(Card, RoundedCornerShape(14.dp))
                            .clickable { if (dz == 0f) group.reset() else group.shift(0f, 0f, dz) },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText(
                            text = label,
                            style = TextStyle(color = Color(0xFFDCE6F2), fontSize = 18.sp),
                        )
                    }
                }
            }
            // 面向不对的模型：点一下转 180°，转完记住，下次还是这个朝向
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(62.dp)
                    .background(Accent, RoundedCornerShape(16.dp))
                    .clickable {
                        val target = focusEntity?.takeIf { productMap.containsKey(it) }
                            ?: productMap.keys.firstOrNull()
                        if (target != null) {
                            val tc = target.components[TransformComponent::class.java]
                            val eu = tc?.eulerAngles
                            if (tc != null && eu != null) {
                                val ny = eu.yaw + 180f
                                tc.setEulerAngles(EulerAngles(0f, ny, 0f))
                                recOf[target]?.let { r ->
                                    r.rotY = ny
                                    persist()
                                }
                                Log.i(TAG, "转身 180° -> $ny")
                            }
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = "转身 180°（这个模型反了就点我）",
                    style = TextStyle(color = Color(0xFF06251C), fontSize = 19.sp, fontWeight = FontWeight.Bold),
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .background(Color(0xFF23303F), RoundedCornerShape(14.dp))
                        .clickable {
                            val target = focusEntity?.takeIf { productMap.containsKey(it) } ?: productMap.keys.firstOrNull()
                            if (target != null) {
                                val tc = target.components[TransformComponent::class.java]
                                if (tc != null) {
                                    val s = (tc.scaleVector.y * 1.2f).coerceIn(0.3f, 3f)
                                    tc.scaleVector = Vector3(s)
                                    recOf[target]?.let { r -> r.scaleK = s; persist() }
                                    Log.i(TAG, "放大到 $s")
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { BasicText(text = "放大 ＋", style = TextStyle(color = Color(0xFF8CF0CE), fontSize = 18.sp)) }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .background(Color(0xFF23303F), RoundedCornerShape(14.dp))
                        .clickable {
                            val target = focusEntity?.takeIf { productMap.containsKey(it) } ?: productMap.keys.firstOrNull()
                            if (target != null) {
                                val tc = target.components[TransformComponent::class.java]
                                if (tc != null) {
                                    val s = (tc.scaleVector.y * 0.83f).coerceIn(0.3f, 3f)
                                    tc.scaleVector = Vector3(s)
                                    recOf[target]?.let { r -> r.scaleK = s; persist() }
                                    Log.i(TAG, "缩小到 $s")
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { BasicText(text = "缩小 －", style = TextStyle(color = Color(0xFF8CF0CE), fontSize = 18.sp)) }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height(56.dp)
                        .background(Color(0xFF23303F), RoundedCornerShape(14.dp))
                        .clickable {
                            val target = focusEntity?.takeIf { productMap.containsKey(it) } ?: productMap.keys.firstOrNull()
                            if (target != null) {
                                val tc = target.components[TransformComponent::class.java]
                                val eu = tc?.eulerAngles
                                if (tc != null && eu != null) {
                                    tc.setEulerAngles(EulerAngles(eu.pitch + 180f, eu.yaw, eu.roll))
                                    Log.i(TAG, "翻跟头")
                                }
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) { BasicText(text = "翻跟头", style = TextStyle(color = Color(0xFF8CF0CE), fontSize = 18.sp)) }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
                    .background(Color(0xFF1F4A3E), RoundedCornerShape(29.dp))
                    .clickable { focusEntity?.let { bringClose(it) } },
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = "拿到眼前",
                    style = TextStyle(color = Color(0xFF8CF0CE), fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
                )
            }
        }
        }
        }
    }

    // 闲鱼 / B站网页面板：屏幕严格 9:16（0.45m × 0.80m），外面留一圈深色机身，像一台真手机
    val webPanel = com.pico.spatial.ui.foundation.content.attachmentPanelComponent(
        size = com.pico.spatial.ui.foundation.content.panelSize(0.45f, 0.80f),
    ) {
        val outerW = LocalDensity.current
        CompositionLocalProvider(
            // 提高密度，让网页按「约 390dp 宽的手机」排版，字看起来像真机而不是平板
            LocalDensity provides Density((if (panelDensity > 0.1f) panelDensity else 2f) * 1.32f, outerW.fontScale),
        ) {
            val cur = webUrl
            // 屏幕本体：死守 9:16 —— 不管面板被拉成多宽多高，显示区永远是竖手机
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxHeight()
                        .aspectRatio(9f / 16f)
                        .background(Color(0xF00A0F16), RoundedCornerShape(30.dp))
                        .padding(6.dp),
                ) {
                if (cur != null) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clip(RoundedCornerShape(26.dp))
                            .background(Color.White),
                    ) {
                        AndroidView(
                            factory = { c ->
                                android.webkit.WebView(c).apply {
                                    webViewRef = this
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.useWideViewPort = false
                                    settings.loadWithOverviewMode = false
                                    settings.setSupportZoom(true)
                                    settings.builtInZoomControls = false
                                    settings.mediaPlaybackRequiresUserGesture = false
                                    setBackgroundColor(0xFFFFFFFF.toInt())
                                    // 3D 浮板是纹理渲染，WebView 必须走软件层，否则白屏
                                    setLayerType(android.view.View.LAYER_TYPE_SOFTWARE, null)
                                    webViewClient = android.webkit.WebViewClient()
                                    loadUrl(cur)
                                }
                            },
                            modifier = Modifier.fillMaxSize(),
                        )
                        // 悬浮工具条：像手机的顶部状态栏，不占页面高度；整条按住就能拖着手机走
                        Row(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .fillMaxWidth()
                                .background(Color(0xB3000000), RoundedCornerShape(bottomStart = 26.dp, bottomEnd = 26.dp))
                                // 双击这条工具条 = 把手机重新摆到你正前方
                                .pointerInput(Unit) {
                                    detectTapGestures(
                                        onDoubleTap = { snapWebToFront() },
                                    )
                                }
                                .padding(horizontal = 6.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            @androidx.compose.runtime.Composable
                            fun mini(label2: String, w: Dp = 38.dp, onTap: () -> Unit) {
                                Box(
                                    modifier = Modifier
                                        .width(w)
                                        .height(38.dp)
                                        .background(Color(0xFF1E2A38), RoundedCornerShape(11.dp))
                                        .clickable { onTap() },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    BasicText(
                                        text = label2,
                                        style = TextStyle(color = Color(0xFFE8F3FF), fontSize = 15.sp),
                                    )
                                }
                            }
                            mini("▲") { webViewRef?.scrollBy(0, -420) }
                            mini("▼") { webViewRef?.scrollBy(0, 420) }
                            mini("近") { webZ -= 0.10f }
                            mini("远") { webZ += 0.10f }
                            mini("大") { webScale = (webScale * 1.12f).coerceIn(0.45f, 2.2f) }
                            mini("小") { webScale = (webScale * 0.89f).coerceIn(0.45f, 2.2f) }
                            Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) {
                                BasicText(
                                    text = "✥ 拖",
                                    style = TextStyle(color = Color(0x99E8F3FF), fontSize = 13.sp),
                                )
                            }
                            mini("×", 42.dp) { webUrl = null }
                        }
                    }
                }
                }
            }
        }
    }


    // 改价 / 添加商品 / 闲鱼网页：共用一块 3D 浮板，用不到就挪到看不见的地方
    val popupPanel = com.pico.spatial.ui.foundation.content.attachmentPanelComponent(
        size = com.pico.spatial.ui.foundation.content.panelSize(0.52f, 0.80f),
    ) {
        val outerP = LocalDensity.current
        CompositionLocalProvider(
            LocalDensity provides Density(if (panelDensity > 0.1f) panelDensity else 2f, outerP.fontScale),
        ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xF20E1622), RoundedCornerShape(22.dp))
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
                    .background(Color(0xF21A2634), RoundedCornerShape(20.dp))
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                BasicText(
                    text = "编辑商品 · 价格和图链接",
                    style = TextStyle(color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .background(Color(0xFF16202E), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = pe,
                        onValueChange = { priceEdit = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color.White, fontSize = 22.sp),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                BasicText(
                    text = "这件商品自己的链接（闲鱼商品页 / B站商品页，可不填）",
                    style = TextStyle(color = Color(0xFF9FB0C4), fontSize = 15.sp),
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(64.dp)
                        .background(Color(0xFF16202E), RoundedCornerShape(12.dp))
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = linkEdit,
                        onValueChange = { linkEdit = it },
                        singleLine = true,
                        textStyle = TextStyle(color = Color(0xFF8CF0CE), fontSize = 15.sp),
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
                            .background(Color(0xFF23303F), RoundedCornerShape(30.dp))
                            .clickable { priceEdit = null },
                        contentAlignment = Alignment.Center,
                    ) {
                        BasicText("取消", style = TextStyle(color = Color(0xFFDCE6F2), fontSize = 20.sp))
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
                                    labelViews[e2]?.text = "${p.title}  ·  VRM 模型  ·  ${p.price}"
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
                            style = TextStyle(color = Color(0xFF06251C), fontSize = 20.sp, fontWeight = FontWeight.Bold),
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
                onAdd = { n, p, d, l, ff -> addProduct(n, p, d, l, ff) },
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
    LaunchedEffect(priceEdit, showAdd, webUrl, popX, popY, popZ, popScale, webX, webY, webZ, webScale, webYaw, popEntity, webEntity) {
        val editOn = priceEdit != null || showAdd
        val webOn = webUrl != null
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

    Box(modifier = Modifier.fillMaxSize()) {
            SpatialView(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectSpatialTapGesture(context) { value ->
                            val hitRaw = value.targetEntity ?: return@detectSpatialTapGesture
                            val hit0 = rootOf[hitRaw] ?: hitRaw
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
                            val hit = hitE ?: return@detectSpatialTapGesture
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
                            if (hitP != null && webEntity != null && hitP === webEntity) {
                                val dxw = with(density) { converter.dpToLength(value.dragAmount.x.toDp(), LengthUnit.Meters) }
                                val dyw = with(density) { converter.dpToLength(value.dragAmount.y.toDp(), LengthUnit.Meters) }
                                val dzw = with(density) { converter.dpToLength(value.dragAmount.z.toDp(), LengthUnit.Meters) }
                                webX += dxw / webScale
                                webY -= dyw / webScale
                                webZ += dzw
                                Log.i(TAG, "抓手机面板 -> (${webX}, ${webY}, ${webZ})")
                                return@detectSpatialDragGesture
                            }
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
                                val p0 = t.position
                                t.setPosition(Vector3(p0.x + dx, p0.y - dy, p0.z + dz))
                                labelMap[entity]?.components?.get(TransformComponent::class.java)?.let { lt ->
                                    val lp = lt.position
                                    lt.setPosition(Vector3(lp.x + dx, lp.y - dy, lp.z + dz))
                                }
                                Log.i(TAG, "拎起模型：${productMap[entity]?.title}")
                            }
                            return@detectSpatialDragGesture
                            // 手腕转动 -> 模型跟着翻（增量累加，避免一捏就跳）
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
                                t.setEulerAngles(
                                    EulerAngles(
                                        eu.pitch + he.pitch - tracker.pitch,
                                        eu.yaw + he.yaw - tracker.yaw,
                                        eu.roll + he.roll - tracker.roll,
                                    ),
                                )
                            }
                            tracker.pitch = he.pitch
                            tracker.yaw = he.yaw
                            tracker.roll = he.roll
                            tracker.ts = now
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
                            val entity = rootOf[entityRawS] ?: entityRawS
                            if (!productMap.containsKey(entity)) return@detectSpatialScaleGesture
                            val t = entity.components[TransformComponent::class.java]
                                ?: return@detectSpatialScaleGesture
                            val k = value.scaleValue
                            if (k <= 0f) return@detectSpatialScaleGesture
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
                                setPosition(Vector3(0.80f, 0.62f, -1.20f))
                                setEulerAngles(EulerAngles(0f, -16f, 0f))
                            },
                        )
                        content.addEntity(cardE)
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
                        content.addEntity(popE)
                        popEntity = popE
                        val webE = Entity()
                        webE.components.set(webPanel)
                        webE.components.set(
                            TransformComponent().apply {
                                setPosition(Vector3(0f, -3.80f, -0.70f))
                            },
                        )
                        content.addEntity(webE)
                        webEntity = webE
                        Log.i(TAG, "3D 浮板就绪：信息卡 + 弹窗板")
                    }.onFailure { Log.w(TAG, "浮板挂载失败: ${it.message}") }
                    signTv = buildPod(context, content, group, shopName)

                    val saved = loadCatalog(context)
                    allRecs.clear()
                    allRecs.addAll(saved)
                    page = 0
                    Log.i(TAG, "载入 ${allRecs.size} 件商品")
                    appScope.launch {
                        if (!loadBusy) {
                            loadBusy = true
                            try {
                                buildShelf(content, allRecs.take(PAGE_SIZE).toList())
                                pageTick++
                            } finally {
                                loadBusy = false
                            }
                        }
                    }
                    // 省内存：店里不再生成「我自己」的人物模型

                    content.addEntity(
                        Entity().apply {
                            components.set(DirectionalLightComponent(Color(0xFFFFFFFF).toColor4(), 480f))
                        },
                    )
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
                    floatPageBtn("‹ 上一个", -0.52f, -1)
                    floatPageBtn("下一个 ›", 0.52f, 1)
                    Log.i(TAG, "橱窗场景就绪")
                },
            )
    }
}
