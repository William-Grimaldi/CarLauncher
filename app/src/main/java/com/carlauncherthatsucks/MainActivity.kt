package com.carlauncherthatsucks

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.enableEdgeToEdge
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.carlauncherthatsucks.drive.DriveOverlayService
import com.carlauncherthatsucks.ui.CarLauncherApp
import com.carlauncherthatsucks.ui.CarTheme
import com.carlauncherthatsucks.ui.darkThemeFor
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {

    private val vm: LauncherViewModel by viewModels()

    /** Incrementato quando si preme "Home" mentre il launcher è già aperto. */
    private val homePresses = mutableIntStateOf(0)

    /** Richiesta partita da un tocco: se il sistema non mostra più il dialogo, apriamo i permessi dell'app. */
    private var openSettingsIfNotPrecise = false

    private val locationPermission = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        vm.onLocationPermissionResult()
        if (openSettingsIfNotPrecise && !vm.location.hasFinePermission()) {
            try {
                startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                )
                Toast.makeText(this, "Permessi → Posizione → attiva \"Usa posizione esatta\"", Toast.LENGTH_LONG).show()
            } catch (_: Exception) {
            }
        }
        openSettingsIfNotPrecise = false
    }

    @SuppressLint("SourceLockedOrientationActivity") // richiesta esplicita: solo verticale
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // Rigorosamente verticale, anche se il manifest venisse ignorato.
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                vm.prefs.settings.collect { s ->
                    if (s.keepScreenOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }
            }
        }

        setContent {
            val settings by vm.prefs.settings.collectAsStateWithLifecycle()
            CarTheme(dark = darkThemeFor(settings.background, isSystemInDarkTheme())) {
                CarLauncherApp(
                    vm = vm,
                    homePresses = homePresses.intValue,
                    requestLocationPermission = {
                        openSettingsIfNotPrecise = true
                        locationPermission.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            )
                        )
                    },
                )
            }
        }

        // Senza la posizione precisa il GPS non funziona: la chiediamo anche se c'è quella approssimativa.
        if (!vm.location.hasFinePermission()) {
            locationPermission.launch(
                arrayOf(
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                )
            )
        }
    }

    override fun onStart() {
        super.onStart()
        // Tornati al launcher: il pannello guida sopra CoMaps non serve più.
        DriveOverlayService.stop(this)
        vm.onStart()
    }

    override fun onStop() {
        vm.onStop()
        super.onStop()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.hasCategory(Intent.CATEGORY_HOME)) homePresses.intValue++
    }
}
