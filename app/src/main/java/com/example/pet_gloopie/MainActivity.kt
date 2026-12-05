package com.example.pet_gloopie

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.example.pet_gloopie.ui.GloopieApp
import com.example.pet_gloopie.ui.theme.Pet_gloopieTheme

/**
 * Main portrait entry activity for the Gloopie Virtual Pet & 3D Viewer prototype app.
 *
 * Hosts [GloopieApp] edge-to-edge so the 3D Filament / SceneView viewport fills the entire
 * phone screen while floating Material 3 HUD controls sit inside safe system-bar insets.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        enableEdgeToEdge()
        setContent {
            Pet_gloopieTheme(darkTheme = true) {
                GloopieApp()
            }
        }
    }
}
