package io.github.yulbax.erkin.ui.di

import io.github.yulbax.erkin.ui.viewmodel.AppsViewModel
import io.github.yulbax.erkin.ui.res.Res
import io.github.yulbax.erkin.ui.res.server_group_default
import io.github.yulbax.erkin.ui.viewmodel.BuiltInStrategies
import io.github.yulbax.erkin.ui.viewmodel.ByeDpiViewModel
import io.github.yulbax.erkin.ui.viewmodel.ChainsViewModel
import io.github.yulbax.erkin.ui.viewmodel.ConnectionViewModel
import io.github.yulbax.erkin.ui.viewmodel.ConnectionsViewModel
import io.github.yulbax.erkin.ui.viewmodel.DefaultGroupName
import io.github.yulbax.erkin.ui.viewmodel.ProfilesViewModel
import io.github.yulbax.erkin.ui.viewmodel.ServersViewModel
import io.github.yulbax.erkin.ui.viewmodel.RuleListRefreshViewModel
import io.github.yulbax.erkin.ui.viewmodel.SubscriptionRefreshViewModel
import io.github.yulbax.erkin.ui.viewmodel.RuleSetsViewModel
import io.github.yulbax.erkin.ui.viewmodel.RulesViewModel
import io.github.yulbax.erkin.ui.viewmodel.SettingsViewModel
import io.github.yulbax.erkin.ui.viewmodel.SiteListsViewModel
import io.github.yulbax.erkin.ui.viewmodel.UpdateViewModel
import org.jetbrains.compose.resources.getString
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val uiModule = module {
    single { DefaultGroupName { number -> getString(Res.string.server_group_default, number) } }
    single { BuiltInStrategies { Res.readBytes(BUILT_IN_STRATEGIES).decodeToString() } }
    viewModelOf(::AppsViewModel)
    viewModelOf(::ByeDpiViewModel)
    viewModelOf(::ChainsViewModel)
    viewModelOf(::ConnectionViewModel)
    viewModelOf(::ConnectionsViewModel)
    viewModelOf(::ProfilesViewModel)
    viewModelOf(::ServersViewModel)
    viewModelOf(::RuleListRefreshViewModel)
    viewModelOf(::RuleSetsViewModel)
    viewModelOf(::RulesViewModel)
    viewModelOf(::SettingsViewModel)
    viewModelOf(::SiteListsViewModel)
    viewModelOf(::SubscriptionRefreshViewModel)
    viewModelOf(::UpdateViewModel)
}

private const val BUILT_IN_STRATEGIES = "files/byedpi_strategies.list"
