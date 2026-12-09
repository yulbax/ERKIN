package io.github.yulbax.erkin.util

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import io.github.yulbax.erkin.data.profile.DeviceIdentity
import io.github.yulbax.erkin.data.profile.DeviceIdentitySource
import io.github.yulbax.erkin.data.profile.HwidStore
import java.util.UUID

object AndroidDeviceIdentity {
    private const val PREFS = "device"
    private const val KEY_HWID = "hwid"
    private const val KEY_HWID_OVERRIDE = "hwid_override"
    private const val OS = "Android"

    fun source(context: Context): DeviceIdentitySource =
        DeviceIdentitySource(of(context), PrefsHwidStore(prefs(context)))

    private fun of(context: Context): DeviceIdentity = DeviceIdentity(
        hwid = androidId(context) ?: generated(context),
        os = OS,
        osVersion = Build.VERSION.RELEASE.orEmpty(),
        model = Build.MODEL.orEmpty()
    )

    @SuppressLint("HardwareIds")
    private fun androidId(context: Context): String? =
        Settings.Secure.getString(context.contentResolver, Settings.Secure.ANDROID_ID)
            ?.takeIf(DeviceIdentity::isValidHwid)

    private fun generated(context: Context): String {
        val prefs = prefs(context)
        return prefs.getString(KEY_HWID, null)?.takeIf(DeviceIdentity::isValidHwid)
            ?: UUID.randomUUID().toString().also { prefs.edit().putString(KEY_HWID, it).apply() }
    }

    private fun prefs(context: Context): SharedPreferences = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private class PrefsHwidStore(private val prefs: SharedPreferences) : HwidStore {
        override fun read(): String? = prefs.getString(KEY_HWID_OVERRIDE, null)

        override fun write(hwid: String?) {
            prefs.edit().apply { if (hwid == null) remove(KEY_HWID_OVERRIDE) else putString(KEY_HWID_OVERRIDE, hwid) }.apply()
        }
    }
}
