package com.itemshop.app.content

import android.util.Log
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.EulerAngles
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Vector3
import java.util.IdentityHashMap

private const val BTAG = "ItemShop"

/** 面板逻辑尺寸（dp）：0.44m 宽按 460dp 排版，高度 580dp 正好填满 0.555m */
const val BOARD_W = 460f
const val BOARD_H = 580f

/**
 * 一个键。x/y/w/h 都是 dp，画的时候按这个坐标画，碰撞片也按这个坐标长——
 * 用的是同一张表，所以「看到哪、点到哪」永远一致（旧版两套坐标对不上，点哪个都不灵）。
 */
data class BKey(
    val id: String,
    val x: Float,
    val y: Float,
    val w: Float,
    val h: Float,
    val text: String,
    val tone: Int = 0,
    val on: Boolean = false,
)

// 配色：照 PICO Space Pro（OS6 空间界面）那套浅色毛玻璃风——浅底、深字、系统蓝做主操作、
// 次级块用 7% 黑，按钮一律胶囊形，圆角大一点
private val Bg = Color(0xE8F4F5F7)          // 面板底：浅灰白毛玻璃
private val BgLine = Color(0x1F000000)      // 面板一圈细边（像系统面板的玻璃边）
private val CardC = Color(0x14000000)       // 次级块：7% 黑
private val Accent = Color(0xFF2D6BFF)      // 系统蓝
private val Warn = Color(0xFFE8701A)
private val White = Color(0xFF15181C)       // 主文字（系统是深字浅底）
private val Muted = Color(0xFF5F6B7A)

private fun bgOf(k: BKey): Color = when (k.tone) {
    1 -> Accent                                   // 主按钮：系统蓝
    2 -> if (k.on) Color(0x1F2D6BFF) else CardC
    3 -> Color(0x14FF8A3D)
    5 -> if (k.on) Color(0xFFA85BD0) else Color(0x1FA85BD0)
    else -> CardC
}

private fun fgOf(k: BKey): Color = when (k.tone) {
    1 -> Color(0xFFFFFFFF)
    2 -> if (k.on) Accent else White
    3 -> Warn
    5 -> if (k.on) Color(0xFFFFFFFF) else Color(0xFF8A3FC0)
    else -> White
}

/** 面板本体：标题 + 价格 + 按键矩阵 + 介绍。纯展示，交互全靠贴在上面的碰撞片。 */
@Composable
fun BoardView(
    keys: List<BKey>,
    title: String,
    price: String,
    desc: String,
    overlay: String = "",
    icons: Map<String, ImageBitmap> = emptyMap(),
    // 正在被「注视」的键：画高亮框，让人知道自己瞄的是哪个按钮
    gazeId: String? = null,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Bg, RoundedCornerShape(24.dp))
            .border(1.dp, BgLine, RoundedCornerShape(24.dp)),
    ) {
        if (overlay.isNotBlank()) {
            // 微信/联系方式的浮层
            Box(
                modifier = Modifier
                    .offset(10.dp, 10.dp)
                    .size(440.dp, 560.dp)
                    .background(CardC, RoundedCornerShape(20.dp))
                    .padding(16.dp),
            ) {
                BasicText(
                    text = overlay,
                    style = TextStyle(color = White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold),
                )
            }
        } else {
            BasicText(
                text = title.ifBlank { "还没有商品" },
                maxLines = 1,
                modifier = Modifier.offset(18.dp, 54.dp).size(424.dp, 34.dp),
                style = TextStyle(color = Color(0xFF15181C), fontSize = 23.sp, fontWeight = FontWeight.SemiBold),
            )
            BasicText(
                text = price,
                maxLines = 1,
                modifier = Modifier.offset(18.dp, 88.dp).size(280.dp, 32.dp),
                style = TextStyle(color = Accent, fontSize = 22.sp, fontWeight = FontWeight.Bold),
            )
            BasicText(
                text = desc.ifBlank { "（这件商品还没有介绍，去电脑后台填）" },
                modifier = Modifier
                    .offset(10.dp, 474.dp)
                    .size(440.dp, 104.dp)
                    .background(CardC, RoundedCornerShape(16.dp))
                    .padding(12.dp),
                style = TextStyle(color = Color(0xFF3C4654), fontSize = 14.sp, lineHeight = 21.sp),
                maxLines = 4,
            )
        }
        keys.forEach { k ->
            val hot = k.id == gazeId
            // 系统面板的键一律胶囊形：圆角半径取高度一半（最高 26dp，太胖的块变圆角矩形）
            val shape = RoundedCornerShape((k.h / 2f).coerceAtMost(26f).dp)
            Box(
                modifier = Modifier
                    .offset(k.x.dp, k.y.dp)
                    .size(k.w.dp, k.h.dp)
                    .background(bgOf(k), shape)
                    // 被注视：先盖一层系统蓝薄雾，再套一圈蓝框，一眼就能看出「现在瞄的是它」
                    .then(if (hot) Modifier.background(Color(0x332D6BFF), shape) else Modifier)
                    .then(if (hot) Modifier.border(3.dp, Accent, shape) else Modifier)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                val ic = icons[k.id]
                if (ic != null && k.w >= 120f) {
                    // 找店列表：左边一张店铺图标，右边店名
                    Row(
                        modifier = Modifier.fillMaxSize().padding(start = 6.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Image(
                            bitmap = ic,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size((k.h - 10f).coerceAtLeast(24f).dp)
                                .clip(RoundedCornerShape(9.dp)),
                        )
                        Spacer(Modifier.width(8.dp))
                        BasicText(
                            text = k.text,
                            style = TextStyle(
                                color = if (hot) (if (k.tone == 1) Color(0xFFFFFFFF) else Color(0xFF0A2540)) else fgOf(k),
                                fontSize = if (k.h < 42f) 14.sp else 16.sp,
                    fontWeight = if (k.tone == 1 || hot) FontWeight.Bold else FontWeight.Normal,
                            ),
                            maxLines = 2,
                        )
                    }
                } else {
                    BasicText(
                        text = k.text,
                        style = TextStyle(
                            color = if (hot) (if (k.tone == 1) Color(0xFFFFFFFF) else Color(0xFF0A2540)) else fgOf(k),
                            fontSize = if (k.h < 42f) 14.sp else 16.sp,
                    fontWeight = if (k.tone == 1 || hot) FontWeight.Bold else FontWeight.Normal,
                        ),
                        maxLines = 2,
                    )
                }
            }
        }
    }
}

/**
 * 把每个键的碰撞片贴到卡片表面（作为卡片的子实体，卡片被拖着走时碰撞片跟着走）。
 * 先清掉上一轮，再按当前这张表重建——版面一变（比如换商品、开关状态）就重建一次。
 */
fun rebuildBoardColliders(
    content: com.pico.spatial.core.container.SpatialViewContent,
    parent: Entity,
    keys: List<BKey>,
    map: IdentityHashMap<Entity, String>,
    created: MutableList<Entity>,
    createdIds: MutableList<String>,
) {
    val sameLayout = created.size == keys.size && createdIds == keys.map { it.id }
    val tc = parent.components[TransformComponent::class.java] ?: return
    val p0 = tc.position
    val yawDeg = tc.eulerAngles.yaw
    val yaw = Math.toRadians(yawDeg.toDouble())
    val cs = kotlin.math.cos(yaw).toFloat()
    val sn = kotlin.math.sin(yaw).toFloat()
    val dp2m = 0.44f / BOARD_W

    fun worldOf(k: BKey): Vector3 {
        // 面板平面上：右为 +x、上为 +y；再按面板 yaw 转到世界坐标，往前 2cm 贴片
        val lx = -0.22f + (k.x + k.w / 2f) * dp2m
        val ly = 0.2775f - (k.y + k.h / 2f) * dp2m
        val lz = 0.024f
        return Vector3(p0.x + lx * cs + lz * sn, p0.y + ly, p0.z - lx * sn + lz * cs)
    }

    if (sameLayout) {
        // 卡片只是被挪了一下（拖动/靠近）：把片搬过去就行，不重建，免得上百次重建把场景塞满
        keys.forEachIndexed { i, k ->
            val be = created[i]
            val t = be.components[TransformComponent::class.java] ?: return@forEachIndexed
            t.setPosition(worldOf(k))
            t.setEulerAngles(EulerAngles(0f, yawDeg, 0f))
            map[be] = k.id
        }
        Log.i(BTAG, "按键层跟着卡片挪：${keys.size} 键 @ (%.2f,%.2f,%.2f)".format(p0.x, p0.y, p0.z))
        return
    }

    created.forEach { runCatching { content.removeEntity(it) } }
    created.clear()
    map.clear()
    createdIds.clear()
    keys.forEach { k ->
        runCatching {
            val be = Entity()
            be.components.set(
                CollisionComponent(
                    collisionShape = listOf(
                        ShapeResource.createBox(
                            Vector3((k.w * dp2m).coerceAtLeast(0.03f), (k.h * dp2m).coerceAtLeast(0.03f), 0.028f),
                        ),
                    ),
                    physicsMaterial = PhysicsMaterialResource(),
                ),
            )
            // 实测：按键片**不挂可抓取**时，PICO 连 tap 和指针事件都不发给它，
            // 捏合和手戳全都收不到，等于按钮完全失效。所以这里必须挂上可抓取当「信号源」，
            // 但上层只把命中按键片的那一下当成点击（见 ShopWindow 的 drag 分支），
            // 绝不移动任何东西——体感上和「面板不可抓」一样
            be.components.set(InteractableComponent())
            // 注意顺序：必须先加进场景，再写 Transform
            content.addEntity(be)
            val t = be.components[TransformComponent::class.java] ?: TransformComponent()
            t.setPosition(worldOf(k))
            t.setEulerAngles(EulerAngles(0f, yawDeg, 0f))
            be.components.set(t)
            map[be] = k.id
            created.add(be)
            createdIds.add(k.id)
        }.onFailure { Log.w(BTAG, "按键碰撞片失败 ${k.id}: ${it.message}") }
    }
    Log.i(BTAG, "按键层重建：${keys.size} 个键 @ (%.2f,%.2f,%.2f) yaw=%.0f".format(p0.x, p0.y, p0.z, yawDeg))
}

