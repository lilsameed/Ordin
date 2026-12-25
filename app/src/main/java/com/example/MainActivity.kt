package com.example

import android.animation.ObjectAnimator
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.View
import android.view.animation.DecelerateInterpolator
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import android.text.format.DateFormat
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
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.notifications.NotificationHelper
import com.example.ui.screens.TimetableScreen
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
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = com.example.ui.theme.AppTheme.colors.bg
                    ) {
                        TimetableScreen(viewModel = viewModel)
                    }
                }
            }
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
