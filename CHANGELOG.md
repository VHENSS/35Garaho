# Changelog

All notable changes to 35Garaho are documented in this file.
所有重要改动记录于此；主な変更点も以下のとおりです。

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
