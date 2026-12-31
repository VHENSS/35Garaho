package zes.grh.core.anim;

import android.app.Activity;
import android.content.Context;
import java.util.HashSet;
import java.util.Locale;

/**
 * Pure system-package filter for return-to-home tracking.
 * Does not inspect external tasks or request usage-access permissions;
 * Motion relies strictly on the launcher's own in-memory launch records.
 */
public final class AppReturnTracker {
    public static final class AppIdentity {
        public final String packageName;
        public final String className;

        public AppIdentity(String packageName, String className) {
            this.packageName = packageName;
            this.className = className;
        }
    }

    private static final HashSet<String> IGNORED_PACKAGES = new HashSet<String>();
    static {
        IGNORED_PACKAGES.add("com.android.systemui");
        IGNORED_PACKAGES.add("android");
        IGNORED_PACKAGES.add("com.android.keyguard");
        IGNORED_PACKAGES.add("com.google.android.permissioncontroller");
        IGNORED_PACKAGES.add("com.android.permissioncontroller");
        IGNORED_PACKAGES.add("com.android.dreams.basic");
        IGNORED_PACKAGES.add("com.android.dreams.phototable");
        IGNORED_PACKAGES.add("com.android.screensaver");
        IGNORED_PACKAGES.add("com.android.wallpaper.livepicker");
    }

    private AppReturnTracker() {}

    /** Pure filter excluding system UI, keyguard/lockscreen, dream, permission dialogs, and self. */
    public static boolean isIgnoredSystemPackage(String pkg, String cls, String selfPackage) {
        if (pkg == null || pkg.trim().length() == 0) return true;
        if (pkg.equals(selfPackage) || IGNORED_PACKAGES.contains(pkg)) return true;
        String lowerPkg = pkg.toLowerCase(Locale.US);
        if (lowerPkg.startsWith("com.android.dreams.")
                || lowerPkg.indexOf(".systemui") >= 0
                || lowerPkg.indexOf(".keyguard") >= 0
                || lowerPkg.indexOf(".lockscreen") >= 0
                || lowerPkg.indexOf(".permissioncontroller") >= 0
                || lowerPkg.indexOf(".biometric") >= 0) {
            return true;
        }
        if (cls != null && cls.trim().length() > 0) {
            String lowerCls = cls.toLowerCase(Locale.US);
            if (lowerCls.indexOf("keyguard") >= 0
                    || lowerCls.indexOf("lockscreen") >= 0
                    || lowerCls.indexOf("biometricprompt") >= 0
                    || lowerCls.indexOf("grantpermissions") >= 0
                    || lowerCls.indexOf("dreamactivity") >= 0) {
                return true;
            }
        }
        return false;
    }

    public static boolean hasUsageAccess(Context context) {
        return false;
    }

    public static AppIdentity detectClosingApp(Context context, String selfPackage, long lookbackMs) {
        return null;
    }

    public static void openUsageAccessSettings(Activity activity) {
        // Intentionally unused: launcher relies strictly on internal launch records.
    }
}
