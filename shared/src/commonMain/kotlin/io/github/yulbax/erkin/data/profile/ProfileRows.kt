package io.github.yulbax.erkin.data.profile

import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

internal object ProfileRows {
    const val FIRST_ID = 1L

    fun ensureActive(connection: SQLiteConnection) {
        val empty = connection.prepare("SELECT NOT EXISTS (SELECT 1 FROM profiles)").use { it.step() && it.getLong(0) == 1L }
        if (empty) insertFirst(connection)
        connection.execSQL(
            "UPDATE profiles SET active = 1 WHERE id = (SELECT MIN(id) FROM profiles) " +
                "AND NOT EXISTS (SELECT 1 FROM profiles WHERE active = 1)"
        )
        connection.execSQL(SETTLE_MAINS_SQL)
    }

    private fun insertFirst(connection: SQLiteConnection) {
        val settings = ProfileSettings()
        connection.prepare(
            "INSERT INTO profiles (id, uid, name, position, active, newAppsConnectionType, byeDpiArgs, mtu, ipv6Mode, dnsRemote, dnsDirect, " +
                "byeDpiDnsAddress, byeDpiDnsTransport, sniff, bypassLan, blockQuic, preferredFingerprint) " +
                "VALUES (?, ?, '', 1, 1, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
        ).use {
            it.bindLong(1, FIRST_ID)
            it.bindText(2, ProfileEntity.newUid())
            it.bindText(3, settings.newAppsConnectionType)
            it.bindText(4, settings.byeDpiArgs)
            it.bindLong(5, settings.mtu.toLong())
            it.bindText(6, settings.ipv6Mode)
            it.bindText(7, settings.dnsRemote)
            it.bindText(8, settings.dnsDirect)
            it.bindText(9, settings.byeDpiDnsAddress)
            it.bindText(10, settings.byeDpiDnsTransport)
            it.bindBoolean(11, settings.sniff)
            it.bindBoolean(12, settings.bypassLan)
            it.bindBoolean(13, settings.blockQuic)
            it.bindText(14, settings.preferredFingerprint)
            it.step()
        }
    }
}
