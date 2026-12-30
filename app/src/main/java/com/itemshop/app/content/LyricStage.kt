package com.itemshop.app.content

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaPlayer
import android.util.Base64
import android.util.Log
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.event.AnimationEvents
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.lifecycle.Cancellable
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Vector3
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 头显里的「立体歌词舞台」：脚下一圈彩色波纹 + 悬浮 3D 逐字字幕（唱到哪字亮到哪字）
 * + 下方一条横向音高条（音准星那套 MIDI 音高，跟着每个字往上跑）。
 * 歌词用 .wlrc（A2 增强 LRC），音高用 .pitch.json，频谱用 .wave.json（没有就纯正弦跳动）。
 */
private const val LTAG = "LyricStage"

// ---------------- 数据 ----------------

class LyricChar(val c: String, val s: Float, val e: Float)

class LyricLine(val text: String, val start: Float, val end: Float, val chars: List<LyricChar>)

class PitchTrack(val fps: Float, val off: Float, val midi: FloatArray) {
    /** 某一时刻的音高（MIDI 号）；-1 表示没声音 */
    fun at(t: Float): Float {
        val i = ((t - off) * fps).roundToInt()
        if (i < 0 || i >= midi.size) return -1f
        return midi[i]
    }
}

class SpecWave(val fps: Float, val nb: Int, val dur: Float, val data: ByteArray) {
    fun bin(t: Float, i: Int): Float {
        if (data.isEmpty() || nb <= 0) return 0f
        val f = (t * fps).toInt().coerceIn(0, data.size / nb - 1)
        val v = data[f * nb + i.coerceIn(0, nb - 1)].toInt() and 0xFF
        return v / 255f
    }
}

/** 全局「停歌」钩子：退到后台 / 关掉店铺时统一把播放器放掉，别留着声音继续唱 */
object LyricRuntime {
    var onStop: (() -> Unit)? = null
    fun stopAll() {
        runCatching { onStop?.invoke() }
    }
}

object LyricLoader {
    private val LINE = Regex("""^\[(\d+):(\d+(?:\.\d+)?)\](.*)$""")
    private val CHAR = Regex("""<(\d+):(\d+(?:\.\d+)?)>([^<]*)""")

    /** A2 增强 LRC：一行 [行起点]<字起点>字<字起点>字… */
    fun loadWlrc(f: File): List<LyricLine> {
        if (!f.isFile) return emptyList()
        val raw = runCatching { f.readText() }.getOrNull() ?: return emptyList()
        data class Row(val start: Float, val text: String, val starts: List<Float>)
        val rows = ArrayList<Row>()
        for (ln in raw.split('\n')) {
            val m = LINE.find(ln.trim()) ?: continue
            val t = m.groupValues[1].toFloat() * 60f + m.groupValues[2].toFloat()
            val body = m.groupValues[3]
            val starts = ArrayList<Float>()
            var plain = ""
            for (cm in CHAR.findAll(body)) {
                starts.add(cm.groupValues[1].toFloat() * 60f + cm.groupValues[2].toFloat())
                plain += cm.groupValues[3]
            }
            if (plain.isBlank()) continue
            if (starts.isEmpty()) starts.add(t)
            rows.add(Row(t, plain.trim(), starts))
        }
        val out = ArrayList<LyricLine>()
        for ((i, r) in rows.withIndex()) {
            val chars = ArrayList<LyricChar>()
            for ((k, ch) in r.text.withIndex()) {
                val s = r.starts.getOrElse(k) { r.starts.last() }
                val e = when {
                    k + 1 < r.text.length && k + 1 < r.starts.size -> r.starts[k + 1]
                    i + 1 < rows.size -> rows[i + 1].start
                    else -> s + 0.45f
                }
                chars.add(LyricChar(ch.toString(), s, max(e, s + 0.05f)))
            }
            val end = chars.last().e
            out.add(LyricLine(r.text, r.start, end, chars))
        }
        Log.i(LTAG, "wlrc ${out.size} 行 / ${out.sumOf { it.chars.size }} 字")
        return out
    }

    fun loadPitch(f: File): PitchTrack? {
        if (!f.isFile) return null
        return runCatching {
            val o = JSONObject(f.readText())
            val arr = o.optJSONArray("frames") ?: return null
            val m = FloatArray(arr.length()) { arr.optDouble(it, -1.0).toFloat() }
            PitchTrack(o.optDouble("fps", 62.0).toFloat(), o.optDouble("off", 0.0).toFloat(), m)
        }.getOrNull()
    }

    fun loadWave(f: File): SpecWave? {
        if (!f.isFile) return null
        return runCatching {
            val o = JSONObject(f.readText())
            val b64 = o.optString("b64")
            if (b64.isBlank()) return null
            SpecWave(
                o.optDouble("fps", 20.0).toFloat(),
                o.optInt("nb", 48),
                o.optDouble("dur", 0.0).toFloat(),
                Base64.decode(b64, Base64.DEFAULT),
            )
        }.getOrNull()
    }
}

// ---------------- 字幕视图 ----------------

/** 悬浮字幕：当前句整句显示，唱到哪个字哪个字亮（左→右擦亮），上下各留一句淡字 */
class LyricSubtitleView(ctx: Context) : View(ctx) {
    var lines: List<LyricLine> = emptyList()
    var idx: Int = -1
    var t: Float = 0f
    private val pMain = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        textSize = 168f
    }
    private val pDim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.LEFT
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        textSize = 76f
        color = Color.argb(150, 210, 226, 255)
    }
    private val pDone = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(90, 214, 255) }
    private val pSing = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 255, 255) }
    private val pWait = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(205, 232, 240, 255) }
    private val pGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(90, 110, 190, 255) }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val cy = h * 0.5f
        // 上下各一句淡字
        if (idx - 1 in lines.indices) {
            val s = lines[idx - 1].text
            canvas.drawText(s, (w - pDim.measureText(s)) / 2f, cy - 150f, pDim)
        }
        if (idx + 1 in lines.indices) {
            val s = lines[idx + 1].text
            canvas.drawText(s, (w - pDim.measureText(s)) / 2f, cy + 170f, pDim)
        }
        if (idx !in lines.indices) return
        val ln = lines[idx]
        // 整句总宽，居中排
        val widths = ln.chars.map { pMain.measureText(it.c) }
        var total = 0f
        for (x in widths) total += x
        var x = (w - total) / 2f
        val baseY = cy + pMain.textSize * 0.34f
        for ((k, ch) in ln.chars.withIndex()) {
            val cw = widths[k]
            // 底：未唱字
            canvas.drawText(ch.c, x, baseY, pWait)
            val prog = when {
                t >= ch.e -> 1f
                t <= ch.s -> 0f
                else -> (t - ch.s) / max(0.02f, ch.e - ch.s)
            }
            if (prog > 0f) {
                canvas.save()
                canvas.clipRect(x - 2f, 0f, x + cw * prog + 2f, h)
                // 唱过的字：青蓝；正在唱的那个字：白亮
                canvas.drawText(ch.c, x, baseY, if (t < ch.e) pSing else pDone)
                canvas.restore()
            }
            if (t >= ch.s - 0.02f && t < ch.e) {
                // 正在唱：字下面一条发光短线
                canvas.drawRoundRect(
                    RectF(x + cw * 0.12f, baseY + 20f, x + cw * 0.88f, baseY + 32f),
                    4f, 4f, pGlow,
                )
            }
            x += cw
        }
        // 整句进度细线
        if (ln.end > ln.start) {
            val k = ((t - ln.start) / (ln.end - ln.start)).coerceIn(0f, 1f)
            val y = h - 14f
            canvas.drawRoundRect(RectF(w * 0.12f, y, w * 0.88f, y + 5f), 3f, 3f, pGlow)
            canvas.drawRoundRect(RectF(w * 0.12f, y, w * 0.12f + w * 0.76f * k, y + 5f), 3f, 3f, pDone)
        }
    }
}

// ---------------- 音高条视图 ----------------

private val SOLFA = arrayOf("哆", "哆#", "瑞", "瑞#", "咪", "发", "发#", "嗦", "嗦#", "啦", "啦#", "西")

/** 横向音高条：中间是播放头，左右各显示几秒；音高块按 MIDI 高度摆，越高越靠上 */
class PitchBarView(ctx: Context) : View(ctx) {
    var track: PitchTrack? = null
    var lines: List<LyricLine> = emptyList()
    var t: Float = 0f
    private val pGrid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(45, 150, 190, 255)
        strokeWidth = 2f
    }
    private val pNote = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(255, 176, 72) }
    private val pNoteHi = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(120, 240, 255) }
    private val pText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(200, 214, 230, 255)
        textSize = 46f
        textAlign = Paint.Align.LEFT
    }
    private val pHead = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(230, 255, 255, 255) }
    private val pChar = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(160, 200, 220, 255)
        textSize = 56f
        textAlign = Paint.Align.CENTER
    }

    override fun onDraw(canvas: Canvas) {
        val w = width.toFloat()
        val h = height.toFloat()
        val span = 6.0f // 一共看 6 秒
        val top = 34f
        val bot = h - 78f
        val tr = track ?: return
        // 半音网格
        val loM = 55
        val hiM = 79
        for (m in loM..hiM) {
            val y = bot - (bot - top) * ((m - loM).toFloat() / (hiM - loM))
            val isC = m % 12 == 0
            pGrid.alpha = if (isC) 70 else 32
            canvas.drawLine(0f, y, w, y, pGrid)
            if (isC) canvas.drawText("C${m / 12 - 1}", 6f, y - 4f, pText)
        }
        // 每帧一个点，画成小方柱，越高越亮
        val x0 = t - span / 2f
        val stepPx = w / (span * tr.fps)
        val n0 = max(0, ((x0 - tr.off) * tr.fps).toInt())
        val n1 = min(tr.midi.size - 1, ((t + span / 2f - tr.off) * tr.fps).toInt())
        val bw = max(2.5f, stepPx * 1.4f)
        for (i in n0..n1) {
            val m = tr.midi[i]
            if (m < 0f) continue
            val tt = i / tr.fps + tr.off
            val x = w / 2f + (tt - t) / span * w
            val y = bot - (bot - top) * ((m - loM).toFloat() / (hiM - loM))
            val near = abs(tt - t) < 0.35f
            canvas.drawRoundRect(RectF(x - bw / 2f, y - 13f, x + bw / 2f, y + 13f), 3f, 3f, if (near) pNoteHi else pNote)
        }
        // 播放头
        canvas.drawRoundRect(RectF(w / 2f - 1.5f, top - 8f, w / 2f + 1.5f, bot + 8f), 2f, 2f, pHead)
        // 底部：每个字的起点刻一道 + 字
        for (ln in lines) {
            for (c in ln.chars) {
                if (c.s < x0 || c.s > t + span / 2f) continue
                val x = w / 2f + (c.s - t) / span * w
                pGrid.alpha = 120
                canvas.drawLine(x, bot + 10f, x, bot + 20f, pGrid)
                pChar.color = when {
                    t >= c.e -> Color.argb(150, 110, 214, 255)
                    t >= c.s -> Color.argb(240, 255, 255, 255)
                    else -> Color.argb(140, 205, 220, 255)
                }
                canvas.drawText(c.c, x + 8f, h - 12f, pChar)
            }
        }
        // 当前音名
        val cur = tr.at(t)
        if (cur > 0f) {
            val m = cur.roundToInt()
            val name = SOLFA[((m % 12) + 12) % 12] + (m / 12 - 1)
            pText.color = Color.argb(235, 255, 220, 140)
            pText.textSize = 52f
            canvas.drawText(name, w - 150f, top + 40f, pText)
            pText.textSize = 46f
            pText.color = Color.argb(200, 214, 230, 255)
        }
    }
}

// ---------------- 舞台 ----------------

/**
 * 一次性把「波纹 + 字幕 + 音高条 + 播放按钮」挂到场景里，返回对象用来每帧推进。
 * 用 [tick] 在 PostSystemUpdate 里驱动即可，[release] 收尾。
 */
class LyricStage(
    private val ctx: Context,
    private val content: SpatialViewContent,
    private val media: File,
    wlrc: File,
    pitch: File?,
    wave: File?,
    private val center0: Vector3,
    private val ringY: Float,
    private val title: String,
) {
    private val lines = LyricLoader.loadWlrc(wlrc)
    private val track = pitch?.let { LyricLoader.loadPitch(it) }
    private val spec = wave?.let { LyricLoader.loadWave(it) }

    private var mp: MediaPlayer? = null
    private var hold: Cancellable? = null
    var playing = false
        private set
    /** 画面补偿：正的表示字幕比声音晚一点 */
    var shift = 0f
        private set

    private val sub = LyricSubtitleView(ctx)
    private val pit = PitchBarView(ctx)
    private val bars = ArrayList<Pair<Entity, UnlitMaterial>>()
    private val rings = ArrayList<Entity>()
    private var core: Entity? = null
    private var coreMat: UnlitMaterial? = null
    private var curIdx = -2
    private var lastBarT = -1f

    /** 舞台中心（可在头显里用按钮推拉升降，存到 prefs） */
    private var center = center0
    private var subE: Entity? = null
    private var pitE: Entity? = null
    private var ctlE: Entity? = null

    private fun repositionAll() {
        runCatching {
            subE?.components[TransformComponent::class.java]
                ?.setPosition(Vector3(center.x, center.y + 0.60f, center.z))
            pitE?.components[TransformComponent::class.java]
                ?.setPosition(Vector3(center.x, center.y + 0.30f, center.z))
            ctlE?.components[TransformComponent::class.java]
                ?.setPosition(Vector3(center.x, center.y - 0.30f, center.z + 0.60f))
            for (e in rings) {
                e.components[TransformComponent::class.java]
                    ?.setPosition(Vector3(center.x, ringY, center.z))
            }
            core?.components[TransformComponent::class.java]
                ?.setPosition(Vector3(center.x, ringY + 0.24f, center.z))
        }.onFailure { Log.w(LTAG, "移动舞台失败: ${it.message}") }
    }

    private fun moveBy(dx: Float, dy: Float, dz: Float) {
        center = Vector3(center.x + dx, center.y + dy, center.z + dz)
        val p = ctx.getSharedPreferences("lyric_stage", Context.MODE_PRIVATE)
        p.edit().putFloat("cx", center.x).putFloat("cy", center.y).putFloat("cz", center.z).apply()
        repositionAll()
        lastBarT = -1f // 立刻重摆波纹柱
    }

    fun attach() {
        // 字幕板
        runCatching {
            sub.lines = lines
            pit.track = track
            pit.lines = lines
            val subPanel = AttachmentPanelComponent(ctx, 2600, 620, AttachmentPanelComponent.Alignment.CENTER)
            subPanel.content = sub
            val se = Entity()
            se.components.set(subPanel)
            se.components.set(
                TransformComponent().setPosition(Vector3(center.x, center.y + 0.60f, center.z)),
            )
            content.addEntity(se)
            subE = se
            val pitchPanel = AttachmentPanelComponent(ctx, 2600, 760, AttachmentPanelComponent.Alignment.CENTER)
            pitchPanel.content = pit
            val pe = Entity()
            pe.components.set(pitchPanel)
            pe.components.set(
                TransformComponent().setPosition(Vector3(center.x, center.y + 0.30f, center.z)),
            )
            content.addEntity(pe)
            pitE = pe
        }.onFailure { Log.w(LTAG, "字幕/音高板挂载失败: ${it.message}") }

        // 地面一圈彩色波纹柱
        runCatching {
            val n = 56
            val r = 0.80f
            val mesh = MeshResource.createBox(Vector3(0.016f, 1f, 0.016f), 0.008f)
            for (i in 0 until n) {
                val a = (i.toFloat() / n) * Math.PI.toFloat() * 2f
                val mat = UnlitMaterial.create(BlendingMode.ADD).also { m ->
                    m.setOpacity(0.95f)
                    m.setBaseColor(hsv(i.toFloat() / n, 1f, 1f))
                    m.setApplyToneMapping(false)
                    }
                val e = Entity()
                e.components.set(ModelComponent(mesh, mat))
                e.components.set(
                    TransformComponent().apply {
                        setPosition(Vector3(center.x + kotlin.math.cos(a) * r, ringY + 0.03f, center.z + kotlin.math.sin(a) * r))
                        setScaleVector(Vector3(1f, 0.1f, 1f))
                    },
                )
                content.addEntity(e)
                bars.add(e to mat)
            }
            Log.i(LTAG, "波纹柱 ${bars.size} 根")
        }.onFailure { Log.w(LTAG, "波纹柱失败: ${it.message}") }

        // 三圈向外扩的光环
        runCatching {
            for (k in 0 until 3) {
                val mesh = MeshResource.createTorus(0.5f, 0.482f)
                val mat = UnlitMaterial.create(BlendingMode.ADD).also { m ->
                    m.setOpacity(0.35f)
                    m.setBaseColor(hsv(0.5f + k * 0.12f, 0.9f, 1f))
                    m.setApplyToneMapping(false)
                    }
                val e = Entity()
                e.components.set(ModelComponent(mesh, mat))
                e.components.set(TransformComponent().setPosition(Vector3(center.x, ringY, center.z)))
                content.addEntity(e)
                rings.add(e)
            }
        }.onFailure { Log.w(LTAG, "光环失败: ${it.message}") }

        // 中心一颗呼吸光球
        runCatching {
            val mesh = MeshResource.createSphere(0.5f)
            val mat = UnlitMaterial.create(BlendingMode.ADD).also { m ->
                m.setOpacity(0.55f)
                m.setBaseColor(hsv(0.55f, 0.75f, 1f))
                m.setApplyToneMapping(false)
                }
            val e = Entity()
            e.components.set(ModelComponent(mesh, mat))
            e.components.set(
                TransformComponent().setPosition(Vector3(center.x, ringY + 0.24f, center.z)).setScaleVector(Vector3(0.12f)),
            )
            content.addEntity(e)
            core = e
            coreMat = mat
        }.onFailure { Log.w(LTAG, "光球失败: ${it.message}") }

        Log.i(
            LTAG,
            "音高音符 ${track?.midi?.size ?: 0} 帧 / 频谱 ${spec?.data?.size ?: 0} 字节 / 画面补偿 ${shift}s",
        )
        // 播放 + 位置控制条（两排）
        runCatching {
            val box = LinearLayout(ctx).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                setBackgroundColor(Color.argb(120, 10, 20, 40))
            }
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val row2 = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
            }
            val prefs = ctx.getSharedPreferences("lyric_stage", Context.MODE_PRIVATE)
            shift = prefs.getFloat("shift", 0f)
            center = Vector3(
                prefs.getFloat("cx", center0.x),
                prefs.getFloat("cy", center0.y),
                prefs.getFloat("cz", center0.z),
            )
            val bPlay = Button(ctx).apply {
                text = if (playing) "⏸ 暂停" else "▶ 播放"
                textSize = 18f
                setOnClickListener {
                    if (playing) pause() else playFrom(0f, true)
                    text = if (playing) "⏸ 暂停" else "▶ 播放"
                }
            }
            fun nudge(d: Float) {
                shift += d
                prefs.edit().putFloat("shift", shift).apply()
                updateSubtitle(nowT())
                Log.i(LTAG, "画面补偿 %.2fs".format(shift))
            }
            val bMinus5 = Button(ctx).apply {
                text = "字幕-0.5s"
                textSize = 14f
                setOnClickListener { nudge(-0.5f) }
            }
            val bMinus = Button(ctx).apply {
                text = "字幕-0.1s"
                textSize = 14f
                setOnClickListener { nudge(-0.1f) }
            }
            val bPlus = Button(ctx).apply {
                text = "字幕+0.1s"
                textSize = 14f
                setOnClickListener { nudge(0.1f) }
            }
            val bPlus5 = Button(ctx).apply {
                text = "字幕+0.5s"
                textSize = 14f
                setOnClickListener { nudge(0.5f) }
            }
            row.addView(bPlay, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1.5f))
            row.addView(bMinus5, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            row.addView(bMinus, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            row.addView(bPlus, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            row.addView(bPlus5, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            fun mv(label: String, dx: Float, dy: Float, dz: Float) = Button(ctx).apply {
                text = label
                textSize = 14f
                setOnClickListener { moveBy(dx, dy, dz) }
            }
            row2.addView(mv("↑ 上", 0f, 0.1f, 0f), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            row2.addView(mv("↓ 下", 0f, -0.1f, 0f), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            row2.addView(mv("推远", 0f, 0f, -0.1f), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            row2.addView(mv("拉近", 0f, 0f, 0.1f), LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1f))
            box.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            box.addView(row2, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            val panel = AttachmentPanelComponent(ctx, 2000, 380, AttachmentPanelComponent.Alignment.CENTER)
            panel.content = box
            val e = Entity()
            e.components.set(panel)
            e.components.set(TransformComponent().setPosition(Vector3(center.x, center.y - 0.30f, center.z + 0.60f)))
            content.addEntity(e)
            ctlE = e
        }.onFailure { Log.w(LTAG, "控制条失败: ${it.message}") }

        // 每帧驱动
        runCatching {
            val scene = (bars.firstOrNull()?.first ?: core)?.scene
            hold = scene?.subscribe(AnimationEvents.PostSystemUpdate::class.java) { tick() }
            Log.i(LTAG, "每帧驱动已挂 ${hold != null}")
        }.onFailure { Log.w(LTAG, "每帧驱动失败: ${it.message}") }
    }

    private fun nowT(): Float {
        val p = mp
        if (p != null) {
            val ms = runCatching { p.currentPosition }.getOrDefault(0)
            return ms / 1000f + shift
        }
        return shift
    }

    fun playFrom(seek: Float, force: Boolean) {
        val p = mp
        if (p == null) {
            runCatching {
                mp = MediaPlayer().apply {
                    setDataSource(media.absolutePath)
                    isLooping = true
                    prepare()
                    start()
                    playing = true
                }
                Log.i(LTAG, "正片开始播放 ${media.name}")
            }.onFailure { Log.w(LTAG, "播放失败: ${it.message}") }
            return
        }
        if (!force && playing) return
        runCatching { p.seekTo((seek * 1000).toInt()); p.start(); playing = true }
    }

    /** 搭好舞台但不自动唱：等你按下播放再出声（关掉页面也不会留着声音） */
    fun prepareQuiet() {
        if (mp != null) return
        runCatching {
            mp = MediaPlayer().apply {
                setDataSource(media.absolutePath)
                isLooping = true
                prepare()
            }
            playing = false
            Log.i(LTAG, "正片已就绪（未播放） ${media.name}")
        }.onFailure { Log.w(LTAG, "准备播放失败: ${it.message}") }
    }

    /** 真停：不只是暂停，把播放器放掉，离开店铺/退到后台都不留声音 */
    fun stopAudio() {
        runCatching { mp?.stop() }
        runCatching { mp?.release() }
        mp = null
        playing = false
        Log.i(LTAG, "正片已停止")
    }

    fun pause() {
        runCatching { mp?.pause() }
        playing = false
    }

    fun release() {
        runCatching { hold?.cancel() }
        hold = null
        runCatching { mp?.stop(); mp?.release() }
        mp = null
        playing = false
    }

    /** 每帧推进：字幕/音高条/波纹/光环 */
    private var lastLogT = -999f

    private fun tick() {
        val t = nowT()
        if (t - lastLogT > 10f || t < lastLogT) {
            lastLogT = t
            Log.i(LTAG, "播放位置 %.2fs / 字幕句 %d".format(t, curIdx))
        }
        updateSubtitle(t)
        // 音高条 + 字幕：视图重绘
        runCatching {
            pit.t = t
            pit.invalidate()
        }
        // 波纹柱（30Hz 刷一次就够）
        if (t - lastBarT > 0.033f || t < lastBarT) {
            lastBarT = t
            val nb = bars.size
            for ((k, pair) in bars.withIndex()) {
                val amp = if (spec != null) {
                    spec.bin(t, ((k.toFloat() / nb) * spec.nb).toInt())
                } else {
                    (0.35f + 0.5f * kotlin.math.abs(kotlin.math.sin(t * 4.1f + k * 0.3f)))
                }
                val hgt = 0.05f + 0.52f * sqrt(amp)
                runCatching {
                    pair.first.components[TransformComponent::class.java]?.apply {
                        setScaleVector(Vector3(1f, hgt, 1f))
                        setPosition(
                            Vector3(
                                center.x + kotlin.math.cos((k.toFloat() / nb) * 2f * Math.PI.toFloat()) * 0.80f,
                                ringY + hgt * 0.5f,
                                center.z + kotlin.math.sin((k.toFloat() / nb) * 2f * Math.PI.toFloat()) * 0.80f,
                            ),
                        )
                    }
                }
            }
            // 光环：向外扩 + 回转
            runCatching {
                for ((k, e) in rings.withIndex()) {
                    val ph = ((t * 0.42f + k / 3f) % 1f)
                    val sc = 0.55f + ph * 1.9f
                    e.components[TransformComponent::class.java]?.setScaleVector(Vector3(sc, 1f, sc))
                }
                val bass = if (spec != null) {
                    (spec.bin(t, 1) + spec.bin(t, 2) + spec.bin(t, 3)) / 3f
                } else {
                    0.4f
                }
                val s = 0.10f + bass * 0.16f
                core?.components?.get(TransformComponent::class.java)?.setScaleVector(Vector3(s, s, s))
            }
        }
    }

    private fun updateSubtitle(t: Float) {
        val idx = lines.indexOfLast { it.start <= t }
        if (idx != curIdx) {
            curIdx = idx
            sub.idx = idx
        }
        sub.t = t
        sub.invalidate()
    }

    companion object {
        /** HSV → Color4（H 0..1, S/V 0..1） */
        fun hsv(h0: Float, s: Float, v: Float): Color4 {
            val h = ((h0 % 1f) + 1f) % 1f * 6f
            val i = h.toInt() % 6
            val f = h - h.toInt()
            val p = v * (1 - s)
            val q = v * (1 - f * s)
            val u = v * (1 - (1 - f) * s)
            val (r, g, b) = when (i) {
                0 -> Triple(v, u, p)
                1 -> Triple(q, v, p)
                2 -> Triple(p, v, u)
                3 -> Triple(p, q, v)
                4 -> Triple(u, p, v)
                else -> Triple(v, p, q)
            }
            return Color4(r, g, b, 1f)
        }
    }
}
