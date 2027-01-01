package com.chessai.assistant

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.view.View
import java.io.File
import android.view.ViewGroup
import android.widget.Button
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Before
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ScreenCaptureServiceLifecycleTest {
    private val instrumentation
        get() = InstrumentationRegistry.getInstrumentation()

    private val context
        get() = instrumentation.targetContext

    private val preferences
        get() = context.getSharedPreferences("chess_analysis", 0)

    @Before
    fun resetPreviousCaptureState() {
        context.stopService(Intent(context, ScreenCaptureService::class.java))
        SystemClock.sleep(300L)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            runShell("pm grant ${context.packageName} android.permission.POST_NOTIFICATIONS")
        }
        preferences.edit()
            .putString(ScreenCaptureService.KEY_CAPTURE_STATE, ScreenCaptureService.STATE_STOPPED)
            .remove(ScreenCaptureService.KEY_CAPTURE_ERROR)
            .remove(ScreenCaptureService.KEY_CAPTURE_STACKTRACE)
            .remove(ScreenCaptureService.KEY_CAPTURE_DIAGNOSTICS)
            .putFloat(ScreenCaptureService.KEY_CAPTURE_FPS, 0f)
            .putFloat(ScreenCaptureService.KEY_PROCESSING_FPS, 0f)
            .apply()
    }

    @After
    fun cleanUp() {
        context.stopService(Intent(context, ScreenCaptureService::class.java))
        try {
            UiDevice.getInstance(instrumentation).setOrientationNatural()
        } catch (_: Exception) {
            // The emulator may already be shutting down after a failed test.
        }
    }

    @Test
    fun grantedProjectionStreamsFramesAcrossRotationAndBackgrounding() {
        val device = UiDevice.getInstance(instrumentation)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            assertTrue(
                "POST_NOTIFICATIONS must be granted before the capture test; " +
                    "grantResult=${context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)}",
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            )
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val captureButton = findButton(activity.window.decorView, "CANLI TARAMAYI BAŞLAT")
                    ?: throw AssertionError("Live capture button was not found in MainActivity")
                assertTrue("Live capture button did not dispatch its click listener", captureButton.performClick())
            }

            // Android 14+ may offer app-only or full-screen sharing. Select full screen
            // when the system presents the option, then confirm the system-owned dialog.
            val fullScreenOption = device.wait(
                Until.findObject(By.textContains("Entire screen")),
                5_000L
            ) ?: device.wait(Until.findObject(By.textContains("Tüm ekran")), 2_000L)
            fullScreenOption?.click()

            val consent = awaitConsentButton(device, 15_000L)
                ?: throw AssertionError(
                    "Android MediaProjection consent confirmation was not found. " +
                        "UI hierarchy: ${dumpWindowHierarchy(device)}"
                )
            consent.click()

            val reachedRunning = awaitState(ScreenCaptureService.STATE_RUNNING, 20_000L)
            val captureState = preferences.getString(ScreenCaptureService.KEY_CAPTURE_STATE, null)
            val captureError = preferences.getString(ScreenCaptureService.KEY_CAPTURE_ERROR, null)
            val captureStack = preferences.getString(ScreenCaptureService.KEY_CAPTURE_STACKTRACE, null)
            assertTrue(
                "A real MediaProjection grant should start the capture service; " +
                    "state=$captureState; error=$captureError; stack=$captureStack",
                reachedRunning
            )
            assertTrue(
                "ImageReader should deliver frames after consent",
                awaitPositiveCaptureFps(20_000L)
            )

            val initialWidth = preferences.getInt(ScreenCaptureService.KEY_CAPTURE_WIDTH, 0)
            val initialHeight = preferences.getInt(ScreenCaptureService.KEY_CAPTURE_HEIGHT, 0)
            assertTrue("Initial screen-capture dimensions must be persisted",
                initialWidth > 0 && initialHeight > 0)

            device.setOrientationLeft()
            assertTrue(
                "VirtualDisplay and ImageReader dimensions should follow display rotation",
                awaitCaptureDimensionsChange(initialWidth, initialHeight, 15_000L)
            )
            assertTrue(
                "Capture service must survive device rotation",
                preferences.getString(ScreenCaptureService.KEY_CAPTURE_STATE, null) ==
                    ScreenCaptureService.STATE_RUNNING
            )

            device.pressHome()
            SystemClock.sleep(2_000L)
            assertTrue(
                "Foreground capture must survive moving MainActivity to the background",
                preferences.getString(ScreenCaptureService.KEY_CAPTURE_STATE, null) ==
                    ScreenCaptureService.STATE_RUNNING
            )

            context.stopService(Intent(context, ScreenCaptureService::class.java))
            assertTrue(
                "Screen capture should stop and release its resources",
                awaitState(ScreenCaptureService.STATE_STOPPED, 15_000L)
            )
            scenario.onActivity { activity ->
                assertFalse("Capture lifecycle must not finish MainActivity", activity.isFinishing)
            }
        }
    }

    @Test
    fun invalidMediaProjectionConsentIsReportedWithoutFinishingActivity() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val invalidGrant = Intent()
                val serviceIntent = Intent(activity, ScreenCaptureService::class.java).apply {
                    putExtra(ScreenCaptureService.EXTRA_RESULT_CODE, Activity.RESULT_OK)
                    putExtra(ScreenCaptureService.EXTRA_RESULT_DATA, invalidGrant)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    activity.startForegroundService(serviceIntent)
                } else {
                    activity.startService(serviceIntent)
                }
            }

            assertTrue(
                "Invalid MediaProjection consent should produce a controlled failure",
                awaitState(ScreenCaptureService.STATE_FAILED)
            )
            val reason = preferences.getString(ScreenCaptureService.KEY_CAPTURE_ERROR, null)
                ?: throw AssertionError("Capture failure reason should be persisted")
            assertTrue("Capture failure should identify an exception", reason.contains(":"))
            val stack = preferences.getString(ScreenCaptureService.KEY_CAPTURE_STACKTRACE, null)
                ?: throw AssertionError("Capture exception stack trace should be persisted")
            assertTrue("Capture stack trace should not be empty", stack.isNotBlank())
            assertNotNull(
                "Android runtime diagnostics should be persisted",
                preferences.getString(ScreenCaptureService.KEY_CAPTURE_DIAGNOSTICS, null)
            )

            scenario.onActivity { activity ->
                assertFalse("Invalid screen-capture consent must not finish MainActivity", activity.isFinishing)
            }
        }
    }

    @Test
    fun stopCommandIsSafeWhenNoCaptureSessionExists() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.startService(
                    Intent(activity, ScreenCaptureService::class.java)
                        .setAction(ScreenCaptureService.ACTION_STOP)
                )
            }
            assertTrue(
                "Stopping an inactive capture service should settle to stopped",
                awaitState(ScreenCaptureService.STATE_STOPPED)
            )
            scenario.onActivity { activity ->
                assertFalse("Stopping an inactive service must not finish MainActivity", activity.isFinishing)
            }
        }
    }

    private fun awaitConsentButton(device: UiDevice, timeoutMs: Long): androidx.test.uiautomator.UiObject2? {
        val labels = listOf(
            "Start",
            "Start now",
            "Start recording",
            "Share",
            "Next",
            "Şimdi başlat",
            "Başlat",
            "Devam et"
        )
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            for (label in labels) {
                val byText = device.findObjects(By.textContains(label))
                    .firstOrNull { it.isClickable }
                if (byText != null) return byText
                val byDescription = device.findObjects(By.descContains(label))
                    .firstOrNull { it.isClickable }
                if (byDescription != null) return byDescription
            }
            SystemClock.sleep(250L)
        }
        return null
    }

    private fun dumpWindowHierarchy(device: UiDevice): String {
        val file = File(context.cacheDir, "media-projection-window.xml")
        return try {
            device.dumpWindowHierarchy(file)
            file.takeIf { it.exists() }?.readText()?.takeLast(16_000)
                ?: "Window hierarchy dump file was not created."
        } catch (error: Exception) {
            "Unable to dump window hierarchy: ${error.javaClass.simpleName}: ${error.message}"
        }
    }

    private fun findButton(view: View, label: String): Button? {
        if (view is Button && view.text.toString() == label) return view
        if (view is ViewGroup) {
            for (index in 0 until view.childCount) {
                findButton(view.getChildAt(index), label)?.let { return it }
            }
        }
        return null
    }

    private fun runShell(command: String): String {
        val descriptor = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor)
            .bufferedReader()
            .use { it.readText() }
    }

    private fun awaitCaptureDimensionsChange(
        initialWidth: Int,
        initialHeight: Int,
        timeoutMs: Long
    ): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            val width = preferences.getInt(ScreenCaptureService.KEY_CAPTURE_WIDTH, 0)
            val height = preferences.getInt(ScreenCaptureService.KEY_CAPTURE_HEIGHT, 0)
            if ((width != initialWidth || height != initialHeight) && width > 0 && height > 0) {
                return true
            }
            SystemClock.sleep(250L)
        }
        val width = preferences.getInt(ScreenCaptureService.KEY_CAPTURE_WIDTH, 0)
        val height = preferences.getInt(ScreenCaptureService.KEY_CAPTURE_HEIGHT, 0)
        return (width != initialWidth || height != initialHeight) && width > 0 && height > 0
    }

    private fun awaitPositiveCaptureFps(timeoutMs: Long): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            val fps = preferences.getFloat(ScreenCaptureService.KEY_CAPTURE_FPS, 0f)
            if (fps > 0f) return true
            SystemClock.sleep(250L)
        }
        return preferences.getFloat(ScreenCaptureService.KEY_CAPTURE_FPS, 0f) > 0f
    }

    private fun awaitState(expected: String, timeoutMs: Long = 10_000L): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (preferences.getString(ScreenCaptureService.KEY_CAPTURE_STATE, null) == expected) return true
            SystemClock.sleep(100L)
        }
        return preferences.getString(ScreenCaptureService.KEY_CAPTURE_STATE, null) == expected
    }
}
