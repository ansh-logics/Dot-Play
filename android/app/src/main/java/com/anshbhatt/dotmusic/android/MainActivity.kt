package com.anshbhatt.dotmusic.android

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.anshbhatt.dotmusic.android.ui.AppLinks
import com.anshbhatt.dotmusic.android.ui.DisplayPrefs
import com.anshbhatt.dotmusic.android.ui.DotScreen
import com.anshbhatt.dotmusic.android.ui.DotTheme
import com.anshbhatt.dotmusic.android.ui.LookChangeHost
import com.anshbhatt.dotmusic.android.ui.UpdateCheck
import com.anshbhatt.dotmusic.android.ui.applyRefreshRate
import com.anshbhatt.dotmusic.android.ui.LibraryLayoutPref
import com.anshbhatt.dotmusic.android.ui.player.PlayerStylePref
import com.anshbhatt.dotmusic.android.ui.pod.PodClicker
import com.anshbhatt.dotmusic.android.ui.pod.PodPrefs
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import com.anshbhatt.dotmusic.android.ui.Palettes
import com.anshbhatt.dotmusic.android.ui.SkinPref
import com.anshbhatt.dotmusic.android.ui.ThemePrefs
import com.anshbhatt.dotmusic.android.ui.ThemeState
import com.anshbhatt.dotmusic.android.widget.DotWidgets

class MainActivity : ComponentActivity() {

    private val requestPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) {}

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        DisplayPrefs.init(this)
        com.anshbhatt.dotmusic.android.ui.SkinPref.init(this)
        PlayerStylePref.init(this)
        LibraryLayoutPref.init(this)
        ThemePrefs.init(this)
        applyPalette()
        PodPrefs.init(this)
        PodClicker.init(this)
        UpdateCheck.init(this)
        if (savedInstanceState == null) AppLinks.handle(intent)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        setContent {
            DotTheme {
                LookChangeHost { DotScreen(viewModel()) }
            }
        }

        lifecycleScope.launch {
            combine(SkinPref.skin, ThemePrefs.family, ThemePrefs.mode) { _, _, _ -> }
                .collect { applyPalette() }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                DisplayPrefs.hz.collect { applyRefreshRate(this@MainActivity, it) }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) DotWidgets.refresh(this)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        AppLinks.handle(intent)
    }

    /** Picks the palette for the skin, theme and mode, and matches the system bar icons to it. */
    private fun applyPalette() {
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val palette = Palettes.resolve(SkinPref.skin.value, ThemePrefs.family.value, ThemePrefs.mode.value, systemDark)
        ThemeState.palette = palette
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = palette.isLight
            // Signature puts a dark base under the navigation bar, so its icons stay light.
            isAppearanceLightNavigationBars = palette.isLight && SkinPref.skin.value != com.anshbhatt.dotmusic.android.ui.Skin.SIGNATURE
        }
    }
}
