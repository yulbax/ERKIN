package io.github.yulbax.erkin

import android.app.Application
import android.os.Build
import io.github.yulbax.erkin.di.AppModule
import io.github.yulbax.erkin.ui.di.uiModule
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.util.CrashLog
import io.github.yulbax.erkin.util.ExitReasons
import io.github.yulbax.erkin.util.Telemetry
import io.github.yulbax.erkin.util.catchUncaught
import io.github.yulbax.erkin.vpn.BackgroundRefresher
import io.github.yulbax.erkin.widget.ConnectionWidgetUpdates
import io.github.yulbax.erkin.vpn.mihomo.MihomoRuntime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.io.files.Path
import org.koin.android.ext.android.get
import org.koin.android.ext.koin.androidContext
import org.koin.core.annotation.KoinApplication
import org.koin.plugin.module.dsl.startKoin
import kotlin.concurrent.thread

@KoinApplication(modules = [AppModule::class])
class ErkinApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Telemetry.install()
        startKoin<ErkinApplication> {
            androidContext(this@ErkinApplication)
            modules(uiModule)
        }
        val crashes = CrashLog(get<AppLog>())
        crashes.catchUncaught()
        crashes.collectCoreCrash(Path(MihomoRuntime.crashFile(this).path))
        get<BackgroundRefresher>().launchIn(CoroutineScope(SupervisorJob() + Dispatchers.IO))
        get<ConnectionWidgetUpdates>().launchIn(CoroutineScope(SupervisorJob() + Dispatchers.Default))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) thread(name = "exit-reasons") { ExitReasons(this, crashes).record() }
    }
}