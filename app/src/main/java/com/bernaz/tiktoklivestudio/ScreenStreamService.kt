package com.bernaz.tiktoklivestudio

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.pedro.common.ConnectChecker
import com.pedro.encoder.input.gl.render.filters.`object`.TextObjectFilterRender
import com.pedro.encoder.input.sources.audio.InternalAudioSource
import com.pedro.encoder.input.sources.audio.MicrophoneSource
import com.pedro.encoder.input.sources.audio.MixAudioSource
import com.pedro.encoder.input.sources.video.ScreenSource
import com.pedro.encoder.utils.gl.TranslateTo
import com.pedro.library.generic.GenericStream
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ScreenStreamService : Service(), ConnectChecker {

    companion object {
        const val ACTION_START = "com.bernaz.tiktoklivestudio.ACTION_START"
        const val ACTION_STOP = "com.bernaz.tiktoklivestudio.ACTION_STOP"
        const val ACTION_UPDATE_OVERLAY = "com.bernaz.tiktoklivestudio.ACTION_UPDATE_OVERLAY"

        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_CONFIG = "extra_config"
        const val EXTRA_OVERLAY_TEXT = "extra_overlay_text"
        const val EXTRA_SHOW_OVERLAY = "extra_show_overlay"

        private const val CHANNEL_ID = "tiktok_live_stream_channel"
        private const val NOTIFICATION_ID = 1001

        private val _status = MutableStateFlow<StreamStatus>(StreamStatus.Idle)
        val status: StateFlow<StreamStatus> = _status.asStateFlow()
    }

    private var genericStream: GenericStream? = null
    private var mediaProjection: MediaProjection? = null
    private var textOverlayFilter: TextObjectFilterRender? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                val config: StreamConfig? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getSerializableExtra(EXTRA_CONFIG, StreamConfig::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getSerializableExtra(EXTRA_CONFIG) as? StreamConfig
                }

                if (resultCode == Activity.RESULT_OK && resultData != null && config != null) {
                    startForegroundCompat("Connexion au serveur RTMP...")
                    startStreaming(resultCode, resultData, config)
                } else {
                    _status.value = StreamStatus.Error("Autorisation de capture d'écran refusée.")
                    stopSelf()
                }
            }

            ACTION_UPDATE_OVERLAY -> {
                val text = intent.getStringExtra(EXTRA_OVERLAY_TEXT).orEmpty()
                val show = intent.getBooleanExtra(EXTRA_SHOW_OVERLAY, false)
                applyOverlay(text, show)
            }

            ACTION_STOP -> {
                stopStreaming()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat(statusText: String) {
        val notification = buildNotification(statusText)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val serviceTypes = ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION or
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
            startForeground(NOTIFICATION_ID, notification, serviceTypes)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startStreaming(resultCode: Int, resultData: Intent, config: StreamConfig) {
        try {
            val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val projection = projectionManager.getMediaProjection(resultCode, resultData)
            mediaProjection = projection

            val videoSource = ScreenSource(applicationContext, projection)
            val audioSource = when {
                config.audioMode == AudioMode.INTERNAL && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    InternalAudioSource(projection)
                }
                config.audioMode == AudioMode.MIXED && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q -> {
                    MixAudioSource(projection)
                }
                else -> MicrophoneSource()
            }

            val stream = GenericStream(applicationContext, this, videoSource, audioSource)
            genericStream = stream

            val videoReady = stream.prepareVideo(
                width = config.width,
                height = config.height,
                bitrate = config.videoBitrate,
                fps = config.fps
            )
            val audioReady = stream.prepareAudio(
                sampleRate = config.sampleRate,
                isStereo = true,
                bitrate = config.audioBitrate
            )

            if (!videoReady || !audioReady) {
                _status.value = StreamStatus.Error("Échec de l'initialisation vidéo/audio sur cet appareil.")
                stopStreaming()
                stopSelf()
                return
            }

            if (config.showOverlay && config.overlayText.isNotBlank()) {
                applyOverlay(config.overlayText, true)
            }

            _status.value = StreamStatus.Connecting
            stream.startStream(config.fullEndpoint())
        } catch (e: Exception) {
            _status.value = StreamStatus.Error(e.message ?: "Erreur inconnue au démarrage du stream.")
            stopStreaming()
            stopSelf()
        }
    }

    private fun applyOverlay(text: String, show: Boolean) {
        val stream = genericStream ?: return
        try {
            val glInterface = stream.getGlInterface()
            textOverlayFilter?.let {
                glInterface.removeFilter(it)
                textOverlayFilter = null
            }
            if (show && text.isNotBlank()) {
                val filter = TextObjectFilterRender().apply {
                    setText(text, 24f, Color.WHITE)
                    setDefaultScale(stream.videoCodec.width, stream.videoCodec.height)
                    setPosition(TranslateTo.TOP_LEFT)
                }
                glInterface.addFilter(filter)
                textOverlayFilter = filter
            }
        } catch (_: Exception) {
            // Ignore overlay update failure if GL surface is not active
        }
    }

    private fun stopStreaming() {
        try {
            genericStream?.let {
                if (it.isStreaming) {
                    it.stopStream()
                }
                it.release()
            }
            mediaProjection?.stop()
        } catch (_: Exception) {
        } finally {
            genericStream = null
            mediaProjection = null
            textOverlayFilter = null
            _status.value = StreamStatus.Idle
        }
    }

    override fun onDestroy() {
        stopStreaming()
        super.onDestroy()
    }

    override fun onConnectionStarted(url: String) {
        _status.value = StreamStatus.Connecting
        updateNotification("Connexion vers TikTok LIVE...")
    }

    override fun onConnectionSuccess() {
        _status.value = StreamStatus.Live(0L)
        updateNotification("EN DIRECT sur TikTok LIVE")
    }

    override fun onConnectionFailed(reason: String) {
        _status.value = StreamStatus.Error("Connexion échouée : $reason")
        stopStreaming()
        stopSelf()
    }

    override fun onNewBitrate(bitrate: Long) {
        val kbps = bitrate / 1000L
        _status.value = StreamStatus.Live(kbps)
    }

    override fun onDisconnect() {
        _status.value = StreamStatus.Idle
        stopSelf()
    }

    override fun onAuthError() {
        _status.value = StreamStatus.Error("Erreur d'authentification RTMP (vérifie ta clé de stream).")
        stopStreaming()
        stopSelf()
    }

    override fun onAuthSuccess() {
        updateNotification("Authentifié • En direct")
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Diffusion TikTok LIVE",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    private fun updateNotification(text: String) {
        val manager = getSystemService(NotificationManager::class.java)
        manager.notify(NOTIFICATION_ID, buildNotification(text))
    }

    private fun buildNotification(contentText: String): Notification {
        val stopIntent = Intent(this, ScreenStreamService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            0,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val openAppIntent = Intent(this, MainActivity::class.java)
        val openPendingIntent = PendingIntent.getActivity(
            this,
            1,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("TikTok LIVE Mobile Studio")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentIntent(openPendingIntent)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Arrêter le Live", stopPendingIntent)
            .build()
    }
}
