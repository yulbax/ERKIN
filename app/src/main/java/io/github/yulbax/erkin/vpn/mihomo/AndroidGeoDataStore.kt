package io.github.yulbax.erkin.vpn.mihomo

import android.content.Context
import io.github.yulbax.erkin.geodata.GeoBase
import io.github.yulbax.erkin.geodata.GeoDataStore
import io.github.yulbax.erkin.util.AppLog
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.io.files.Path
import mihomocore.Mihomocore

class AndroidGeoDataStore(private val context: Context, private val log: AppLog) : GeoDataStore {
    override fun installedAt(base: GeoBase): Long? =
        File(MihomoRuntime.workDir(context), base.fileName).takeIf(File::isFile)?.lastModified()

    override fun stagingDir(): Path = Path(context.cacheDir.path, STAGING_DIR)

    override suspend fun install(base: GeoBase, source: Path): Set<String> = withContext(Dispatchers.IO) {
        MihomoRuntime.ensureSetup(context, log)
        Mihomocore.installGeoData(File(source.toString()).absolutePath, base.wire).codes
            .split(CODE_SEPARATOR).filterTo(HashSet()) { it.isNotEmpty() }
    }

    private companion object {
        const val STAGING_DIR = "geodata"
        const val CODE_SEPARATOR = "\n"
    }
}
