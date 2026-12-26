package com.example.universalremote

enum class RemoteCommand {
    POWER,
    UP,
    DOWN,
    LEFT,
    RIGHT,
    OK,
    BACK,
    HOME,
    MENU,
    INPUT,
    VOLUME_UP,
    VOLUME_DOWN,
    MUTE,
    CHANNEL_UP,
    CHANNEL_DOWN,
    PLAY_PAUSE,
    PLAY,
    PAUSE,
    REWIND,
    FAST_FORWARD
}

interface RemoteTransport {
    val name: String
    val isAvailable: Boolean
    suspend fun sendCommand(command: RemoteCommand): Result<Unit>
}
