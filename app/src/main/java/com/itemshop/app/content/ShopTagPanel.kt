package com.itemshop.app.content

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
private val Card = Color(0xFF16202E)

/** 电子价签：点哪一个商品，这里就显示哪一个 */
@Composable
fun ShopTagPanel() {
    val info = ShopBasket.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0E1622))
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                text = "电子价签",
                style = TextStyle(color = Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold),
            )
        }
        BasicText(
            text = info.title,
            style = TextStyle(color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.SemiBold),
        )
        Row(
            modifier = Modifier.fillMaxWidth().weight(1f),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .background(Card, RoundedCornerShape(14.dp))
                    .padding(12.dp),
            ) {
                BasicText(
                    text = info.desc,
                    style = TextStyle(color = Color(0xFFDCE6F2), fontSize = 15.sp),
                )
            }
            Box(
                modifier = Modifier
                    .width(160.dp)
                    .fillMaxHeight()
                    .background(Accent, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                BasicText(
                    text = info.price,
                    style = TextStyle(
                        color = Color(0xFF06251C),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
            }
        }
        BasicText(
            text = if (ShopBasket.tapped) "点其他商品可切换" else "点店里任一件商品试试",
            style = TextStyle(color = Muted, fontSize = 12.sp),
        )
    }
}
