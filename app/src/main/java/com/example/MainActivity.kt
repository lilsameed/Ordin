package com.example

import android.animation.ObjectAnimator
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.text.format.DateFormat
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.animation.doOnEnd
import androidx.core.content.FileProvider
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.notifications.NotificationHelper
import com.example.storage.AppUpdateRepository
import com.example.storage.AppUpdateUiState
import com.example.ui.components.AppUpdateReadyDialog
import com.example.ui.screens.TimetableScreen
import com.example.ui.theme.AppTheme
import com.example.ui.theme.TUTimetableTheme
import com.example.util.LocalIs24HourFormat
import com.example.viewmodel.TimetableViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: TimetableViewModel by viewModels()
    private val appUpdateRepository = AppUpdateRepository()

    @Volatile
    private var isFirstScreenReady = false

    private var pendingApkPathAfterPermission: String? = null

    private val unknownSourcesSettingsLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        val pendingPath = pendingApkPathAfterPermission
        pendingApkPathAfterPermission = null
        if (pendingPath != null && canInstallPackages()) {
            launchApkInstaller(pendingPath)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        val splashStartedAt = SystemClock.uptimeMillis()

        super.onCreate(savedInstanceState)
        handleNotificationIntent(intent)

        splashScreen.setKeepOnScreenCondition {
            val elapsed = SystemClock.uptimeMillis() - splashStartedAt
            !isFirstScreenReady && elapsed < 1200L
        }

        splashScreen.setOnExitAnimationListener { splashScreenView ->
            val fadeOut = ObjectAnimator.ofFloat(splashScreenView.view, View.ALPHA, 1f, 0f).apply {
                duration = 180L
                interpolator = DecelerateInterpolator()
                doOnEnd { splashScreenView.remove() }
            }
            fadeOut.start()
        }

        enableEdgeToEdge()
        setContent {
            val themeOverride by viewModel.themeOverride.collectAsState()
            val appUpdateUiState by viewModel.appUpdateUiState.collectAsState()
            val pendingInstallApkPath by viewModel.pendingInstallApkPath.collectAsState()
            val isSystemDark = isSystemInDarkTheme()
            val useDarkTheme = when (themeOverride) {
                "light" -> false
                "system" -> isSystemDark
                else -> true
            }

            LaunchedEffect(pendingInstallApkPath) {
                val apkPath = pendingInstallApkPath ?: return@LaunchedEffect
                viewModel.consumePendingInstallApkPath()
                requestInstallOrLaunchInstaller(apkPath)
            }

            var is24HourFormat by remember { mutableStateOf(DateFormat.is24HourFormat(this@MainActivity)) }
            val lifecycleOwner = LocalLifecycleOwner.current
            DisposableEffect(lifecycleOwner) {
                val observer = LifecycleEventObserver { _, event ->
                    if (event == Lifecycle.Event.ON_RESUME) {
                        is24HourFormat = DateFormat.is24HourFormat(this@MainActivity)
                    }
                }
                lifecycleOwner.lifecycle.addObserver(observer)
                onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
            }

            LaunchedEffect(Unit) {
                isFirstScreenReady = true
            }

            CompositionLocalProvider(LocalIs24HourFormat provides is24HourFormat) {
                TUTimetableTheme(darkTheme = useDarkTheme) {
                    val colors = AppTheme.colors
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = colors.bg
                    ) {
                        TimetableScreen(viewModel = viewModel)
                    }

                    val readyState = appUpdateUiState as? AppUpdateUiState.Ready
                    if (readyState != null && readyState.showDialog) {
                        AppUpdateReadyDialog(
                            info = readyState.info,
                            onUpdateNow = { viewModel.onUpdateNowClicked() },
                            onLater = { viewModel.onUpdateLaterClicked() }
                        )
                    }
                }
            }
        }
    }

    private fun canInstallPackages(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            packageManager.canRequestPackageInstalls()
    }

    private fun requestInstallOrLaunchInstaller(apkPath: String) {
        val safeFile = appUpdateRepository.resolveSafeCachedApkFile(this, apkPath) ?: return
        if (!canInstallPackages() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            pendingApkPathAfterPermission = safeFile.absolutePath
            try {
                val settingsIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:$packageName")
                )
                unknownSourcesSettingsLauncher.launch(settingsIntent)
            } catch (_: Exception) {
                pendingApkPathAfterPermission = null
            }
            return
        }
        launchApkInstaller(safeFile.absolutePath)
    }

    private fun launchApkInstaller(apkPath: String) {
        val safeFile = appUpdateRepository.resolveSafeCachedApkFile(this, apkPath) ?: return
        try {
            val contentUri = FileProvider.getUriForFile(
                this,
                "${BuildConfig.APPLICATION_ID}.fileprovider",
                safeFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(installIntent)
        } catch (_: Exception) {
            // Installer unavailable or denied; never crash
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    private fun handleNotificationIntent(intent: Intent?) {
        val target = intent?.getStringExtra(NotificationHelper.EXTRA_OPEN_TARGET)
        if (!target.isNullOrBlank()) {
            viewModel.onNotificationTargetReceived(target)
            intent.removeExtra(NotificationHelper.EXTRA_OPEN_TARGET)
        }
    }
}
