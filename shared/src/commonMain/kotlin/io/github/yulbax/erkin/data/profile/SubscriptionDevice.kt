package io.github.yulbax.erkin.data.profile

import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DeviceIdentity(
    val hwid: String,
    val os: String,
    val osVersion: String,
    val model: String
) {
    val headers: Map<String, String>
        get() = mapOf(HWID to hwid, DEVICE_OS to os, OS_VERSION to osVersion, DEVICE_MODEL to model)
            .filterValues { it.isNotBlank() }

    companion object {
        const val HWID = "x-hwid"
        const val DEVICE_OS = "x-device-os"
        const val OS_VERSION = "x-ver-os"
        const val DEVICE_MODEL = "x-device-model"
        private val HWID_FORMAT = Regex("[A-Za-z0-9=-]{10,64}")

        fun isValidHwid(value: String): Boolean = HWID_FORMAT.matches(value)

        fun randomHwid(): String = UUID.randomUUID().toString()
    }
}

sealed interface Hwid {
    val value: String

    data class System(override val value: String) : Hwid
    data class Custom(override val value: String) : Hwid
}

interface HwidStore {
    fun read(): String?
    fun write(hwid: String?)
}

class DeviceIdentitySource(private val system: DeviceIdentity, private val store: HwidStore) {
    private val state = MutableStateFlow(resolve(store.read()))

    val hwid: StateFlow<Hwid> = state.asStateFlow()

    val systemHwid: String
        get() = system.hwid

    val current: DeviceIdentity
        get() = system.copy(hwid = state.value.value)

    fun replace(value: String): Boolean {
        val hwid = value.trim()
        if (hwid.isNotEmpty() && !DeviceIdentity.isValidHwid(hwid)) return false
        val custom = hwid.takeIf { it.isNotEmpty() && it != system.hwid }
        store.write(custom)
        state.value = resolve(custom)
        return true
    }

    private fun resolve(custom: String?): Hwid =
        custom?.takeIf { DeviceIdentity.isValidHwid(it) && it != system.hwid }?.let(Hwid::Custom) ?: Hwid.System(system.hwid)
}

enum class SubscriptionRefusal {
    DEVICE_LIMIT,
    HWID_REQUIRED;

    companion object {
        private const val MAX_DEVICES_REACHED = "x-hwid-max-devices-reached"
        private const val LIMIT = "x-hwid-limit"
        private const val NOT_SUPPORTED = "x-hwid-not-supported"

        fun of(code: Int, header: (String) -> String?): SubscriptionRefusal? {
            fun flag(name: String) = header(name).equals("true", ignoreCase = true)
            return when {
                flag(MAX_DEVICES_REACHED) || flag(LIMIT) -> DEVICE_LIMIT
                code !in 200..399 && flag(NOT_SUPPORTED) -> HWID_REQUIRED
                else -> null
            }
        }
    }
}

class SubscriptionRefusedException(val refusal: SubscriptionRefusal) : Exception("Subscription refused: $refusal")
