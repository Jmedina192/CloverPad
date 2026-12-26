package com.example.universalremote

import android.content.Context
import android.hardware.ConsumerIrManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class IrRemoteTransport(context: Context) : RemoteTransport {
    private val irManager = context.getSystemService(Context.CONSUMER_IR_SERVICE) as? ConsumerIrManager

    override val name = "IR Blaster"
    override val isAvailable: Boolean
        get() = irManager?.hasIrEmitter() == true

    // Example placeholder NEC pattern (38kHz). Replace with your specific TV's hex/microsecond codes.
    private val irPatterns = mapOf(
        RemoteCommand.POWER to intArrayOf(9000, 4500, 560, 560, 560, 1690),
        RemoteCommand.VOLUME_UP to intArrayOf(9000, 4500, 560, 1690, 560, 560)
    )

    override suspend fun sendCommand(command: RemoteCommand): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isAvailable) return@withContext Result.failure(Exception("No IR blaster found on this device"))
        val pattern = irPatterns[command]
            ?: return@withContext Result.failure(Exception("No IR code mapped for $command"))

        val manager = irManager
            ?: return@withContext Result.failure(Exception("No IR blaster found on this device"))

        runCatching {
            manager.transmit(38000, pattern)
        }
    }
}