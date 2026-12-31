package zes.grh.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Release signing source contract (Gradle itself is not run from JVM unit tests).
 *
 * Release signing must fail closed: no debug-key fallback, a task-graph gate that fails before
 * release packaging when any ZES_* value is missing or the keystore is unreadable, and a clear
 * message that never prints secret values. Debug builds stay outside the gate.
 */
class ReleaseSigningPolicyTest {
    private val build: String = listOf(File("app/build.gradle"), File("build.gradle"))
        .first { it.isFile }.readText()

    @Test
    fun releaseBuildTypeNeverFallsBackToDebugSigning() {
        assertFalse("the old debug-signing fallback must be gone",
            build.contains("hasReleaseKeystore ? signingConfigs.release : signingConfigs.debug"))
        assertFalse("release must never be assigned the debug signing config",
            build.contains("signingConfig signingConfigs.debug") ||
                build.contains(": signingConfigs.debug"))
        assertTrue("release must reference the release signing config",
            build.contains("signingConfig signingConfigs.release"))
    }

    @Test
    fun releaseSigningGateCoversMissingValuesAndUnreadableKeystore() {
        assertTrue(build.contains("ZES_KEYSTORE") && build.contains("ZES_KEY_ALIAS") &&
            build.contains("ZES_STORE_PASS") && build.contains("ZES_KEY_PASS"))
        assertTrue("missing values must be collected for the error message",
            build.contains("missingSigningValues"))
        assertTrue("keystore readability must be checked",
            build.contains("keystoreFile.isFile()") && build.contains("keystoreFile.canRead()"))
        assertTrue("release builds must be rejected before packaging when signing is absent",
            build.contains("gradle.taskGraph.whenReady") && build.contains("releaseSigningTaskNames"))
        assertTrue("the error must explain that release never falls back to debug",
            build.contains("Release builds never fall back to the debug signing key"))
        assertTrue("the gate must throw a Gradle build failure",
            build.contains("throw new GradleException(releaseSigningProblem())"))
    }

    @Test
    fun gateNamesReleasePackagingTasksButNotDebugOrTestTasks() {
        // The gate list must include both APK and AAB packaging/signing task names.
        for (name in listOf(
            "assembleRelease", "bundleRelease", "packageRelease",
            "packageReleaseBundle", "signReleaseBundle", "validateSigningRelease"
        )) {
            assertTrue("release gate missing task '$name'", build.contains("'$name'"))
        }
        assertFalse("the release gate must not match debug packaging",
            build.contains("'assembleDebug'") || build.contains("'packageDebug'"))
        assertFalse("the release gate must not match debug unit tests",
            build.contains("'testDebugUnitTest'"))
    }
}
