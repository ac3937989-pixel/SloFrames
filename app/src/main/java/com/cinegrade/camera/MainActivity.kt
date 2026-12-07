package com.cinegrade.camera

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.ui.graphics.Color
import com.cinegrade.camera.ui.CameraViewModel
import com.cinegrade.camera.ui.CinemaCameraScreen

class MainActivity : ComponentActivity() {

    private val cameraViewModel: CameraViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFF5A623),
                    secondary = Color(0xFF00E5A3),
                    background = Color(0xFF090A0D),
                    surface = Color(0xFF11141C)
                )
            ) {
                CinemaCameraScreen(viewModel = cameraViewModel)
            }
        }
    }
}
