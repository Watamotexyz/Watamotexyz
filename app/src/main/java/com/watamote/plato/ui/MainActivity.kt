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
import com.watamote.plato.Hand
import com.watamote.plato.HelperService
import com.watamote.plato.Options
import com.watamote.plato.R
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
            prepareHand()
        }
        binding.noteAlone.setOnClickListener { prepareHand() }
        if (savedInstanceState == null) answer(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        answer(intent)
    }

    private fun answer(request: Intent) {
        if (request.getBooleanExtra(EXTRA_HAND, false)) prepareHand()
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
        val hand = Hand.state(this)
        binding.switchAlone.isChecked = alone
        binding.noteAlone.setText(
            when {
                !alone -> R.string.alone_off
                hand == Hand.State.MISSING -> R.string.alone_missing
                hand == Hand.State.NOT_ALLOWED -> R.string.alone_not_allowed
                else -> R.string.alone_ready
            }
        )
        val isWaiting = alone && hand != Hand.State.READY
        binding.noteAlone.setTextColor(getColor(if (isWaiting) R.color.warning else R.color.primary))
    }

    /** Playing alone goes through the small app "Plato Auto": says what is missing, if anything. */
    private fun prepareHand() {
        if (!options.playsAlone) return
        when (Hand.state(this)) {
            Hand.State.READY -> Unit
            Hand.State.NOT_ALLOWED -> Hand.open(this)?.let(::startActivity)
            Hand.State.MISSING -> MaterialAlertDialogBuilder(this)
                .setTitle(R.string.hand_title)
                .setMessage(R.string.hand_missing)
                .setPositiveButton(android.R.string.ok, null)
                .show()
        }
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
        private const val EXTRA_HAND = "prepare_hand"

        /** From the menu above the game: come back here to say what is missing. */
        fun askForHand(context: Context) {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .putExtra(EXTRA_HAND, true)
                    .addFlags(
                        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
            )
        }
    }
}
