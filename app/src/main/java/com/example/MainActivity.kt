package com.example

import android.animation.ObjectAnimator
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.text.format.DateFormat
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.animation.doOnEnd
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.notifications.NotificationHelper
import com.example.storage.AppUpdateRepository
import com.example.ui.screens.TimetableScreen
import com.example.ui.theme.AppRadius
import com.example.ui.theme.AppTheme
import com.example.ui.theme.TUTimetableTheme
import com.example.util.LocalIs24HourFormat
import com.example.viewmodel.TimetableViewModel

class MainActivity : ComponentActivity() {

    private val viewModel: TimetableViewModel by viewModels()

    @Volatile
    private var isFirstScreenReady = false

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
            val availableAppUpdate by viewModel.availableAppUpdate.collectAsState()
            val isSystemDark = isSystemInDarkTheme()
            val useDarkTheme = when (themeOverride) {
                "light" -> false
                "system" -> isSystemDark
                else -> true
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

                    availableAppUpdate?.let { updateInfo ->
                        AlertDialog(
                            onDismissRequest = { viewModel.dismissAppUpdateDialog() },
                            containerColor = colors.surface,
                            shape = RoundedCornerShape(AppRadius.card),
                            title = {
                                Text(
                                    text = stringResource(R.string.update_dialog_title),
                                    style = MaterialTheme.typography.titleLarge,
                                    color = colors.text
                                )
                            },
                            text = {
                                Text(
                                    text = updateInfo.notes.ifBlank {
                                        stringResource(R.string.update_dialog_default_notes)
                                    },
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.muted
                                )
                            },
                            confirmButton = {
                                Button(
                                    onClick = {
                                        viewModel.dismissAppUpdateDialog()
                                        openUpdateUrlInBrowser(updateInfo.apkUrl)
                                    },
                                    shape = RoundedCornerShape(AppRadius.input),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = colors.primary,
                                        contentColor = colors.onPrimary
                                    ),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("update_dialog_update_button")
                                ) {
                                    Text(
                                        text = stringResource(R.string.update_dialog_confirm),
                                        style = MaterialTheme.typography.labelLarge
                                    )
                                }
                            },
                            dismissButton = {
                                TextButton(
                                    onClick = { viewModel.dismissAppUpdateDialog() },
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("update_dialog_later_button")
                                ) {
                                    Text(
                                        text = stringResource(R.string.update_dialog_later),
                                        color = colors.primary
                                    )
                                }
                            }
                        )
                    }
                }
            }
        }
    }

    private fun openUpdateUrlInBrowser(rawUrl: String) {
        val safeUrl = AppUpdateRepository.validateHttpsUpdateUrl(rawUrl) ?: return
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl)).apply {
                addCategory(Intent.CATEGORY_BROWSABLE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (_: Exception) {
            // No browser installed or unable to open URL; fail silently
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
