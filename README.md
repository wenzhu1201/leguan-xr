# 乐逛XR · 头显版（PICO 空间购物店）

![乐逛XR 宣传图](docs/screenshots/00-poster.jpg)

在 PICO 头显里开的 VR 小店：人偶站在你面前，头上挂价签，右前方是商品信息卡，
手机上那一套「闲鱼 / B站小店」的卖货入口都在卡片里，点一下就能开网页去下单。

## 这是什么

- 平台：PICO OS 6.x（Android 16），包名 `com.itemshop.app`，应用名「乐逛XR」
- 空间模式：Stage（纯空间，不要窗口底板），人偶站在真实房间里
- 模型：VRM 1.0（可掰关节、手放下来的休息姿势），另有 glb/obj/fbx/ply/泼溅格式支持
- 商品来自你的店：开店时把 `shop.json`（店名、闲鱼链接、B站链接）和 `catalog.json`（商品清单）
  放在 `/sdcard/Android/data/com.itemshop.app/files/shop/`，模型放同目录

## 主要能力

- 「进别人的店」：局域网自动发现同网小店、IPv6 直连、以及带 https 公网隧道的房间（名字带「· 公网」）
- 商品卡片：上一件 / 下一件、改价、改这件自己的闲鱼链接、加购、语音留言
- 手持把玩：抓住人偶可以放大缩小、翻转
- 网页面板：内嵌可登录的闲鱼页面，可上下滚动、可前后移动
- 进店先选坐姿 / 站姿，再加载商品与右侧信息卡；预览尺寸与实际大小（人形 1:1 等身）可一键切换

## 界面

2026-12-30 起界面按 PICO Space Pro 的观感重做：浅色毛玻璃面板（24dp 圆角 + 1dp 描边）、
蓝色（`#2D6BFF`）主按钮、胶囊形按键、注视高亮，价签改成白底深字。
面板与按键位置见 `Board.kt`（`BKey` 表）与 `ShopWindow.kt`（`pagerPanel` / `infoPanel` / `pickPanel`）。

## 摆位规则（`ShopWindow.kt`）

- 坐姿视高 1.20 m、站姿 1.62 m；桌面高度 0.75 m；商品统一"顶齐眼下 0.08 m"
- 家具类预览退到 1.90 m，保证整件完整入画
- 关节人偶这类可拼装商品横向排开，每件按自身长度垂直居中，一眼看出待拼装
- 人形（VRM / 等身模型）切"实际大小"时按 1.66 m 身高、站到用户正前方居中，不遮挡右侧信息卡

## 编译

需要 JDK 21 + Android SDK（compileSdk 35）。PICO 的 Spatial SDK 用本地 aar，按 `local.properties` 指向你的 SDK 路径：

```
gradlew.bat assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

`assets/`（模型与商品清单，约 170 MB）不进仓库，见 `.gitignore`；本机放在工程目录下即可编译。

## 和电脑端的关系

电脑端「乐铺PC」当主机时，头显点「进别人的店」会看到 `店名 · 电脑 · 公网` 的房间，点进去就拉取电脑上的商品。
电脑端在另一个仓库：`lepu-pc`。

## 界面截图

在 PICO 头显里，人形商品站在你面前、价签挂头顶，右侧是信息卡：

| 青蛇 · 竹竹手作 | 套餐演示（一碗两碟） |
| --- | --- |
| ![青蛇](docs/screenshots/01-qingshe.jpg) | ![套餐](docs/screenshots/02-taocan.jpg) |

| 服装展示 | 关节人偶 · 可拼装 |
| --- | --- |
| ![服装展示](docs/screenshots/03-clothing.jpg) | ![关节人偶](docs/screenshots/04-doll.jpg) |

![布艺沙发](docs/screenshots/05-sofa.jpg)
## 这一版（v1.0.1）

- 工程改为 PICO CLI 官方 stage 模板（`pico-cli project create --sdk-type spatial --template stage` 生成，SDK 6.3.4），业务代码整份迁入
- 面板第一屏右侧新增「⏻ 退出」：点一下停语音并关掉应用
- 面板底部新增「— 最小化」：把店收到后台、回到 PICO 主界面，任务不杀，点图标就回店里
- 商品仍是 5 件（青蛇 / 套餐 / 服装展示 / 关节人偶 / 布艺沙发），千鸟格大衣、蝙蝠侠、超人不在包里
