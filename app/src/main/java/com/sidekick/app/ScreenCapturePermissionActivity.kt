package com.sidekick.app

import android.app.Activity
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.sidekick.app.capture.MediaProjectionHolder
import com.sidekick.app.service.SidekickOverlayService
import com.sidekick.app.util.PermissionUtils

/**
 * Transparent helper activity launched when the user taps "Tap to reconnect" from the
 * overlay bubble/panel after MediaProjection stops. Re-requests entire-screen capture
 * consent and immediately attaches it back to [SidekickOverlayService].
 */
class ScreenCapturePermissionActivity : ComponentActivity() {

    private val captureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            MediaProjectionHolder.set(result.resultCode, data)
            SidekickOverlayService.attachProjection(this)
            Toast.makeText(this, "Sidekick reconnected", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(
                this,
                "Screen capture permission was not granted.",
                Toast.LENGTH_SHORT
            ).show()
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) {
            val intent = PermissionUtils.createEntireScreenCaptureIntent(this)
            captureLauncher.launch(intent)
        }
    }
}
