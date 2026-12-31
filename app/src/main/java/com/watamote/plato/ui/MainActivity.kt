package com.watamote.plato.ui

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import com.watamote.plato.HelperService
import com.watamote.plato.R
import com.watamote.plato.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            HelperService.start(this, result.resultCode, result.data!!)
            updateStatus(true)
            openPlato()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        binding.btnOverlay.setOnClickListener { requestOverlayPermission() }
        binding.btnNotif.setOnClickListener { requestNotifPermission() }
        binding.btnStart.setOnClickListener { if (HelperService.isRunning) openPlato() else startCaptureFlow() }
        binding.btnStop.setOnClickListener {
            HelperService.stop(this)
            updateStatus(false)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshButtons()
        updateStatus(HelperService.isRunning)
    }

    private fun refreshButtons() {
        binding.btnOverlay.isEnabled = !Settings.canDrawOverlays(this)
        binding.btnOverlay.text = if (Settings.canDrawOverlays(this)) {
            "Overlay: autorisé"
        } else {
            getString(R.string.permission_overlay)
        }

        val notifGranted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ActivityCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else true
        binding.btnNotif.isEnabled = !notifGranted
        binding.btnNotif.text = if (notifGranted) "Notifications: autorisées" else getString(
            R.string.permission_notif
        )
    }

    private fun platoIntent() = packageManager.getLaunchIntentForPackage("com.plato.android")

    private fun openPlato() {
        platoIntent()?.let { startActivity(it) }
    }

    private fun updateStatus(running: Boolean) {
        binding.btnStart.setText(if (running) R.string.open_plato else R.string.start)
        binding.btnStart.isEnabled = !running || platoIntent() != null
        binding.status.text = if (running) {
            getString(R.string.status_running)
        } else {
            getString(R.string.status_idle)
        }
    }

    private fun requestOverlayPermission() {
        if (!Settings.canDrawOverlays(this)) {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        }
    }

    private fun requestNotifPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ActivityCompat.requestPermissions(
                this,
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                101
            )
        }
    }

    private fun startCaptureFlow() {
        if (!Settings.canDrawOverlays(this)) {
            requestOverlayPermission()
            return
        }
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        // Android 14+ may offer to share a single app, which would shift every coordinate.
        val request = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            mpm.createScreenCaptureIntent()
        }
        projectionLauncher.launch(request)
    }
}
