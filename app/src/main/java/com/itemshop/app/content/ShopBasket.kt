package com.itemshop.app.content

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** 当前选中的商品信息，供价签面板读取 */
data class ProductInfo(
    val title: String = "点店里的商品",
    var price: String = "¥ --",
    val desc: String = "走到商品旁边，点一下它，这里就会显示名字、价格和介绍。",
    var link: String = "",
)

/** 店铺状态：价签内容 + 装修选择，3D 场景和 2D 面板共用 */
object ShopBasket {
    var current by mutableStateOf(ProductInfo())
    var tapped by mutableStateOf(false)

    /** 地板配色序号 */
    var floorIdx by mutableStateOf(0)

    /** 墙面配色序号 */
    var wallIdx by mutableStateOf(0)

    /** 是否加天花板 */
    var ceilingOn by mutableStateOf(false)
}

/** 地板色：暖木 / 浅灰 / 蜜桃 */
val FLOOR_COLORS = listOf(0xFFB98B5E, 0xFFD8D3CC, 0xFFE9BDB4)

/** 墙面色：米白 / 薄荷 / 薰衣草 */
val WALL_COLORS = listOf(0xFFF1ECE2, 0xFFB9D8CB, 0xFFD8C4E8)
