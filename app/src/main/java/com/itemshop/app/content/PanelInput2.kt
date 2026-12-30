package com.itemshop.app.content

import com.pico.spatial.core.ecs.Entity
import java.util.IdentityHashMap

/**
 * 面板交互的唯一判定处（「乐铺XR 重写版2」的交互层）。
 *
 * 以前捏合要穿过七八个分支才决定做什么，谁先谁后一改就出鬼：抓到按钮被当成拖面板、
 * 一捏执行两三遍、手打中的片和眼睛看的键不是同一个。这里把它收敛成一件明确的事：
 *
 *  · 命中托盘底座      → [PanelAct2.DragPanel]  整块面板跟着手走
 *  · 命中网页 / 弹窗   → [PanelAct2.Swallow]    吞掉，不移动任何东西
 *  · 命中任何按键片    → 点击（眼睛注视到别的键时以眼睛为准）
 *  · 命中卡片本体/捏合面 → 点击「眼睛正看着的那个键」
 *  · 其它              → [PanelAct2.Ignore]     交给后面的业务（拖模型、拼装等）
 *
 * 同一次捏合 SDK 会连发上百个事件，所以按键「一次手势只点一次」：
 * 同一键持续按住不重复，超过 300ms 没有事件才算下一次。
 */
class PanelSnap2(
    val handle: Entity?,
    val grab: Entity?,
    val card: Entity?,
    val web: Entity?,
    val cardBtns: IdentityHashMap<Entity, String>,
    val pagerBtns: IdentityHashMap<Entity, String>,
    val gazeKey: String?,
)

sealed interface PanelAct2 {
    data object Ignore : PanelAct2
    data object DragPanel : PanelAct2
    data object Swallow : PanelAct2
    data class Click(val key: String, val from: String) : PanelAct2
}

class PanelInput2 {
    private var lastKey: String? = null
    private var lastAt = 0L

    fun onDrag(now: Long, hit: Entity?, s: PanelSnap2): PanelAct2 {
        // 面板还没建好：什么都不管
        if (s.card == null) return PanelAct2.Ignore
        if (hit == null) {
            // 捏在空气里：这时候才看眼睛（她手被桌挡、够不着按钮的场景）
            val g = s.gazeKey ?: return PanelAct2.Ignore
            return click(now, g, "捏合面")
        }

        if (s.handle != null && hit === s.handle) return PanelAct2.DragPanel
        if (s.web != null && hit === s.web) return PanelAct2.Swallow
        if (s.grab != null && hit === s.grab) {
            val g = s.gazeKey ?: return PanelAct2.Swallow
            return click(now, g, "捏合面")
        }

        val piece = s.cardBtns[hit] ?: s.pagerBtns[hit]
        // 手打到哪一片就点哪一片 —— 这是最硬、最可复现的依据。
        // （曾反过来「注视优先」：真机上眼睛算出来的键常常是 null 或者指到隔壁键，
        //   结果卡片里的按钮全都捏不出反应，只有翻页条还能点。别再倒回去。）
        val key = piece ?: s.gazeKey
        if (key == null) {
            return if (s.card != null && hit === s.card) PanelAct2.Swallow else PanelAct2.Ignore
        }
        return click(now, key, if (piece != null) "按键片" else "注视")
    }

    private fun click(now: Long, key: String, from: String): PanelAct2 {
        if (now - lastAt > 300L) lastKey = null
        val fire = key != lastKey
        lastKey = key
        lastAt = now
        return if (fire) PanelAct2.Click(key, from) else PanelAct2.Swallow
    }
}
