# Third-Party Notices, Data Sources and Trademarks

**Project:** 35Garaho (`zes.grh`)  
**Status:** release-preparation audit, 2026-12-30 (Asia/Tokyo).  
**Licenses:** 35Garaho source code and VHENSSans typeface: PolyForm Noncommercial 1.0.0 (`LICENSE`, `NOTICE`; noncommercial only, not OSI-approved open source). Third-party components remain under their own licenses.  
**Scope:** Android 5.0+ (`Android5.0`), Android 4.x (`Android4.x`) and Android 2.x (`Android2.x`).

This document is a factual inventory of the third-party components, data sources and marks found in the project. It is not legal advice. License texts that ship inside the app are reproduced under `Android5.0/Main/app/src/main/assets/licenses/`, `Android4.x/assets/licenses/` and `Android2.x/assets/licenses/`; the Unicode license and notice are under each tier's `assets/readings/`.

## 1. Project code and assets

- **Project license:** the 35Garaho source code and the bundled VHENSSans typeface are licensed under the **PolyForm Noncommercial License 1.0.0** — see `LICENSE` and `NOTICE`. Use, modification and distribution are permitted for noncommercial purposes only; commercial use requires separate written permission. This is a source-available, noncommercial license, **not** an OSI-approved open-source license. Copyright 2026 the 35Garaho author.
- **VHENSSans typeface:** six weights (Thin, Light, Regular, Medium, Bold, Black) under each tier's `assets/fonts/`. It is part of the project and is licensed under the same PolyForm Noncommercial License 1.0.0; a copy of the license is bundled next to the fonts as `assets/fonts/LICENSE.txt` in each tier. It was created by the author from hand-drawn sketches and letterforms, with AI assistance (Codex), and was inspired by classic geometric sans-serif designs the author encountered years earlier; no third-party font software is bundled. The same font files are bundled in all three tiers.
- **Third-party components:** the AndroidX/Kotlin/etc. libraries, test tools, data sources and other third-party items listed below remain under their own licenses; the PolyForm license does not change your rights under those licenses.
- **Launcher icon:** the Android 5.0+ icon is the author's `35 GaRaHo Launcher` artwork (`Android5.0/Main/app/src/main/res/mipmap-*`). The Android 4.x and Android 2.x tiers currently reuse the author's earlier tablet-launcher icon (`ZTab` artwork, identical to the Legacy tablet icon). It is author-owned, not a third-party logo, but it is recommended to replace it with the 35Garaho icon before the first public release to avoid brand confusion.
- **Weather icons and illustrations:** original vector drawables by the author (`res/drawable*/weather_*`). No third-party weather icon set is bundled.
- **Other UI icons:** original vector/bitmap drawables by the author under each tier's `res/drawable*`. No bundled third-party icon pack, brand logo or OEM wallpaper was found in the source trees.
- **App icons and names shown at runtime:** loaded from the apps installed on the user's device (`PackageManager`); they are not redistributed in the source or APK. Some screenshots contain third-party or OEM app icons; see §8.
- **Offline pronunciation readings:** `assets/readings/{ja,zh,ko}.bin` and `*.tsv` are derived from Unicode 18.0.0 Unihan readings and are distributed under the **Unicode License v3**; the full notice and license are in `assets/readings/NOTICE.txt` and `LICENSE.txt`. The TSV files contain separately authored overrides.
- **No bundled commercial fonts** (for example Segoe UI, San Francisco, PingFang, Hiragino, or OEM fonts) were found in the source trees or font assets. User-imported fonts are stored locally by the app and are not part of this repository.

## 2. Runtime dependencies — Android 5.0+ (Main)

Declared dependencies in `Android5.0/Main/app/build.gradle`, plus components added by the Kotlin/Android Gradle Plugin toolchain and their resolved transitives:

| Component | Version | License | Notes |
|---|---|---|---|
| AndroidX Core KTX (`androidx.core:core-ktx`) | 1.15.0 | Apache-2.0 | Runtime |
| AndroidX AppCompat (`androidx.appcompat:appcompat`) | 1.7.0 | Apache-2.0 | Runtime |
| AndroidX ViewPager (`androidx.viewpager:viewpager`) | 1.0.0 | Apache-2.0 | Runtime |
| AndroidX ViewBinding (`androidx.databinding:viewbinding`) | 9.1.0 | Apache-2.0 | Runtime support pulled in by Android Gradle Plugin 9.1 (viewBinding enabled) |
| Kotlin standard library (`org.jetbrains.kotlin:kotlin-stdlib`) | 2.2.10 | Apache-2.0 | Runtime (added by the Kotlin plugin) |
| Kotlin Coroutines Android (`org.jetbrains.kotlinx:kotlinx-coroutines-android`) | 1.9.0 | Apache-2.0 | Runtime |
| JetBrains annotations (`org.jetbrains:annotations`) | 23.0.0 | Apache-2.0 | Runtime (transitive) |
| Guava ListenableFuture (`com.google.guava:listenablefuture`) | 1.0 | Apache-2.0 | Runtime (transitive) |
| AndroidX / Lifecycle / Emoji2 / Collection / Tracing etc. | see Appendix | Apache-2.0 | Runtime transitives resolved by Gradle |
| Android desugar JDK libraries (`com.android.tools:desugar_jdk_libs`) | 2.1.5 | **GPL-2.0 with the Classpath Exception** | Build/desugaring support listed in the shipped runtime inventory; not project source. Full license text: <https://github.com/google/desugar_jdk_libs/blob/master/LICENSE> |

- The full Apache License 2.0 text ships in the app at `Android5.0/Main/app/src/main/assets/licenses/Apache-2.0.txt`; the app's “About → Third-party licenses” screen displays the bundled `LICENSE-SUMMARY.txt`, `modules.txt`, `Apache-2.0.txt`, the Unicode license/notice and `WEATHER-SOURCES.txt`.
- **Inventory drift (follow-up):** the shipped `modules.txt` lists 45 entries, including `androidx.profileinstaller:profileinstaller:1.3.1`, which `app/build.gradle` explicitly excludes from configurations. It does not list `androidx.databinding:viewbinding:9.1.0`, which is present on the release runtime classpath. The app's license page should be regenerated from the actual release dependency tree before publishing. This is a documentation accuracy issue, not a new license obligation: ViewBinding is Apache-2.0 and the excluded profileinstaller is not packaged.
- No copyleft runtime library was found in the app's own code; `desugar_jdk_libs` is the only GPL-family component listed, under the Classpath Exception. If the project's chosen source license is not GPL-compatible, keep its notice and confirm the classpath-exception use with the build toolchain terms.

## 3. Build and test tooling (not shipped in the release APK)

| Component | Version | License | Notes |
|---|---|---|---|
| Android Gradle Plugin (`com.android.application`) | 9.1.0 | Apache-2.0 | Build tool |
| Gradle (wrapper) | 9.3.1 | Apache-2.0 | Build tool |
| Kotlin compiler / stdlib | 2.2.10 | Apache-2.0 | Build tool |
| Android SDK build-tools (`aapt2`, `d8`, `apksigner`, `zipalign`) | installed | Apache-2.0 / Android SDK terms | Build/signing tools |
| JUnit (`junit:junit`) | 4.13.2 | Eclipse Public License 1.0 (EPL-1.0) | Unit tests only; `LICENSE-junit.txt` is inside the JAR |
| Hamcrest Core (`org.hamcrest:hamcrest-core`) | 1.3 | BSD-3-Clause | Unit tests only (transitive) |
| JSON-java (`org.json:json`) | 20240303 | Public Domain (per its POM; formerly the JSON license) | Unit tests only; Android's built-in `org.json` is used at runtime |
| AndroidX Test Runner (`androidx.test:runner`) | 1.5.2 | Apache-2.0 | Instrumentation tests only |
| AndroidX Test Ext JUnit (`androidx.test.ext:junit`) | 1.1.5 | Apache-2.0 | Instrumentation tests only |

Test and instrumentation dependencies are not packaged in the release APK.

## 4. Legacy tiers — Android 4.x and Android 2.x

- Both Legacy tiers are **pure Java** and use only Android platform APIs (`android.*`, `java.*`, `javax.*`, and platform `org.json`). No third-party JAR/AAR, Kotlin, AndroidX or Coroutines runtime libraries are bundled.
- Bundled assets:
  - **VHENSSans** six weights — author-owned, separate copyright (see §1).
  - **Unicode Unihan readings** — Unicode License v3 (`assets/readings/`).
  - **Weather sources notice** — `assets/licenses/WEATHER-SOURCES.txt`.
  - `assets/licenses/Apache-2.0.txt` is bundled and the Legacy About screen lists “Apache License 2.0”, while `assets/licenses/modules.txt` states that there are no third-party runtime modules. No specific Apache-licensed module is identified for the Legacy tiers; confirm whether this is a leftover template notice or map it to the intended component, and remove it if unused.
- The repository includes the policy and wizard test scripts under `tests/`; internal development audit scripts are not part of the public tree.

## 5. Data sources and APIs

Weather is the only routine network feature. No analytics, advertising, crash-reporting or telemetry endpoints were found. No API key or token is hardcoded in the source; BYOK keys are entered by the user and stored in app-private storage (`weather_private` on Android 5.0+, private SharedPreferences on Legacy), not logged, and included in a fine-grained `.vhlbackup` only when the sensitive BYOK item is selected.

| Provider | Usage in code | Endpoints / key handling | Attribution and terms (checked 2026-12-30) | Status in app |
|---|---|---|---|---|
| **Japan Meteorological Agency (JMA)** | Forecasts for Japan locations; official AMeDAS observations shown separately | `https://www.jma.go.jp/bosai` — area master, forecast/overview JSON, AMeDAS point observations; no key | Public Data License 1.0 (Japan) / JMA usage terms: attribution `出典：気象庁ホームページ (https://www.jma.go.jp/)`; forecasts relayed verbatim, no modification; JMA forecasts cover Japan only; 気象業務法 restrictions apply to forecast business. <https://www.jma.go.jp/jma/kishou/info/coment.html> | JMA credit is shown in the weather editor and detail page; Japan locations are blocked from non-JMA providers before request. |
| **Open-Meteo** | Global forecast and city/geocoding search | `https://api.open-meteo.com/v1/forecast`, `https://geocoding-api.open-meteo.com/v1/search`; no key | Data under CC BY 4.0. Free API is **non-commercial only** (rate limits: <10,000/day, 5,000/hour, 600/minute); commercial use requires a paid subscription. <https://open-meteo.com/en/terms> | `Open-Meteo · CC BY 4.0` is shown in the editor/detail; guide/About explain non-commercial terms. If the project monetises (ads, paid app, commercial promotion), switch to a paid plan or remove the free API. |
| **QWeather (和风天气)** | BYOK global forecast | User-entered API host + key; `https://<host>/v7/weather/...` with `X-QW-Api-Key` | QWeather Developer EULA; attribution must show “和风天气” or “QWeather” **and** every item in the API `metadata.attributions`; commercial use allowed under the Developer License. <https://dev.qweather.com/en/docs/terms/attribution/> · <https://staticpages.qweather.com/en/legal/developers-eula.html> | **Gap:** only the provider name appears in the picker; the app does not display `metadata.attributions`. Add attribution before promoting QWeather. |
| **OpenWeatherMap** | BYOK current + forecast | `https://api.openweathermap.org/data/2.5/...`; user's `appid` | Current self-service plans (Free–Professional) require attribution such as “Weather data provided by OpenWeather” with a link/logo; plan/ODbL/ShareAlike terms apply. <https://openweathermap.org/storage/app/media/documents/License_explainer_25%20Feb_25.pdf> · <https://openweathermap.org/faq> | **Gap:** no OpenWeather attribution text/link in the detail view; only the provider label in the picker. Add attribution or do not promote this provider yet. |
| **Seniverse (心知天气)** | BYOK current + daily forecast | `https://api.seniverse.com/v3/weather/...`; user key | Seniverse service agreement restricts caching and redistribution without authorisation; user's own key and plan terms apply. <https://www.seniverse.com/terms> | **Review:** the app caches weather locally; users must have the right to use their key under Seniverse's terms. Only provider label shown. |
| **Custom JSON** | User-configured HTTPS endpoint | `https://` only; placeholders `{lat}`, `{lon}`, `{city}`, `{key}` in URL/headers; optional JSONPath mapping (default `$.current.temp`) | The user is responsible for the endpoint and its terms. | No provider attribution is possible; user responsibility. The editor warns to use trusted HTTPS endpoints. |

- City search always uses Open-Meteo's geocoding API, including when another provider is selected.
- Weather requests are sent only to the selected provider; JMA is mandatory for Japan locations; there is no silent fallback or mixing of forecasts.
- Weather data is not guaranteed accurate, complete or available; the app warns not to rely on it for severe-weather warnings or safety decisions.

## 6. Fonts, icons, reading data and screenshots

| Item | Location | Source / license | Notes |
|---|---|---|---|
| VHENSSans (6 weights) | `Android5.0/Main/app/src/main/assets/fonts/`, `Android4.x/assets/fonts/`, `Android2.x/assets/fonts/` | PolyForm Noncommercial 1.0.0 (same as project); created by the author from hand-drawn sketches and letterforms with AI assistance (Codex); inspired by classic geometric sans-serif designs seen years earlier | Same files in all tiers; `LICENSE.txt` is bundled next to the fonts; no third-party font files included |
| Weather and UI icons | `res/drawable*/` | Project-original vectors/bitmaps per project docs; no third-party icon pack bundled | Runtime app icons come from installed packages |
| Unihan readings | `assets/readings/{ja,zh,ko}.bin`, `*.tsv` | Unicode 18.0.0, Unicode License v3 | Full notice and license included |
| Launcher icon | `res/mipmap-*` (5.0), `res/drawable-*/ic_launcher.png` (Legacy) | Android 5.0+ original 35Garaho artwork; Legacy reuses the author's earlier ZTab artwork | Consider replacing the Legacy icon for brand clarity |
| Wallpapers | Not bundled in source | Solid colours/system/user-selected images; any bundled custom wallpaper requires separate confirmation | User-generated/custom wallpaper data is not distributed in the repository |
| Screenshots | `docs/screenshots/` | 18 author-selected PNGs (480 × 854, KYF42, Simplified Chinese UI) | Metadata-stripped; see §8 |

## 7. Trademarks and independence

**Windows Phone is a trademark of Microsoft Corporation. This project is an independent work and is not affiliated with, endorsed by, or sponsored by Microsoft.**

The READMEs use “inspired by classic tile interfaces such as Windows Phone” only as a nominative description of visual inspiration. Windows Phone / Microsoft / Metro are not used in the project name, launcher label, icon or app UI; source comments use the neutral term “classic tile interface”.

Other names and marks mentioned in the project or documentation belong to their respective owners, including: Kyocera, Fujitsu, Sharp, KDDI / au, NTT docomo, Android, Google, Material Design, Open-Meteo, OpenWeatherMap, QWeather, Seniverse, Japan Meteorological Agency (JMA), Unicode, ADW, Nova, TeslaCoil, OpenAI and Codex. References to Kyocera/Fujitsu/Sharp keyboards, device models (KYF42, KYF31, F-03L), carrier/OEM libraries (`com.kyocera.hiddenlib`, `com.nextfp.android.util`) or icon-pack intents (`org.adw.launcher.THEMES`, `com.novalauncher.THEME`, `com.teslacoilsw.launcher.THEME`) are nominative compatibility references; no third-party code, icons or fonts from those parties are bundled.

Nominal device/carrier names may appear in comments, tests or string resources for key mapping and device profiles. They do not imply affiliation or endorsement. The project is independent of all device manufacturers, carriers, platform owners and data providers.

## 8. Screenshots and media

The public gallery in `docs/screenshots/` contains 18 PNG screenshots (480 × 854), selected by the author and shown in the three README files. All were captured on a Kyocera KYF42 running the Android 5.0+ edition with the Simplified Chinese UI. They cover Flat light grey, Neumorphism dark, Modern and desktop settings.

- No status bar is visible in the 18 images, and no OEM app icon or other third-party app icon appears.
- The home and drawer screens (01–03 and 06–08) show only `LK Health`, `ZESLauncher` and `アトモ天気`. The author confirms that two of these apps belong to friends and are shown with their owners' permission, and one is the author's own app. Those names and icons remain the property of their respective owners; no affiliation or endorsement beyond this permission is implied.
- The Modern screens (10–12) use an oil-painting-style image derived from an ocean photograph taken by the author, with AI-assisted style transformation. The author confirms it may be published. The wallpaper is not included as a standalone asset in this repository.
- All screenshot files are metadata-stripped PNGs. EXIF, XMP, Photoshop history and DPI metadata from the source files are not present. No device serial number, local path, account or precise location appears; the weather detail shows only the public JMA forecast area label “東京地方”.
- Some captures in this selection are from earlier 0.1.0 builds; the READMEs note this, and §10 records the optional recapture follow-up.

## 9. Privacy, secrets and repository hygiene

- No signing keystore, signing password, API key, device serial number, local home path or internal session record is included in the public tree. Signing material is supplied at build time through environment variables or a gitignored `keystore.properties` / `signing.properties`; release builds fail closed when it is absent.
- `.gitignore` excludes build outputs, local configuration, keystores (`*.jks`, `*.keystore`, `*.p12`), APKs/AABs and `.vhlbackup*` archives. Release APKs are attached to GitHub Releases rather than committed.
- API keys are entered by the user and stored in app-private storage; they are never written to logs. A fine-grained `.vhlbackup` includes a BYOK key only when the user explicitly selects the sensitive item.
- Weather is the only routine network feature; there are no analytics, advertising, crash-reporting or telemetry SDKs and no cloud account.
- The release assets are limited to the three flip-phone APKs and a three-entry `SHA256SUMS.txt`; no tablet APK is included.
- Functional compatibility strings `zes.tab.*` and comments about importing tablet backups remain in the backup code; they are deliberate backup-format compatibility, not tablet source or data.

## 10. Known limitations and open compliance items

1. **BYOK attribution:** add visible attribution for QWeather (`和风天气` / `QWeather` + `metadata.attributions`) and OpenWeatherMap (`Weather data provided by OpenWeather` + link/logo) in the weather detail/UI, or clearly mark those providers as bring-your-own-key/experimental and do not promote them until compliant. Review Seniverse caching and redistribution terms.
2. **Open-Meteo:** keep the free API non-commercial. If the project later adds ads, paid distribution or commercial promotion, switch to a paid Open-Meteo plan or remove the free provider. Re-check the terms at release time.
3. **In-app text and repository URL (resolved):** `BuildConfig.REPOSITORY_URL` is set to `https://github.com/VHENSS/35Garaho`, and stale local-test-build / wrong-license strings in About/Guide resources have been updated across all 14 locales. The rebuilt `v0.1.0` release artifacts included these changes, and they are carried forward in `v0.1.1` and `v0.1.2`.
4. **Inventory maintenance:** regenerate `modules.txt` / `LICENSE-SUMMARY.txt` from the actual release dependency tree (add `viewbinding:9.1.0`; remove or correctly describe the excluded `profileinstaller`). Confirm whether the Legacy `Apache-2.0.txt` maps to a component or is a leftover template.
5. **Legacy icon:** replace the reused ZTab/tablet icon with 35Garaho artwork for clear branding.
6. **Screenshot freshness:** the READMEs disclose that some captures are from earlier 0.1.0 builds. The Modern settings/appearance screens (10–11) in particular can be recaptured from the final build if exact current UI is required. Permission for the three apps and the author's ocean-photo wallpaper has been confirmed and recorded in §8.
7. **Legal review:** repository and release links point to <https://github.com/VHENSS/35Garaho>. This audit is an engineering inventory, not legal advice; re-verify provider terms and keep the font provenance/design note on file for future reference.

## 11. Verification performed

- Full source inspection of all three tiers: Gradle/build files, manifests, dependency declarations and resolved runtime classpath, source imports, URL scan, font/image/asset inventory, brand scan and privacy scan.
- Public Android 5.0+ sources built and unit-tested offline: **1658 tests, 0 failed, 1 skipped**.
- Android 4.x and Android 2.x builds succeeded with the public signing lookup and new output names: `35Garaho-Android4.x-release.apk` and `35Garaho-Android2.x-release.apk` (signature verification passed: Android 5.0+ v1 + v2 + v3; Android 4.x v1 + v2; Android 2.x v1 only).
- Release assets were rebuilt from the public source tree with the project signing key after adding the PolyForm Noncommercial license to the font assets; each APK contains `assets/fonts/LICENSE.txt` and all six VHENSSans weights. SHA-256 values are in the README download tables and `release_assets/SHA256SUMS.txt`. The earlier pre-rebuild copies are archived outside the repository and are not part of this release.
- License audit: `LICENSE` contains the PolyForm Noncommercial License 1.0.0 with the Required Notice line; `NOTICE` and all three `assets/fonts/LICENSE.txt` copies match the project terms. READMEs state this is source-available/noncommercial and not OSI-approved open source; third-party components keep their own licenses.
- Repository audit (v0.1.2 tree): 3068 files, 23.0 MiB, 0 privacy hits, 0 forbidden files, 0 brand hits in source/resources, and valid Gradle/manifest/build-script checks.
- Screenshot audit: 18 selected images, 480 × 854, visible UI checked, source metadata removed and pixel data preserved on PNG re-encoding.

## Appendix A — Shipped runtime module inventory (Android 5.0+)

Source: `Android5.0/Main/app/src/main/assets/licenses/modules.txt` as shipped (45 entries; see the drift note in §2). All entries below are AndroidX/Kotlin/JetBrains/Guava components under Apache-2.0 except `com.android.tools:desugar_jdk_libs:2.1.5` (GPL-2.0 with Classpath Exception). `androidx.databinding:viewbinding:9.1.0` is additionally present on the resolved release runtime classpath (Apache-2.0).

```text
androidx.activity:activity:1.7.0
androidx.annotation:annotation-experimental:1.4.1
androidx.annotation:annotation-jvm:1.8.1
androidx.annotation:annotation:1.8.1
androidx.appcompat:appcompat-resources:1.7.0
androidx.appcompat:appcompat:1.7.0
androidx.arch.core:core-common:2.2.0
androidx.arch.core:core-runtime:2.2.0
androidx.collection:collection-jvm:1.4.2
androidx.collection:collection:1.4.2
androidx.concurrent:concurrent-futures:1.1.0
androidx.core:core-ktx:1.15.0
androidx.core:core:1.15.0
androidx.cursoradapter:cursoradapter:1.0.0
androidx.customview:customview:1.0.0
androidx.drawerlayout:drawerlayout:1.0.0
androidx.emoji2:emoji2-views-helper:1.3.0
androidx.emoji2:emoji2:1.3.0
androidx.fragment:fragment:1.5.4
androidx.interpolator:interpolator:1.0.0
androidx.lifecycle:lifecycle-common:2.6.2
androidx.lifecycle:lifecycle-livedata-core:2.6.2
androidx.lifecycle:lifecycle-livedata:2.6.2
androidx.lifecycle:lifecycle-process:2.6.2
androidx.lifecycle:lifecycle-runtime:2.6.2
androidx.lifecycle:lifecycle-viewmodel-savedstate:2.6.2
androidx.lifecycle:lifecycle-viewmodel:2.6.2
androidx.loader:loader:1.0.0
androidx.profileinstaller:profileinstaller:1.3.1
androidx.resourceinspection:resourceinspection-annotation:1.0.1
androidx.savedstate:savedstate:1.2.1
androidx.startup:startup-runtime:1.1.1
androidx.tracing:tracing:1.2.0
androidx.vectordrawable:vectordrawable-animated:1.1.0
androidx.vectordrawable:vectordrawable:1.1.0
androidx.versionedparcelable:versionedparcelable:1.1.1
androidx.viewpager:viewpager:1.0.0
com.google.guava:listenablefuture:1.0
org.jetbrains.kotlin:kotlin-stdlib:2.2.10
org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0
org.jetbrains.kotlinx:kotlinx-coroutines-bom:1.9.0
org.jetbrains.kotlinx:kotlinx-coroutines-core-jvm:1.9.0
org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0
org.jetbrains:annotations:23.0.0
com.android.tools:desugar_jdk_libs:2.1.5
```
