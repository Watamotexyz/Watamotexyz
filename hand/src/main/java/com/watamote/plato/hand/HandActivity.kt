package com.watamote.plato.hand

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.TextView

/** Helps to give the only permission needed, then gets out of the way. */
class HandActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_hand)
        findViewById<Button>(R.id.btn_allow).setOnClickListener { openAccessibility() }
        findViewById<Button>(R.id.btn_unlock).setOnClickListener {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        findViewById<Button>(R.id.btn_helper).setOnClickListener { helper()?.let(::startActivity) }
    }

    override fun onResume() {
        super.onResume()
        val allowed = isAllowed(this)
        findViewById<TextView>(R.id.status).setText(if (allowed) R.string.ready else R.string.steps)
        for (id in listOf(R.id.btn_allow, R.id.unlock_steps, R.id.btn_unlock)) show(id, !allowed)
        show(R.id.btn_helper, allowed && helper() != null)
    }

    private fun show(id: Int, visible: Boolean) {
        findViewById<View>(id).visibility = if (visible) View.VISIBLE else View.GONE
    }

    private fun helper() = packageManager.getLaunchIntentForPackage("com.watamote.plato")

    private fun openAccessibility() {
        // The two extras show our line in the list on the phones that know them.
        val line = Bundle().apply { putString(LINE, service(this@HandActivity).flattenToString()) }
        startActivity(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                .putExtra(LINE, line.getString(LINE)).putExtra(":settings:show_fragment_args", line)
        )
    }

    private companion object {
        const val LINE = ":settings:fragment_args_key"

        fun service(context: Context) = ComponentName(context, TouchService::class.java)

        fun isAllowed(context: Context): Boolean {
            val allowed = Settings.Secure.getString(
                context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ).orEmpty()
            return allowed.split(':').any { ComponentName.unflattenFromString(it) == service(context) }
        }
    }
}
