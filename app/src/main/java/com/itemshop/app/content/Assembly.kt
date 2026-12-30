package com.itemshop.app.content

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelFormat
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3
import java.io.File
import java.util.IdentityHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val ATAG = "ItemShop"
private const val ASM_ACTION = "com.itemshop.app.ASM"

/** 一件「可拼装」商品要进拼装台时带过去的清单（部件文件的绝对路径） */
class AsmReq(val title: String, val files: List<String>)

/** 位姿（位置 / 四元数 / 缩放）：父子的世界坐标都靠它算 */
class Pose(var p: Vector3, var q: Quat, var s: Vector3) {
    override fun toString() = "p=(%.3f,%.3f,%.3f) yaw=%.0f s=%.2f"
        .format(p.x, p.y, p.z, q.toEulerAngles().yaw, s.x)
}

class AsmPart(val idx: Int, val name: String, val file: File) {
    lateinit var model: Entity
    var size: Vector3 = Vector3(0.2f)
    var centerLocal: Vector3 = Vector3()   // 模型自身圆心（模型坐标系，未缩放）
    var baseScale: Float = 1f              // 装进来时缩到 0.32m 的基准缩放
    var parent: Int = -1                   // 焊在谁身上；-1 = 独立零件
    var weldOrder: Int = 0                 // 第几次焊上来的（「拆开这俩」时先拆最近焊的那件）
    // 局部位姿：位置 / 四元数 / 统一缩放（相对父节点；没有父节点时就是世界）
    var lp: Vector3 = Vector3()
    var lq: Quat = Quat.identity()
    var ls: Float = 1f
}

/** 一步操作前的整盘快照：撤销/重做就靠它整盘回滚 */
private class AsmSnap(
    val parent: IntArray,
    val lp: Array<Vector3>,
    val lq: Array<Quat>,
    val ls: FloatArray,
    val order: IntArray,
    val sel: Int,
)

/**
 * 拼装台的核心（跑在店铺同一个场景里，不另开 SpatialView）：
 *  1) 每件部件外面套一个空父节点，父节点原点 = 部件自己的圆心 → 转就是原地转；
 *  2) 「固定」= 把选中的这件焊到最近的那一件（存成父子关系），之后整组一起动、一起翻；
 *  3) 「拆开」= 断开父子关系，它重新变成独立零件；
 *  4) 位置/角度全记在父节点上，存成一段 JSON，下次进来按原样还原。
 */
class Assembler {
    val parts = mutableListOf<AsmPart>()
    val modelToPart = IdentityHashMap<Entity, Int>()
    var sel by mutableStateOf(0)
    private var content: SpatialViewContent? = null
    private var ctx: Context? = null
    // 这套零件是哪件商品（存进度时的文件名用它），拆装一半退出再进来能接着拼
    private var curTitle: String = ""

    // ---------- 撤销 / 重做 ----------
    // 每次「会改姿势的操作」之前先整盘拍一张快照，撤销就把整盘按快照摆回去。
    // 拖动手势是连续事件，靠 gapMs 归并：一次连续拖只记一步。
    private val undoStack = ArrayDeque<AsmSnap>()
    private val redoStack = ArrayDeque<AsmSnap>()
    private var lastRecTag = ""
    private var lastRecAt = 0L
    private var weldSeq = 0
    private val UNDO_MAX = 60

    private fun snapNow() = AsmSnap(
        IntArray(parts.size) { parts[it].parent },
        Array(parts.size) { Vector3(parts[it].lp) },
        Array(parts.size) { Quat(parts[it].lq) },
        FloatArray(parts.size) { parts[it].ls },
        IntArray(parts.size) { parts[it].weldOrder },
        sel,
    )

    /** 记一步（在真正改数据之前调）。gapMs>0 时，同一 tag 的连续事件只记第一步。 */
    private fun record(tag: String = "", gapMs: Long = 0L) {
        if (parts.isEmpty()) return
        val now = android.os.SystemClock.uptimeMillis()
        if (gapMs > 0L && tag == lastRecTag && now - lastRecAt < gapMs) {
            lastRecAt = now
            return
        }
        undoStack.addLast(snapNow())
        while (undoStack.size > UNDO_MAX) undoStack.removeFirst()
        redoStack.clear()
        lastRecTag = tag
        lastRecAt = now
    }

    private fun applySnap(s: AsmSnap) {
        if (s.parent.size != parts.size) return
        parts.forEachIndexed { i, p ->
            p.parent = s.parent[i]
            p.lp = Vector3(s.lp[i])
            p.lq = Quat(s.lq[i])
            p.ls = s.ls[i]
            p.weldOrder = s.order[i]
        }
        sel = s.sel.coerceIn(0, parts.size - 1)
        refreshAll()
    }

    fun undo(): String {
        if (undoStack.isEmpty()) return "没有可撤销的步骤了"
        redoStack.addLast(snapNow())
        applySnap(undoStack.removeLast())
        val left = undoStack.size
        Log.i(ATAG, "撤销一步，还能撤 $left 步，可重做 ${redoStack.size} 步")
        return "已撤销一步（还可撤 $left 步）"
    }

    fun redo(): String {
        if (redoStack.isEmpty()) return "没有可重做的步骤"
        undoStack.addLast(snapNow())
        applySnap(redoStack.removeLast())
        Log.i(ATAG, "重做一步，可撤 ${undoStack.size} 步")
        return "已重做一步（还可重做 ${redoStack.size} 步）"
    }

    private fun clearHistory() {
        undoStack.clear()
        redoStack.clear()
        lastRecTag = ""
        lastRecAt = 0L
        weldSeq = 0
    }

    fun isOpen() = parts.isNotEmpty()

    // ---------- 加载 ----------

    private suspend fun loadModel(c: Context, f: File): Entity {
        val name = f.name.lowercase()
        if (name.endsWith(".vrm")) {
            val dir = File(c.cacheDir, "vrm").apply { mkdirs() }
            val out = File(dir, f.nameWithoutExtension + ".glb")
            runCatching { if (!out.isFile || out.length() != f.length()) f.copyTo(out, overwrite = true) }
            return Entity.loadSuspend(if (out.isFile) out else f)
        }
        val fmt = when {
            name.endsWith(".glb") || name.endsWith(".usdz") -> null
            name.endsWith(".gltf") -> ModelFormat.GLTF
            name.endsWith(".obj") -> ModelFormat.OBJ
            name.endsWith(".fbx") -> ModelFormat.FBX
            name.endsWith(".stl") -> ModelFormat.STL
            else -> null
        }
        if (fmt == null) return Entity.loadSuspend(f)
        return f.inputStream().use { Entity.loadSuspend(it, fmt) }
    }

    suspend fun loadAll(c: SpatialViewContent, context: Context, files: List<File>) {
        content = c
        ctx = context
        parts.clear()
        modelToPart.clear()
        clearHistory()
        files.take(12).forEachIndexed { i, f ->
            runCatching {
                val model = loadModel(context, f)
                if (model.components[TransformComponent::class.java] == null) {
                    model.components.set(TransformComponent())
                }
                val bb = model.getVisualBounds(model, true, true)
                val dim = maxOf(bb.size.x, bb.size.y, bb.size.z).coerceAtLeast(0.0001f)
                val s = 0.32f / dim                    // 先缩到 0.32m 左右，摆开看
                val center = bb.center
                c.addEntity(model)
                asmHitbox(model, Vector3(bb.size.x * s, bb.size.y * s, bb.size.z * s))
                val part = AsmPart(i, f.nameWithoutExtension, f)
                part.model = model
                part.centerLocal = Vector3(center)
                part.baseScale = s
                part.size = Vector3(bb.size.x * s, bb.size.y * s, bb.size.z * s)
                parts.add(part)
                modelToPart[model] = parts.size - 1
                Log.i(ATAG, "拼装件 ${i + 1} 装入 ${f.name} 尺寸=${part.size.x}x${part.size.y}x${part.size.z} 缩放=$s")
            }.onFailure { Log.w(ATAG, "拼装件装入失败 ${f.name}: ${it.message}") }
        }
        spread(recordStep = false)
        Log.i(ATAG, "拼装台就绪：${parts.size} 件")
    }

    /** 关掉拼装台：先把现在拼到哪一步存下来，再把部件全撤掉（下次打开自动接着拼） */
    fun close() {
        val c = content
        if (parts.isNotEmpty()) {
            val t = curTitle.ifBlank { AssemblyBus.req?.title ?: "" }
            runCatching { savePose(t) }
            Log.i(ATAG, "拼装台关闭前自动存了进度：$t")
        }
        parts.forEach { p ->
            if (c != null) runCatching { c.removeEntity(p.model) }
        }
        parts.clear()
        modelToPart.clear()
        sel = 0
        Log.i(ATAG, "拼装台已关闭")
    }

    // ---------- 父子变换 ----------

    private fun localOf(i: Int): Pose {
        val p = parts[i]
        return Pose(Vector3(p.lp), Quat(p.lq), Vector3(p.ls, p.ls, p.ls))
    }

    private fun writeLocal(i: Int, pose: Pose) {
        val p = parts[i]
        p.lp = Vector3(pose.p)
        p.lq = Quat(pose.q)
        p.ls = pose.s.x
        applyOne(i)
    }

    /** 把算出来的世界位姿落到这一件的模型实体上：让它的「圆心」正好在 world 点 */
    private fun applyOne(i: Int) {
        val p = parts[i]
        val w = worldOf(i)
        val s = p.baseScale * w.s.x
        runCatching {
            p.model.components[TransformComponent::class.java]?.apply {
                scaleVector = Vector3(s, s, s)
                setQuaternion(w.q)
                setPosition(w.p - w.q.rotateVector(p.centerLocal.times(s)))
            }
        }.onFailure { Log.w(ATAG, "摆放失败 ${p.name}: ${it.message}") }
    }

    /** 全量重算（父子都按最新数据落地） */
    fun refreshAll() {
        parts.indices.forEach { applyOne(it) }
    }

    /** 世界位姿：沿父子链一路乘下来 */
    fun worldOf(i: Int): Pose {
        val me = localOf(i)
        val pai = parts[i].parent
        if (pai < 0 || pai >= parts.size) return me
        val wp = worldOf(pai)
        return Pose(
            wp.p.plus(wp.q.rotateVector(me.p.times(wp.s))),
            wp.q.times(me.q).normalize(),
            wp.s.times(me.s),
        )
    }

    fun rootOf(i: Int): Int {
        var k = i
        var guard = 0
        while (parts[k].parent >= 0 && guard++ < 32) k = parts[k].parent
        return k
    }

    private fun isAncestor(a: Int, b: Int): Boolean {
        var k = b
        var guard = 0
        while (k >= 0 && guard++ < 32) {
            if (k == a) return true
            k = parts[k].parent
        }
        return false
    }

    // ---------- 摆位 / 复位 ----------

    fun spread(recordStep: Boolean = true) {
        val n = parts.size
        if (n == 0) return
        if (recordStep && parts.isNotEmpty()) record("spread")
        // 整组摆在她正前方 1 米、眼高略下；右边留出信息面板的位置
        val cx = -0.24f
        val cy = 1.20f
        val cz = -1.02f
        parts.forEach { it.parent = -1 }
        if (n == 7) {
            // 七件套（头/躯干/胯/两臂/两腿）：同样按人体展开图摆，胯插在躯干和两腿之间
            val spot = listOf(
                0.00f to 0.44f,    // 头
                0.00f to 0.15f,    // 躯干
                0.00f to -0.13f,   // 胯 / 屁股
                -0.40f to 0.15f,   // 左臂
                0.40f to 0.15f,    // 右臂
                -0.19f to -0.42f,  // 左腿
                0.19f to -0.42f,   // 右腿
            )
            parts.forEachIndexed { i, _ ->
                val (dx, dy) = spot[i]
                writeLocal(i, Pose(Vector3(cx + dx, cy + dy, cz), Quat.identity(), Vector3(1f, 1f, 1f)))
            }
            Log.i(ATAG, "零件摊开：7 件（头/躯干/胯/两臂/两腿 展开图）")
            return
        }
        if (n == 6) {
            // 六件套按「人体展开图」摆：头在上、躯干居中、左右臂在两侧、左右腿在下方
            // 以前是一排 0.19 米间距硬挤，六件互相插进对方身体里，看着像一坨，根本认不出胳膊腿
            val spot = listOf(
                0.00f to 0.36f,    // 头
                0.00f to 0.00f,    // 躯干
                -0.36f to 0.14f,   // 左臂
                0.36f to 0.14f,    // 右臂
                -0.17f to -0.36f,  // 左腿
                0.17f to -0.36f,   // 右腿
            )
            parts.forEachIndexed { i, _ ->
                val (dx, dy) = spot[i]
                writeLocal(i, Pose(Vector3(cx + dx, cy + dy, cz), Quat.identity(), Vector3(1f, 1f, 1f)))
            }
            Log.i(ATAG, "零件摊开：6 件（头/躯干/两臂/两腿 展开图）")
            return
        }
        // 其它件数：一排摊开，间距按件数自适应，别挤在一起
        val gap = maxOf(0.34f, 1.30f / n)
        parts.forEachIndexed { i, _ ->
            val x = cx + (i - (n - 1) / 2f) * gap
            writeLocal(i, Pose(Vector3(x, cy, cz), Quat.identity(), Vector3(1f, 1f, 1f)))
        }
        Log.i(ATAG, "零件摊开：$n 件 间距=$gap")
    }

    // ---------- 焊接 / 拆开 ----------

    fun weld(): String {
        if (parts.size < 2) return "只有一件，没得拼"
        val i = sel.coerceIn(0, parts.size - 1)
        val mine = worldOf(i).p
        var best = -1
        var bestD = Float.MAX_VALUE
        parts.indices.forEach { j ->
            if (j == i) return@forEach
            if (isAncestor(j, i)) return@forEach      // 不能焊到自己的子孙上（会成环）
            if (isAncestor(i, j)) return@forEach      // 已经焊在自己身上了
            val d = (worldOf(j).p - mine).length()
            if (d < bestD) { bestD = d; best = j }
        }
        if (best < 0) return "没有可焊的另一件"
        record("weld")
        val childW = worldOf(i)
        val parentW = worldOf(best)
        val inv = parentW.q.conjugate()
        val lp = inv.rotateVector(childW.p - parentW.p).div(parentW.s)
        val lq = inv.times(childW.q).normalize()
        val ls = childW.s.div(parentW.s)
        parts[i].parent = best
        parts[i].weldOrder = ++weldSeq
        writeLocal(i, Pose(lp, lq, ls))
        refreshAll()
        val msg = "「${parts[i].name}」固定到「${parts[best].name}」"
        Log.i(ATAG, "固定：$msg 间距=%.3f".format(bestD))
        return msg
    }

    /**
     * 只拆这一件/这一对：
     *  ① 选中的这件焊在别人身上 → 断它和父件这条连接，别的焊接一概不动；
     *  ② 选中的这件是被焊的「主体」→ 把它身上最近焊上来的那一件拆下来。
     * 以前只有「全部摊开」，拼错一个就得从头再来，这里只动这一对。
     */
    fun unweld(): String {
        if (parts.isEmpty()) return "还没装东西"
        val i = sel.coerceIn(0, parts.size - 1)
        if (parts[i].parent >= 0) {
            record("unweld")
            val w = worldOf(i)
            val pn = parts[parts[i].parent].name
            parts[i].parent = -1
            parts[i].weldOrder = 0
            writeLocal(i, w)
            refreshAll()
            Log.i(ATAG, "拆开：${parts[i].name} 从 $pn 上拆下来 -> 独立零件 $w")
            return "「${parts[i].name}」已从「$pn」上拆开"
        }
        var child = -1
        var ord = -1
        parts.indices.forEach { j ->
            if (parts[j].parent == i && parts[j].weldOrder > ord) {
                ord = parts[j].weldOrder
                child = j
            }
        }
        if (child < 0) return "「${parts[i].name}」上没焊着别的件"
        record("unweld")
        val w = worldOf(child)
        parts[child].parent = -1
        parts[child].weldOrder = 0
        writeLocal(child, w)
        refreshAll()
        Log.i(ATAG, "拆开：${parts[child].name} 从 ${parts[i].name} 上拆下来 -> 独立零件 $w")
        return "「${parts[child].name}」已从「${parts[i].name}」上拆开"
    }

    // ---------- 移动 / 旋转 / 缩放（作用在整组上） ----------

    fun moveBy(dx: Float, dy: Float, dz: Float) {
        if (parts.isEmpty()) return
        // 手拖是连续事件：700ms 内的同一串拖动只记一步，撤销一次退回整段拖动之前
        record("drag", 700L)
        val r = rootOf(sel.coerceIn(0, parts.size - 1))
        val l = localOf(r)
        writeLocal(r, Pose(l.p.plus(Vector3(dx, dy, dz)), l.q, l.s))
        refreshAll()
    }

    /** 整组绕自己的中心转（不绕脚底、不绕外面某个点） */
    fun rotateGroup(axis: Vector3, deg: Float) {
        if (parts.isEmpty()) return
        record("rot")
        val r = rootOf(sel.coerceIn(0, parts.size - 1))
        val c = groupCenter(r)
        val spin = Quat(axis.normalize(), Math.toRadians(deg.toDouble()).toFloat())
        val l = localOf(r)
        val d = l.p - c
        writeLocal(r, Pose(c.plus(spin.rotateVector(d)), l.q.times(spin).normalize(), l.s))
        refreshAll()
        Log.i(ATAG, "整组旋转 deg=$deg 中心=(%.2f,%.2f,%.2f)".format(c.x, c.y, c.z))
    }

    fun scaleGroup(k: Float) {
        if (parts.isEmpty()) return
        record("scaleg")
        val r = rootOf(sel.coerceIn(0, parts.size - 1))
        val l = localOf(r)
        val s = (l.s.x * k).coerceIn(0.15f, 3.0f)
        val c = groupCenter(r)
        val d = l.p - c
        writeLocal(r, Pose(c.plus(d.times(k)), l.q, Vector3(s, s, s)))
        refreshAll()
        Log.i(ATAG, "整组缩放 -> $s")
    }

    /** 单件缩放（双手捏住这一件朝两边拉/收）：绕它自己的中心缩放，不影响别的件 */
    fun scalePart(k: Float) {
        if (parts.isEmpty()) return
        if (k <= 0.0001f) return
        val i = sel.coerceIn(0, parts.size - 1)
        // 已经焊成一体的（这件身上焊着别的件，或它自己焊在别人身上）：整组一起缩，
        // 不然只有被捏的那一件变大，焊在一起的另一件还是原尺寸，接缝就裂开了
        val r = rootOf(i)
        val welded = parts.indices.any { rootOf(it) == r && it != r }
        if (welded) {
            scaleGroup(k)
            Log.i(ATAG, "捏合缩放在焊好的整组上「${parts[i].name}」k=$k")
            return
        }
        // 捏合也是连续事件，600ms 内的同一串捏合只记一步
        record("pinch", 600L)
        val l = localOf(i)
        val s = (l.s.x * k).coerceIn(0.20f, 4.0f)
        writeLocal(i, Pose(l.p, l.q, Vector3(s, s, s)))
        Log.i(ATAG, "单件缩放「${parts[i].name}」k=$k -> $s")
    }

    private fun groupCenter(root: Int): Vector3 {
        var minX = Float.MAX_VALUE; var minY = Float.MAX_VALUE; var minZ = Float.MAX_VALUE
        var maxX = -Float.MAX_VALUE; var maxY = -Float.MAX_VALUE; var maxZ = -Float.MAX_VALUE
        var any = false
        parts.indices.forEach { i ->
            if (rootOf(i) != root) return@forEach
            val w = worldOf(i)
            val h = parts[i].size.y * 0.5f * w.s.y
            val rx = parts[i].size.x * 0.5f * w.s.x
            val rz = parts[i].size.z * 0.5f * w.s.z
            minX = minOf(minX, w.p.x - rx); maxX = maxOf(maxX, w.p.x + rx)
            minY = minOf(minY, w.p.y - h); maxY = maxOf(maxY, w.p.y + h)
            minZ = minOf(minZ, w.p.z - rz); maxZ = maxOf(maxZ, w.p.z + rz)
            any = true
        }
        if (!any) return Vector3(0f, 0.52f, -0.95f)
        return Vector3((minX + maxX) / 2f, (minY + maxY) / 2f, (minZ + maxZ) / 2f)
    }

    // ---------- 存盘 / 读回 ----------

    private fun poseFile(title: String): File? {
        val c = ctx ?: return null
        val dir = File(c.getExternalFilesDir(null), "shop").apply { mkdirs() }
        val key = title.ifBlank { "assembly" }.replace(Regex("[^\\w\\u4e00-\\u9fa5]"), "_")
        return File(dir, "pose_$key.json")
    }

    fun savePose(title: String): String {
        val f = poseFile(title) ?: return "还没准备好"
        curTitle = title
        runCatching {
            val arr = org.json.JSONArray()
            parts.forEach { p ->
                val l = localOf(p.idx)
                arr.put(
                    org.json.JSONObject().apply {
                        put("name", p.name)
                        put("parent", p.parent)
                        put("px", l.p.x.toDouble()); put("py", l.p.y.toDouble()); put("pz", l.p.z.toDouble())
                        put("qx", l.q.x.toDouble()); put("qy", l.q.y.toDouble())
                        put("qz", l.q.z.toDouble()); put("qw", l.q.w.toDouble())
                        put("sx", l.s.x.toDouble()); put("sy", l.s.y.toDouble()); put("sz", l.s.z.toDouble())
                    },
                )
            }
            f.writeText(arr.toString())
            Log.i(ATAG, "拼装姿势已存 ${f.name}（${parts.size} 件）")
        }.onFailure { return "存盘失败：${it.message}" }
        return "已存到这台头显（${parts.size} 件）"
    }

    fun loadPose(title: String) {
        curTitle = title
        val f = poseFile(title) ?: return
        if (!f.isFile) return
        runCatching {
            val arr = org.json.JSONArray(f.readText())
            for (k in 0 until arr.length()) {
                val o = arr.getJSONObject(k)
                val i = parts.indexOfFirst { it.name == o.optString("name") }
                if (i < 0) continue
                parts[i].parent = o.optInt("parent", -1)
                writeLocal(
                    i,
                    Pose(
                        Vector3(o.optDouble("px").toFloat(), o.optDouble("py").toFloat(), o.optDouble("pz").toFloat()),
                        Quat(
                            o.optDouble("qx").toFloat(), o.optDouble("qy").toFloat(),
                            o.optDouble("qz").toFloat(), o.optDouble("qw", 1.0).toFloat(),
                        ).normalize(),
                        Vector3(
                            o.optDouble("sx", 1.0).toFloat(),
                            o.optDouble("sy", 1.0).toFloat(),
                            o.optDouble("sz", 1.0).toFloat(),
                        ),
                    ),
                )
            }
            refreshAll()
            Log.i(ATAG, "拼装姿势已读回 ${f.name}")
        }.onFailure { Log.w(ATAG, "读姿势失败: ${it.message}") }
    }

    fun dump() {
        parts.forEachIndexed { i, p -> Log.i(ATAG, "件${i + 1} ${p.name} 父=${p.parent} 世界 ${worldOf(i)}") }
    }

    // ---------- 遥控接口（模拟器/头显都能用 adb 广播验动作，不用手点） ----------

    fun attachDebug(context: Context, scope: CoroutineScope, onOpen: () -> Unit): BroadcastReceiver {
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context?, i: Intent?) {
                val cmd = i?.getStringExtra("cmd") ?: return
                Log.i(ATAG, "拼装台遥控：$cmd")
                when (cmd) {
                    "open" -> onOpen()
                    "dump" -> dump()
                    "select" -> sel = i.getIntExtra("idx", 0).coerceIn(0, (parts.size - 1).coerceAtLeast(0))
                    "move" -> moveBy(i.getFloatExtra("dx", 0f), i.getFloatExtra("dy", 0f), i.getFloatExtra("dz", 0f))
                    "weld" -> Log.i(ATAG, "遥控固定 -> ${weld()}")
                    "unweld" -> Log.i(ATAG, "遥控拆开 -> ${unweld()}")
                    "rot" -> rotateGroup(
                        Vector3(i.getFloatExtra("ax", 0f), i.getFloatExtra("ay", 1f), i.getFloatExtra("az", 0f)),
                        i.getFloatExtra("deg", 90f),
                    )
                    "scale" -> scaleGroup(i.getFloatExtra("k", 1.15f))
                    "pscale" -> scalePart(i.getFloatExtra("k", 1.15f))
                    "undo" -> Log.i(ATAG, "遥控撤销 -> ${undo()}")
                    "redo" -> Log.i(ATAG, "遥控重做 -> ${redo()}")
                    "save" -> savePose(AssemblyBus.req?.title ?: "")
                    "close" -> close()
                    "selftest" -> scope.launch {
                        delay(2500)
                        Log.i(ATAG, "自检开始：件数=${parts.size}")
                        dump()
                        if (parts.size >= 2) {
                            sel = 1
                            moveBy(0.05f, 0f, 0f); delay(150); dump()
                            val w = weld(); Log.i(ATAG, "自检 固定 -> $w"); delay(150); dump()
                            moveBy(0f, 0.10f, 0f); delay(150); dump()
                            rotateGroup(Vector3(0f, 1f, 0f), 90f); delay(150); dump()
                            rotateGroup(Vector3(1f, 0f, 0f), 90f); delay(150); dump()
                        }
                        Log.i(ATAG, "自检完成")
                    }
                }
            }
        }
        val f = IntentFilter(ASM_ACTION)
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(r, f, Context.RECEIVER_EXPORTED)
            else context.registerReceiver(r, f)
            Log.i(ATAG, "遥控通道已挂上：$ASM_ACTION")
        }.onFailure { Log.w(ATAG, "遥控通道注册失败: ${it.message}") }
        return r
    }
}

private fun asmHitbox(e: Entity, size: Vector3) {
    val h = Vector3(
        (size.x * 0.9f).coerceAtLeast(0.06f),
        (size.y * 0.9f).coerceAtLeast(0.06f),
        (size.z * 0.9f).coerceAtLeast(0.06f),
    )
    e.components.set(
        CollisionComponent(
            collisionShape = listOf(ShapeResource.createBox(Vector3(h.x * 2, h.y * 2, h.z * 2))),
            physicsMaterial = PhysicsMaterialResource(),
        ),
    )
    e.components.set(InteractableComponent())
}

/** 拼装台的开关与数据：店铺里点「拼装台」填上，主场景据此在同一条 SpatialView 里换内容 */
object AssemblyBus {
    var req by mutableStateOf<AsmReq?>(null)
    var open by mutableStateOf(false)
}

/**
 * 调试验证入口：files/shop/asm_debug.json 里写 {"title":"...","parts":["/abs/a.glb","/abs/b.glb"]}
 * 启动时存在就直接进拼装台（模拟器没有空间射线，按钮点不到，靠这个 + adb 广播验拼装逻辑）
 */
fun autoAsmRequest(ctx: Context): AsmReq? = runCatching {
    val f = File(File(ctx.getExternalFilesDir(null), "shop"), "asm_debug.json")
    if (!f.isFile) return null
    val o = org.json.JSONObject(f.readText())
    val arr = o.optJSONArray("parts") ?: return null
    val parts = (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
    if (parts.isEmpty()) return null
    Log.i(ATAG, "调试入口：直接进拼装台 ${parts.size} 件")
    AsmReq(o.optString("title", "拼装台"), parts)
}.getOrNull()

/** 调试用：files/shop/asm_selftest.json 存在就跑一遍撤销/重做/拆开的自检（看日志，不用手点） */
fun asmSelfTestWanted(ctx: Context): Boolean = runCatching {
    File(File(ctx.getExternalFilesDir(null), "shop"), "asm_selftest.json").isFile
}.getOrDefault(false)

/**
 * 拼装台自检：移动一步 → 撤销 → 重做 → 固定 → 撤销固定 → 再固定 → 只拆这一对，
 * 每一步都打日志，靠日志判断撤销栈/拆开有没有按预期工作。
 */
suspend fun Assembler.selfTestUndoRedo() {
    kotlinx.coroutines.delay(1500)
    if (parts.size < 3) {
        Log.w(ATAG, "自检跳过：件数不足 ${parts.size}")
        return
    }
    Log.i(ATAG, "== 自检开始 ==")
    sel = 1
    Log.i(ATAG, "自检 1) 选中 2 号「${parts[1].name}」")
    val w0 = worldOf(1)
    moveBy(0.20f, 0f, 0f)
    kotlinx.coroutines.delay(200)
    Log.i(ATAG, "自检 2) 挪了 +0.20 → ${worldOf(1)}")
    Log.i(ATAG, "自检 3) 撤销 -> ${undo()}；现在 ${worldOf(1)}（应回到 $w0）")
    kotlinx.coroutines.delay(200)
    Log.i(ATAG, "自检 4) 重做 -> ${redo()}；现在 ${worldOf(1)}（应再挪出去）")
    kotlinx.coroutines.delay(200)
    sel = 2
    Log.i(ATAG, "自检 5) 把 3 号「${parts[2].name}」固定 -> ${weld()}")
    kotlinx.coroutines.delay(200)
    Log.i(ATAG, "自检 6) 父链：3 号父=${parts[2].parent}（应为 1 或其它已焊的件）")
    Log.i(ATAG, "自检 7) 撤销固定 -> ${undo()}；3 号父=${parts[2].parent}（应为 -1）")
    kotlinx.coroutines.delay(200)
    Log.i(ATAG, "自检 8) 重做固定 -> ${redo()}；3 号父=${parts[2].parent}")
    kotlinx.coroutines.delay(200)
    Log.i(ATAG, "自检 9) 只拆这一对 -> ${unweld()}；3 号父=${parts[2].parent}（应为 -1）")
    kotlinx.coroutines.delay(200)
    Log.i(ATAG, "自检 10) 站在主体那边拆一次：选中父件后拆")
    sel = if (parts[2].parent >= 0) parts[2].parent else 1
    Log.i(ATAG, "自检 11) 选中 ${sel + 1} 号「${parts[sel].name}」拆 -> ${unweld()}")
    Log.i(ATAG, "== 自检结束 ==")
    dump()
}
