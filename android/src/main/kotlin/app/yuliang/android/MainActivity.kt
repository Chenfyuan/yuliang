package app.yuliang.android

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import app.yuliang.forecast.Overview
import app.yuliang.ui.OverviewScreen
import app.yuliang.ui.PhoneSettings
import app.yuliang.ui.PhoneSettingsState
import app.yuliang.ui.YuliangTheme
import app.yuliang.ui.palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.time.Clock
import kotlin.time.Duration.Companion.seconds

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val app = App.of(this)
        setContent {
            val state by app.repository.state.collectAsStateWithLifecycle()
            var settings by rememberSaveable { mutableStateOf(false) }
            val now by produceState(Clock.System.now()) { while (true) { delay(10.seconds); value = Clock.System.now() } }
            val owner = LocalLifecycleOwner.current
            val scope = rememberCoroutineScope()
            LaunchedEffect(state.server) {
                owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) { while (true) { app.syncNow(); delay(60.seconds) } }
            }
            val askNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

            YuliangTheme {
                Box(Modifier.fillMaxSize().background(palette.paper).safeDrawingPadding()) {
                    BackHandler(settings) { settings = false }
                    if (settings) {
                        PhoneSettings(
                            PhoneSettingsState(state.server, state.syncedAt, state.problem, state.alerts), now,
                            onBack = { settings = false },
                            onConnect = { address, token ->
                                app.repository.connect(address, token).also {
                                    if (it == null) {
                                        app.refreshWidgets()
                                        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                }
                            },
                            onDisconnect = { scope.launch { app.repository.disconnect(); app.refreshWidgets() } },
                            onAlerts = app.repository::setAlerts,
                        )
                    } else {
                        OverviewScreen(
                            remember(state.readings, now) { Overview.from(state.readings, now) }, now, { settings = true },
                            notice = state.problem?.let { "同步失败：$it" },
                            emptyAction = if (state.server.isEmpty()) "连接后端" else "设置",
                        )
                    }
                }
            }
        }
    }
}
