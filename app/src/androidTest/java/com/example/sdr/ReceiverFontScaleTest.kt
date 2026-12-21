package com.example.sdr

import androidx.test.core.app.ActivityScenario
import org.junit.Assert.assertEquals
import org.junit.Test

class ReceiverFontScaleTest {
    @Test fun receiverKeepsBaselineTextAndDeviceDensityAfterRecreation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            fun checkScale() {
                scenario.onActivity { activity ->
                    val config = activity.resources.configuration
                    assertEquals(1f, config.fontScale, 0f)
                    assertEquals(activity.application.resources.configuration.densityDpi, config.densityDpi)
                }
            }
            checkScale()
            scenario.recreate()
            checkScale()
        }
    }
}
