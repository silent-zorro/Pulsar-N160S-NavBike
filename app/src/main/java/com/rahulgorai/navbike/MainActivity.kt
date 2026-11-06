package com.rahulgorai.navbike

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.service.RideService
import com.rahulgorai.navbike.ui.NavBikeApp
import com.rahulgorai.navbike.ui.theme.NavBikeTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Transparent bars both ways, as in Remiit: the default nav-bar scrim would paint a
        // dark band behind the floating pill.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )
        window.isNavigationBarContrastEnforced = false
        window.isStatusBarContrastEnforced = false
        if (intent?.action == Shortcuts.ACTION_SHARE_LOCATION) com.rahulgorai.navbike.phone.RideActions.shareLocation()
        setContent {
            val s by Settings.state.collectAsStateWithLifecycle()
            NavBikeTheme(themeMode = s.themeMode, dynamicColor = s.dynamicColor) { NavBikeApp() }
        }
    }

    override fun onStart() {
        super.onStart()
        // Started from the foreground, so the service may also hold location for GPS speed.
        RideService.startIfAllowed(this)
    }
}
