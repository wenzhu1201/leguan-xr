package com.itemshop.app.content

import android.content.Context
import android.util.Log
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import com.pico.spatial.core.container.SpatialViewContent
import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.DirectionalLightComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.HoverEffectComponent
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.PhysicallyBasedMaterial
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Vector3
import com.pico.spatial.ui.foundation.content.SpatialView
import com.pico.spatial.ui.foundation.content.toColor4
import com.pico.spatial.ui.foundation.gesture.detectSpatialTapGesture
import com.pico.spatial.ui.platform.containers.LocalSpatialNavigator
import java.io.File
import java.util.IdentityHashMap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val TAG = "ItemShop"

/** 房间尺寸（米） */
private const val ROOM_W = 6.4f
private const val ROOM_D = 4.8f
private const val WALL_H = 2.8f
private const val TILE = 0.8f
private const val NX = 8
private const val NZ = 6

private fun shopDir(ctx: Context): File =
    File(ctx.getExternalFilesDir(null), "shop").apply { mkdirs() }

private fun modelsDir(ctx: Context): File =
    File(ctx.getExternalFilesDir(null), "models").apply { mkdirs() }

private fun file(ctx: Context, sub: String, name: String): File? =
    File(if (sub == "shop") shopDir(ctx) else modelsDir(ctx), name).takeIf { it.isFile }

/** 房间材质清单，换色时直接改材质颜色 */
private class Room {
    val floorMats = mutableListOf<PhysicallyBasedMaterial>()
    val floorDark = mutableListOf<Boolean>()
    val wallMats = mutableListOf<PhysicallyBasedMaterial>()
    var ceiling: Entity? = null
    var built = false

    fun paint() {
        if (!built) return
        val fc = FLOOR_COLORS[ShopBasket.floorIdx % FLOOR_COLORS.size]
        val wc = WALL_COLORS[ShopBasket.wallIdx % WALL_COLORS.size]
        floorMats.forEachIndexed { i, m ->
            val c = if (floorDark[i]) darken(fc) else fc
            m.setBaseColor(Color(c).toColor4())
        }
        wallMats.forEach { it.setBaseColor(Color(wc).toColor4()) }
        ceiling?.components?.get(TransformComponent::class.java)?.setPosition(
            Vector3(0f, if (ShopBasket.ceilingOn) WALL_H + 0.05f else 500f, 0f),
        )
    }
}

private fun darken(argb: Long): Long {
    val r = (((argb shr 16) and 0xFF) * 0.9f).toLong()
    val g = (((argb shr 8) and 0xFF) * 0.9f).toLong()
    val b = ((argb and 0xFF) * 0.9f).toLong()
    return (0xFFL shl 24) or (r shl 16) or (g shl 8) or b
}

private fun Entity.addModel(mesh: MeshResource, mat: PhysicallyBasedMaterial) {
    components.set(ModelComponent(mesh, mat))
}

/** 载入模型并按“目标高度/最大边”自动缩放、把底面对齐到指定高度 */
private suspend fun loadScaled(
    f: File,
    targetSize: Float,
    byHeight: Boolean,
    baseY: Float,
    pos: Vector3,
): Pair<Entity, Vector3>? = withContext(Dispatchers.Main.immediate) {
    runCatching {
        val entity = Entity.loadSuspend(f)
        if (entity.components[TransformComponent::class.java] == null) {
            entity.components.set(TransformComponent())
        }
        val bb = entity.getVisualBounds(entity, true, true)
        val size = bb.size
        val dim = if (byHeight) size.y else maxOf(size.x, size.y, size.z)
        val s = if (dim > 0.0001f) targetSize / dim else 1f
        val c = bb.center
        entity.components[TransformComponent::class.java]?.apply {
            scaleVector = Vector3(s)
            setPosition(
                Vector3(
                    pos.x - c.x * s,
                    baseY - bb.min.y * s,
                    pos.z - c.z * s,
                ),
            )
        }
        entity to Vector3(size.x * s, size.y * s, size.z * s)
    }.onFailure { Log.w(TAG, "load ${f.name} 失败: ${it.javaClass.simpleName}: ${it.message}") }.getOrNull()
}

private class Slot(val sub: String, val file: String, val info: ProductInfo)

private fun Entity.addHitbox(size: Vector3) {
    val half = Vector3(
        (size.x * 0.55f).coerceAtLeast(0.06f),
        (size.y * 0.55f).coerceAtLeast(0.06f),
        (size.z * 0.55f).coerceAtLeast(0.06f),
    )
    components.set(
        CollisionComponent(
            collisionShape = listOf(ShapeResource.createBox(Vector3(half.x * 2f, half.y * 2f, half.z * 2f))),
            physicsMaterial = PhysicsMaterialResource(),
        ),
    )
    components.set(InteractableComponent())
    components.set(HoverEffectComponent())
}

/** 铺地砖、立墙、备好天花板（先藏起来） */
private fun buildRoom(content: SpatialViewContent, room: Room) {
    repeat(NX) { i ->
        repeat(NZ) { j ->
            runCatching {
                val mesh = MeshResource.createPlane(TILE, TILE, 1f)
                val mat = PhysicallyBasedMaterial.create()
                val e = Entity()
                e.components.set(
                    TransformComponent().apply {
                        setPosition(
                            Vector3(
                                (i - (NX - 1) / 2f) * TILE,
                                0f,
                                (j - (NZ - 1) / 2f) * TILE,
                            ),
                        )
                    },
                )
                e.addModel(mesh, mat)
                content.addEntity(e)
                room.floorMats += mat
                room.floorDark += ((i + j) % 2 == 1)
            }.onFailure { Log.w(TAG, "地砖失败: ${it.message}") }
        }
    }

    val walls = listOf(
        Pair(Vector3(ROOM_W, WALL_H, 0.12f), Vector3(0f, WALL_H / 2f, -ROOM_D / 2f)),
        Pair(Vector3(0.12f, WALL_H, ROOM_D), Vector3(-ROOM_W / 2f, WALL_H / 2f, 0f)),
        Pair(Vector3(0.12f, WALL_H, ROOM_D), Vector3(ROOM_W / 2f, WALL_H / 2f, 0f)),
    )
    walls.forEach { (size, pos) ->
        runCatching {
            val mesh = MeshResource.createBox(size, 0f)
            val mat = PhysicallyBasedMaterial.create()
            val e = Entity()
            e.components.set(TransformComponent().apply { setPosition(pos) })
            e.addModel(mesh, mat)
            content.addEntity(e)
            room.wallMats += mat
        }.onFailure { Log.w(TAG, "墙体失败: ${it.message}") }
    }

    runCatching {
        val mesh = MeshResource.createBox(Vector3(ROOM_W, 0.1f, ROOM_D), 0f)
        val mat = PhysicallyBasedMaterial.create()
        val e = Entity()
        e.components.set(TransformComponent().apply { setPosition(Vector3(0f, 500f, 0f)) })
        e.addModel(mesh, mat)
        content.addEntity(e)
        room.ceiling = e
    }
    room.built = true
    room.paint()
}

/** 给商品挂一块悬空小牌：名字 + 价格 */
private fun Entity.attachLabel(ctx: Context, title: String, price: String) {
    runCatching {
        val d = ctx.resources.displayMetrics.density
        val tv = android.widget.TextView(ctx).apply {
            text = "$title\n$price"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 14f
            gravity = android.view.Gravity.CENTER
            setPadding((12 * d).toInt(), (8 * d).toInt(), (12 * d).toInt(), (8 * d).toInt())
            background = android.graphics.drawable.GradientDrawable().apply {
                cornerRadius = 14 * d
                setColor(0xE60E1622.toInt())
                setStroke((1.5f * d).toInt(), 0xFF38E1B0.toInt())
            }
        }
        val panel = AttachmentPanelComponent(
            ctx,
            (200 * d).toInt(),
            (96 * d).toInt(),
            AttachmentPanelComponent.Alignment.TOP_CENTER,
        )
        panel.content = tv
        components.set(panel)
        Log.i(TAG, "价签已挂: $title")
    }.onFailure { Log.w(TAG, "价签挂载失败: ${it.message}") }
}

@Composable
fun HomeShop() {
    val context = LocalContext.current
    val navigator = LocalSpatialNavigator.current
    val productMap = remember { IdentityHashMap<Entity, ProductInfo>() }
    val room = remember { Room() }

    LaunchedEffect(Unit) {
        runCatching { navigator.openWindowContainer("ShopCtrl") }
    }

    LaunchedEffect(ShopBasket.floorIdx, ShopBasket.wallIdx, ShopBasket.ceilingOn) {
        room.paint()
    }

    SpatialView(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectSpatialTapGesture(context) { value ->
                    val hit = value.targetEntity ?: return@detectSpatialTapGesture
                    val found = productMap[hit] ?: return@detectSpatialTapGesture
                    ShopBasket.current = found
                    ShopBasket.tapped = true
                    runCatching { navigator.openWindowContainer("ShopTag") }
                    Log.i(TAG, "tap product -> ${found.title}")
                }
            },
        initial = { content, _ ->
            buildRoom(content, room)

            file(context, "shop", "shelf.glb")?.let { f ->
                loadScaled(f, 1.5f, byHeight = false, baseY = 0f, pos = Vector3(0f, 0f, -1.6f))
                    ?.let { (e, size) ->
                        e.addHitbox(size)
                        content.addEntity(e)
                        Log.i(TAG, "展架尺寸 ${size.x} x ${size.y} x ${size.z}")
                    }
            }

            val slots = listOf(
                Slot("models", "helmet.glb", ProductInfo("破损头盔", "¥ 128.00", "战损风格头盔摆件，表面有真实刮痕与污渍贴图。")),
                Slot("shop", "icecream.glb", ProductInfo("甜筒冰淇淋", "¥ 12.00", "店铺招牌甜筒，脆皮蛋筒配双球，拍照很好看。")),
                Slot("shop", "drink.glb", ProductInfo("加冰气泡饮", "¥ 18.00", "玻璃杯装气泡饮，杯壁带冰霜质感。")),
            )
            slots.forEachIndexed { i, slot ->
                val f = file(context, slot.sub, slot.file) ?: return@forEachIndexed
                val x = listOf(-0.42f, 0f, 0.42f)[i]
                loadScaled(f, 0.26f, byHeight = false, baseY = 0.63f, pos = Vector3(x, 0f, -1.6f))
                    ?.let { (e, size) ->
                        e.addHitbox(size)
                        e.attachLabel(context, slot.info.title, slot.info.price)
                        productMap[e] = slot.info
                        content.addEntity(e)
                    } ?: Log.w(TAG, "商品加载失败: ${slot.file}")
            }

            content.addEntity(
                Entity().apply {
                    components.set(DirectionalLightComponent(Color(0xFFFFFFFF).toColor4(), 900f))
                },
            )
            Log.i(TAG, "room scene ready")
        },
    )
}
