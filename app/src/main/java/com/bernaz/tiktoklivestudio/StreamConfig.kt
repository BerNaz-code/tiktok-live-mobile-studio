package com.bernaz.tiktoklivestudio

import java.io.Serializable

enum class AudioMode : Serializable {
    MICROPHONE,
    INTERNAL,
    MIXED
}

data class StreamConfig(
    val rtmpUrl: String,
    val streamKey: String,
    val width: Int = 720,
    val height: Int = 1280,
    val fps: Int = 30,
    val videoBitrate: Int = 3_500_000,
    val audioBitrate: Int = 128_000,
    val sampleRate: Int = 44_100,
    val audioMode: AudioMode = AudioMode.MIXED,
    val overlayText: String = "",
    val showOverlay: Boolean = false
) : Serializable {
    fun fullEndpoint(): String {
        val base = rtmpUrl.trim().trimEnd('/')
        val key = streamKey.trim().trimStart('/')
        return "$base/$key"
    }
}

sealed class StreamStatus {
    data object Idle : StreamStatus()
    data object Connecting : StreamStatus()
    data class Live(val bitrateKbps: Long = 0L) : StreamStatus()
    data class Error(val message: String) : StreamStatus()
}
