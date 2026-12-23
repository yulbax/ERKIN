package io.github.yulbax.erkin.desktop

import androidx.compose.foundation.window.WindowDraggableArea
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberDialogState
import dev.nucleusframework.composenativetray.tray.api.Tray
import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.RoutedApps
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.data.profile.MainRoute
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.desktop.WindowMemory.Remember
import io.github.yulbax.erkin.ui.components.StartupMessage
import io.github.yulbax.erkin.ui.components.StartupMessageContent
import io.github.yulbax.erkin.ui.components.ExitConfirmDialog
import io.github.yulbax.erkin.ui.components.trayLabels
import io.github.yulbax.erkin.ui.di.uiModule
import io.github.yulbax.erkin.ui.platform.AppLocale
import io.github.yulbax.erkin.ui.platform.DesktopShell
import io.github.yulbax.erkin.ui.platform.ProvideAppLocale
import io.github.yulbax.erkin.ui.screens.MainScreen
import io.github.yulbax.erkin.ui.theme.ERKINTheme
import io.github.yulbax.erkin.ui.theme.rememberDarkTheme
import io.github.yulbax.erkin.ui.theme.rememberPalette
import io.github.yulbax.erkin.ui.viewmodel.StoredDataCache
import io.github.yulbax.erkin.util.CrashLog
import io.github.yulbax.erkin.util.FileAppLog
import io.github.yulbax.erkin.util.catchUncaught
import io.github.yulbax.erkin.util.VpnLauncher
import io.github.yulbax.erkin.vpn.BackgroundRefresher
import io.github.yulbax.erkin.vpn.VpnController
import io.github.yulbax.erkin.vpn.VpnStateRepository
import io.github.yulbax.erkin.vpn.mihomo.DesktopOs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.io.files.Path
import org.jetbrains.skia.Image
import org.koin.core.context.startKoin
import java.awt.Desktop
import java.awt.desktop.AppReopenedListener
import kotlin.concurrent.thread

@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    DesktopShell.install(fileShell.executableIcon, fileShell.revealInFolder)
    val activations = Channel<Unit>(Channel.CONFLATED)
    val instance = SingleInstance(DesktopPaths.dataDir, DesktopPaths.instanceSocket)
    when (instance.claim { activations.trySend(Unit) }) {
        InstanceClaim.OWNED -> Unit
        InstanceClaim.ACTIVATED -> return
        InstanceClaim.UNREACHABLE -> return showStartupMessage(StartupMessage.RUNNING_ELSEWHERE)
    }
    AppLocale.storeIn(DesktopPaths.languageFile, importFromPreferences = !DesktopPaths.isPortable)
    if (AppDatabase.isNewerThanThisBuild(Path(DesktopPaths.database.path))) {
        showStartupMessage(StartupMessage.DATA_TOO_NEW)
        instance.release()
        return
    }
    if (desktopSystem.desktopOs == DesktopOs.MACOS) {
        Desktop.getDesktop().addAppEventListener(AppReopenedListener { activations.trySend(Unit) })
    }
    val upgrading = DesktopPaths.database.isFile

    val koin = startKoin { modules(desktopModule, uiModule) }.koin
    CrashLog(koin.get<FileAppLog>()).catchUncaught()
    runBlocking { koin.get<ProfileRepository>().fixNewApps(NewAppsChannelPin.channelFor(upgrading, desktopSystem.newAppsChannel)) }
    thread(isDaemon = true, name = "erkin-service-start") { koin.get<DesktopService>().connectAtLaunch() }
    val tray = koin.get<TrayHost>()
    val chrome = koin.get<WindowChrome>()
    val controller = koin.get<VpnController>()
    controller.launch()
    koin.get<BackgroundRefresher>().launchIn(CoroutineScope(SupervisorJob() + Dispatchers.IO))
    autoConnect(koin.get(), koin.get(), koin.get())

    val vpnState = koin.get<VpnStateRepository>().state
    runBlocking { koin.get<StoredDataCache>().awaitLoaded() }

    application {
        val icon = remember { BitmapPainter(Image.makeFromEncoded(appIconBytes()).toComposeImageBitmap()) }
        val state = remember { WindowMemory.initialState() }
        var visible by remember { mutableStateOf(true) }
        var confirmExit by remember { mutableStateOf(false) }
        val connection by vpnState.collectAsState()
        val exit = {
            controller.shutdown()
            exitApplication()
        }
        val requestExit = {
            if (connection.isActive || connection.isBusy) {
                visible = true
                confirmExit = true
            } else {
                exit()
            }
        }
        val show = {
            visible = true
            state.isMinimized = false
        }
        LaunchedEffect(Unit) {
            for (activation in activations) show()
        }

        if (tray.isAvailable) ProvideAppLocale {
            val labels = trayLabels()
            Tray(
                icon = icon,
                tooltip = "ERKIN",
                primaryAction = show,
                menuContent = {
                    Item(labels.open, onClick = show)
                    Item(labels.exit, onClick = requestExit)
                }
            )
        }

        Window(
            onCloseRequest = requestExit,
            visible = visible,
            title = "ERKIN",
            icon = icon,
            decoration = WindowFrameDecoration,
            state = state
        ) {
            LaunchedEffect(Unit) {
                window.minimumSize = WindowLimits.minimum
                WindowLimits.clampWidth(window, chrome)
                chrome.roundCorners(window)
            }
            Remember(state)
            LaunchedEffect(state.placement) {
                if (state.placement != WindowPlacement.Floating) state.placement = WindowPlacement.Floating
            }
            LaunchedEffect(state.isMinimized) {
                if (state.isMinimized && tray.isAvailable) {
                    visible = false
                    state.isMinimized = false
                }
            }
            LaunchedEffect(visible) {
                if (visible) window.toFront()
            }
            val dark = rememberDarkTheme()
            if (dark != null) ProvideAppLocale {
                ERKINTheme(darkTheme = dark, palette = rememberPalette()) {
                    WindowFrame {
                        MainScreen(
                            topBarFrame = { bar -> WindowDraggableArea { bar() } },
                            topBarActions = {
                                CaptionButtons(
                                    onMinimize = { if (tray.isAvailable) visible = false else state.isMinimized = true },
                                    onClose = requestExit
                                )
                            }
                        )
                    }
                    if (confirmExit) {
                        ExitConfirmDialog(
                            onExit = exit,
                            onMinimizeToTray = if (tray.isAvailable) {
                                {
                                    confirmExit = false
                                    visible = false
                                }
                            } else {
                                null
                            },
                            onDismiss = { confirmExit = false }
                        )
                    }
                }
            }
        }
    }
    instance.release()
}

private fun appIconBytes(): ByteArray =
    checkNotNull(Thread.currentThread().contextClassLoader.getResourceAsStream(APP_ICON)) { "missing $APP_ICON" }
        .use { it.readBytes() }

private const val APP_ICON = "erkin-icon.png"

private fun showStartupMessage(message: StartupMessage) = application {
    DialogWindow(
        onCloseRequest = ::exitApplication,
        title = "ERKIN",
        icon = remember { BitmapPainter(Image.makeFromEncoded(appIconBytes()).toComposeImageBitmap()) },
        resizable = false,
        state = rememberDialogState(width = 420.dp, height = 240.dp)
    ) {
        ERKINTheme { StartupMessageContent(message, onClose = ::exitApplication) }
    }
}

private fun autoConnect(settings: SettingsRepository, profiles: ProfileRepository, launcher: VpnLauncher) {
    val shouldConnect = runBlocking {
        val profile = profiles.active()
        settings.settings.first().autoConnect &&
            (profile.main != MainRoute.None || RoutedApps.from(profile.channels).runsWithoutServer)
    }
    if (shouldConnect) launcher.start()
}
