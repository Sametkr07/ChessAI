package com.chessai.assistant

import android.content.Intent
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.provider.Settings
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OverlayServiceLifecycleTest {
    private val instrumentation
        get() = InstrumentationRegistry.getInstrumentation()

    private val context
        get() = instrumentation.targetContext

    private val preferences
        get() = context.getSharedPreferences("chess_analysis", 0)

    @After
    fun cleanUp() {
        context.stopService(Intent(context, OverlayService::class.java))
        runShell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW default")
    }

    @Test
    fun overlayCanOpenCloseAndReopenTenTimesWithoutFinishingActivity() {
        runShell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow")
        assertTrue("Test device must grant the overlay app-op", Settings.canDrawOverlays(context))

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            repeat(10) { cycle ->
                scenario.onActivity { activity ->
                    assertFalse("Activity was already finishing before cycle $cycle", activity.isFinishing)
                    clickStartOverlay(activity)
                }

                assertTrue(
                    "Overlay did not reach running state on cycle $cycle; error=${preferences.getString(OverlayService.KEY_OVERLAY_ERROR, null)}",
                    awaitState(OverlayService.STATE_RUNNING)
                )
                assertTrue("WindowManager attachment missing on cycle $cycle",
                    preferences.getBoolean(OverlayService.KEY_OVERLAY_ATTACHED, false))

                // The service sets KEY_OVERLAY_ATTACHED only after WindowManager.addView() returns.
                assertTrue(
                    "WindowManager.addView() did not confirm attachment on cycle $cycle",
                    preferences.getBoolean(OverlayService.KEY_OVERLAY_ATTACHED, false)
                )

                // A second start request while running must not add a second window.
                scenario.onActivity { activity -> clickStartOverlay(activity) }
                assertTrue("Repeated start changed the service state on cycle $cycle",
                    awaitState(OverlayService.STATE_RUNNING))
                assertTrue("Repeated start must preserve the attached window state on cycle $cycle",
                    preferences.getBoolean(OverlayService.KEY_OVERLAY_ATTACHED, false))

                scenario.onActivity { activity ->
                    activity.startService(
                        Intent(activity, OverlayService::class.java).setAction(OverlayService.ACTION_STOP)
                    )
                }
                assertTrue("Overlay did not stop on cycle $cycle", awaitState(OverlayService.STATE_STOPPED))
                assertFalse("Overlay remained attached after stop on cycle $cycle",
                    preferences.getBoolean(OverlayService.KEY_OVERLAY_ATTACHED, true))

                scenario.onActivity { activity ->
                    assertFalse("Overlay start/stop finished MainActivity on cycle $cycle", activity.isFinishing)
                }
            }
        }
    }

    @Test
    fun missingOverlayPermissionReportsFailureWithoutCrashingActivity() {
        runShell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW ignore")
        assertFalse("Overlay permission should be denied for this test", Settings.canDrawOverlays(context))

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val startIntent = Intent(activity, OverlayService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    activity.startForegroundService(startIntent)
                } else {
                    activity.startService(startIntent)
                }
            }

            assertTrue("Missing permission should produce a controlled failure",
                awaitState(OverlayService.STATE_FAILED))
            val reason = preferences.getString(OverlayService.KEY_OVERLAY_ERROR, null)
                ?: throw AssertionError("Failure reason should be persisted")
            assertTrue("Failure should identify the missing overlay permission",
                reason.contains("SecurityException") || reason.contains("izin", ignoreCase = true))
            assertFalse("Failed startup must not leave a window attached",
                preferences.getBoolean(OverlayService.KEY_OVERLAY_ATTACHED, false))
            val stackTrace = preferences.getString(OverlayService.KEY_OVERLAY_STACKTRACE, null)
                ?: throw AssertionError("Full exception stack trace should be persisted")
            assertTrue("Stack trace should contain the original failure", stackTrace.contains("SecurityException"))
            assertTrue("Runtime diagnostics should record the Android SDK",
                preferences.getString(OverlayService.KEY_OVERLAY_DIAGNOSTICS, null)?.contains("sdk=") == true)

            scenario.onActivity { activity ->
                assertFalse("Permission denial must not finish MainActivity", activity.isFinishing)
            }
        }
    }

    @Test
    fun revokingOverlayPermissionWhileOpenIsReportedAndStopsSafely() {
        runShell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow")
        assertTrue("Overlay permission should be granted before startup", Settings.canDrawOverlays(context))

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val startIntent = Intent(activity, OverlayService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    activity.startForegroundService(startIntent)
                } else {
                    activity.startService(startIntent)
                }
            }

            assertTrue("Overlay should start before permission revocation", awaitState(OverlayService.STATE_RUNNING))
            assertTrue("Overlay should be attached before permission revocation",
                preferences.getBoolean(OverlayService.KEY_OVERLAY_ATTACHED, false))

            runShell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW ignore")
            assertFalse("Overlay app-op should be denied after revocation", Settings.canDrawOverlays(context))
            SystemClock.sleep(300L)

            scenario.onActivity { activity ->
                val repeatedStart = Intent(activity, OverlayService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    activity.startForegroundService(repeatedStart)
                } else {
                    activity.startService(repeatedStart)
                }
            }

            assertTrue("A repeated start after permission revocation must report failure",
                awaitState(OverlayService.STATE_FAILED))
            assertFalse("Revoked permission must not leave the overlay marked as attached",
                preferences.getBoolean(OverlayService.KEY_OVERLAY_ATTACHED, true))
            val reason = preferences.getString(OverlayService.KEY_OVERLAY_ERROR, null)
                ?: throw AssertionError("Revoked overlay permission failure should be recorded")
            assertTrue("Failure should identify revoked overlay permission",
                reason.contains("SecurityException") || reason.contains("izin", ignoreCase = true))
            scenario.onActivity { activity ->
                assertFalse("Permission revocation must not finish MainActivity", activity.isFinishing)
            }
        }
    }

    @Test
    fun overlayServiceKeepsRunningWhenMainActivityMovesToBackground() {
        runShell("appops set ${context.packageName} SYSTEM_ALERT_WINDOW allow")
        assertTrue("Overlay permission should be granted before startup", Settings.canDrawOverlays(context))

        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val startIntent = Intent(activity, OverlayService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    activity.startForegroundService(startIntent)
                } else {
                    activity.startService(startIntent)
                }
            }

            assertTrue("Overlay should start before backgrounding the Activity",
                awaitState(OverlayService.STATE_RUNNING))
            scenario.onActivity { activity ->
                assertTrue("MainActivity should be moved to the background", activity.moveTaskToBack(true))
            }
            SystemClock.sleep(750L)

            assertTrue("Foreground overlay service should remain running while Activity is backgrounded",
                preferences.getString(OverlayService.KEY_OVERLAY_STATE, null) == OverlayService.STATE_RUNNING)
            assertTrue("Overlay should remain attached while Activity is backgrounded",
                preferences.getBoolean(OverlayService.KEY_OVERLAY_ATTACHED, false))

            context.stopService(Intent(context, OverlayService::class.java))
            assertTrue("Overlay service should stop cleanly after background test",
                awaitState(OverlayService.STATE_STOPPED))
        }
    }

    private fun clickStartOverlay(activity: MainActivity) {
        val button = findStartButton(activity.window.decorView)
            ?: throw AssertionError("YÜZEN PENCEREYİ BAŞLAT button was not found")
        button.performClick()
    }

    private fun findStartButton(view: View): Button? {
        if (view is Button && view.text.toString() == "YÜZEN PENCEREYİ BAŞLAT") return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findStartButton(view.getChildAt(index))?.let { return it }
            }
        }
        return null
    }

    private fun awaitState(expected: String, timeoutMs: Long = 10_000L): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (preferences.getString(OverlayService.KEY_OVERLAY_STATE, null) == expected) return true
            SystemClock.sleep(100L)
        }
        return preferences.getString(OverlayService.KEY_OVERLAY_STATE, null) == expected
    }

    private fun runShell(command: String): String {
        val descriptor = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor)
            .bufferedReader()
            .use { it.readText() }
    }
}
