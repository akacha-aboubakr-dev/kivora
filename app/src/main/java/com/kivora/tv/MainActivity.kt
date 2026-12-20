package com.kivora.tv

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.kivora.tv.ui.KivoraRoot
import com.kivora.tv.ui.theme.KivoraTheme
import com.kivora.tv.util.Launcher
import com.kivora.tv.util.PlayRequest
import kotlinx.coroutines.launch
import androidx.lifecycle.lifecycleScope

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = ServiceLocator.prefs
        // Optionally jump straight back to the last watched channel.
        if (savedInstanceState == null && prefs.startOnLast.value && prefs.lastChannel.value > 0 && intent?.data == null) {
            lifecycleScope.launch {
                val repo = ServiceLocator.repo
                // ids change when the library is refreshed; the channel key does not
                val ch = repo.channel(prefs.lastChannel.value) ?: prefs.lastChannelKey.value.takeIf { it.isNotBlank() }?.let { ServiceLocator.db.channels().getByKey(it) }
                if (ch != null) Launcher.play(this@MainActivity, PlayRequest("live", ch.id))
            }
        }
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) {}.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        val shared = intent?.data?.toString()
        setContent { KivoraTheme { KivoraRoot(shared) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }
}
