package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.rulelist.InstalledSet
import io.github.yulbax.erkin.rulelist.RuleListStore
import io.github.yulbax.erkin.vpn.core.RuleLists
import io.github.yulbax.erkin.vpn.core.RuleSetFormat
import io.github.yulbax.erkin.vpn.core.RuleSetKind
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path

class DesktopRuleListStore(private val service: DesktopService) : RuleListStore {

    override fun installedAt(fileName: String): Long? =
        service.peek()?.workDir?.let { File(File(it, RuleLists.DIRECTORY), fileName) }?.takeIf(File::isFile)?.lastModified()

    override fun stagingDir(): Path = Path(DesktopPaths.dataDir.path, RuleLists.DIRECTORY)

    override suspend fun install(key: String, source: Path, format: RuleSetFormat, kind: RuleSetKind?): InstalledSet =
        withContext(Dispatchers.IO) { service.connect().importRuleList(key, File(source.toString()).absolutePath, format, kind) }

    override suspend fun remove(fileName: String) = withContext(Dispatchers.IO) {
        service.connect().removeRuleList(fileName)
    }
}
