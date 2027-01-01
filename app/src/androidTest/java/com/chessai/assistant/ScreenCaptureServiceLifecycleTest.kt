package com.chessai.assistant

import android.app.Activity
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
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

    @After
    fun cleanUp() {
        context.stopService(Intent(context, ScreenCaptureService::class.java))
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

    private fun awaitState(expected: String, timeoutMs: Long = 10_000L): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (SystemClock.uptimeMillis() < deadline) {
            if (preferences.getString(ScreenCaptureService.KEY_CAPTURE_STATE, null) == expected) return true
            SystemClock.sleep(100L)
        }
        return preferences.getString(ScreenCaptureService.KEY_CAPTURE_STATE, null) == expected
    }
}
