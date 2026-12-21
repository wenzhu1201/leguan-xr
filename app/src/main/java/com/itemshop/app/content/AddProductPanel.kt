package com.itemshop.app.content

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

/** 支持的模型：常规网格模型 + 高斯泼溅（3DGS） */
private val MESH_EXTS = listOf("glb", "gltf", "obj", "fbx", "vrm")
val SPLAT_EXTS = listOf("ply", "spz", "spz4", "sog")
private val MODEL_EXTS = MESH_EXTS + SPLAT_EXTS

fun isSplatFile(f: File): Boolean = SPLAT_EXTS.any { f.extension.equals(it, true) }

/** 列出可上传的模型文件（应用私有目录 models/ 与 shop/，外加头显里常见的下载/图片目录） */
fun listModelFiles(ctx: Context): List<File> {
    val privateDirs = listOf("models", "shop").map { File(ctx.getExternalFilesDir(null), it) }
    val publicDirs = listOf("/sdcard/Download", "/sdcard/Documents", "/sdcard/Pictures/PICO", "/sdcard/PICO")
        .map { File(it) }
    return (privateDirs + publicDirs).filter { it.isDirectory && it.canRead() }
        .flatMap { d ->
            d.listFiles()?.filter { f ->
                f.isFile && MODEL_EXTS.any { f.extension.equals(it, true) }
            }?.toList() ?: emptyList()
        }
        .distinctBy { it.absolutePath }
        .sortedBy { it.name.lowercase() }
}

@Composable
fun AddProductPanel(
    files: List<File>,
    onAdd: (name: String, price: String, desc: String, link: String, file: File) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var name by remember { mutableStateOf("") }
    var price by remember { mutableStateOf("") }
    var desc by remember { mutableStateOf("") }
    var link by remember { mutableStateOf("") }
    var picked by remember { mutableStateOf<File?>(null) }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BasicText(
                text = "添加新商品",
                style = TextStyle(color = Color.White, fontSize = 32.sp, fontWeight = FontWeight.Bold),
                modifier = Modifier.weight(1f),
            )
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .background(Color(0xFF23303F), RoundedCornerShape(24.dp))
                    .clickable { onClose() },
                contentAlignment = Alignment.Center,
            ) {
                BasicText(text = "×", style = TextStyle(color = Color(0xFFDCE6F2), fontSize = 28.sp))
            }
        }

        Field(label = "商品名", value = name, onValueChange = { name = it }, hint = "例如：破损头盔")
        Field(label = "价格", value = price, onValueChange = { price = it }, hint = "例如：¥ 128.00")
        Field(
            label = "商品介绍",
            value = desc,
            onValueChange = { desc = it },
            hint = "材质、尺寸、成色、来历……",
            singleLine = false,
        )
        Field(
            label = "闲鱼链接（粘贴你那条宝贝的链接）",
            value = link,
            onValueChange = { link = it },
            hint = "https://www.goofish.com/item?id=xxxx",
        )

        BasicText(
            text = "选择模型文件 · 支持 glb/gltf/obj/fbx 与高斯泼溅 ply/spz/spz4/sog",
            style = TextStyle(color = Color(0xFF9BB0C9), fontSize = 16.sp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Color(0xFF16202E), RoundedCornerShape(14.dp))
                .padding(10.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (files.isEmpty()) {
                BasicText(
                    text = "models/ 或 shop/ 目录里还没有模型文件",
                    style = TextStyle(color = Color(0xFF8899AA), fontSize = 17.sp),
                )
            }
            files.take(24).forEach { f ->
                val on = picked?.name == f.name
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp)
                        .background(
                            if (on) Color(0xFF1F4A3E) else Color(0xFF1B2532),
                            RoundedCornerShape(10.dp),
                        )
                        .clickable { picked = f }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicText(
                        text = if (isSplatFile(f)) "◈ ${f.name}（高斯泼溅）" else f.name,
                        style = TextStyle(
                            color = if (on) Color(0xFF8CF0CE) else Color(0xFFCBD8E6),
                            fontSize = 18.sp,
                            fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                    )
                }
            }
        }

        val canAdd = picked != null
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(72.dp)
                .background(
                    if (canAdd) Color(0xFF38E1B0) else Color(0xFF2A3644),
                    RoundedCornerShape(36.dp),
                )
                .clickable(enabled = canAdd) {
                    val f = picked ?: return@clickable
                    val n = name.ifBlank { f.nameWithoutExtension }
                    val p = price.ifBlank { "面议" }
                    val de = desc.ifBlank { "新上架的展品 · ${f.name}" }
                    onAdd(n, p, de, link.trim(), f)
                    onClose()
                },
            contentAlignment = Alignment.Center,
        ) {
            BasicText(
                text = "摆上展架",
                style = TextStyle(
                    color = if (canAdd) Color(0xFF06251C) else Color(0xFF7C8A99),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
    }
}

@Composable
private fun Field(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    hint: String = "",
    singleLine: Boolean = true,
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText(text = label, style = TextStyle(color = Color(0xFF9BB0C9), fontSize = 16.sp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (singleLine) 56.dp else 92.dp)
                .background(Color(0xFF16202E), RoundedCornerShape(12.dp))
                .padding(horizontal = 14.dp, vertical = if (singleLine) 0.dp else 10.dp),
            contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart,
        ) {
            if (value.isEmpty() && hint.isNotEmpty()) {
                BasicText(
                    text = hint,
                    style = TextStyle(color = Color(0xFF5F7186), fontSize = 17.sp),
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onValueChange,
                singleLine = singleLine,
                textStyle = TextStyle(color = Color.White, fontSize = 19.sp),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}