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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.watamote.plato.HelperService
import com.watamote.plato.Options
import com.watamote.plato.R
import com.watamote.plato.TouchService
import com.watamote.plato.databinding.ActivityMainBinding

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var options: Options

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
        options = Options(this)

        binding.btnOverlay.setOnClickListener { requestOverlayPermission() }
        binding.btnNotif.setOnClickListener { requestNotifPermission() }
        binding.btnStart.setOnClickListener { if (HelperService.isRunning) openPlato() else startCaptureFlow() }
        binding.btnStop.setOnClickListener {
            HelperService.stop(this)
            updateStatus(false)
        }
        binding.switchAlone.setOnClickListener {
            options.playsAlone = binding.switchAlone.isChecked
            HelperService.refreshOptions()
            refreshButtons()
            if (options.playsAlone && !TouchService.isAllowed(this)) explainTouches()
        }
        binding.noteAlone.setOnClickListener {
            if (options.playsAlone && !TouchService.isAllowed(this)) explainTouches()
        }
        if (savedInstanceState == null) answer(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        answer(intent)
    }

    private fun answer(request: Intent) {
        if (request.getBooleanExtra(EXTRA_TOUCHES, false)) explainTouches()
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

        val alone = options.playsAlone
        val allowed = TouchService.isAllowed(this)
        binding.switchAlone.isChecked = alone
        binding.noteAlone.setText(
            if (!alone) R.string.alone_off else if (allowed) R.string.alone_ready else R.string.alone_not_allowed
        )
        binding.noteAlone.setTextColor(getColor(if (alone && !allowed) R.color.warning else R.color.primary))
    }

    /** Android asks for this one in its own settings, and may first have to be told to trust the app. */
    private fun explainTouches() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.touches_title)
            .setMessage(R.string.touches_steps)
            .setPositiveButton(R.string.touches_open) { _, _ ->
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
            .setNeutralButton(R.string.touches_blocked) { _, _ -> explainRestriction() }
            .show()
    }

    private fun explainRestriction() {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.blocked_title)
            .setMessage(R.string.blocked_steps)
            .setPositiveButton(R.string.blocked_open) { _, _ ->
                startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
            }
            .show()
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

    companion object {
        private const val EXTRA_TOUCHES = "explain_touches"

        /** From the menu above the game: come back here to explain what to allow. */
        fun askForTouches(context: Context) {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .putExtra(EXTRA_TOUCHES, true)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
            )
        }
    }
}
