package zes.grh.core.keypad

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import android.view.Window
import zes.grh.core.systembars.SystemBarsHelper
import java.lang.reflect.Method

/** Detected OEM system native softkey bar backend. */
enum class OemSoftkeyBackend(val id: String, val label: String) {
    NONE("none", "Unsupported"),
    KYOCERA_KCFP("kcfp", "KCfpSoftkeyGuide"),
    NEXTFP("nextfp", "NfpSoftkeyGuide"),
    BROADCAST("broadcast", "CHANGE_NAV_BAR")
}

/**
 * Pure-reflection OEM System Softkey Bar integration bridge (ZERO bundled vendor JARs).
 *
 * Adapter priority chain:
 *  1. [NextFpAdapter] — reflects `com.nextfp.android.util.NfpSoftkeyGuide` (public OEM library
 *     declared as `<uses-library android:required="false"/>` on Kyocera / Sharp / Fujitsu NextFP).
 *  2. [KyoceraKCfpAdapter] — reflects `jp.kyocera.kcfp.util.KCfpSoftkeyGuide` (`getSoftkeyGuide(Window)`
 *     or `Window.getSoftkeyGuide()`) for Kyocera models without `com.nextfp.android.util`.
 *  3. [BroadcastSoftkeyAdapter] — legacy 3-softkey `android.intent.action.CHANGE_NAV_BAR` fallback.
 *     It only targets **system** manifest receivers resolved for the action and always sends an
 *     explicit ComponentName broadcast (never implicit). See [OemSoftkeyBroadcastPolicy].
 */

/**
 * Security boundary for the legacy `CHANGE_NAV_BAR` OEM softkey fallback.
 *
 * Exact contract (honoured only when a **system** manifest receiver resolves for the action):
 *  - action: `android.intent.action.CHANGE_NAV_BAR`
 *  - receiver: manifest-declared, matched with `MATCH_DEFAULT_ONLY`, `FLAG_SYSTEM` set
 *  - extras: `left`, `center`, `right` (sanitized softkey labels, <= 64 chars),
 *            `from_package` (our package name)
 *  - delivery: explicit `ComponentName` only — never an implicit broadcast, so third-party
 *    apps and dynamically registered receivers cannot observe the softkey labels.
 *
 * KYF31 / KYF42 evidence: `active=NfpSoftkeyGuide`, `Broadcast=false` (no receiver), so this
 * fallback is dormant there; the reflection adapters above are unchanged.
 */
internal object OemSoftkeyBroadcastPolicy {
    const val ACTION = "android.intent.action.CHANGE_NAV_BAR"
    const val EXTRA_LEFT = "left"
    const val EXTRA_CENTER = "center"
    const val EXTRA_RIGHT = "right"
    const val EXTRA_FROM_PACKAGE = "from_package"
    const val MAX_LABEL_CHARS = 64
    const val MAX_TARGETS = 8

    data class Candidate(val packageName: String, val className: String, val systemApp: Boolean)
    data class Target(val packageName: String, val className: String)

    /** Only system receivers (never our own package, never non-system apps), de-duplicated. */
    fun selectTargets(candidates: List<Candidate>, ownPackage: String): List<Target> =
        candidates.asSequence()
            .filter { it.systemApp }
            .filter { it.packageName.isNotBlank() && it.className.isNotBlank() }
            .filter { it.packageName != ownPackage }
            .map { Target(it.packageName, it.className) }
            .distinct()
            .sortedWith(compareBy<Target> { it.packageName }.thenBy { it.className })
            .take(MAX_TARGETS)
            .toList()

    /** One-line, control-character-free, bounded OEM softkey label. */
    fun sanitizeLabel(raw: String): String {
        val cleaned = buildString {
            for (ch in raw) {
                val code = ch.code
                append(if (code < 0x20 || code == 0x7f || ch.isWhitespace()) ' ' else ch)
            }
        }.replace(Regex(" +"), " ").trim()
        return if (cleaned.length <= MAX_LABEL_CHARS) cleaned else cleaned.take(MAX_LABEL_CHARS).trimEnd()
    }

    /** Exact whitelist of four extras sent to the OEM receiver; values are sanitized once here. */
    fun payload(left: String, center: String, right: String, fromPackage: String): Map<String, String> =
        linkedMapOf(
            EXTRA_LEFT to sanitizeLabel(left),
            EXTRA_CENTER to sanitizeLabel(center),
            EXTRA_RIGHT to sanitizeLabel(right),
            EXTRA_FROM_PACKAGE to sanitizeLabel(fromPackage)
        )
}
object OemSoftkeyBridge {
    private const val TAG = "35Garaho.Softkey"

    interface Adapter {
        val backend: OemSoftkeyBackend
        fun isClassAvailable(context: Context): Boolean
        fun probeWindow(window: Window): Boolean
        fun applyLabels(context: Context, window: Window, scene: SoftkeyScene, labels: SoftkeyLabels): Boolean
        fun show(window: Window): Boolean
        fun hide(window: Window): Boolean
        fun diagnosticSummary(): String
    }

    /**
     * Reflects `jp.kyocera.kcfp.util.KCfpSoftkeyGuide`.
     * Supports both `KCfpSoftkeyGuide.getSoftkeyGuide(Window)` and `Window.getSoftkeyGuide()`.
     */
    private class KyoceraKCfpAdapter : Adapter {
        override val backend = OemSoftkeyBackend.KYOCERA_KCFP

        private var initialized = false
        private var guideClass: Class<*>? = null
        private var staticGetter: Method? = null
        private var windowGetter: Method? = null
        private var setTextCharSeq: Method? = null
        private var setEnabled: Method? = null
        private var showMethod: Method? = null
        private var hideMethod: Method? = null
        private var invalidateMethod: Method? = null
        private var pendingApplyMethod: Method? = null
        private var translucentMethod: Method? = null
        private var lastError: String? = null

        var idxCsk = 0; private set
        var idxSk1 = 1; private set
        var idxSk2 = 2; private set
        var idxSk3 = 3; private set
        var idxSk4 = 4; private set

        private fun ensureInit() {
            if (initialized) return
            initialized = true
            try {
                val cls = Class.forName("jp.kyocera.kcfp.util.KCfpSoftkeyGuide")
                guideClass = cls
                staticGetter = runCatching { cls.getMethod("getSoftkeyGuide", Window::class.java) }.getOrNull()
                windowGetter = runCatching { Window::class.java.getMethod("getSoftkeyGuide") }.getOrNull()
                setTextCharSeq = runCatching { cls.getMethod("setText", Int::class.javaPrimitiveType, CharSequence::class.java) }.getOrNull()
                setEnabled = runCatching { cls.getMethod("setEnabled", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType) }.getOrNull()
                showMethod = runCatching { cls.getMethod("show") }.getOrNull()
                hideMethod = runCatching { cls.getMethod("hide") }.getOrNull()
                invalidateMethod = runCatching { cls.getMethod("invalidate") }.getOrNull()
                pendingApplyMethod = runCatching { cls.getMethod("pendingApply", Boolean::class.javaPrimitiveType) }.getOrNull()
                translucentMethod = runCatching { cls.getMethod("translucent", Boolean::class.javaPrimitiveType) }.getOrNull()
                idxCsk = readIntField(cls, "INDEX_CSK", 0)
                idxSk1 = readIntField(cls, "INDEX_SK1", 1)
                idxSk2 = readIntField(cls, "INDEX_SK2", 2)
                idxSk3 = readIntField(cls, "INDEX_SK3", 3)
                idxSk4 = readIntField(cls, "INDEX_SK4", 4)
                Log.i(
                    TAG,
                    "KCfpSoftkeyGuide resolved: staticGetter=${staticGetter != null}, windowGetter=${windowGetter != null}, " +
                        "setText=${setTextCharSeq != null}, setEnabled=${setEnabled != null}, show=${showMethod != null}, " +
                        "hide=${hideMethod != null}, invalidate=${invalidateMethod != null}, pendingApply=${pendingApplyMethod != null}, " +
                        "indices=[CSK=$idxCsk, SK1=$idxSk1, SK2=$idxSk2, SK3=$idxSk3, SK4=$idxSk4]"
                )
            } catch (t: Throwable) {
                lastError = "${t.javaClass.simpleName}: ${t.message}"
                Log.i(TAG, "KCfpSoftkeyGuide unavailable: $lastError")
            }
        }

        private fun getGuide(window: Window): Any? {
            ensureInit()
            if (guideClass == null || setTextCharSeq == null) return null
            return runCatching {
                staticGetter?.invoke(null, window) ?: windowGetter?.invoke(window)
            }.onFailure {
                lastError = "${it.javaClass.simpleName}: ${it.message}"
                Log.w(TAG, "KCfpSoftkeyGuide getGuide failed: $lastError")
            }.getOrNull()
        }

        override fun isClassAvailable(context: Context): Boolean {
            ensureInit()
            return guideClass != null && setTextCharSeq != null && (staticGetter != null || windowGetter != null)
        }

        override fun probeWindow(window: Window): Boolean = getGuide(window) != null

        override fun applyLabels(context: Context, window: Window, scene: SoftkeyScene, labels: SoftkeyLabels): Boolean {
            val guide = getGuide(window) ?: return false
            return runCatching {
                pendingApplyMethod?.invoke(guide, true)
                val resolved = flattenForOem(scene, labels)
                pushSlot(guide, idxCsk, resolved.center)
                pushSlot(guide, idxSk1, resolved.leftTop)
                pushSlot(guide, idxSk2, resolved.rightTop)
                pushSlot(guide, idxSk3, resolved.leftBottom)
                pushSlot(guide, idxSk4, resolved.rightBottom)
                pendingApplyMethod?.invoke(guide, false)
                showMethod?.invoke(guide)
                invalidateMethod?.invoke(guide)
                true
            }.onFailure {
                lastError = "${it.javaClass.simpleName}: ${it.message}"
                Log.w(TAG, "KCfpSoftkeyGuide applyLabels failed: $lastError")
            }.getOrDefault(false)
        }

        private fun pushSlot(guide: Any, index: Int, text: String) {
            setTextCharSeq?.invoke(guide, index, text)
            setEnabled?.invoke(guide, index, text.isNotEmpty())
        }

        override fun show(window: Window): Boolean {
            val guide = getGuide(window) ?: return false
            return runCatching {
                showMethod?.invoke(guide)
                invalidateMethod?.invoke(guide)
                true
            }.getOrDefault(false)
        }

        override fun hide(window: Window): Boolean {
            val guide = getGuide(window) ?: return false
            return runCatching {
                hideMethod?.invoke(guide)
                invalidateMethod?.invoke(guide)
                true
            }.getOrDefault(false)
        }

        override fun diagnosticSummary(): String {
            ensureInit()
            return if (guideClass != null && setTextCharSeq != null) {
                "KCfpSoftkeyGuide(OK, CSK=$idxCsk SK1=$idxSk1 SK2=$idxSk2 SK3=$idxSk3 SK4=$idxSk4)"
            } else {
                "KCfpSoftkeyGuide(N/A: ${lastError ?: "not found"})"
            }
        }
    }

    /**
     * Reflects `com.nextfp.android.util.NfpSoftkeyGuide` (Kyocera / Sharp / Fujitsu NextFP public library).
     * Exact methods verified against pulled `com.nextfp.android.util.jar`:
     *   static getSoftkeyGuide(Window): NfpSoftkeyGuide
     *   setText(int, CharSequence), setEnabled(int, boolean), show(), hide(),
     *   translucent(boolean), pendingApply(boolean), invalidate()
     *   INDEX_CSK=0, INDEX_SK1=1, INDEX_SK2=2, INDEX_SK3=3, INDEX_SK4=4
     */
    private class NextFpAdapter : Adapter {
        override val backend = OemSoftkeyBackend.NEXTFP

        private var initialized = false
        private var guideClass: Class<*>? = null
        private var getSoftkeyGuide: Method? = null
        private var setTextCharSeq: Method? = null
        private var setEnabled: Method? = null
        private var showMethod: Method? = null
        private var hideMethod: Method? = null
        private var invalidateMethod: Method? = null
        private var pendingApplyMethod: Method? = null
        private var lastError: String? = null

        var idxCsk = 0; private set
        var idxSk1 = 1; private set
        var idxSk2 = 2; private set
        var idxSk3 = 3; private set
        var idxSk4 = 4; private set

        private fun ensureInit() {
            if (initialized) return
            initialized = true
            try {
                val cls = Class.forName("com.nextfp.android.util.NfpSoftkeyGuide")
                guideClass = cls
                getSoftkeyGuide = cls.getMethod("getSoftkeyGuide", Window::class.java)
                setTextCharSeq = cls.getMethod("setText", Int::class.javaPrimitiveType, CharSequence::class.java)
                setEnabled = runCatching { cls.getMethod("setEnabled", Int::class.javaPrimitiveType, Boolean::class.javaPrimitiveType) }.getOrNull()
                showMethod = runCatching { cls.getMethod("show") }.getOrNull()
                hideMethod = runCatching { cls.getMethod("hide") }.getOrNull()
                invalidateMethod = runCatching { cls.getMethod("invalidate") }.getOrNull()
                pendingApplyMethod = runCatching { cls.getMethod("pendingApply", Boolean::class.javaPrimitiveType) }.getOrNull()
                idxCsk = readIntField(cls, "INDEX_CSK", 0)
                idxSk1 = readIntField(cls, "INDEX_SK1", 1)
                idxSk2 = readIntField(cls, "INDEX_SK2", 2)
                idxSk3 = readIntField(cls, "INDEX_SK3", 3)
                idxSk4 = readIntField(cls, "INDEX_SK4", 4)
                Log.i(
                    TAG,
                    "NfpSoftkeyGuide resolved: getSoftkeyGuide=${getSoftkeyGuide != null}, " +
                        "setText=${setTextCharSeq != null}, setEnabled=${setEnabled != null}, show=${showMethod != null}, " +
                        "hide=${hideMethod != null}, invalidate=${invalidateMethod != null}, pendingApply=${pendingApplyMethod != null}, " +
                        "indices=[CSK=$idxCsk, SK1=$idxSk1, SK2=$idxSk2, SK3=$idxSk3, SK4=$idxSk4]"
                )
            } catch (t: Throwable) {
                lastError = "${t.javaClass.simpleName}: ${t.message}"
                Log.i(TAG, "NfpSoftkeyGuide unavailable: $lastError")
            }
        }

        private fun getGuide(window: Window): Any? {
            ensureInit()
            val getter = getSoftkeyGuide ?: return null
            return runCatching { getter.invoke(null, window) }
                .onFailure {
                    lastError = "${it.javaClass.simpleName}: ${it.message}"
                    Log.w(TAG, "NfpSoftkeyGuide.getSoftkeyGuide(window) failed: $lastError")
                }
                .getOrNull()
        }

        override fun isClassAvailable(context: Context): Boolean {
            ensureInit()
            return guideClass != null && getSoftkeyGuide != null && setTextCharSeq != null
        }

        override fun probeWindow(window: Window): Boolean = getGuide(window) != null

        override fun applyLabels(context: Context, window: Window, scene: SoftkeyScene, labels: SoftkeyLabels): Boolean {
            val guide = getGuide(window) ?: return false
            return runCatching {
                pendingApplyMethod?.invoke(guide, true)
                val resolved = flattenForOem(scene, labels)
                pushSlot(guide, idxCsk, resolved.center)
                pushSlot(guide, idxSk1, resolved.leftTop)
                pushSlot(guide, idxSk2, resolved.rightTop)
                pushSlot(guide, idxSk3, resolved.leftBottom)
                pushSlot(guide, idxSk4, resolved.rightBottom)
                pendingApplyMethod?.invoke(guide, false)
                showMethod?.invoke(guide)
                invalidateMethod?.invoke(guide)
                true
            }.onFailure {
                lastError = "${it.javaClass.simpleName}: ${it.message}"
                Log.w(TAG, "NfpSoftkeyGuide applyLabels failed: $lastError")
            }.getOrDefault(false)
        }

        private fun pushSlot(guide: Any, index: Int, text: String) {
            setTextCharSeq?.invoke(guide, index, text)
            setEnabled?.invoke(guide, index, text.isNotEmpty())
        }

        override fun show(window: Window): Boolean {
            val guide = getGuide(window) ?: return false
            return runCatching {
                showMethod?.invoke(guide)
                invalidateMethod?.invoke(guide)
                true
            }.getOrDefault(false)
        }

        override fun hide(window: Window): Boolean {
            val guide = getGuide(window) ?: return false
            return runCatching {
                hideMethod?.invoke(guide)
                invalidateMethod?.invoke(guide)
                true
            }.getOrDefault(false)
        }

        override fun diagnosticSummary(): String {
            ensureInit()
            return if (guideClass != null && getSoftkeyGuide != null) {
                "NfpSoftkeyGuide(OK, CSK=$idxCsk SK1=$idxSk1 SK2=$idxSk2 SK3=$idxSk3 SK4=$idxSk4)"
            } else {
                "NfpSoftkeyGuide(N/A: ${lastError ?: "not found"})"
            }
        }
    }

    /** Generic 3-softkey broadcast fallback (`android.intent.action.CHANGE_NAV_BAR`). */
    private class BroadcastSoftkeyAdapter : Adapter {
        override val backend = OemSoftkeyBackend.BROADCAST
        private var checked = false
        private var supported = false
        private var targets: List<OemSoftkeyBroadcastPolicy.Target> = emptyList()

        override fun isClassAvailable(context: Context): Boolean {
            if (!checked) {
                checked = true
                targets = runCatching { resolveTargets(context) }.getOrDefault(emptyList())
                supported = targets.isNotEmpty()
                Log.i(
                    TAG,
                    "CHANGE_NAV_BAR broadcast receiver detected=$supported systemTargets=" +
                        targets.joinToString(",") { it.packageName + "/" + it.className }
                )
            }
            return supported
        }

        /**
         * Resolve only manifest system receivers for the legacy action. The result is used as
         * an explicit-target whitelist; we never call sendBroadcast with an implicit Intent.
         */
        private fun resolveTargets(context: Context): List<OemSoftkeyBroadcastPolicy.Target> {
            val probe = Intent(OemSoftkeyBroadcastPolicy.ACTION)
            val infos = context.packageManager.queryBroadcastReceivers(probe, PackageManager.MATCH_DEFAULT_ONLY)
                ?: return emptyList()
            val candidates = ArrayList<OemSoftkeyBroadcastPolicy.Candidate>()
            for (ri in infos) {
                val ai = ri.activityInfo ?: continue
                val app = ai.applicationInfo ?: continue
                val pkg = ai.packageName?.takeIf { it.isNotBlank() } ?: app.packageName
                candidates += OemSoftkeyBroadcastPolicy.Candidate(
                    packageName = pkg,
                    className = ai.name.orEmpty(),
                    systemApp = (app.flags and ApplicationInfo.FLAG_SYSTEM) != 0
                )
            }
            return OemSoftkeyBroadcastPolicy.selectTargets(candidates, context.packageName)
        }

        override fun probeWindow(window: Window): Boolean = isClassAvailable(window.context)

        override fun applyLabels(context: Context, window: Window, scene: SoftkeyScene, labels: SoftkeyLabels): Boolean {
            if (!isClassAvailable(context) || targets.isEmpty()) return false
            val resolved = flattenForOem(scene, labels)
            val payload = OemSoftkeyBroadcastPolicy.payload(
                left = resolved.leftBottom.ifEmpty { resolved.leftTop },
                center = resolved.center,
                right = resolved.rightBottom.ifEmpty { resolved.rightTop },
                fromPackage = context.packageName
            )
            var attempted = false
            for (target in targets) {
                runCatching {
                    val intent = Intent(OemSoftkeyBroadcastPolicy.ACTION).apply {
                        setComponent(ComponentName(target.packageName, target.className))
                        for ((name, value) in payload) putExtra(name, value)
                    }
                    context.sendBroadcast(intent)
                }
                    .onSuccess { attempted = true }
                    .onFailure { Log.w(TAG, "CHANGE_NAV_BAR explicit send failed: ${it.javaClass.simpleName}") }
            }
            return attempted
        }

        override fun show(window: Window): Boolean = false
        override fun hide(window: Window): Boolean = false
        override fun diagnosticSummary(): String =
            "CHANGE_NAV_BAR(${if (supported) "OK targets=${targets.size}" else "N/A"})"
    }

    private val nfpAdapter = NextFpAdapter()
    private val kcfpAdapter = KyoceraKCfpAdapter()
    private val broadcastAdapter = BroadcastSoftkeyAdapter()
    private val adapters: List<Adapter> = listOf(nfpAdapter, kcfpAdapter, broadcastAdapter)

    private var probed = false
    private var activeAdapter: Adapter? = null

    private fun readIntField(cls: Class<*>, name: String, fallback: Int): Int =
        runCatching { cls.getField(name).getInt(null) }.getOrDefault(fallback)

    /** Normalizes two-layer scenes onto the 5 standard softkey slots. */
    internal fun flattenForOem(scene: SoftkeyScene, labels: SoftkeyLabels): SoftkeyLabels = when (scene) {
        SoftkeyScene.TWO_LAYER_GROUP1 -> SoftkeyLabels(
            center = "* + 0-9",
            rightBottom = labels.rightBottom.ifEmpty { "Cancel" }
        )
        SoftkeyScene.TWO_LAYER_GROUP2 -> SoftkeyLabels(
            center = "# + 0-9",
            rightBottom = labels.rightBottom.ifEmpty { "Cancel" }
        )
        else -> labels
    }

    /** Probes all adapters once and logs full diagnostics for real-device logcat verification. */
    fun probe(context: Context, window: Window? = null): OemSoftkeyBackend {
        if (!probed || (window != null && activeAdapter == null)) {
            probed = true
            // Always log both NfpSoftkeyGuide and KCfpSoftkeyGuide diagnostics once
            val nfpClass = nfpAdapter.isClassAvailable(context)
            val kcfpClass = kcfpAdapter.isClassAvailable(context)
            val bcastClass = broadcastAdapter.isClassAvailable(context)
            val nfpWin = if (window != null && nfpClass) nfpAdapter.probeWindow(window) else false
            val kcfpWin = if (window != null && kcfpClass) kcfpAdapter.probeWindow(window) else false

            activeAdapter = when {
                window != null && nfpWin -> nfpAdapter
                window != null && kcfpWin -> kcfpAdapter
                window == null && nfpClass -> nfpAdapter
                window == null && kcfpClass -> kcfpAdapter
                bcastClass -> broadcastAdapter
                else -> null
            }
            Log.i(
                TAG,
                "OEM Softkey Probe [${Build.MANUFACTURER} ${Build.MODEL} API ${Build.VERSION.SDK_INT}]: " +
                    "active=${activeAdapter?.backend?.label ?: "NONE"} | " +
                    "NFP(cls=$nfpClass,win=$nfpWin) | KCfp(cls=$kcfpClass,win=$kcfpWin) | Broadcast=$bcastClass"
            )
        }
        return activeAdapter?.backend ?: OemSoftkeyBackend.NONE
    }

    fun isSupported(context: Context, window: Window? = null): Boolean =
        probe(context, window) != OemSoftkeyBackend.NONE

    fun detectedBackend(context: Context, window: Window? = null): OemSoftkeyBackend =
        probe(context, window)

    /** True on NextFP / KCfp garaho OEMs whose status bar renders fixed white icon bitmaps. */
    fun hasOemLockedWhiteStatusIcons(context: Context, window: Window? = null): Boolean {
        val b = detectedBackend(context, window)
        return b == OemSoftkeyBackend.NEXTFP || b == OemSoftkeyBackend.KYOCERA_KCFP
    }

    fun diagnosticReport(context: Context): String {
        probe(context)
        return adapters.joinToString(" | ") { it.diagnosticSummary() }
    }

    /**
     * Factory default bottom-bar engine: use the detected OEM native softkey bar whenever it is
     * really available; otherwise keep the app-drawn custom bar. An explicit saved engine choice
     * always wins over this default.
     */
    fun defaultEngine(supported: Boolean): SoftkeyBarEngine =
        if (supported) SoftkeyBarEngine.OEM_NATIVE else SoftkeyBarEngine.APP_CUSTOM

    /** Returns effective engine: falls back cleanly to APP_CUSTOM if OEM_NATIVE is unsupported. */
    fun effectiveEngine(context: Context, config: SoftkeyConfig, window: Window? = null): SoftkeyBarEngine {
        if (config.engine == SoftkeyBarEngine.OEM_NATIVE && isSupported(context, window)) {
            return SoftkeyBarEngine.OEM_NATIVE
        }
        return SoftkeyBarEngine.APP_CUSTOM
    }

    /** Pushes live softkey labels into the OEM system bar (no-op unless active & supported). */
    fun pushLabels(context: Context, window: Window?, scene: SoftkeyScene, labels: SoftkeyLabels): Boolean {
        if (window == null) return false
        probe(context, window)
        val adapter = activeAdapter ?: return false
        return adapter.applyLabels(context, window, scene, labels)
    }

    /** Explicitly hides the OEM system softkey guide when APP_CUSTOM auto-hide is enabled. */
    fun hideSystemGuide(context: Context, window: Window?) {
        if (window == null) return
        probe(context, window)
        activeAdapter?.hide(window)
    }

    /** Explicitly restores the OEM system softkey guide when switching to OEM_NATIVE mode. */
    fun showSystemGuide(context: Context, window: Window?) {
        if (window == null) return
        probe(context, window)
        activeAdapter?.show(window)
    }

    /** Returns system navigation bar height in pixels (used for Home/Drawer bottom inset in OEM_NATIVE mode). */
    fun systemNavBarHeightPx(context: Context): Int = SystemBarsHelper.navigationBarHeightPx(context)

    /** Returns system status bar height in pixels (keeps KYF42 top status bar unobstructed). */
    fun systemStatusBarHeightPx(context: Context): Int = SystemBarsHelper.statusBarHeightPx(context)

    /**
     * Applies consistent Dual-Mode system navigation & status bar chrome to any Dialog window:
     * - In `APP_CUSTOM` with `autoHideSystemNavInCustom == true`: hides the OEM system navigation bar
     *   via immersive sticky flags + `hideSystemGuide(window)` while keeping the top Status Bar visible
     *   (unless user explicitly hid status bar), eliminating any double-layer bottom bar.
     * - In `OEM_NATIVE` (when supported): keeps the OEM system navigation bar VISIBLE and lets the
     *   dialog content fit neatly above it (`setDecorFitsSystemWindows(window, true)`), with ZERO double bar.
     *
     * Window flags/controller work now lives in [SystemBarsHelper]; this is the compatibility
     * entry point for older callers.
     */
    fun applyDialogWindowChrome(
        context: Context,
        window: Window?,
        softkeyConfig: SoftkeyConfig,
        hideStatusBar: Boolean = false
    ) {
        SystemBarsHelper.applyDialogWindowChrome(context, window, softkeyConfig, hideStatusBar)
    }
}
