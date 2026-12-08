package com.bernaz.tiktoklivestudio

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.bernaz.tiktoklivestudio.databinding.ActivityMainBinding
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private var pendingConfig: StreamConfig? = null

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        val audioGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        if (audioGranted) {
            requestScreenCapture()
        } else {
            Toast.makeText(this, "La permission micro est requise pour diffuser.", Toast.LENGTH_LONG).show()
        }
    }

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val config = pendingConfig
        if (result.resultCode == Activity.RESULT_OK && result.data != null && config != null) {
            val intent = Intent(this, ScreenStreamService::class.java).apply {
                action = ScreenStreamService.ACTION_START
                putExtra(ScreenStreamService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenStreamService.EXTRA_RESULT_DATA, result.data)
                putExtra(ScreenStreamService.EXTRA_CONFIG, config)
            }
            ContextCompat.startForegroundService(this, intent)
        } else {
            Toast.makeText(this, "Capture d'écran annulée.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupDropdowns()
        setupListeners()
        observeStreamStatus()
    }

    private fun setupDropdowns() {
        val resolutions = listOf(
            "720x1280 (Portrait TikTok)",
            "1080x1920 (Full HD Portrait)",
            "1280x720 (Paysage Gaming)"
        )
        binding.spinnerResolution.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            resolutions
        )

        val audioModes = listOf(
            "Jeu + Micro (Android 10+)",
            "Son interne uniquement (Android 10+)",
            "Micro uniquement"
        )
        binding.spinnerAudio.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_dropdown_item,
            audioModes
        )
    }

    private fun setupListeners() {
        binding.btnToggleStream.setOnClickListener {
            val current = ScreenStreamService.status.value
            if (current is StreamStatus.Live || current is StreamStatus.Connecting) {
                val stopIntent = Intent(this, ScreenStreamService::class.java).apply {
                    action = ScreenStreamService.ACTION_STOP
                }
                startService(stopIntent)
            } else {
                prepareAndStartStream()
            }
        }

        binding.btnApplyOverlay.setOnClickListener {
            val updateIntent = Intent(this, ScreenStreamService::class.java).apply {
                action = ScreenStreamService.ACTION_UPDATE_OVERLAY
                putExtra(ScreenStreamService.EXTRA_OVERLAY_TEXT, binding.etOverlayText.text.toString())
                putExtra(ScreenStreamService.EXTRA_SHOW_OVERLAY, binding.switchOverlay.isChecked)
            }
            startService(updateIntent)
            Toast.makeText(this, "Overlay mis à jour.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun prepareAndStartStream() {
        val rtmpUrl = binding.etRtmpUrl.text.toString().trim()
        val streamKey = binding.etStreamKey.text.toString().trim()

        if (rtmpUrl.isEmpty() || streamKey.isEmpty()) {
            Toast.makeText(this, "Renseigne l'URL RTMP et la clé de stream TikTok.", Toast.LENGTH_LONG).show()
            return
        }

        val (width, height) = when (binding.spinnerResolution.selectedItemPosition) {
            1 -> 1080 to 1920
            2 -> 1280 to 720
            else -> 720 to 1280
        }

        val audioMode = when (binding.spinnerAudio.selectedItemPosition) {
            1 -> AudioMode.INTERNAL
            2 -> AudioMode.MICROPHONE
            else -> AudioMode.MIXED
        }

        val bitrateKbps = binding.etBitrate.text.toString().toIntOrNull()?.coerceIn(1000, 8000) ?: 3500

        pendingConfig = StreamConfig(
            rtmpUrl = rtmpUrl,
            streamKey = streamKey,
            width = width,
            height = height,
            fps = 30,
            videoBitrate = bitrateKbps * 1000,
            audioMode = audioMode,
            overlayText = binding.etOverlayText.text.toString(),
            showOverlay = binding.switchOverlay.isChecked
        )

        val permissionsToRequest = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            permissionsToRequest.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        permissionLauncher.launch(permissionsToRequest.toTypedArray())
    }

    private fun requestScreenCapture() {
        val projectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        screenCaptureLauncher.launch(projectionManager.createScreenCaptureIntent())
    }

    private fun observeStreamStatus() {
        lifecycleScope.launch {
            ScreenStreamService.status.collect { status ->
                when (status) {
                    is StreamStatus.Idle -> {
                        binding.tvStatus.text = "Statut : Hors ligne"
                        binding.btnToggleStream.text = "Démarrer le Live (Écran)"
                    }
                    is StreamStatus.Connecting -> {
                        binding.tvStatus.text = "Statut : Connexion en cours..."
                        binding.btnToggleStream.text = "Annuler"
                    }
                    is StreamStatus.Live -> {
                        binding.tvStatus.text = "Statut : EN DIRECT • ${status.bitrateKbps} kbps"
                        binding.btnToggleStream.text = "Arrêter le Live"
                    }
                    is StreamStatus.Error -> {
                        binding.tvStatus.text = "Erreur : ${status.message}"
                        binding.btnToggleStream.text = "Démarrer le Live (Écran)"
                    }
                }
            }
        }
    }
}
