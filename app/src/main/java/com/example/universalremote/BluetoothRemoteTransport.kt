package com.example.universalremote

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class BluetoothRemoteTransport(
    context: Context,
    private val targetDevice: BluetoothDevice?
) : RemoteTransport {
    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val adapter: BluetoothAdapter? = bluetoothManager?.adapter
    var hidDevice: BluetoothHidDevice? = null

    override val name = "Bluetooth"
    override val isAvailable: Boolean
        get() = adapter?.isEnabled == true && targetDevice != null && hidDevice != null

    @SuppressLint("MissingPermission")
    override suspend fun sendCommand(command: RemoteCommand): Result<Unit> = withContext(Dispatchers.IO) {
        val hid = hidDevice ?: return@withContext Result.failure(Exception("Bluetooth HID not initialized"))
        val device = targetDevice ?: return@withContext Result.failure(Exception("No Bluetooth device paired"))

        // Example HID Keyboard Usage IDs (Consumer Control uses report ID 2 in a full descriptor)
        val keyCode: Byte = when (command) {
            RemoteCommand.UP -> 0x52
            RemoteCommand.DOWN -> 0x51
            RemoteCommand.LEFT -> 0x50
            RemoteCommand.RIGHT -> 0x4F
            RemoteCommand.OK -> 0x28    // Enter
            RemoteCommand.BACK -> 0x29  // Escape
            else -> 0x00
        }

        runCatching {
            // Key press down, then release
            hid.sendReport(device, 1, byteArrayOf(0x00, 0x00, keyCode, 0x00, 0x00, 0x00, 0x00, 0x00))
            hid.sendReport(device, 1, byteArrayOf(0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00))
            Unit
        }
    }
}