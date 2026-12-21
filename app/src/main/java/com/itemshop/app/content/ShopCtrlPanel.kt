package com.itemshop.app.content

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val Accent = Color(0xFF38E1B0)
private val Muted = Color(0xFF8CA0B8)
private val Chip = Color(0xFF1B2634)

/** 装修面板：换地板色、换墙色、开关天花板 */
@Composable
fun ShopCtrlPanel() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E1622))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        BasicText(
            text = "装修这块地",
            style = TextStyle(color = Accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold),
        )

        BasicText("地板", style = TextStyle(color = Muted, fontSize = 12.sp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FLOOR_COLORS.forEachIndexed { i, c ->
                Swatch(selected = ShopBasket.floorIdx == i, color = Color(c)) {
                    ShopBasket.floorIdx = i
                }
            }
        }

        BasicText("墙面", style = TextStyle(color = Muted, fontSize = 12.sp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WALL_COLORS.forEachIndexed { i, c ->
                Swatch(selected = ShopBasket.wallIdx == i, color = Color(c)) {
                    ShopBasket.wallIdx = i
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BasicText("天花板", style = TextStyle(color = Muted, fontSize = 12.sp))
            Box(
                modifier = Modifier
                    .background(Chip, RoundedCornerShape(10.dp))
                    .clickable { ShopBasket.ceilingOn = !ShopBasket.ceilingOn }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                BasicText(
                    text = if (ShopBasket.ceilingOn) "已盖上" else "开着（露天）",
                    style = TextStyle(
                        color = if (ShopBasket.ceilingOn) Accent else Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                    ),
                )
            }
        }
        BasicText(
            text = "点色块就换，房间会立刻变色",
            style = TextStyle(color = Muted, fontSize = 11.sp),
        )
    }
}

@Composable
private fun Swatch(selected: Boolean, color: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(52.dp)
            .background(color, RoundedCornerShape(12.dp))
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) Accent else Color(0x33FFFFFF),
                shape = RoundedCornerShape(12.dp),
            )
            .clickable { onClick() },
    )
}
