package com.example.sdr

import android.media.AudioDeviceInfo
import android.view.KeyEvent
import com.example.sdr.platform.isHeadsetPause
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadsetPauseTest {
    @Test fun pauseAndToggleKeysAreRecognizedOnBluetoothHeadphones() {
        for (route in listOf(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET)) {
            assertTrue(isHeadsetPause(route, KeyEvent.KEYCODE_MEDIA_PAUSE))
            assertTrue(isHeadsetPause(route, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE))
            assertTrue(isHeadsetPause(route, KeyEvent.KEYCODE_HEADSETHOOK))
            assertFalse(isHeadsetPause(route, KeyEvent.KEYCODE_MEDIA_STOP))
            assertFalse(isHeadsetPause(route, KeyEvent.KEYCODE_MEDIA_PLAY))
        }
    }

    @Test fun directPauseFromSystemControlsStillStopsReception() {
        val route = AudioDeviceInfo.TYPE_BLUETOOTH_A2DP
        assertTrue(isHeadsetPause(route, controller = "com.android.bluetooth"))
        assertFalse(isHeadsetPause(route, controller = "com.android.systemui"))
        assertFalse(isHeadsetPause(route, controller = "android"))
    }

    @Test fun ignoreOnlyWhileAudioIsRoutedToBluetooth() {
        for (route in listOf(0, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_WIRED_HEADPHONES)) {
            assertFalse(isHeadsetPause(route, KeyEvent.KEYCODE_MEDIA_PAUSE))
            assertFalse(isHeadsetPause(route, controller = "com.android.bluetooth"))
        }
    }
}
