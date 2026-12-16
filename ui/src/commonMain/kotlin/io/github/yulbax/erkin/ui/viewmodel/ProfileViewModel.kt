package io.github.yulbax.erkin.ui.viewmodel

import io.github.yulbax.erkin.data.profile.ServerNode
import io.github.yulbax.erkin.data.SettingsEntity
import io.github.yulbax.erkin.data.profile.ServerTree
import io.github.yulbax.erkin.data.profile.ServerFolder
import kotlinx.coroutines.flow.filter
import io.github.yulbax.erkin.vpn.ProbeResults
import io.github.yulbax.erkin.vpn.ServerChecks
import io.github.yulbax.erkin.vpn.VpnFailure
import io.github.yulbax.erkin.vpn.VpnState
import io.github.yulbax.erkin.vpn.VpnStateRepository
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.github.yulbax.erkin.data.SettingsRepository
import io.github.yulbax.erkin.data.profile.ProfileEntity
import io.github.yulbax.erkin.data.profile.ProfileOperationResult
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.profile.AddTarget
import io.github.yulbax.erkin.data.profile.ExistingSubscription
import io.github.yulbax.erkin.data.profile.GroupTarget
import io.github.yulbax.erkin.data.profile.ServerGroupEntity
import io.github.yulbax.erkin.data.profile.SubscriptionRefusal
import io.github.yulbax.erkin.rulelist.RuleListDatabase
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flatMapLatest
import io.github.yulbax.erkin.proxy.protocol.OpenVpn
import io.github.yulbax.erkin.ui.res.Res
import io.github.yulbax.erkin.ui.res.server_group_default
import io.github.yulbax.erkin.util.AppLog
import io.github.yulbax.erkin.util.redactSensitiveData
import io.github.yulbax.erkin.vpn.core.ProbeResult
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.WhileSubscribed
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.InputStream
import org.jetbrains.compose.resources.getString
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import io.github.yulbax.erkin.data.profile.ServerSort
import io.github.yulbax.erkin.vpn.core.BalancerMode
import io.github.yulbax.erkin.vpn.TestProgress

sealed interface LoginRequest {
    class NewServer(val raw: String, val fileName: String?, val groupId: Long?) : LoginRequest

    class Existing(val profile: ProfileEntity, val rejected: Boolean) : LoginRequest {
        val username: String get() = OpenVpn.username(profile.link).orEmpty()
    }
}

class ExistingSubscriptionRequest(val raw: String, val fileName: String?, val groupId: Long?)

sealed interface ServerError {
    data object InvalidLink : ServerError
    data object EmptySubscription : ServerError
    data object SubscriptionLinkTaken : ServerError
    data class FetchFailed(val reason: String) : ServerError
    data class Refused(val refusal: SubscriptionRefusal) : ServerError
}

data class ServersUiState(
    val loaded: Boolean = false,
    val tree: ServerTree = ServerTree(),
    val selected: ProfileEntity? = null,
    val results: Map<Long, ProbeResult> = emptyMap(),
    val fastest: Long? = null,
    val test: TestProgress = TestProgress(),
    val refreshing: Set<Long> = emptySet(),
    val error: ServerError? = null,
    val manualOrder: Boolean = true,
    val balancerMode: BalancerMode = BalancerMode.DEFAULT
) {
    val profiles: List<ProfileEntity> get() = tree.profiles
    val groups: Map<Long, ServerGroupEntity> get() = tree.groups
    val testingIds: Set<Long> get() = test.remaining
    val testing: Boolean get() = test.running
    val noServers: Boolean get() = loaded && profiles.isEmpty()
    val choices: ServerChoices by lazy { ServerChoices(tree, results = results) }

    fun group(id: Long): ServerNode.Group? = tree.group(id)

    fun search(query: String): List<ServerNode> = tree.search(ServerFolder.Root, query)
}

class ProfileViewModel(
    private val profileRepository: ProfileRepository,
    private val settingsRepository: SettingsRepository,
    private val serverTests: ServerChecks,
    private val probeResults: ProbeResults,
    private val log: AppLog,
    private val states: VpnStateRepository,
    stored: StoredDataCache,
    ruleListDatabase: RuleListDatabase
) : ViewModel() {

    private val _error = MutableStateFlow<ServerError?>(null)
    private val _login = MutableStateFlow<LoginRequest?>(null)
    val login: StateFlow<LoginRequest?> = _login
    private val _existingSubscription = MutableStateFlow<ExistingSubscriptionRequest?>(null)
    val existingSubscription: StateFlow<ExistingSubscriptionRequest?> = _existingSubscription
    private val questioned = HashSet<Long>()
    private val _refreshing = MutableStateFlow<Set<Long>>(emptySet())
    private val _unreachable = MutableSharedFlow<List<Long>>(extraBufferCapacity = 1)
    val unreachable: SharedFlow<List<Long>> = _unreachable

    private val activity = combine(
        probeResults.results,
        probeResults.compared,
        serverTests.testing,
        _refreshing,
        _error,
        ::ServerActivity
    )

    val uiState: StateFlow<ServersUiState> = combine(
        stored.profiles,
        stored.selected,
        stored.groups,
        stored.settings,
        activity,
        ::serversUiState
    ).stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000.milliseconds),
        stored.current.value?.let { serversUiState(it.profiles, it.selected, it.groups, it.settings, currentActivity()) } ?: ServersUiState()
    )

    private fun currentActivity() = ServerActivity(
        probeResults.results.value,
        probeResults.compared.value,
        serverTests.testing.value,
        _refreshing.value,
        _error.value
    )

    private fun serversUiState(
        profiles: List<ProfileEntity>,
        selected: ProfileEntity?,
        groups: List<ServerGroupEntity>,
        settings: SettingsEntity,
        activity: ServerActivity
    ) = ServersUiState(
        loaded = true,
        tree = ServerTree(profiles, groups.associateBy { it.id }),
        selected = selected,
        results = activity.results,
        fastest = ProbeResults.fastest(activity.results, activity.compared),
        test = activity.testing,
        refreshing = activity.refreshing,
        error = activity.error,
        manualOrder = settings.serverSort() == ServerSort.MANUAL,
        balancerMode = settings.balancerMode()
    )

    private data class ServerActivity(
        val results: Map<Long, ProbeResult>,
        val compared: Set<Long>,
        val testing: TestProgress,
        val refreshing: Set<Long>,
        val error: ServerError?
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val waitingLists: StateFlow<Set<String>> = profileRepository.groups
        .map { groups -> groups.flatMap { it.subscriptionRules?.managedLists.orEmpty() }.toSet() }
        .distinctUntilChanged()
        .flatMapLatest { lists -> ruleListDatabase.installedAmong(lists).map { installed -> (lists - installed).mapTo(HashSet()) { it.url } } }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000.milliseconds), emptySet())

    fun test(servers: List<Long>): Deferred<List<Long>?> {
        val ids = servers.toSet()
        val run = serverTests.run(uiState.value.tree.testQueue(ids))
        return viewModelScope.async(Dispatchers.IO) {
            val results = run.await() ?: return@async null
            val order = if (settingsRepository.settings.first().serverSort() == ServerSort.PING) {
                uiState.value.tree.orderedByDelay(ids, results).also { profileRepository.reorder(it) }
            } else {
                null
            }
            ids.filter { results[it] is ProbeResult.NoAnswer }.takeIf { it.isNotEmpty() }?.let(_unreachable::tryEmit)
            order
        }
    }

    fun stopTest() = serverTests.stop()

    init {
        viewModelScope.launch {
            states.state.filter { it == VpnState.Error(VpnFailure.LoginRejected) }
                .collect { profileRepository.selected.first()?.let { askLogin(it.id) } }
        }
    }

    fun clearError() {
        _error.value = null
    }

    fun add(raw: String, fileName: String? = null, groupId: Long? = null) {
        if (OpenVpn.asksForLogin(raw.trim())) {
            _login.value = LoginRequest.NewServer(raw, fileName, groupId)
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val result = profileRepository.add(raw, fileName, addTarget(groupId))
            if (result is ProfileOperationResult.SubscriptionExists) {
                _existingSubscription.value = ExistingSubscriptionRequest(raw, fileName, groupId)
            } else {
                handleResult("add server", result)
            }
        }
    }

    fun addExistingSubscription(existing: ExistingSubscription) {
        val request = _existingSubscription.value ?: return
        _existingSubscription.value = null
        viewModelScope.launch(Dispatchers.IO) {
            handleResult(
                "add subscription",
                profileRepository.add(request.raw, request.fileName, addTarget(request.groupId), existing)
            )
        }
    }

    fun cancelExistingSubscription() {
        _existingSubscription.value = null
    }

    private suspend fun addTarget(groupId: Long?): AddTarget = groupId?.let(AddTarget::Group) ?: AddTarget.Main(newGroupName())

    fun editLogin(profile: ProfileEntity) {
        _login.value = LoginRequest.Existing(profile, rejected = false)
    }

    fun submitLogin(username: String, password: String) {
        val request = _login.value ?: return
        _login.value = null
        when (request) {
            is LoginRequest.NewServer ->
                add(OpenVpn.withLogin(request.raw, username.trim(), password), request.fileName, request.groupId)
            is LoginRequest.Existing -> {
                questioned -= request.profile.id
                update(request.profile, request.profile.name, OpenVpn.withLogin(request.profile.link, username.trim(), password))
            }
        }
    }

    private suspend fun askLogin(id: Long) {
        if (_login.value != null || !questioned.add(id)) return
        val profile = profileRepository.profiles.first().firstOrNull { it.id == id } ?: return
        if (_login.value == null) _login.value = LoginRequest.Existing(profile, rejected = true)
    }

    fun cancelLogin() {
        _login.value = null
    }

    fun moveToNewGroup(ids: Collection<Long>) {
        viewModelScope.launch(Dispatchers.IO) { profileRepository.moveToGroup(ids, GroupTarget.New(newGroupName())) }
    }

    fun moveToGroup(ids: Collection<Long>, groupId: Long) {
        viewModelScope.launch(Dispatchers.IO) { profileRepository.moveToGroup(ids, GroupTarget.Existing(groupId)) }
    }

    fun copyToNewGroup(ids: Collection<Long>) {
        viewModelScope.launch(Dispatchers.IO) { profileRepository.copyToNewGroup(ids) }
    }

    fun removeFromGroup(ids: Collection<Long>) {
        viewModelScope.launch(Dispatchers.IO) { profileRepository.removeFromGroup(ids) }
    }

    fun dissolveGroup(id: Long) {
        viewModelScope.launch(Dispatchers.IO) { profileRepository.dissolveGroup(id) }
    }

    private suspend fun newGroupName(): String {
        val taken = profileRepository.groups.first().mapNotNullTo(HashSet()) { it.name }
        var number = 1
        while (true) {
            val name = getString(Res.string.server_group_default, number)
            if (name !in taken) return name
            number++
        }
    }

    fun readConfigFile(open: () -> InputStream?, onRead: (String?) -> Unit) {
        viewModelScope.launch {
            onRead(withContext(Dispatchers.IO) { profileRepository.readConfigFile(open) })
        }
    }

    fun update(profile: ProfileEntity, name: String, link: String) {
        viewModelScope.launch(Dispatchers.IO) {
            handleResult("edit server", profileRepository.update(profile, name, link))
        }
    }

    fun refreshSubscription(id: Long) {
        if (id in _refreshing.value) return
        _refreshing.value += id
        viewModelScope.launch(Dispatchers.IO) {
            try {
                handleResult("subscription refresh", profileRepository.refreshSubscription(id))
            } finally {
                _refreshing.value -= id
            }
        }
    }

    fun changeSubscriptionUrl(id: Long, url: String) {
        if (id in _refreshing.value) return
        _refreshing.value += id
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val result = profileRepository.changeSubscriptionUrl(id, url)
                if (result is ProfileOperationResult.SubscriptionExists) {
                    log.i(TAG, "subscription link change: the link belongs to another subscription")
                    _error.value = ServerError.SubscriptionLinkTaken
                } else {
                    handleResult("subscription link change", result)
                }
            } finally {
                _refreshing.value -= id
            }
        }
    }

    fun setSubscriptionRulesEnabled(groupId: Long, enabled: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { profileRepository.setSubscriptionRulesEnabled(groupId, enabled) }
    }

    fun reorder(ids: List<Long>) {
        viewModelScope.launch(Dispatchers.IO) { profileRepository.reorder(ids) }
    }

    fun renameGroup(id: Long, name: String) {
        viewModelScope.launch(Dispatchers.IO) { profileRepository.renameGroup(id, name) }
    }

    fun select(profile: ProfileEntity) {
        viewModelScope.launch(Dispatchers.IO) { profileRepository.select(profile) }
    }

    fun selectGroup(groupId: Long) {
        viewModelScope.launch(Dispatchers.IO) { profileRepository.selectGroup(groupId) }
    }

    fun selectWholeGroup(groupId: Long) {
        viewModelScope.launch(Dispatchers.IO) { profileRepository.selectWholeGroup(groupId) }
    }

    fun setHidden(ids: Collection<Long>, hidden: Boolean) {
        viewModelScope.launch(Dispatchers.IO) { profileRepository.setHidden(ids, hidden) }
    }

    fun delete(profiles: List<ProfileEntity>) {
        viewModelScope.launch(Dispatchers.IO) { profileRepository.delete(profiles) }
    }

    private fun handleResult(operation: String, result: ProfileOperationResult) {
        when (result) {
            is ProfileOperationResult.Success -> {
                if (result.affected > 1) log.i(TAG, "$operation: ${result.affected} servers")
            }
            is ProfileOperationResult.SubscriptionSynced ->
                log.i(TAG, "$operation: +${result.added} ~${result.updated} -${result.removed}")
            is ProfileOperationResult.SubscriptionExists -> log.i(TAG, "$operation: subscription is already added")
            ProfileOperationResult.InvalidLink -> {
                log.w(TAG, "$operation: unsupported or invalid link")
                _error.value = ServerError.InvalidLink
            }
            ProfileOperationResult.EmptySubscription -> {
                log.w(TAG, "$operation: subscription returned no servers")
                _error.value = ServerError.EmptySubscription
            }
            is ProfileOperationResult.FetchFailed -> {
                log.w(TAG, "$operation: subscription fetch failed", result.cause)
                _error.value = ServerError.FetchFailed(redactSensitiveData(result.cause.message ?: "unknown error"))
            }
            is ProfileOperationResult.Refused -> {
                log.w(TAG, "$operation: subscription refused this device: ${result.refusal}")
                _error.value = ServerError.Refused(result.refusal)
            }
        }
    }

    private companion object {
        const val TAG = "Servers"
    }
}
