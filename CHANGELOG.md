# Changelog

All notable changes to 35Garaho are documented in this file.
所有重要改动记录于此；主な変更点も以下のとおりです。

## v0.1.2 — 2027-01-01

### English

#### Fixed
- **True immersive status bar on light backgrounds:** no app-drawn top shadow/gradient band is rendered on Home, in the in-root app drawer, on the in-launcher lock screen, or in full-screen dialogs and editors. True immersive now stays fully transparent.
- **Opaque fallback block removed:** true-immersive dialogs on OEM white-icon devices no longer show the opaque slate (`#5F686D`) status-bar block.
- **Pseudo-immersive / follow-desktop wallpaper seam:** the extra shadow strip below the opaque status bar over wallpapers is gone, as is the unblurred strip behind the status bar in follow-desktop full-screen dialogs.
- **Live switching:** changing status bar style, custom colour, theme or wallpaper now immediately refreshes already-open dialogs and Home; an explicit non-follow custom status-bar colour takes precedence over the follow-desktop backdrop.
- **Light/dark surface detection:** non-Glass wallpapers are sampled from the rendered backdrop, and custom dark solid backgrounds no longer misclassify as light. The app drawer now re-syncs the status bar after asynchronous backdrop estimates and immediate dismissal.

#### Compatibility notes
- KYF42's SystemUI always renders white status icons even when dark icons are requested. True immersive over very light or white backgrounds is now fully transparent and free of shadow, but the icons can be low-contrast there. For such backgrounds on KYF42, use **Status Bar Shadow**, **Pseudo-Immersive**, **Custom colour**, or a darker background.
- Android 4.x / 2.x do not contain the four-style status bar shadow code and are not affected; they were rebuilt with the release version bump for consistent release assets.
- Versions: Android 5.0+ `0.1.2` (versionCode 3); Android 4.x / 2.x `0.1.2-android4` / `0.1.2-android2` (versionCode 4). Package name and signing key are unchanged.

### 简体中文

#### 修复
- **浅色背景下的真沉浸式状态栏**：主屏、内嵌应用抽屉、应用内锁屏、全屏弹窗和编辑器中都不再绘制应用自绘的顶部阴影/渐变带；真沉浸式现在保持完全透明。
- **移除不透明兜底条**：在 OEM 强制白图标设备上，真沉浸式弹窗不再显示不透明的深灰（`#5F686D`）状态栏色块。
- **伪沉浸式 / 跟随桌面壁纸接缝**：壁纸上不透明状态栏下方多余的阴影条已去除；跟随桌面背景的全屏弹窗在状态栏区域露出的未模糊条带也已消除。
- **实时切换**：切换状态栏样式、自定义颜色、主题或壁纸后，已打开的弹窗和主屏会立即刷新；显式非跟随自定义状态栏颜色优先于跟随桌面背景。
- **明暗表面判定**：非 Glass 壁纸按实际渲染背景采样，自定义深色纯色背景不再误判为浅色；应用抽屉在异步背景估计更新和立即关闭时都会重新同步状态栏。

#### 兼容说明
- KYF42 的 SystemUI 即使应用请求深色图标也始终显示白色状态栏图标。真沉浸式在很浅或纯白背景上现在完全透明且无阴影，但图标可能对比度不足；在此类背景上建议使用**状态栏阴影**、**伪沉浸式**、**自定义颜色**或较深的背景。
- Android 4.x / 2.x 不包含这套四档状态栏阴影逻辑，不受影响；为保持发布版本一致，已随版本号重新构建。
- 版本：Android 5.0+ 为 `0.1.2`（versionCode 3）；Android 4.x / 2.x 为 `0.1.2-android4` / `0.1.2-android2`（versionCode 4）。包名和签名证书保持不变。

### 日本語

#### 修正
- **明るい背景での真のイマーシブ状態バー**：ホーム、ホーム内アプリ一覧、ランチャー内ロック画面、全画面ダイアログ、エディターで、アプリが描く上部の影・グラデーション帯を表示しなくなりました。真のイマーシブは完全に透明のままです。
- **不透明なフォールバック帯を削除**：OEM の白アイコン端末でも、真のイマーシブのダイアログに不透明なスレート色（`#5F686D`）の状態バー帯を表示しなくなりました。
- **疑似イマーシブ／ホーム背景連動の壁紙の継ぎ目**：壁紙上の不透明な状態バーの下に出ていた余分な影の帯と、ホーム背景連動の全画面ダイアログの状態バー領域に露出していた未ぼかし帯を解消しました。
- **リアルタイム切替**：状態バーのスタイル、カスタム色、テーマ、壁紙を切り替えると、開いているダイアログとホームが即座に更新されます。明示的な非連動カスタム色はホーム背景連動より優先されます。
- **明暗サーフェスの判定**：非 Glass 壁紙は実際の描画背景からサンプリングし、カスタムの暗い単色背景を明るいと誤判定しなくなりました。アプリ一覧は非同期の背景推定更新時と即時クローズ時に状態バーを再同期します。

#### 互換性の注意
- KYF42 の SystemUI はダークアイコンを要求しても常に白いアイコンを描画します。真のイマーシブは非常に明るい背景や白背景で完全に透明・影なしになりますが、アイコンのコントラストは低くなります。その場合は**ステータスバーの影**、**疑似イマーシブ**、**カスタム色**、または暗めの背景を使用してください。
- Android 4.x / 2.x にはこの 4 段階の状態バー影ロジックはなく影響ありません。リリース資産の統一のためバージョン更新のみ行っています。
- バージョン：Android 5.0+ は `0.1.2`（versionCode 3）、Android 4.x / 2.x は `0.1.2-android4` / `0.1.2-android2`（versionCode 4）。パッケージ名と署名鍵は変更ありません。

## v0.1.1 — 2027-01-01

### English

#### Added
- **Hide bottom bar on home until needed** — the home bottom bar is hidden in the untouched home state. It appears when tile selection, status-bar focus, two-layer prompts, tile editing/move/resize, menus, the app drawer, Control Center, Settings and other screens need it, and hides again when home returns to its default state.
- **Completely hide bottom bar on home** — the bar stays hidden on the home screen even during tile selection, status-bar focus and two-layer prompts. It is shown only in editing flows (tile move/resize, widget editor, edit menus) and non-Home screens such as the app drawer, Control Center, Settings and editors. The system notification panel is owned by SystemUI.
- `CHANGELOG.md`.

#### Changed
- The previous idle-timer auto-hide is replaced by the scene-driven **"on demand"** behaviour; the bar no longer waits for an idle timeout or reappears on every key press.
- Hiding the bottom bar only changes its visibility; physical keys and softkey actions continue to work unchanged.
- Settings labels for both switches were updated in all 14 UI languages; the README softkey documentation was updated in English, Simplified Chinese and Japanese.
- Existing preference keys are preserved, so upgrades, backups and presets keep their bottom-bar settings.
- Android 5.0+ is now version `0.1.1` (versionCode 2); Android 4.x / 2.x are `0.1.1-android4` / `0.1.1-android2` (versionCode 3). Package name and signing key are unchanged.

### 简体中文

#### 新增
- **桌面默认隐藏底栏（按需显示）**：桌面处于默认状态时不显示底栏；当进入磁贴选择、状态栏焦点、双层键提示、磁贴编辑/移动/缩放、菜单、应用抽屉、控制中心、桌面设置等需要底栏的界面时显示，返回桌面默认状态后再次隐藏。
- **在桌面上完全隐藏底栏**：桌面默认状态、磁贴选择、状态栏焦点和双层键提示时都不显示底栏；只有进入编辑流程（移动/缩放磁贴、组件编辑、编辑菜单）以及应用抽屉、控制中心、桌面设置、编辑器等非桌面界面时才显示。系统通知面板由 SystemUI 负责。
- 新增 `CHANGELOG.md`。

#### 调整
- 原来的“无操作自动隐藏底栏”改为由当前场景决定的**“按需显示”**行为：不再依赖空闲计时，也不会因任意按键而临时弹出。
- 隐藏底栏只改变显示状态，实体按键和软键功能不受影响。
- 两个开关的设置项标签已在全部 14 种界面语言中更新；英文、简体中文、日文 README 的软键栏说明已同步更新。
- 保留原有偏好键，升级、备份恢复和预设仍可沿用底栏设置。
- Android 5.0+ 版本号为 `0.1.1`（versionCode 2）；Android 4.x / 2.x 分别为 `0.1.1-android4` / `0.1.1-android2`（versionCode 3）。包名与签名证书保持不变。

### 日本語

#### 追加
- **ホームで下バーを隠す（必要なときに表示）**：ホームの通常状態では下バーを隠します。タイル選択、ステータスバーへのフォーカス、2 層キーの案内、タイルの編集・移動・サイズ変更、メニュー、アプリ一覧、コントロールセンター、設定など下バーが必要な場面で表示し、ホームの通常状態に戻ると再び隠します。
- **ホームで下バーを完全に隠す**：タイル選択中、ステータスバーフォーカス中、2 層キーの案内中もホームでは下バーを表示しません。編集フロー（タイルの移動・サイズ変更、ウィジェット編集、編集メニュー）と、アプリ一覧・コントロールセンター・設定・エディターなどの非ホーム画面でのみ表示します。システムの通知パネルは SystemUI が担当します。
- `CHANGELOG.md` を追加。

#### 変更
- これまでの「待機時に自動で隠す」方式を、現在の場面に応じて表示を決める **「必要なときに表示」** 方式に変更しました。待機時間で隠れたり、キーを押すたびに一時表示されたりしなくなります。
- 下バーを隠すのは表示だけの変更で、物理キーやソフトキーの操作はそのまま使えます。
- 2 つの設定項目の名称を 14 言語すべてで更新し、英語・簡体字中国語・日本語の README のソフトキー説明も更新しました。
- 既存の設定キーは維持しているため、アップグレードやバックアップ、プリセットでも下バーの設定を引き継げます。
- Android 5.0+ は `0.1.1`（versionCode 2）、Android 4.x / 2.x は `0.1.1-android4` / `0.1.1-android2`（versionCode 3）になりました。パッケージ名と署名鍵は変更ありません。

## v0.1.0 — 2026-12-30

First public release: tile-based home screen for Japanese flip phones and keypad devices, physical-keypad operation, dynamic bottom softkey bar, built-in clock/calendar/alarm/weather/music widgets, app drawer and search, themes, `.vhlbackup` backup/restore, 14-language UI, and Android 5.0+ / 4.x / 2.x editions.

首个公开版本：面向日系翻盖手机与实体按键设备的磁贴桌面、完整实体按键操作、动态底部软键栏、内置时钟/日历/闹钟/天气/音乐组件、应用抽屉与搜索、主题、`.vhlbackup` 备份恢复、14 种界面语言，以及 Android 5.0+ / 4.x / 2.x 三套版本。

初の公開リリース：ガラホ・物理キー端末向けのタイル型ホーム画面、物理キー操作、場面に応じて変わる下部ソフトキーバー、時計・カレンダー・アラーム・天気・音楽ウィジェット、アプリ一覧と検索、テーマ、`.vhlbackup` バックアップ／復元、14 言語 UI、Android 5.0+ / 4.x / 2.x の 3 エディション。
