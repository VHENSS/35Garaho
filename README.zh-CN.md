[English](README.md) | **简体中文** | [日本語](README.ja.md)

# 35Garaho

**AI 生成文档说明：本仓库三份 README（`README.md`、`README.zh-CN.md`、`README.ja.md`）全部由 AI（dsh / DeepSeek Harness）根据作者说明、源码与项目记录生成。作者负责项目与发布决定；文中事实与数字已对照源码和发布产物核对。**

**一款为日系翻盖手机和实体按键设备设计的磁贴式 Android 桌面。**  
包名：`zes.grh` · Android 5.0+ / 4.x / 2.x 三个版本 · 多种界面语言 · 无广告、无统计、无账号。

![Android 5.0+ / 4.x / 2.x](https://img.shields.io/badge/Android-2.2%20to%2015-3DDC84)
![界面语言](https://img.shields.io/badge/界面语言-多种-4C8BF5)
![许可](https://img.shields.io/badge/许可-PolyForm%20Noncommercial%201.0.0-orange) ![商用](https://img.shields.io/badge/商用-不允许-red) ![AI 生成文档](https://img.shields.io/badge/文档-AI%20生成-orange)
![无广告与统计](https://img.shields.io/badge/广告%20%2F%20统计-无-brightgreen)

**快速链接：** [下载](https://github.com/VHENSS/35Garaho/releases/latest) · [软件截图](#软件截图) · [实测设备](#实测设备与兼容性) · [功能](#功能) · [从源码构建](#从源码构建) · [更新日志](CHANGELOG.md) · [许可协议](LICENSE) · [第三方组件与数据源](THIRD_PARTY_NOTICES.md)

---

## 这是什么

35Garaho 是一款面向 **日系翻盖手机（Garaho / ガラホ）及其他实体按键竖屏 Android 设备** 的桌面启动器。它把主屏做成一块可以自由排布的磁贴网格，并尽量让首页、应用抽屉、设置、天气和备份这些常用操作都能只用实体按键完成：方向键移动焦点，确定键执行，四个软键随场景变化，数字键可以直接选中或启动磁贴，返回键逐级返回。设备带触摸屏时，触摸操作同样可用。

之所以做这个项目，是因为常见的 Android 桌面默认按触摸操作设计，放到只有 320dp 宽、带方向键的翻盖手机上并不顺手。翻盖手机需要的是大块的时钟和天气磁贴、一眼能看懂当前每个软键在做什么的底栏，以及不用摸屏幕也能进入设置、抽屉和天气详情的方式。与此同时，它也可以作为普通 Android 桌面使用——在触摸手机上主要用触摸、在平板上当磁贴桌面，同样没有问题。

这是一个独立项目：没有账号体系，不接入广告、统计或崩溃上报 SDK，也没有云同步。项目分为三个版本，让较老的硬件也能运行同一套思路的轻量实现（见[下载与版本说明](#下载与版本说明)）。

### 设计思路与视觉灵感

桌面布局在信息密度和磁贴网格排布上受到经典磁贴界面（例如 Windows Phone）的启发：用紧凑的网格、清楚的层级、克制的文字和直接放在桌面上的信息来组织入口。35Garaho 把这个思路放到小尺寸竖屏按键手机上重新实现，采用平直、克制的 Material Design 2 视觉语言，优先使用 Android 系统 API 和原生窗口动画；代码、图标、天气插画与 VHENSSans 字体均为本项目制作，字体设计受到作者多年前接触过的经典几何无衬线字体影响。

本项目不是任何现有桌面的移植或复刻，也与 Microsoft 无关。Windows Phone、Microsoft、Metro、Android、Google 等名称均为其各自权利人的商标，详见[商标与独立性](#商标与独立性)。

---

## 软件截图

公开图库共 18 张截图，均在 KYF42（480 × 854）上以 Android 5.0+ 版本、简体中文界面截取，覆盖扁平浅灰、新拟态深色、现代风与桌面设置四组。图片以去除元数据的 PNG 存放在 `docs/screenshots/`。这组截图没有显示状态栏，出现的应用仅为 LK Health、ZESLauncher、アトモ天気 三款。部分画面截取于较早的 0.1.0 构建。应用名称、图片与新鲜度说明见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

### 扁平 / 浅灰

| 桌面 | 应用抽屉（宫格） | 应用抽屉（列表） |
|---|---|---|
| [<img src="docs/screenshots/01-flat-light-home.png" width="230" alt="扁平浅灰桌面：时钟、天气、音乐磁贴与三款应用">](docs/screenshots/01-flat-light-home.png) | [<img src="docs/screenshots/02-flat-light-drawer-grid.png" width="230" alt="扁平浅灰应用抽屉（宫格）">](docs/screenshots/02-flat-light-drawer-grid.png) | [<img src="docs/screenshots/03-flat-light-drawer-list.png" width="230" alt="扁平浅灰应用抽屉（列表）">](docs/screenshots/03-flat-light-drawer-list.png) |
| **控制中心** | **天气详情（JMA）** |  |
| [<img src="docs/screenshots/04-flat-light-control-center.png" width="230" alt="扁平浅灰控制中心">](docs/screenshots/04-flat-light-control-center.png) | [<img src="docs/screenshots/05-flat-light-weather-jma.png" width="230" alt="天气详情：JMA 预报与出处">](docs/screenshots/05-flat-light-weather-jma.png) |  |

### 新拟态 / 深色

| 桌面 | 应用抽屉（宫格） | 应用抽屉（列表） |
|---|---|---|
| [<img src="docs/screenshots/06-neumorphism-dark-home.png" width="230" alt="新拟态深色桌面">](docs/screenshots/06-neumorphism-dark-home.png) | [<img src="docs/screenshots/07-neumorphism-dark-drawer-grid.png" width="230" alt="新拟态深色应用抽屉（宫格）">](docs/screenshots/07-neumorphism-dark-drawer-grid.png) | [<img src="docs/screenshots/08-neumorphism-dark-drawer-list.png" width="230" alt="新拟态深色应用抽屉（列表）">](docs/screenshots/08-neumorphism-dark-drawer-list.png) |
| **控制中心** |  |  |
| [<img src="docs/screenshots/09-neumorphism-dark-control-center.png" width="230" alt="新拟态深色控制中心">](docs/screenshots/09-neumorphism-dark-control-center.png) |  |  |

### 现代风

| 设置首页 | 外观与主题 | 控制中心 |
|---|---|---|
| [<img src="docs/screenshots/10-modern-settings.png" width="230" alt="现代风设置首页">](docs/screenshots/10-modern-settings.png) | [<img src="docs/screenshots/11-modern-appearance.png" width="230" alt="现代风外观与主题页">](docs/screenshots/11-modern-appearance.png) | [<img src="docs/screenshots/12-modern-control-center.png" width="230" alt="现代风控制中心">](docs/screenshots/12-modern-control-center.png) |

### 桌面设置

| 布局：网格与行列 | 布局：间距与边距 | 图标与标签 |
|---|---|---|
| [<img src="docs/screenshots/13-desktop-layout-grid.png" width="230" alt="桌面布局：网格预设与行列">](docs/screenshots/13-desktop-layout-grid.png) | [<img src="docs/screenshots/14-desktop-layout-spacing.png" width="230" alt="桌面布局：间距与边距">](docs/screenshots/14-desktop-layout-spacing.png) | [<img src="docs/screenshots/15-desktop-icons-labels.png" width="230" alt="图标与标签：标签显示与大小">](docs/screenshots/15-desktop-icons-labels.png) |
| **图标轮廓与前景缩放** | **时钟布局编辑器** | **备份与预设** |
| [<img src="docs/screenshots/16-desktop-icon-shape.png" width="230" alt="图标与标签：图标轮廓与前景缩放">](docs/screenshots/16-desktop-icon-shape.png) | [<img src="docs/screenshots/17-desktop-clock-editor.png" width="230" alt="时钟布局编辑器">](docs/screenshots/17-desktop-clock-editor.png) | [<img src="docs/screenshots/18-desktop-backup.png" width="230" alt="备份与预设">](docs/screenshots/18-desktop-backup.png) |

---

## 下载与版本说明

正式安装包通过 [GitHub Releases](https://github.com/VHENSS/35Garaho/releases/latest) 发布，源码仓库本身不放 APK。发布附件统一使用 `35Garaho-Android<版本>-release.apk` 的命名。

| 版本 | 适配系统 | minSdk / targetSdk | 实现方式 | 发布文件 | 大小 | SHA-256 |
|---|---|---:|---|---|---:|---|
| **Android 5.0+（主线）** | Android 5.0 及以上 | 21 / 35 | Kotlin、AndroidX、Gradle | `35Garaho-Android5.0-release.apk` | 7,827,664 B | `3eb92fac815459135cc217d87f27a17ecb24eff4e01c8e946a351529b91bdfad` |
| **Android 4.x（Legacy）** | Android 4.0–4.4 | 14 / 19 | 纯 Java，SDK 构建工具 | `35Garaho-Android4.x-release.apk` | 2,964,822 B | `0f913f7f84e4607126bb7ca1a750be0421f814ca93de83e1f8407520350f083b` |
| **Android 2.x（Ultra-Legacy）** | Android 2.2–2.3 | 8 / 10 | 纯 Java，SDK 构建工具 | `35Garaho-Android2.x-release.apk` | 2,956,686 B | `4e987dd506d32ffd62f311cd91a07126aff56b6c907b9989d80ae52a1ec89525` |

- Android 5.0+ 是功能完整的主线版本（versionName `0.1.2`）。Android 4.x / 2.x 是兼容版本，在旧系统允许的范围内保留同样的桌面、按键、设置、天气、备份和多语言模型（versionName 分别为 `0.1.2-android4` / `0.1.2-android2`）。
- 三个版本的包名都是 `zes.grh`，同一台手机同一时间只能安装一个。换档位前请先卸载旧档位；同档升级可用 `adb install -r -d`。
- 最新 Release 附带的三个 APK 就是当前正式发布集，`SHA256SUMS.txt` 只列出翻盖机这三个文件。5.0+ 使用 v1 + v2 + v3 签名，4.x 使用 v1 + v2，2.x 仅 v1。
- 安装前可先校验：

```sh
shasum -a 256 -c SHA256SUMS.txt
# 或：sha256sum -c SHA256SUMS.txt
```

每个正式版本都以对应的源码 commit 打 tag。上面的哈希对应由本源码树使用项目签名密钥构建的发布附件；在自己的机器上重新编译时，即使代码完全一致，也可能因构建时间戳和签名元数据不同而得到不同的 APK 哈希。

---

## 功能

以下以 Android 5.0+ 主线版本为准。Android 4.x / 2.x 在旧系统 API 允许的范围内实现相同的核心桌面、按键导航、设置、天气、备份和多语言模型，差异见[已知问题与边界](#已知问题与边界)。

### 实体按键与导航

- **按键优先的桌面**：方向键进入磁贴选择态，确定键打开当前磁贴，返回键逐级退出；首页默认态下四个硬件软键分别对应通知、桌面编辑、应用抽屉、控制中心与设置。设置页、选择器、编辑器也都能用同一套按键完成操作。
- **按键学习与诊断**：首次启动有设置向导，设置里还提供按键学习、按键录制和按键测试页面，用来适配不同 OEM 的键码。内置 KYOCERA、FUJITSU、SHARP 和通用按键配置，专用键也可以重新映射。
- **数字键**：数字键可按数字位置选中磁贴；搜索和文本输入使用共享的多击输入模型，支持 T9 / 电话键盘式输入。磁贴上可以显示可选的数字快捷角标。
- **触摸、触控板与指针**：触摸屏机型支持点击、长按和滚动；光学触控板、轨迹球等指针输入可以映射为方向键移动（`TouchpadDpadSettings`）。
- **软键栏**：应用自绘的底部软键栏会随场景切换标签（首页默认态、首页选中态、抽屉、菜单、编辑器、搜索等），在 OEM 提供原生软键的设备上也可以跟随系统软键。底栏可以在桌面默认隐藏，进入磁贴选择、状态栏焦点、编辑、移动/缩放、菜单、抽屉、控制中心、设置等操作时再显示；也可以在桌面完全隐藏，连磁贴选择和状态栏焦点时也不显示，只在编辑流程及抽屉、控制中心、设置、编辑器等非桌面界面显示。通知面板由系统 SystemUI 接管。隐藏底栏不会影响实体按键和软键操作。
- **挂机键**：挂机/结束通话键可以按配置执行返回桌面、锁定或专用快捷键等动作，具体行为取决于按键配置。

### 磁贴桌面与布局

- **网格与磁贴**：默认竖屏 3 × 4 网格，支持 1–16 行/列、四向边距、横纵间距、连续竖向滚动和网格预设。磁贴可以移动、缩放、隐藏或移除；锁定后可以防止误编辑。
- **自适应标签**：应用名称使用内置 VHENSSans 字体，设置中可在 7–36sp 之间调整标签字号。为避免 `ZESLauncher` 这类长名称被截断，桌面标签基准上限为 13sp，仍放不下时会自动向 9sp 缩小，最后才显示省略号。
- **无文字模式与单磁贴样式**：可以隐藏全部应用名或单个磁贴标签，只显示图标；磁贴背景透明度支持全局与单个磁贴分别设置。2 × 1、4 × 2、1 × 2、2 × 4 矩形磁贴有独立元素与网格编辑器。
- **图标**：可选择已安装的图标包（支持 ADW/Nova/TeslaCoil 主题 intent 及普通图标包），设置图标形状、统一轮廓、圆角、前景缩放、背景着色和阴影。单个应用的图标可以从图标包选择，也可以导入 PNG/JPG/ICO。
- **壁纸与文字**：纯色、系统壁纸或自选图片；自定义图片可调压暗；可开关标签、切换自动/浅色/深色/预设/RGB 自定义文字色，并支持文字阴影与描边。应用抽屉有独立的标签与背景设置。
- **桌面小组件**：内置时钟、日历、闹钟、天气、音乐、控制类磁贴，以及第三方 AppWidget；每种尺寸有独立布局和元素编辑器。

### 内置小组件与日常工具

- **时钟**：多文字块编辑器，支持时间、秒、日期、星期、年份、自定义格式和纯文本块；每个块可单独设置字体、字重、字号、最大宽度、字距、透明度、对齐、偏移、旋转和颜色。2 × 2、4 × 2、4 × 4 各自保存布局。
- **日历**：月历网格，可选显示年/月标题、系统日程圆点和列表；支持设置周起始日、每年或一次性的额外假日，以及按尺寸保存的布局。
- **闹钟**：显示系统下一个闹钟的时间、星期和倒计时；只读取系统闹钟并打开时钟应用，不另外维护一套闹钟数据库。
- **天气**：六种数据源（见下文），显示当前天气、最高/最低温、湿度、风速、可得的降水概率、多日预报和详情页。日本境内地点只使用日本气象厅官方预报；AMeDAS 实况与预报分开展示。
- **音乐**：播放/暂停、上一首/下一首、音量、专辑封面和文字说明；使用可选的通知使用权。不读取或保存通知内容。
- **控制与快捷控制**：亮度与音量按钮、快捷开关磁贴，以及可用按键操作的控制中心页面。亮度调节需要可选的“修改系统设置”权限。
- **锁屏页**：可选的桌面自带锁屏（不是 Android 系统锁屏），支持时钟/日期布局、元素编辑、遮罩/蒙版、解锁手势，以及状态栏和导航栏的独立显示开关。
- **设置向导**：首次启动可以选择默认配置、自定义配置，或从 `.vhlbackup` 备份恢复。

### 应用抽屉与快速搜索

- **抽屉模式**：宫格或列表布局，可调行列数、图标大小和标签，支持排序、自由移动顺序、隐藏应用（仍可在隐藏应用管理页找到），以及滚动位置提示。
- **全文搜索**：在抽屉里打开搜索页，可按应用名称、读音（T9 / 拼音 / 假名）匹配；结果行用强调色加粗显示匹配部分。在抽屉里直接开始打字可以进入搜索。
- **搜索背景**：在“跟随桌面背景”模式且抽屉背景不透明度为 100% 时，搜索页会沿用抽屉自己的背景绘制和文字颜色，切换时不会突然换底色。抽屉背景半透明（低于 100%）时会回退到统一的跟随桌面背景，以保证可读性。
- **搜索动效**：搜索页使用与其他面板一致的打开/关闭动画；动效设为“无”、全局关闭动画或低配模式时为 0ms。

### 主题、配色与视觉模式

- **材质风格**：Flat、Neumorphism、Glassmorphism、Modern。Flat 包含为 KYF42 系统栏调校的默认浅灰外观；Neumorphism 提供底色与浮雕参数；Glassmorphism 支持背景模糊、饱和度和透明度；Modern 使用透底磁贴叠在系统壁纸上。
- **桌面与应用明暗**：桌面明暗和应用内界面明暗都可以选跟随系统、浅色、深色或浅灰色。“跟随应用内明暗”背景模式使用应用内界面明暗设置。
- **界面背景模式**：两个明确选项：
  - **跟随应用内明暗**——设置、对话框和编辑器使用选定的应用内明暗，以纯色表面显示。
  - **跟随桌面背景**——内部页面共用桌面/首页背景，并可调整模糊程度和界面文字颜色。处于该模式时，只要调整“应用内界面明暗”，就会自动切到“跟随应用内明暗”，让选择立即生效。
- **强调色与形状**：预设强调色或自定义颜色；磁贴、窗口和屏幕圆角；可选的软件虚拟底部软键栏；状态栏图标颜色（自动/深色/浅色）。
- **背景规则**：跟随桌面背景时会使用保证文字可读的对比度遮罩；首页菜单和搜索页会把同一背景铺满整个窗口，不再出现只在顶部有一条实色标题块的情况。

### 动效与系统动画

- **系统动画优先**：Android 5.0+ 优先使用设备固件支持的原生窗口动画，对特定 OEM/API 组合（如 F-03L API 27 和 API 21–22 机型）使用视图滑动兜底。
- **面板样式**：顶层入口（设置根页、控制中心、天气/音乐根页）可选择底部滑入/滑出、居中缩放、侧滑、淡入淡出或无动画。设置子页、内部选择器、数字编辑器和确认框保持 0ms 即时切换，避免在面板内部层层叠加转场。
- **菜单与搜索动效**：桌面编辑/添加菜单、长按应用/磁贴菜单、移动/手势菜单和抽屉搜索使用统一的面板打开/关闭动画；语言选择等内部单选菜单保持即时。
- **应用启动与关闭动画**：居中缩放、遮罩/翻转磁贴、原生转场，以及在固件允许时的无动画选项。焦点移动/吸附、滚动、按键反馈和软键反馈动画都可以关闭；“全部动画关闭”和低配模式会全局停用它们。
- **动画缩放**：面板和窗口转场遵循系统的动画缩放设置，详见[最佳体验建议](#最佳体验建议)。

### 备份、诊断与多语言

- **`.vhlbackup` 归档**：流式 ZIP 格式，包含 `manifest.json`、`settings.json`、`layout.json`，以及壁纸、图标、可选导入字体和可选天气私密数据等独立二进制条目。可以选择要导出/恢复的分组和叶项；恢复前校验大小、条目名和结构；旧版 v1 JSON 布局仍可导入。
- **本地预设**：在设备上保存和应用命名的布局/外观快照，随细粒度备份的布局/偏好设置分组一起迁移。
- **诊断与权限**：权限与诊断页汇总可选权限和默认桌面状态；隐藏应用管理、图标缓存重建和重置工具都在设置中。
- **多语言**：支持多种界面语言，具体列表以应用内语言选择器为准。Legacy 的新设置文案也覆盖同一组语言，部分翻译有少量英文回退。
- **无后台负担**：不含广告、统计、崩溃上报 SDK 或云账号；天气只在桌面可见时按刷新间隔更新，没有常驻后台天气服务。

---

## 最佳体验建议

> [!IMPORTANT]
> **请保持 Android 的动画缩放开启。** 想看到面板转场和应用启动/关闭动画，请进入手机的 **开发者选项**，确认三项动画缩放都处于开启状态，并设为 **1x 或更高**。不要关闭，也不要设为 0.5x——这同样会缩短或禁用桌面自身的窗口动画。
>
> - **English:** Window animation scale · Transition animation scale · Animator duration scale
> - **简体中文:** 窗口动画缩放 · 过渡动画缩放 · 动画程序时长缩放
> - **日本語:** ウィンドウアニメスケール · トランジションアニメスケール · Animator 再生時間スケール

另外两项设置值得了解：

- **界面背景模式**里，“跟随桌面背景”让内部页面共用桌面背景，“跟随应用内明暗”使用应用内明暗设置，可以随时切换。
- 想让搜索页完全沿用抽屉背景，请把抽屉背景不透明度设为 100%；低于 100% 时会按设计回退到跟随桌面背景。

---

## 实测设备与兼容性

目前只在以下三台手机上做过实机测试：

| 设备 | Android | 说明 |
|---|---|---|
| 京瓷 **KYF42** | Android 10（API 29），480 × 854 | Android 5.0+ 主线版本的主要测试机 |
| 京瓷 **KYF31** | Android 5.1（API 22），480 × 854 | 用于 Android 4.x / 2.x Legacy 版本 |
| 富士通 **arrows ケータイ F-03L** | Android 8.1（API 27），480 × 854 | 使用较早的 Android 5.0+ 版本做过测试 |

- 其他翻盖手机、按键手机和 Android 设备都**没有实测过**。键码、软键行为和运营商限制会因 OEM 与固件而不同；如果和你的机型对不上，欢迎在 Issues 里附上机型、Android 版本和按键映射反馈。
- Android 4.x / 2.x Legacy 版本在 KYF31 上构建和测试；没有真正的 Android 2.x / 4.x 老机器可用于实测，详见[已知问题与边界](#已知问题与边界)。
- Android 5.0+ 已在 KYF42 上验证配色、搜索背景、动效、菜单和桌面字号等行为。多语言 Legacy 包由于 KYF31 在验证期间不可用，实机验证有限；当前 5.0+ 版本也还没有重新装到 F-03L 上复测。

---

## 已知问题与边界

- **不同手机的键码不一样。** 如果软键、菜单键或特殊键和默认不一致，请在设置里运行按键学习向导，并选择最接近的 OEM 配置；部分专用键的长按行为还取决于厂商固件。
- **Legacy 版本能力较少。** Android 4.x / 2.x 的系统能力少于 Android 5.0+（例如没有完整的 Modern 壁纸模型、没有独立搜索页，部分主题/设置页仍是旧版）。部分旧 Legacy 面板和对话框仍带有旧的双语或英文文案；多语言 Legacy 资源包实机验证有限；非英文 Legacy 设置中仍有 6 条已知的英文回退文案。
- **运营商/OEM 限制。** 部分运营商锁定的翻盖手机限制第三方桌面：默认桌面的保持、电池优化、悬浮窗/无障碍权限、通知使用权或修改系统设置权限可能需要手动授予。这些 ROM 上的行为不在作者控制范围内。
- **搜索背景镜像：** 只有在“跟随桌面背景”模式且抽屉背景不透明度为 100% 时才会 1:1 镜像；半透明抽屉背景会回退到普通的跟随桌面背景。这个回退是为了可读性有意保留的。
- **长按行为：** 实体长按的判定时间和部分专用键依赖厂商固件；桌面自身的长按时间可以在按键设置里调整。
- **Legacy 设备验证：** Android 4.x / 2.x 版本通过 KYF31（API 22）和策略/单元测试验证；真正的 Android 2.x/4.x 硬件与 ROM 没有实测。旧 ROM 的 TLS 1.0/1.1 限制和 Dalvik 堆内存边界在代码中做了防御处理，但没有真机验证。
- **天气数据源条款：** Open-Meteo 免费 API 面向非商业用途并采用 CC BY 4.0；BYOK 数据源（QWeather、OpenWeatherMap、Seniverse）和自定义端点的使用需要遵守你自己的密钥与对应条款，详见[数据来源与署名](#数据来源与署名)。
- **KYF42 真沉浸式状态栏：** KYF42 的 SystemUI 即使应用请求深色图标也始终显示白色状态栏图标，因此真沉浸式模式下状态栏透明且无阴影，但在很浅或纯白背景上图标可能不易看清。此类设备建议使用“状态栏阴影”“伪沉浸式”“自定义颜色”或较深的背景。
- **F-03L / KYF31 覆盖：** 当前 5.0+ 版本尚未重新安装到 F-03L；多语言 Legacy 包也尚未安装到 KYF31；两台设备在验证期间均不可用。

---

## 开发方式与署名

- **代码实现：** 100% 由 AI 编写，通过 **Antigravity（反重力）**、**Codex** 和 **dsh（DeepSeek Harness）** 之间的接力协作逐步完成。
- **文档：** 本仓库三份 README（`README.md`、`README.zh-CN.md`、`README.ja.md`）全部由 AI（dsh / DeepSeek Harness）根据作者说明、源码与项目记录生成。作者负责项目与发布决定；文中事实与数字已对照源码和发布产物核对。
- **作者的工作：** 产品概念与灵感、UX/UI 方向、AI 提示与调校，以及真机测试，均由作者主导并完成。
- **反馈：** 欢迎通过 GitHub Issues 提交问题、补充其他翻盖机型的按键映射、翻译或构建修复。请不要在 Issue 中包含个人数据或 API 密钥。

---

## 数据来源与署名

天气是唯一常规联网功能。城市搜索会把搜索词发给 Open-Meteo 的地理编码接口；刷新天气时，保存的坐标或所选的 JMA 预报区域码只会发送给用户选择的那一个天气源。不会发送统计、广告或遥测数据。

| 数据源 | 用途 | 署名 / 条款 |
|---|---|---|
| **日本气象厅（JMA）** | 日本境内地点的预报；官方 AMeDAS 实况单独显示 | 必须标注：`出典：気象庁ホームページ (https://www.jma.go.jp/)`。预报按官方原文转载、不修改，缺失值保持缺失；JMA 预报只覆盖日本。参见 [JMA 利用规约](https://www.jma.go.jp/jma/kishou/info/coment.html)。 |
| **Open-Meteo** | 全球预报（免费 API）与城市/地点搜索 | 数据采用 [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/)；免费 API 面向非商业用途（有速率限制），商业使用需要订阅付费计划。参见 [Open-Meteo 条款](https://open-meteo.com/en/terms)。 |
| **QWeather（和风天气）** | 用户自备密钥与 API 主机 | 自带密钥（BYOK）。和风天气开发者许可要求署名（“和风天气” / “QWeather” 以及提供方返回的 `metadata.attributions`）；使用前请查看 [QWeather 署名规则](https://dev.qweather.com/en/docs/terms/attribution/) 与服务条款。 |
| **OpenWeatherMap** | 用户自备密钥 | 自带密钥。当前免费与标准计划通常要求展示“Weather data provided by OpenWeather”及链接/标志等署名；参见 [OpenWeather 许可说明](https://openweathermap.org/storage/app/media/documents/License_explainer_25%20Feb_25.pdf)。 |
| **Seniverse（心知天气）** | 用户自备密钥 | 自带密钥。心知天气服务协议对缓存、再分发等有授权限制，请查看 [心知天气服务协议](https://www.seniverse.com/terms)。 |
| **自定义 JSON** | 用户填写的任意 HTTPS 端点 | 用户对端点及其数据条款负责。URL 和请求头支持 `{lat}`、`{lon}`、`{city}`、`{key}` 占位符；只接受 HTTPS。 |

- 天气编辑器和详情页会显示 JMA 署名以及 Open-Meteo 的 CC BY 4.0 说明；BYOK 数据源目前只在选择器里显示名称，详情页尚未展示 QWeather 的 `metadata.attributions` 或 OpenWeather 的完整署名。**在主动宣传这些 BYOK 数据源之前，这是一项已知的合规待办**，详见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
- API 密钥由用户输入，保存在设备上的应用私有存储中；源码中不硬编码任何 API 密钥，密钥不会写入日志，只有明确勾选细粒度 `.vhlbackup` 里的敏感 BYOK 项时才会进入备份。
- 天气数据可能延迟、缺失或不可用，请勿把它们当作灾害预警或安全决策的唯一依据。

完整的依赖、数据源、字体和商标清单见 **[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)**。

---

## 商标与独立性

Windows Phone 是 Microsoft Corporation 的商标。本项目是独立作品，与 Microsoft 没有关联，也未获其认可或赞助。

35Garaho 是独立项目，与任何设备厂商、运营商、平台方或天气数据提供方均无隶属、认可或赞助关系。Kyocera、Fujitsu、Sharp、KDDI / au、NTT docomo、Android、Google、Material Design、Windows Phone、Microsoft、Open-Meteo、OpenWeatherMap、QWeather、Seniverse、JMA、Unicode 以及本仓库提到的其他名称和商标均归各自权利人所有。这里的使用仅用于说明兼容性、设备配置、数据来源或设计灵感，不表示对方认可或背书。

---

## 从源码构建

### 环境要求

- Android Studio 自带的 JDK 17（或其他 JDK 17）以及 Android SDK；需要设置 `ANDROID_HOME` 或 `ANDROID_SDK_ROOT`。
- Android 5.0+ 版本：Android SDK Platform 35 和 build-tools；使用仓库自带的 Gradle Wrapper（Gradle 9.3.1）与 Android Gradle Plugin 9.1.0。
- Legacy 版本：Android SDK build-tools（`aapt2`、`d8`、`zipalign`、`apksigner`），以及带有 `javac`、`jar`、`keytool` 的 JDK。

### 签名配置

发布构建需要签名密钥。把仓库根目录的 `keystore.properties.example` 复制为 `keystore.properties`（已被 gitignore），填入自己的值；也可以在 shell 里导出同名的四个环境变量：

```properties
ZES_KEYSTORE=/absolute/path/to/your-release.keystore
ZES_KEY_ALIAS=your-key-alias
ZES_STORE_PASS=change-me
ZES_KEY_PASS=change-me
```

Gradle 构建会依次查找 `Android5.0/Main` 旁边、上一级以及仓库根目录的 `keystore.properties` / `signing.properties`；Legacy 脚本查找 `build.sh` 旁边和仓库根目录。缺少签名材料时发布构建会直接失败，不会退回调试签名；调试构建和单元测试不需要签名。不要把密钥库或 `keystore.properties` 提交到仓库。

### Android 5.0+（主线）

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"

cd Android5.0/Main
./gradlew testDebugUnitTest --offline --console=plain
./gradlew :app:assembleRelease --offline --console=plain
# 可选：构建并导出到 Android5.0/dist/35Garaho-Android5.0-release.apk
cd .. && ./package-release.sh --offline --console=plain
```

导出脚本会生成 `Android5.0/dist/35Garaho-Android5.0-release.apk`。当前公开源码在 Android 5.0+ 版本上报告 **1658 项单元测试、0 失败、1 跳过**。

### Android 4.x 与 Android 2.x（Legacy）

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"

cd Android4.x
bash build.sh         # -> dist/35Garaho-Android4.x-release.apk
bash tests/run_policy_tests.sh
bash tests/run_b2_tests.sh
bash tests/run_wizard_locale_tests.sh

cd ../Android2.x
bash build.sh         # -> dist/35Garaho-Android2.x-release.apk
```

Legacy 脚本用 `aapt2`/`d8` 编译 Java 源码，使用你的密钥库签名并验证结果，产物包名和主线一样是 `zes.grh`，所以同一台设备不要同时装两个版本。开发期间使用的内部审计脚本没有放进这个公开源码副本；`tests/` 下的测试脚本已包含。

### 许可协议

35Garaho 项目源码与内置 VHENSSans 字体采用 **PolyForm Noncommercial License 1.0.0**，见 [LICENSE](LICENSE) 与 [NOTICE](NOTICE)。这是“源码公开、非商业免费使用”的许可，并非 OSI 定义的开源许可：允许为非商业目的使用、修改与再分发，商业用途需另行取得书面许可。各档字体文件旁随附许可副本（`assets/fonts/LICENSE.txt`）。VHENSSans 由作者根据手绘草稿与字形、提出风格与生成要求，并与 Codex 协作生成；设计上受到作者多年前接触过的经典几何无衬线字体影响。第三方组件和数据源仍适用各自许可，见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

---

*35Garaho 是独立项目。感谢你在翻盖手机上试用。*
