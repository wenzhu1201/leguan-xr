package com.itemshop.app.content

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

private const val TAG = "ItemShop"

/**
 * 官方样例：打包进 APK 的 assets/samples 里放着 index.json + 每个样例的模型/语音。
 * 首次启动（还没有 catalog.json）时把它们摊到 files/shop/，并生成商品清单，
 * 这样头显一进店就能看到做好的样例，不用电脑端推文件。
 */
fun installSamplesIfNeeded(ctx: Context) {
    val dir = File(ctx.getExternalFilesDir(null), "shop").apply { mkdirs() }
    val cat = File(dir, "catalog.json")
    if (cat.isFile) {
        // 设备上已经有清单：按 APK 里这份「后台设置」整条覆盖同名的那些商品，
        // 这样电脑后台改完点「打包进 APP」再装，头显里看到的就是后台那份设置。
        syncFromAssets(ctx, dir, cat)
        return
    }
    runCatching {
        val idx = JSONObject(ctx.assets.open("samples/index.json").bufferedReader().use { it.readText() })
        val items = idx.optJSONArray("items") ?: JSONArray()
        val out = JSONArray()
        for (i in 0 until items.length()) {
            val e = materializeItem(ctx, dir, items.getJSONObject(i), i) ?: continue
            out.put(e)
        }
        cat.writeText(out.toString())
        writeShops(ctx, dir, idx)
        Log.i(TAG, "内嵌样例已铺好 ${out.length()} 件")
    }.onFailure { Log.w(TAG, "内嵌样例铺开失败: ${it.message}") }
}

/** 把一件内嵌样例摊到 files/shop/，返回它在 catalog.json 里的那一条 */
private fun materializeItem(ctx: Context, dir: File, o: JSONObject, i: Int): JSONObject? {
    return runCatching {
        // 可拼装商品：部件列表（后台上传的多个 glb/obj/fbx），模型没填就拿第一个部件当展示模型
        val partsArr = o.optJSONArray("parts")
        val partRels = if (partsArr == null) emptyList() else
            (0 until partsArr.length()).map { partsArr.optString(it) }.filter { it.isNotBlank() }
        val model = o.optString("model").ifBlank { partRels.firstOrNull() ?: "" }
        // 组合商品：一页并排 3 个人（各自带动作），自身不带单个展示模型
        val comboArr = o.optJSONArray("combo")
        val comboRels = if (comboArr == null) emptyList() else
            (0 until comboArr.length()).map { comboArr.optString(it) }.filter { it.isNotBlank() }
        val hasCombo = comboRels.size >= 2
        // 歌曲/台词这类商品没有模型，只有正片 + 逐字歌词：也要摆出来（立封面牌）
        if (model.isBlank() && o.optString("media").isBlank() && !hasCombo) return null
        val name = if (model.isBlank()) "" else File(model).name
        // 每件商品自己的文件名前缀：cover.png / play.mp3 这种同名文件不能互相覆盖
        val sid = (o.optString("cover").ifBlank { model }.ifBlank { comboRels.firstOrNull() ?: "" }.ifBlank { "s$i" }).substringBefore("/")
        if (name.isNotBlank()) {
            copyAsset(ctx, "samples/$model", File(dir, name))
        }
        var audioPath = ""
        val audio = o.optString("audio")
        if (audio.isNotBlank()) {
            val an = "$sid-" + File(audio).name
            copyAsset(ctx, "samples/$audio", File(dir, an))
            audioPath = File(dir, an).absolutePath
        }
        val extras = HashMap<String, String>()
        for (key in listOf("media", "wlrc", "pitch", "wave", "cover", "intro", "lip")) {
            val rel = o.optString(key)
            if (rel.isBlank()) continue
            runCatching {
                val fn = "$sid-" + File(rel).name
                copyAsset(ctx, "samples/$rel", File(dir, fn))
                extras[key] = File(dir, fn).absolutePath
            }.onFailure { Log.w(TAG, "样例附件 $rel 摊开失败: ${it.message}") }
        }
        // 部件：逐个摊到 files/shop/，写成绝对路径，拼装台直接读
        val partPaths = ArrayList<String>()
        partRels.forEachIndexed { k, rel ->
            runCatching {
                val fn = "$sid-p$k-" + File(rel).name
                copyAsset(ctx, "samples/$rel", File(dir, fn))
                partPaths.add(File(dir, fn).absolutePath)
            }.onFailure { Log.w(TAG, "部件 $rel 摊开失败: ${it.message}") }
        }
        // 组合：每个成员逐个摊到 files/shop/，写绝对路径，一页并排站
        val comboPaths = ArrayList<String>()
        comboRels.forEachIndexed { k, rel ->
            runCatching {
                val fn = "$sid-c$k-" + File(rel).name
                copyAsset(ctx, "samples/$rel", File(dir, fn))
                comboPaths.add(File(dir, fn).absolutePath)
            }.onFailure { Log.w(TAG, "组合成员 $rel 摊开失败: ${it.message}") }
        }
        JSONObject().apply {
            put("title", o.optString("title"))
            put("price", o.optString("price"))
            put("desc", o.optString("desc"))
            put("link", o.optString("link"))
            put("linkB", o.optString("linkB"))
            put("path", if (name.isBlank()) "" else File(dir, name).absolutePath)
            put("idx", i)
            if (audioPath.isNotBlank()) put("audio", audioPath)
            for ((k, v) in extras) put(k, v)
            put("spin", o.optBoolean("spin", true))
            put("anim", o.optBoolean("anim", true))
            put("seller", o.optString("seller"))
            if (o.has("rotY")) put("rotY", o.optDouble("rotY"))
            if (o.has("posX")) put("posX", o.optDouble("posX"))
            if (o.has("posY")) put("posY", o.optDouble("posY"))
            if (o.has("posZ")) put("posZ", o.optDouble("posZ"))
            if (o.has("scale")) put("scaleK", o.optDouble("scale"))
            if (o.has("scaleK")) put("scaleK", o.optDouble("scaleK"))
            if (partPaths.size >= 2) put("parts", JSONArray(partPaths.toList()))
            if (comboPaths.size >= 2) put("combo", JSONArray(comboPaths.toList()))
            for (k2 in listOf("comboRotY", "comboX", "comboScale", "comboH", "comboY", "comboZ")) {
                val a2 = o.optJSONArray(k2) ?: continue
                if (a2.length() > 0) put(k2, a2)
            }
            // 真实尺寸（米）：样例里写了就带过去，「实际大小」键按它 1:1 摆
            for (k3 in listOf("realW", "realH", "realD")) {
                if (o.has(k3)) put(k3, o.optDouble(k3))
            }
            // 标了「这是人」的（手办/雕像类 glb，没骨骼也不含服装词）：带过去，按人形摆
            if (o.has("human")) put("human", o.optBoolean("human", false))
        }
    }.onFailure { Log.w(TAG, "样例摊开失败 ${o.optString("title")}: ${it.message}") }.getOrNull()
}

private fun copyAsset(ctx: Context, assetPath: String, out: File) {
    ctx.assets.open(assetPath).use { ins ->
        out.parentFile?.mkdirs()
        out.outputStream().use { outs -> ins.copyTo(outs) }
    }
}

private fun writeShops(ctx: Context, dir: File, idx: JSONObject) {
    runCatching {
        val sels = idx.optJSONArray("sellers") ?: JSONArray()
        val so = JSONArray()
        for (i in 0 until sels.length()) {
            val s = sels.getJSONObject(i)
            so.put(JSONObject().apply {
                put("id", s.optString("id", "s$i"))
                put("name", s.optString("name"))
                put("city", s.optString("city"))
                put("avatar", s.optString("avatar"))
                put("xianyu", s.optString("xianyu"))
                put("bili", s.optString("bili"))
            })
        }
        File(dir, "sellers.json").writeText(so.toString())
        val shop = idx.optJSONObject("shop")
        if (shop != null) {
            val sj = JSONObject().apply {
                put("name", shop.optString("name"))
                put("city", shop.optString("city"))
                put("link", shop.optString("xianyu"))
                put("avatar", shop.optString("avatar"))
            put("wechat", shop.optString("wechat"))
            }
            File(dir, "shop.json").writeText(sj.toString())
        }
    }.onFailure { Log.w(TAG, "写店铺清单失败: ${it.message}") }
}

/**
 * 后台改完点「打包进 APP」，头显这边已存在 catalog 时也要真的按新设置走：
 * 同名的商品整条覆盖（介绍/价格/链接/模型/封面/语音/自动旋转/动作全按后台），
 * 头显自己另加的商品保持不动。
 */
private fun syncFromAssets(ctx: Context, dir: File, cat: File) {
    runCatching {
        val idx = JSONObject(ctx.assets.open("samples/index.json").bufferedReader().use { it.readText() })
        val items = idx.optJSONArray("items") ?: return
        val arr = JSONArray(cat.readText())
        var changed = 0
        for (i in 0 until items.length()) {
            val o = items.getJSONObject(i)
            val title = o.optString("title")
            if (title.isBlank()) continue
            val fresh = materializeItem(ctx, dir, o, i) ?: continue
            var hit = -1
            for (j in 0 until arr.length()) {
                if (arr.getJSONObject(j).optString("title") == title) {
                    hit = j
                    break
                }
            }
            if (hit >= 0) {
                // 头显本机后台改过这件（edited）：以店里改的为准，别让新 APK 里的样例把它盖回去
                if (arr.getJSONObject(hit).optBoolean("edited", false)) {
                    Log.i(TAG, "样例同步：$title 本机改过，保留不动")
                    continue
                }
                val prev = arr.getJSONObject(hit)
                fresh.put("idx", prev.optInt("idx", i))
                // 下架 ≠ 删除：后台点了下架的商品，样例同步只换素材，不许把「下架」顶成上架
                if (prev.optBoolean("off", false)) fresh.put("off", true)
                if (prev.optBoolean("local", false)) fresh.put("local", true)
                arr.put(hit, fresh)
            } else {
                arr.put(fresh)
            }
            changed++
        }
        // 后台里已经没有的商品：从店里撤掉（头显本地自己加的 local 除外）
        val titles = HashSet<String>()
        for (i in 0 until items.length()) {
            val tt = items.getJSONObject(i).optString("title")
            if (tt.isNotBlank()) titles.add(tt)
        }
        val kept = JSONArray()
        var dropped = 0
        for (j in 0 until arr.length()) {
            val o2 = arr.getJSONObject(j)
            val keepIt = o2.optBoolean("local", false) ||
                o2.optBoolean("off", false) ||
                titles.contains(o2.optString("title"))
            if (keepIt) {
                kept.put(o2)
            } else {
                dropped++
            }
        }
        if (changed > 0 || dropped > 0) {
            cat.writeText((if (dropped > 0) kept else arr).toString())
            writeShops(ctx, dir, idx)
            Log.i(TAG, "内嵌样例同步：$changed 件按后台更新，撤掉 $dropped 件")
        }
    }.onFailure { Log.w(TAG, "同步样例失败: ${it.message}") }
}
