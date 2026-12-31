**English** | [简体中文](README.zh-CN.md) | [日本語](README.ja.md)

# 35Garaho

**AI-generated documentation: All three README files (`README.md`, `README.zh-CN.md`, `README.ja.md`) were generated entirely by AI (dsh / DeepSeek Harness) from the author's instructions, source code and project records. The author is responsible for the project and its publication decisions; factual details were checked against the source tree and release artifacts.**

**A tile-based Android launcher made for Japanese flip phones and physical-keypad devices.**  
Package: `zes.grh` · Three release tiers (Android 5.0+, Android 4.x, Android 2.x) · Multiple UI languages · No ads, no analytics, no account.

![Android 5.0+ / 4.x / 2.x](https://img.shields.io/badge/Android-2.2%20to%2015-3DDC84)
![UI languages](https://img.shields.io/badge/UI%20languages-multiple-4C8BF5)
![License](https://img.shields.io/badge/license-PolyForm%20Noncommercial%201.0.0-orange) ![Commercial use](https://img.shields.io/badge/commercial%20use-not%20permitted-red) ![AI-generated docs](https://img.shields.io/badge/docs-AI--generated-orange)
![No ads or telemetry](https://img.shields.io/badge/ads%20%2F%20analytics-none-brightgreen)

**Quick links:** [Download](https://github.com/VHENSS/35Garaho/releases/latest) · [Screenshots](#screenshots) · [Tested devices](#tested-devices-and-hardware-compatibility) · [Features](#features) · [Build from source](#build-from-source) · [Changelog](CHANGELOG.md) · [License](LICENSE) · [Third-party notices](THIRD_PARTY_NOTICES.md)

---

## What is 35Garaho?

35Garaho is a home screen built around a grid of tiles that you can arrange for a small portrait screen and operate almost entirely with physical keys. It targets Japanese Garaho (ガラホ) flip phones and other keypad Android devices: D-pad, OK, four softkeys, a numeric keypad and the hang-up key are first-class controls, not an afterthought. Touch input works as well when the phone has a touch panel.

The launcher started because a touch-first Android home screen does not fit a 320dp-wide flip phone with a D-pad. On a Garaho you want large clock and weather tiles, a short softkey bar that tells you what each key does in the current state, and a way to reach settings, the app drawer and a weather update without touching the screen. 35Garaho also keeps working as an ordinary Android launcher for people who mainly use touch, for example on a tablet or a small touch phone.

It is an independent project. There is no account system, no advertising SDK, no analytics or crash-reporting SDK, and no cloud sync. The launcher is built as three separate editions so that older hardware can still run a light version of the same idea (see [Download and editions](#download-and-editions)).

### Design notes and visual inspiration

The home layout draws aesthetic inspiration from classic tile interfaces such as Windows Phone: a compact grid with clear hierarchy, restrained typography and information placed directly on the home screen. Here that idea is adapted to small portrait keypad phones and written from scratch with a flat Material Design 2 visual language, Android system APIs and native window animations wherever possible.

This is not a port or a replica of any existing launcher. The implementation, icons, weather illustrations and VHENSSans typeface were made for 35Garaho; the typeface draws on the author's long-standing interest in classic geometric sans-serif designs. Windows Phone, Microsoft, Metro, Android, Google and other names mentioned in this repository are trademarks of their respective owners; see [Trademarks and independence](#trademarks-and-independence).

---

## Screenshots

The public gallery contains 18 screenshots captured on a KYF42 (480 × 854) with the Android 5.0+ edition in Simplified Chinese. They cover Flat light grey, Neumorphism dark, Modern and desktop settings. The files are metadata-stripped PNGs under `docs/screenshots/`. No status bar is visible in these screenshots, and the only apps shown are LK Health, ZESLauncher and アトモ天気. Some captures are from earlier 0.1.0 builds. See [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for app, image and freshness notes.

### Flat / light grey

| Home | App drawer — grid | App drawer — list |
|---|---|---|
| [<img src="docs/screenshots/01-flat-light-home.png" width="230" alt="Flat light-grey home screen with clock, weather, music tiles and three apps">](docs/screenshots/01-flat-light-home.png) | [<img src="docs/screenshots/02-flat-light-drawer-grid.png" width="230" alt="Flat light-grey app drawer in grid mode">](docs/screenshots/02-flat-light-drawer-grid.png) | [<img src="docs/screenshots/03-flat-light-drawer-list.png" width="230" alt="Flat light-grey app drawer in list mode">](docs/screenshots/03-flat-light-drawer-list.png) |
| **Control Center** | **Weather detail (JMA)** |  |
| [<img src="docs/screenshots/04-flat-light-control-center.png" width="230" alt="Flat light-grey Control Center">](docs/screenshots/04-flat-light-control-center.png) | [<img src="docs/screenshots/05-flat-light-weather-jma.png" width="230" alt="Weather detail with JMA forecast and source credit">](docs/screenshots/05-flat-light-weather-jma.png) |  |

### Neumorphism / dark

| Home | App drawer — grid | App drawer — list |
|---|---|---|
| [<img src="docs/screenshots/06-neumorphism-dark-home.png" width="230" alt="Neumorphism dark home screen">](docs/screenshots/06-neumorphism-dark-home.png) | [<img src="docs/screenshots/07-neumorphism-dark-drawer-grid.png" width="230" alt="Neumorphism dark app drawer in grid mode">](docs/screenshots/07-neumorphism-dark-drawer-grid.png) | [<img src="docs/screenshots/08-neumorphism-dark-drawer-list.png" width="230" alt="Neumorphism dark app drawer in list mode">](docs/screenshots/08-neumorphism-dark-drawer-list.png) |
| **Control Center** |  |  |
| [<img src="docs/screenshots/09-neumorphism-dark-control-center.png" width="230" alt="Neumorphism dark Control Center">](docs/screenshots/09-neumorphism-dark-control-center.png) |  |  |

### Modern

| Settings root | Appearance & theme | Control Center |
|---|---|---|
| [<img src="docs/screenshots/10-modern-settings.png" width="230" alt="Modern settings root over the ocean wallpaper">](docs/screenshots/10-modern-settings.png) | [<img src="docs/screenshots/11-modern-appearance.png" width="230" alt="Modern appearance and theme page">](docs/screenshots/11-modern-appearance.png) | [<img src="docs/screenshots/12-modern-control-center.png" width="230" alt="Modern Control Center over the ocean wallpaper">](docs/screenshots/12-modern-control-center.png) |

### Desktop settings

| Layout — grid preset and rows/columns | Layout — spacing and margins | Icons & labels |
|---|---|---|
| [<img src="docs/screenshots/13-desktop-layout-grid.png" width="230" alt="Desktop layout: grid preset and rows/columns">](docs/screenshots/13-desktop-layout-grid.png) | [<img src="docs/screenshots/14-desktop-layout-spacing.png" width="230" alt="Desktop layout: spacing and margins">](docs/screenshots/14-desktop-layout-spacing.png) | [<img src="docs/screenshots/15-desktop-icons-labels.png" width="230" alt="Icons and labels: label visibility and sizes">](docs/screenshots/15-desktop-icons-labels.png) |
| **Icon shape & foreground** | **Clock layout editor** | **Backup & presets** |
| [<img src="docs/screenshots/16-desktop-icon-shape.png" width="230" alt="Icons and labels: icon contour and foreground scale">](docs/screenshots/16-desktop-icon-shape.png) | [<img src="docs/screenshots/17-desktop-clock-editor.png" width="230" alt="Clock layout editor">](docs/screenshots/17-desktop-clock-editor.png) | [<img src="docs/screenshots/18-desktop-backup.png" width="230" alt="Backup and presets">](docs/screenshots/18-desktop-backup.png) |

---

## Download and editions

Official binaries are attached to [GitHub Releases](https://github.com/VHENSS/35Garaho/releases/latest); the source repository does not commit APKs. Release assets use the names `35Garaho-Android<edition>-release.apk`.

| Edition | Android | minSdk / targetSdk | Implementation | Release asset | Size | SHA-256 |
|---|---|---:|---|---|---:|---|
| **Android 5.0+ (Main)** | 5.0 and newer | 21 / 35 | Kotlin, AndroidX, Gradle | `35Garaho-Android5.0-release.apk` | 7,827,664 B | `3eb92fac815459135cc217d87f27a17ecb24eff4e01c8e946a351529b91bdfad` |
| **Android 4.x (Legacy)** | 4.0–4.4 | 14 / 19 | Pure Java, SDK build tools | `35Garaho-Android4.x-release.apk` | 2,964,822 B | `0f913f7f84e4607126bb7ca1a750be0421f814ca93de83e1f8407520350f083b` |
| **Android 2.x (Ultra-Legacy)** | 2.2–2.3 | 8 / 10 | Pure Java, SDK build tools | `35Garaho-Android2.x-release.apk` | 2,956,686 B | `4e987dd506d32ffd62f311cd91a07126aff56b6c907b9989d80ae52a1ec89525` |

- Android 5.0+ is the full-featured primary edition (versionName `0.1.2`). Android 4.x and 2.x are compatibility editions with the same package name and feature scope where the platform allows it (versionName `0.1.2-android4` / `0.1.2-android2`).
- All three editions use the package name `zes.grh`, so only one can be installed on a device at a time. Uninstall one before installing another, or use `adb install -r -d` only when updating within the same edition.
- The three files attached to the latest GitHub Release are the current release set; `SHA256SUMS.txt` is the flip-phone-only checksum file (three entries). The Android 5.0+ build is signed with v1 + v2 + v3 schemes, Android 4.x with v1 + v2, and Android 2.x with v1 only.
- Verify a download before installing:

```sh
shasum -a 256 -c SHA256SUMS.txt
# or: sha256sum -c SHA256SUMS.txt
```

Each release is tagged with its source commit. The hashes above identify the release assets built from this source tree with the project signing key; rebuilding on a different machine may produce different APK hashes even when the code is identical, because of build timestamps and signing metadata.

---

## Features

The list below describes the Android 5.0+ edition. The Legacy editions implement the same core home screen, keypad navigation, settings, weather, backup and localization model where the older Android APIs allow it; differences are noted in [Known issues and limitations](#known-issues-and-limitations).

### Physical keypad and navigation

- **Keypad-first home screen:** D-pad enters tile selection, OK opens the focused tile, Back steps out; the hardware softkeys open notifications, desktop edit, the app drawer, Control Center and Settings from the home screen. Every settings page, picker and editor can be operated with the same keys.
- **Key learning and diagnostics:** first-run setup wizard, plus key-learning, key-recorder and key-tester pages for devices whose OEM keycodes differ. The launcher ships profiles for common Japanese flip-phone key layouts (KYOCERA, FUJITSU, SHARP and generic) and lets you remap dedicated keys.
- **Numeric keypad:** digits can select tiles by numeric position; T9/phone-keypad input works in search and in text fields through the shared multi-tap model. Optional numeric quick-launch badges can be shown on tiles.
- **Touch, touchpad and pointer:** touch taps, long-presses and scrolling work on touchscreen models. Optical pads, trackballs and similar pointer input can be mapped to D-pad movement (`TouchpadDpadSettings`).
- **Softkeys:** the launcher draws a virtual bottom softkey bar whose labels follow the current scene (home default, home selection, drawer, menu, editor, search), or it can follow the device's native softkeys where the OEM exposes them. The bar can be hidden on the home screen until needed (tile selection, status-bar focus or editing flows show it again), or completely hidden on the home screen even during tile selection and status-bar focus; in that mode it is shown only in editing flows and non-Home screens such as the app drawer, Control Center, Settings and editors. The system notification panel is owned by SystemUI. Hiding the bar never disables physical keys or softkey actions.
- **Hang-up key:** optional behaviour for the phone's end-call key, including returning home, locking, or acting as a dedicated shortcut depending on the key profile.

### Tile home screen and layout

- **Grid and tiles:** default 3 × 4 portrait grid with 1–16 rows/columns, per-side margins, horizontal/vertical gaps, continuous vertical scrolling and grid presets. Tiles can be moved, resized, hidden or removed; a lock prevents accidental editing.
- **Adaptive labels:** app labels use the bundled VHENSSans typeface with a 7–36sp label-size setting. As a safeguard for long names such as `ZESLauncher`, Home labels are capped at 13sp and shrink toward 9sp to fit the tile before any ellipsis is shown.
- **Textless mode and per-tile styling:** hide all app names or individual labels, show icon-only tiles, and set tile background opacity globally or per tile. Rectangular layouts (2 × 1, 4 × 2, 1 × 2, 2 × 4) have their own element/grid editors.
- **Icons:** select an installed icon pack (ADW/Nova/TeslaCoil theme intents and regular icon packs), or set icon shape, uniform shape, corner radius, foreground scale, background tint and shadow. Per-app custom icons can be imported from PNG/JPG/ICO or picked from an icon pack.
- **Wallpaper and labels:** solid colour, system wallpaper or a user-selected image; dimming for custom images; label visibility; text colour modes including Auto, Light, Dark, presets and a custom RGB picker; optional text shadow and outline. The drawer has its own label and backdrop settings.
- **Widgets on the desktop:** built-in clock, calendar, alarm, weather, music and controls tiles plus third-party AppWidgets, each with size-specific layouts and element editors.

### Built-in widgets and daily utilities

- **Clock:** multi-block clock editor with time, seconds, date, weekday, year, custom pattern and plain-text blocks; per-block font, weight, size, width, letter spacing, opacity, alignment, offsets, rotation and colour. Separate layouts are kept for 2 × 2, 4 × 2 and 4 × 4 sizes.
- **Calendar:** month grid with optional year/month title, system event dots and agenda list, configurable first day of week, yearly and one-off holidays, and per-size layouts.
- **Alarm:** shows the next system alarm, weekday and countdown; reads the system alarm and opens the clock app rather than duplicating an alarm database.
- **Weather:** six providers (below), current conditions, high/low, humidity, wind, precipitation probability where provided, multi-day forecast and a detail page. Japan locations are routed to the official JMA forecast only; AMeDAS observations are kept separate from forecasts.
- **Music:** media-session controls (play/pause, previous/next, volume, album art and caption) using optional notification-listener access. Notification content is not read or stored.
- **Controls and Control Center:** brightness and volume controls, quick toggle tiles, and a keypad-navigable control panel. Brightness changes use optional modify-system-settings access.
- **Lock screen:** optional launcher lock page (not the Android system lock screen) with clock/date layout, editable elements, mask/veil, a dismiss gesture, and independent status/navigation bar visibility.
- **Setup wizard:** first-run choices for default configuration, custom setup, or restoring a `.vhlbackup` archive.

### App drawer and fast search

- **Drawer modes:** grid or list layout, configurable columns/rows, icon size and labels, sorting and free-move ordering, hidden-app list (still available from its own management page), and a scroll indicator.
- **Full-text search:** open search from the drawer; matching runs on app names, readings (T9/Pinyin/Kana), and result rows show bold accent match spans. Start typing from the drawer to jump straight into search.
- **Search backdrop:** in **Follow desktop background** mode with the drawer backdrop at 100% opacity, the search page mirrors the drawer's own backdrop and text colour, so the transition does not switch backgrounds. If the drawer backdrop is semi-transparent (below 100%), search falls back to the Follow-Home backdrop for readability.
- **Search motion:** search opens and closes with the shared panel animation style. Motion set to None, all animations off, or low-performance mode resolves to 0 ms.

### Themes, colours and visual modes

- **Material styles:** Flat, Neumorphism, Glassmorphism and Modern. Flat includes the default Light Grey look tuned for the KYF42's system bars; Neumorphism offers finish and relief controls; Glassmorphism adds background blur, saturation and opacity; Modern places transparent tiles over the system wallpaper.
- **Home and app polarity:** home screen polarity and app UI polarity each offer Follow System, Light, Dark and Light Grey. The app UI polarity is used in "Follow app light/dark" background mode.
- **UI background mode:** two clear choices:
  - **Follow app light/dark** — Settings, dialogs and editors use the chosen app UI polarity as a solid surface.
  - **Follow desktop background** — internal screens share the desktop/Home backdrop with configurable blur and text colour. Choosing an app polarity while in this mode switches to "Follow app light/dark" so the choice takes effect immediately.
- **Accent and shape:** accent palette or custom colour; tile, window and screen corner radii; optional software virtual softkey bar; status-bar icon colour (Auto, Dark, Light).
- **Backdrop rules:** Follow-Home uses a readable contrast-safe scrim; Home menus and the search page draw the shared backdrop edge to edge instead of an opaque header strip.

### Motion and animations

- **System-first motion:** the Android 5.0+ edition uses native window animations wherever the device firmware supports them, with a view-slide fallback for specific OEM/API combinations (for example F-03L API 27 and API 21–22 devices).
- **Panel styles:** top-level panels (Settings root, Control Center, Weather/Music roots) can use bottom slide-in/out, center zoom-in/out, side slide, fade or none. Settings sub-pages, nested pickers, numeric editors and confirmation dialogs stay instant (0 ms) so navigating inside a panel does not stack transitions.
- **App menu and search motion:** desktop edit/add menus, long-press app/tile menus, move/gesture menus and Drawer Search use the shared panel open/close animation. Language and other internal choice pickers remain instant.
- **App launch and close animations:** center zoom, mask/flip-tile transitions, native transitions and a no-animation option where the firmware allows it. Focus glide/snap, scroll, press and softkey feedback animations are configurable; "all animations off" and low-performance mode disable them globally.
- **Animation scales:** panel and window transitions respect the system animation scale settings; see [Recommended settings for best experience](#recommended-settings-for-best-experience).

### Backup, diagnostics and localization

- **`.vhlbackup` archives:** a streaming ZIP format containing `manifest.json`, `settings.json`, `layout.json` and separate binary entries for wallpaper, icons, optional imported font and optional weather secrets. Selective export/restore lets you choose which groups and leaves travel; restore validates sizes, entry names and structure before writing; legacy v1 JSON layouts are still importable.
- **Local presets:** store and apply named layout/appearance snapshots on the device; presets travel with the layout/prefs group of a fine-grained backup.
- **Diagnostics and permissions:** a permissions & diagnostics page summarises optional permissions and default-home status; hidden-app management, icon-cache rebuild and reset tools live in Settings.
- **Languages:** multiple UI languages; the in-app language picker lists the available choices. Legacy packs cover the new settings labels across the same languages, with a small number of English fallbacks in some translations.
- **No background bloat:** no advertising, analytics, crash-reporting SDK or cloud account. Weather refresh is scheduled while the launcher is visible; there is no background weather service.

---

## Recommended settings for best experience

> [!IMPORTANT]
> **Keep Android's animation scales on.** To see the panel transitions and app launch/close animations, open **Developer options** on the phone and make sure all three animation scale settings are **turned on and set to 1x or higher**. Do not turn them off or set them to 0.5x — this also shortens or disables the launcher's own window animations.
>
> - **English:** Window animation scale · Transition animation scale · Animator duration scale
> - **简体中文:** 窗口动画缩放 · 过渡动画缩放 · 动画程序时长缩放
> - **日本語:** ウィンドウアニメスケール · トランジションアニメスケール · Animator 再生時間スケール

Two other settings are worth knowing:

- In **UI background mode**, "Follow desktop background" makes internal screens share the desktop backdrop; "Follow app light/dark" uses the app UI polarity. You can switch at any time.
- For the search page to mirror the drawer's exact backdrop, set the drawer backdrop opacity to 100%. Lower opacity intentionally falls back to the Follow-Home backdrop.

---

## Tested devices and hardware compatibility

Real-device testing has been performed only on the following phones:

| Device | Android | Notes |
|---|---|---|
| Kyocera **KYF42** | Android 10 (API 29), 480 × 854 | Primary test device for the Android 5.0+ edition |
| Kyocera **KYF31** | Android 5.1 (API 22), 480 × 854 | Used for the Legacy Android 4.x / 2.x editions |
| Fujitsu **arrows ケータイ F-03L** | Android 8.1 (API 27), 480 × 854 | Tested with an earlier Android 5.0+ build |

- Other flip phones, keypad phones and Android devices are **untested**. Keycodes, softkey behaviour and carrier restrictions vary by OEM and firmware; please open an issue with your model, Android version and a key-mapping report if something does not match.
- The Android 4.x / 2.x Legacy editions have been built and tested on the KYF31; real Android 2.x / 4.x hardware has not been available for testing. See [Known issues and limitations](#known-issues-and-limitations).
- Android 5.0+ is verified on KYF42, including colour, search, motion, menu and label behaviour. The multi-language Legacy build has limited real-device verification because the KYF31 was unavailable during verification, and the current 5.0+ build has not been re-installed on the F-03L.

---

## Known issues and limitations

- **Keycodes vary by phone.** If softkeys, the menu key or special keys do not match out of the box, run the key-learning wizard in Settings and pick the closest OEM profile. Dedicated-key behaviours may also depend on vendor firmware.
- **Legacy editions are reduced.** Android 4.x / 2.x have fewer OS capabilities than Android 5.0+ (for example no full Modern wallpaper model, no separate search screen, and older theme/settings pages in some places). Some old Legacy panels and dialogs still carry older bilingual or English strings, and the multi-language Legacy resource pack has limited real-device verification. Six known English fallback labels remain in non-English Legacy settings.
- **Carrier/OEM restrictions.** Some carrier-locked flip phones limit third-party launchers: default-home persistence, battery optimisation, overlay/accessibility permissions, notification access or write-settings access may need to be granted manually. Behavior on those ROMs is outside the author's control.
- **Search backdrop mirror:** the 1:1 mirror only applies in Follow-desktop-background mode when the drawer backdrop is at 100% opacity; a semi-transparent drawer backdrop falls back to the normal Follow-Home backdrop. This fallback is deliberate for readability.
- **Long-press behaviour:** physical long-press timing and some dedicated keys depend on vendor firmware. The launcher's long-press timing is configurable in the key settings.
- **Legacy device testing:** Android 4.x / 2.x builds are exercised via the KYF31 (API 22) and policy/unit tests; genuine Android 2.x/4.x hardware and ROMs have not been tested. TLS 1.0/1.1 limits and Dalvik heap boundaries on old ROMs are handled defensively in code, but not device-verified.
- **Weather provider terms:** Open-Meteo's free API is intended for non-commercial use and is CC BY 4.0; BYOK providers (QWeather, OpenWeatherMap, Seniverse) and custom endpoints are subject to your own keys and their terms. See [Data sources and attribution](#data-sources-and-attribution).
- **True immersive status bar on KYF42:** KYF42's SystemUI always renders white status icons even when dark icons are requested, so true immersive mode keeps the bar transparent and shadow-free but the icons can be hard to see on very light or white backgrounds. On such devices, use Status Bar Shadow, Pseudo-Immersive, a custom colour, or a darker background.
- **F-03L / KYF31 coverage:** the current 5.0+ build has not been re-installed on the F-03L, and the multi-language Legacy build has not been installed on the KYF31; both devices were unavailable during verification.

---

## Development process and credits

- **Code implementation:** 100% written by AI, built iteratively through relay collaboration across **Antigravity (反重力)**, **Codex**, and **dsh (DeepSeek Harness)**.
- **Documentation:** all three README files in this repository (`README.md`, `README.zh-CN.md`, `README.ja.md`) were generated entirely by AI (dsh / DeepSeek Harness) from the author's instructions, source code and project records. The author is responsible for the project and its publication decisions; factual details were checked against the source tree and release artifacts.
- **Author's role:** product concept and inspiration, UX/UI direction, AI prompting and tuning, and real-hardware testing were led and completed by the author.
- **Community:** bug reports, key-mapping reports for additional flip phones, translations and build fixes are welcome through GitHub Issues. Please do not include personal data or API keys in reports.

---

## Data sources and attribution

Weather is the only routine network feature. City search sends the search text to Open-Meteo's geocoding API. A forecast request sends the saved coordinates, or the selected JMA forecast area code, only to the provider selected by the user. No analytics, ads or telemetry are sent.

| Source | Used for | Attribution / terms |
|---|---|---|
| **Japan Meteorological Agency (JMA)** | Forecasts for locations in Japan; official AMeDAS observations shown separately | Required credit: `出典：気象庁ホームページ (https://www.jma.go.jp/)`. Forecasts are relayed verbatim without modification; missing values stay missing. JMA forecasts cover Japan only. See the [JMA usage page](https://www.jma.go.jp/jma/kishou/info/coment.html). |
| **Open-Meteo** | Global forecasts (free API) and city/place geocoding | Data under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/). The free API is intended for non-commercial use (rate limits apply); commercial use requires a paid subscription. See [Open-Meteo terms](https://open-meteo.com/en/terms). |
| **QWeather (和风天气)** | User-supplied key and API host | Bring your own key. QWeather's developer license requires attribution ("和风天气" / "QWeather" and the provider's `metadata.attributions`). Review the [QWeather attribution rules](https://dev.qweather.com/en/docs/terms/attribution/) and terms before use. |
| **OpenWeatherMap** | User-supplied key | Bring your own key. Current plans generally require attribution ("Weather data provided by OpenWeather" with a link/logo on free and standard plans); see [OpenWeather licensing](https://openweathermap.org/storage/app/media/documents/License_explainer_25%20Feb_25.pdf). |
| **Seniverse (心知天气)** | User-supplied key | Bring your own key. The service agreement restricts caching and redistribution without authorization; review the [Seniverse terms](https://www.seniverse.com/terms). |
| **Custom JSON** | Any HTTPS endpoint entered by the user | The user is responsible for the endpoint and its data terms. Placeholders `{lat}`, `{lon}`, `{city}` and `{key}` are supported in the URL and headers; HTTPS is required. |

- JMA attribution and the Open-Meteo CC BY 4.0 line are shown in the weather editor and detail screen. The BYOK providers are labeled in the provider picker; the app does not currently display QWeather's `metadata.attributions` or OpenWeather's full required attribution text in the weather detail view. **This is a known compliance follow-up before actively promoting those providers** — see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md) for details.
- API keys are entered by the user and kept in app-private storage on the device. No API key is hardcoded in the source. Keys are never written to logs and are included in a fine-grained `.vhlbackup` only when the sensitive BYOK item is explicitly selected.
- Weather data may be delayed, incomplete or unavailable. Do not rely on this app as the sole source for severe-weather warnings or safety decisions.

For the complete dependency, data-source, font and trademark inventory, see **[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)**.

---

## Trademarks and independence

Windows Phone is a trademark of Microsoft Corporation. This project is an independent work and is not affiliated with, endorsed by, or sponsored by Microsoft.

35Garaho is an independent project and is not affiliated with, endorsed by or sponsored by any device manufacturer, carrier, platform owner or weather data provider. Kyocera, Fujitsu, Sharp, KDDI / au, NTT docomo, Android, Google, Material Design, Windows Phone, Microsoft, Open-Meteo, OpenWeatherMap, QWeather, Seniverse, JMA, Unicode and any other names or marks mentioned in this repository are the property of their respective owners. Their use here is nominative — to describe compatibility, device profiles, data sources or design inspiration — and does not imply endorsement.

---

## Build from source

### Requirements

- Android Studio's JDK 17 (or another JDK 17) and Android SDK. `ANDROID_HOME` or `ANDROID_SDK_ROOT` must point to the SDK.
- Android 5.0+ edition: Android SDK Platform 35 and build-tools; use the bundled Gradle wrapper (Gradle 9.3.1) and Android Gradle Plugin 9.1.0.
- Legacy editions: Android SDK build-tools (`aapt2`, `d8`, `zipalign`, `apksigner`) and a JDK with `javac`, `jar`, `keytool`.

### Signing configuration

Release builds require a signing key. Copy `keystore.properties.example` at the repository root to `keystore.properties` (gitignored) and fill in your own values, or export the same four variables in your shell:

```properties
ZES_KEYSTORE=/absolute/path/to/your-release.keystore
ZES_KEY_ALIAS=your-key-alias
ZES_STORE_PASS=change-me
ZES_KEY_PASS=change-me
```

The Gradle build looks for `keystore.properties` / `signing.properties` next to `Android5.0/Main`, one level up, or at the repository root. The Legacy scripts look next to `build.sh` and at the repository root. Release builds fail if signing material is missing; they never fall back to a debug key. Debug/unit tests do not require a signing key. Never commit keystores or `keystore.properties`.

### Android 5.0+ (Main)

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
export ANDROID_HOME="$HOME/Library/Android/sdk"

cd Android5.0/Main
./gradlew testDebugUnitTest --offline --console=plain
./gradlew :app:assembleRelease --offline --console=plain
# Optional helper: builds and copies to Android5.0/dist/35Garaho-Android5.0-release.apk
cd .. && ./package-release.sh --offline --console=plain
```

The release helper writes `Android5.0/dist/35Garaho-Android5.0-release.apk`. The current public source reports **1658 unit tests, 0 failed, 1 skipped** on the Android 5.0+ edition.

### Android 4.x and Android 2.x (Legacy)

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

The Legacy scripts compile the Java sources with `aapt2`/`d8`, sign with your keystore and verify the result. They produce the same package name `zes.grh` as the Main edition, so do not install two editions on one device at the same time. The internal audit scripts used during development are not included in this public source tree; the test scripts under `tests/` are included.

### License

35Garaho's source code and the bundled VHENSSans typeface are licensed under the **PolyForm Noncommercial License 1.0.0** — see [LICENSE](LICENSE) and [NOTICE](NOTICE). This is a source-available, noncommercial license, not an OSI-approved open-source license: use, modification and distribution are permitted for noncommercial purposes only, and commercial use requires separate written permission. A copy of the license is bundled with the font files in every edition (`assets/fonts/LICENSE.txt`). VHENSSans was created by the author from hand-drawn sketches and letterforms, with AI assistance (Codex), and was inspired by classic geometric sans-serif designs the author encountered years earlier. Third-party components and data sources remain under their own licenses; see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

---

*35Garaho is an independent project. Thank you for trying it on your flip phone.*
