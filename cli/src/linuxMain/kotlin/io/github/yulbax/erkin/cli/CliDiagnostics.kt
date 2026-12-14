package io.github.yulbax.erkin.cli

import io.github.yulbax.erkin.data.server.DeviceIdentitySource
import io.github.yulbax.erkin.data.server.ServerRepository
import io.github.yulbax.erkin.util.DiagnosticsReport
import io.github.yulbax.erkin.util.DiagnosticsSource
import io.github.yulbax.erkin.util.FileAppLog
import io.github.yulbax.erkin.util.LogFeed
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext

class CliDiagnostics(
    private val log: FileAppLog,
    private val core: CoreService,
    private val identity: DeviceIdentitySource,
    private val servers: ServerRepository
) : DiagnosticsSource {
    override val feed: LogFeed get() = log

    override suspend fun collect(): String = withContext(Dispatchers.IO) {
        val hello = core.peek()
        val device = identity.current
        DiagnosticsReport.build(
            environment = listOf(
                "os" to "${device.os} ${device.osVersion}",
                "service" to hello.version,
                "core" to hello.core
            ),
            log = log.dump(),
            servers = servers.serverDiagnostics()
        )
    }

    override suspend fun clear() = withContext(Dispatchers.IO) { log.clear() }
}
