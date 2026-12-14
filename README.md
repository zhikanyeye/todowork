<div align="center">

# 🍅 洋柿子ToDo

### 把每一件大事，拆成一个又一个 25 分钟

一款 Android 原生专注管理应用。番茄钟 × 任务清单 × 沉浸壁纸 × 环境白噪音，
用克制的界面，守住你完整的心流。

[![License](https://img.shields.io/badge/License-Apache_2.0-blue.svg)](LICENSE)
[![Android](https://img.shields.io/badge/Android-7.0%2B-3DDC84.svg?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack_Compose-7F52FF.svg?logo=kotlin&logoColor=white)](https://developer.android.com/compose)
[![CI](https://github.com/zhikanyeye/todowork/actions/workflows/build.yml/badge.svg)](https://github.com/zhikanyeye/todowork/actions/workflows/build.yml)
[![Release](https://img.shields.io/github/v/release/zhikanyeye/todowork?include_prereleases&label=release)](https://github.com/zhikanyeye/todowork/releases/latest)

</div>

---

## ✨ 功能一览

### ⏳ 番茄钟 · 一呼一吸都有节奏
- **三种周期**：工作 / 短休息 / 长休息，每 4 个番茄自动进入长休息
- **倒计时与正向计时** 双模式，正计时记录真实的专注时长
- **墙钟锚定**：息屏、Doze 下计时依然精准，不会偷跑也不会停表
- **会话快照**：计时开始时固定任务归属与时长，途中切任务、改任务或删任务都不会记错番茄
- **进程重建恢复**：页面或进程重建后，按持久化时间锚点恢复有效会话，预算到期时间不重复记账
- 最后 10 秒滴答提示，完成时叮咚一声，温柔收尾

### 📝 任务管理 · 每件事都有自己的节奏
- 分类管理（工作 / 学习 / 生活 / 其他），番茄数预估与完成统计
- **每个任务可单独设置番茄时长**——写论文 45 分钟，回消息 15 分钟，互不将就；工作/短休/长休可分别保留「跟随系统」
- 到期日期自动同步至**系统日历**：从设定日起每天一条全天行程，直到到期日
- 日历事件使用 UTC 全天规则与 `DURATION=P1D`，跨时区、跨夏令时、同日到期均正确
- 只修改本应用自己的日历事件，不误删其他日程；任务编辑、完成、删除时同步维护

### 🎨 沉浸模式 · 让世界只剩你和这件事
- 程序化动态壁纸：晨曦森林、深空星云、窗前夜雨、温暖可可，无需下载零体积
- 自定义壁纸、自定义背景音乐，打造你的专属心流角落
- 全屏隐藏系统栏，竖屏显示大字时钟和进度环，横屏显示双栏时钟
- **沉浸页白名单入口**：右上角玻璃质感按钮打开应用面板，点击直接进入白名单应用，计时不中断
- **一言轮转**：沉浸页自动拉取公开一言接口，30 秒淡入淡出轮换并显示出处；断网时使用缓存与本地语句

### 🎵 环境音 · 在声音里安定下来
- 实时合成白噪音和棕噪音，支持无限循环
- 真实录音：咖啡馆清晨、翻动书页、风铃、鸟鸣花园，高保真更自然
- 可导入本地音频，沉浸页短按切换背景音、长按打开声音列表，也支持合成滴答声

### 🔒 严格模式 · 温柔而坚定的守护者
- 专注中切出应用会被拉回，配合免打扰、通知拦截，筑起专注结界
- 误触保护：音量键等系统界面不会触发警报，确认违规才提醒
- 警报最多响两次即转静默，回到专注页立即静音 + 3 秒缓冲横幅
- 白名单应用一键直达，放弃专注需 8 秒倒计时确认（可取消）
- 生命周期回调带 generation 校验，旧延迟警报不会在回页后再次误触发
- 服务停止/强制退出时统一清理 WakeLock、Handler 回调与临时白名单授权，不留幽灵锁定

### ☁️ 数据与更新 · 你的努力不会丢
- JSON 备份文本一键复制，云端备份码跨设备恢复
- 直接读取数据库快照导出，避免漏掉最新记录；恢复等待事务完成后才提示成功
- 备份格式带版本与结构校验，拒绝空对象、HTML 错误页、损坏或部分缺失数据
- 日历事件 ID 属于单台设备，不写入备份，跨设备恢复不会误操作目标机上的其他日程
- 多渠道云端存储自动回退，备份码带来源校验；旧备份码持续兼容
- 启动时自动检查 GitHub Releases，新版本弹窗支持下载 APK，设置页可手动检查或直接查看发布页

---

## 📊 专注统计

按天 / 周 / 月 / 年四个维度回顾你的专注：
- **热力图**：每一天的投入深浅可见，坚持是最好的勋章
- **趋势曲线**：专注时长的起承转合，见证习惯的养成
- **分类饼图**：时间去哪儿了，一图了然

---

## 🛠️ 技术栈

| 层 | 选型 |
|---|---|
| 语言 | Kotlin |
| UI | Jetpack Compose · Material 3 · 动态取色 |
| 架构 | MVVM · 单 Activity 多页面 |
| 数据 | Room (KSP) · SharedPreferences |
| 异步 | Kotlin Coroutines · Flow |
| 网络 | OkHttp（云备份 / GitHub Releases 更新检测） |
| 图像 | Coil |
| 测试 | JUnit · Robolectric · Roborazzi 截图测试 |
| 构建 | Gradle Kotlin DSL · Version Catalog |

<details>
<summary>📁 项目结构</summary>

```
app/src/main/java/com/yangshizi/todo/
├── MainActivity.kt                 # 入口：底部导航、生命周期联动、更新弹窗
├── data/
│   ├── audio/                      # 合成环境音 / 滴答声 / 真实录音播放
│   ├── database/                   # Room：任务与专注日志（含版本迁移、sessionId 唯一索引）
│   ├── quote/                      # 一言拉取、缓存与离线兜底
│   ├── repository/                 # 数据仓储
│   ├── sync/                       # 日历同步（事件规划/所有权校验）、云备份传输与格式校验
│   ├── timer/                      # 计时会话快照、持久化与跨进程恢复
│   └── update/                     # GitHub Releases 更新检测与资产筛选
├── service/                        # 严格模式：前台保活、无障碍拦截、悬浮锁屏、通知拦截、白名单
└── ui/
    ├── screens/                    # 专注 / 任务 / 统计 / 设置 / 动态壁纸
    ├── theme/                      # 主题 + UiKit 设计令牌
    └── viewmodel/                  # 番茄钟业务状态机
```

</details>

---

## 🚀 快速开始

### 环境要求
- Android Studio（Hedgehog 及以上）
- JDK 21（与 CI 一致；使用仓库中的 Gradle Wrapper）
- Android SDK 36，minSdk 24（Android 7.0 及以上设备可安装）

### 本地运行
1. 克隆仓库，用 Android Studio 打开项目根目录，等待 Gradle 同步
2. 从 `debug.keystore.base64` 还原 debug 签名：
   ```bash
   base64 -d debug.keystore.base64 > debug.keystore
   ```
3. 选择设备，运行 `app`

### 构建发布包
```bash
export STORE_PASSWORD=你的密钥库密码
export KEY_PASSWORD=同上
./gradlew :app:assembleRelease
```

### CI 验证与正式发布

- 分支 push、Pull Request 和手动运行只执行 `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug`，上传 Debug APK 与验证报告；不会读取发布签名密钥或发布 Release。所有构建使用 JDK 21 和 `./gradlew`。
- 在 GitHub 配置 `release` Environment，只允许受保护的 `v*` tags，建议启用人工审批。将 `UPLOAD_KEYSTORE_BASE64`、`STORE_PASSWORD`、`KEY_PASSWORD` 放在该 Environment 的 secrets 中；签名 alias 保持现有 `upload`。通过仓库 ruleset 禁止发布 tag 被强推、移动或删除。
- 发布前由维护者更新 `app/build.gradle.kts` 中的 `versionName` 和 `versionCode`：tag 必须严格为 `vMAJOR.MINOR.PATCH`，与 `versionName` 完全一致，不允许前导零、预发布或 build metadata；版本号高于已发布的最高正式版本，且 `versionCode` 严格递增。
- 完成分支验证与代码审查后，对要发布的提交创建全新的 tag 并推送，例如准备发布 `1.3.0` 时：
  ```bash
  git tag v1.3.0
  git push origin v1.3.0
  ```
  只有 tag push 会进入发布 job，且必须先通过 Debug 测试、lint 和构建。普通分支或手动运行不会发布。
- CI 使用上一正式 Release 的 `version-metadata.json` 校验 `versionCode`；历史 Release 没有该附件时，读取其 tag 对应的 `app/build.gradle.kts`。历史信息无法验证时直接失败，不猜测、不跳过；首次正式发布只要求合法的正整数版本码。
- 正式附件使用 ASCII 文件名 **`YangshiziToDo-v{versionName}.apk`**，同时附带 `version-metadata.json`（schemaVersion、tag、versionName、versionCode、commit）。Release 标题仍为 **洋柿子ToDo v{versionName}**。CI 会校验构建输出的版本信息，并且不会创建或移动 tag、覆盖已有 Release 或附件。已发布的 tag 不应重跑发布；后续修正使用新的版本与 tag。
- 应用内更新检测遍历 GitHub Releases，只选择有效稳定 tag 的最高 SemVer，不依赖发布时间或 `latest` 标记；忽略 draft、prerelease 和 debug/unsigned APK，只信任当前仓库的 HTTPS 发布链接。通用 APK 优先，无法兼容所有设备的 ABI 分包不作为自动下载目标；没有可信 APK 时仍可打开该版本发布页。

---

## 🔐 权限说明

| 权限 | 用途 |
|---|---|
| `INTERNET` | 云端备份恢复、更新检测 |
| `POST_NOTIFICATIONS` | 专注计时常驻通知（Android 13+ 运行时申请） |
| `VIBRATE` | 番茄完成与严格模式提醒 |
| `READ/WRITE_CALENDAR` | 任务同步至系统日历 |
| `ACCESS_NOTIFICATION_POLICY` | 专注时开启系统免打扰 |
| `SYSTEM_ALERT_WINDOW` | 严格模式锁屏浮层 |
| `PACKAGE_USAGE_STATS` | 严格模式前台应用检测（需在系统设置授权） |
| 无障碍服务 | 严格模式拦截应用切换（需在系统设置手动开启） |

除通知权限外，敏感权限均在「系统」页提供一键跳转授权入口，不授权不影响基础功能。

---

## 📦 下载

前往 [**Releases**](https://github.com/zhikanyeye/todowork/releases/latest) 下载最新版
**YangshiziToDo-vX.Y.Z.apk**。

每次发布新版本后，旧版本应用会在启动时检查更新。发布页标记了当前稳定版本。

---

## 📄 开源协议

本项目基于 [Apache License 2.0](LICENSE) 开源。
你可以自由使用、修改和分发，请保留版权与协议声明。

---

<div align="center">

**专注不是苦役，是把时间还给自己。**

Made with 🍅 and Kotlin

</div>
