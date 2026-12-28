package io.github.first_uninteresting_username.galleon

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.first_uninteresting_username.galleon.ui.GalleonApp
import io.github.first_uninteresting_username.galleon.ui.GalleonTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            GalleonTheme {
                GalleonApp()
            }
        }
    }
}
