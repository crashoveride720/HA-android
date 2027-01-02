package io.homeassistant.companion.android.common.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioDeviceInfo
import android.media.AudioManager
import androidx.core.content.ContextCompat
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class BluetoothVoiceRouteTest {

    private val context = mockk<Context>(relaxed = true)
    private val audioManager = mockk<AudioManager>(relaxed = true)
    private val bluetoothDevice = mockk<AudioDeviceInfo>()
    private val owner = Any()

    @BeforeEach
    fun setUp() {
        SdkVersion.sdkInt = 31
        mockkStatic(ContextCompat::class)
        every { ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) } returns
            PackageManager.PERMISSION_GRANTED
        every { context.getSystemService(AudioManager::class.java) } returns audioManager
        every { context.applicationContext } returns context
        every { bluetoothDevice.type } returns AudioDeviceInfo.TYPE_BLUETOOTH_SCO
        every { bluetoothDevice.address } returns "00:11:22:33:44:55"
        every { audioManager.availableCommunicationDevices } returns listOf(bluetoothDevice)
        every { audioManager.communicationDevice } returns bluetoothDevice
        every { audioManager.setCommunicationDevice(bluetoothDevice) } returns true
    }

    @AfterEach
    fun tearDown() {
        BluetoothVoiceRoute.disarm()
        BluetoothVoiceRoute.resetSessionFactory()
        SdkVersion.resetSdkInt()
        unmockkStatic(ContextCompat::class)
        Dispatchers.resetMain()
    }

    @Test
    fun `Given a new Assist activity owner When it arms the route Then the route is armed`() {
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
        BluetoothVoiceRoute.arm(owner)

        BluetoothVoiceRoute.disarm(owner)

        assertFalse(BluetoothVoiceRoute.armed)
    }

    @Test
    fun `Given an armed route When acquire is called twice Then the headset session starts once`() {
        val session = FakeSession { true }
        BluetoothVoiceRoute.sessionFactory = { session }
        BluetoothVoiceRoute.arm(owner)

        BluetoothVoiceRoute.acquire(context)
        BluetoothVoiceRoute.acquire(context)

        assertEquals(1, session.startCount)
        assertTrue(BluetoothVoiceRoute.active)

        BluetoothVoiceRoute.disarm(owner)

        assertEquals(1, session.closeCount)
        assertFalse(BluetoothVoiceRoute.active)
    }

    @Test
    fun `Given missing Bluetooth permission When acquire is called Then phone routing is retained`() {
        every { ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) } returns
            PackageManager.PERMISSION_DENIED
        var created = false
        BluetoothVoiceRoute.sessionFactory = {
            created = true
            FakeSession { true }
        }
        BluetoothVoiceRoute.arm(owner)

        BluetoothVoiceRoute.acquire(context)

        assertFalse(created)
        assertFalse(BluetoothVoiceRoute.active)
        assertFalse(BluetoothVoiceRoute.routed)
    }

    @Test
    fun `Given headset link fails When readiness is awaited Then route falls back and releases the session`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val session = FakeSession { false }
        BluetoothVoiceRoute.sessionFactory = { session }
        BluetoothVoiceRoute.arm(owner)
        BluetoothVoiceRoute.acquire(context)

        BluetoothVoiceRoute.awaitReady()

        assertEquals(1, session.awaitCount)
        assertEquals(1, session.closeCount)
        assertFalse(BluetoothVoiceRoute.active)
        assertFalse(BluetoothVoiceRoute.routed)
    }

    @Test
    fun `Given concurrent readiness requests When headset link comes up Then it is awaited once`() = runTest {
        Dispatchers.setMain(UnconfinedTestDispatcher(testScheduler))
        val link = CompletableDeferred<Boolean>()
        val session = FakeSession { link.await() }
        BluetoothVoiceRoute.sessionFactory = { session }
        BluetoothVoiceRoute.arm(owner)
        BluetoothVoiceRoute.acquire(context)

        val first = async { BluetoothVoiceRoute.awaitReady() }
        runCurrent()
        val second = async { BluetoothVoiceRoute.awaitReady() }
        runCurrent()

        assertEquals(1, session.awaitCount)
        link.complete(true)
        advanceUntilIdle()
        first.await()
        second.await()

        assertEquals(1, session.awaitCount)
        assertTrue(BluetoothVoiceRoute.routed)
        BluetoothVoiceRoute.disarm(owner)
    }

    private class FakeSession(private val awaitLinkBlock: suspend () -> Boolean) : BluetoothHeadsetVoiceSession {
        var startCount = 0
        var awaitCount = 0
        var closeCount = 0

        override fun start(context: Context) {
            startCount++
        }

        override suspend fun awaitLink(): Boolean {
            awaitCount++
            return awaitLinkBlock()
        }

        override fun close() {
            closeCount++
        }
    }
}
