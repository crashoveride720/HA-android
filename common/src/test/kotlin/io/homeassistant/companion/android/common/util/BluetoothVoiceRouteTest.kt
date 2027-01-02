package io.homeassistant.companion.android.common.util

import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class BluetoothVoiceRouteTest {

    @AfterEach
    fun tearDown() {
        BluetoothVoiceRoute.disarm()
    }

    @Test
    fun `Given a new Assist activity owner When it arms the route Then the route is armed`() {
        val owner = Any()

        BluetoothVoiceRoute.arm(owner)

        assertTrue(BluetoothVoiceRoute.armed)
    }

    @Test
    fun `Given route ownership transfers When the old owner disarms Then the new owner remains armed`() {
        val oldOwner = Any()
        val newOwner = Any()

        BluetoothVoiceRoute.arm(oldOwner)
        BluetoothVoiceRoute.arm(newOwner)
        BluetoothVoiceRoute.disarm(oldOwner)

        assertTrue(BluetoothVoiceRoute.armed)

        BluetoothVoiceRoute.disarm(newOwner)

        assertFalse(BluetoothVoiceRoute.armed)
    }

    @Test
    fun `Given a replacement activity without headset launch When it disarms Then inherited routing is cleared`() {
        val oldOwner = Any()
        val replacementOwner = Any()
        BluetoothVoiceRoute.arm(oldOwner)

        BluetoothVoiceRoute.disarmAndTakeOwnership(replacementOwner)

        assertFalse(BluetoothVoiceRoute.armed)
        BluetoothVoiceRoute.arm(replacementOwner)
        BluetoothVoiceRoute.disarm(oldOwner)
        assertTrue(BluetoothVoiceRoute.armed)
    }

    @Test
    fun `Given the current activity owner When it disarms Then the route is disarmed`() {
        val owner = Any()
        BluetoothVoiceRoute.arm(owner)

        BluetoothVoiceRoute.disarm(owner)

        assertFalse(BluetoothVoiceRoute.armed)
    }
}
