package io.github.yulbax.erkin.desktop

import org.koin.dsl.module

val desktopSystem: DesktopSystem = MacSystem

val fileShell: FileShell = MacFileShell

val platformModule = module {
    single { desktopSystem }
    single { fileShell }
    single<ServiceHost> { MacServiceHost }
    single<DesktopPrograms> { MacPrograms }
    single<TrayHost> { MacTrayHost }
    single<WindowChrome> { MacWindowChrome }
    single<SystemDnsSource> { MacSystemDns }
}
