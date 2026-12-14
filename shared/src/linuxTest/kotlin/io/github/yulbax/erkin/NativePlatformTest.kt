package io.github.yulbax.erkin

import androidx.room.Room
import io.github.yulbax.erkin.data.AppConfigBackup
import io.github.yulbax.erkin.data.AppDatabase
import io.github.yulbax.erkin.data.BackupCodec
import io.github.yulbax.erkin.data.ConnectionType
import io.github.yulbax.erkin.data.ProfileBackup
import io.github.yulbax.erkin.data.profile.PlatformChannels
import io.github.yulbax.erkin.data.profile.ProfileRepository
import io.github.yulbax.erkin.data.profile.ProfileSettings
import io.github.yulbax.erkin.util.inflateZlib
import io.github.yulbax.erkin.vpn.core.RuleValues
import io.github.yulbax.erkin.vpn.core.freeLoopbackPort
import io.github.yulbax.erkin.vpn.core.randomToken
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.alloc
import kotlinx.cinterop.convert
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.value
import kotlinx.coroutines.runBlocking
import platform.zlib.Z_OK
import platform.zlib.compress
import platform.zlib.compressBound
import platform.zlib.uLongfVar
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NativePlatformTest {
    @Test
    fun inflatesWhatZlibCompressed() {
        val text = "Amnezia ".repeat(500)
        val packed = byteArrayOf(0, 0, 0, 0) + deflate(text.encodeToByteArray())

        assertEquals(text, inflateZlib(packed, 4, 1 shl 20).decodeToString())
        assertFailsWith<IllegalArgumentException> { inflateZlib(packed, 4, 100) }
        assertFailsWith<IllegalArgumentException> { inflateZlib(byteArrayOf(0, 0, 0, 0, 1, 2, 3, 4), 4, 100) }
    }

    @Test
    fun aFreeLoopbackPortIsFound() {
        assertTrue(freeLoopbackPort() in 1..65535)
    }

    @Test
    fun tokensAreRandomHex() {
        val token = randomToken()
        assertTrue(token.length == 24 && token.all { it in "0123456789abcdef" })
        assertTrue(token != randomToken())
    }

    @Test
    fun domainsStayAsciiOnly() {
        assertEquals("xn--d1acufc.xn--p1ai", RuleValues.Domain.normalize("XN--D1ACUFC.xn--p1ai"))
        assertNull(RuleValues.Domain.normalize("домен.рф"))
    }

    @Test
    fun theDatabaseRunsInMemoryAndBackupsDecode() = runBlocking {
        val database = AppDatabase.build(Room.inMemoryDatabaseBuilder<AppDatabase>(), appsCanBypass = true)
        try {
            val profiles = ProfileRepository(database, PlatformChannels(ConnectionType.VPN))
            profiles.create(profiles.active().id, "Work")
            assertEquals(listOf("" to false, "Work" to true), profiles.all().map { it.name to it.active })
        } finally {
            database.close()
        }
        val backup = AppConfigBackup(
            version = AppConfigBackup.CURRENT_VERSION,
            profiles = listOf(ProfileBackup(uid = "a", settings = ProfileSettings(mtu = 1400)))
        )
        assertEquals(backup, BackupCodec.decode(BackupCodec.encode(backup), appsCanBypass = true))
    }

    @OptIn(ExperimentalForeignApi::class)
    private fun deflate(data: ByteArray): ByteArray = memScoped {
        val out = ByteArray(compressBound(data.size.convert()).toInt())
        val length = alloc<uLongfVar>().apply { value = out.size.convert() }
        val status = out.usePinned { target ->
            data.usePinned { source ->
                compress(target.addressOf(0).reinterpret(), length.ptr, source.addressOf(0).reinterpret(), data.size.convert())
            }
        }
        check(status == Z_OK)
        out.copyOf(length.value.toInt())
    }
}
