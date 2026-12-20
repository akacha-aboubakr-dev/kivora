package com.kivora.tv.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import com.kivora.tv.ui.screens.MovieDetailScreen
import com.kivora.tv.ui.screens.MultiViewScreen
import com.kivora.tv.ui.screens.SeriesDetailScreen
import com.kivora.tv.ui.theme.KivoraTheme
import com.kivora.tv.ui.theme.Zc

/**
 * Hosts the detail pages (movie, series, multi-view). Being a separate activity means the browsing
 * screen below is never torn down: Back returns to it exactly as it was, focus included.
 */
class DetailActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val type = intent.getStringExtra("t")
        val id = intent.getLongExtra("id", 0)
        setContent {
            KivoraTheme {
                Box(Modifier.fillMaxSize().background(Zc.Bg)) {
                    when (type) {
                        "movie" -> MovieDetailScreen(id)
                        "show" -> SeriesDetailScreen(id)
                        else -> MultiViewScreen(onExit = { finish() })
                    }
                }
            }
        }
    }
}
