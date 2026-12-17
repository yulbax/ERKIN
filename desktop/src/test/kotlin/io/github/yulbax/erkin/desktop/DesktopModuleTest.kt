package io.github.yulbax.erkin.desktop

import io.github.yulbax.erkin.ui.di.uiModule
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.koin.core.annotation.KoinInternalApi
import org.koin.dsl.koinApplication

class DesktopModuleTest {
    @OptIn(KoinInternalApi::class)
    @Test
    fun everyPartOfTheAppCanBeCreated() {
        val koin = koinApplication { modules(desktopModule, uiModule) }.koin
        val definitions = koin.instanceRegistry.instances.values.map { it.beanDefinition }.distinct()

        val failures = definitions.mapNotNull { definition ->
            runCatching { koin.get<Any>(definition.primaryType, definition.qualifier) }.exceptionOrNull()
                ?.let { "${definition.primaryType.simpleName}: ${generateSequence(it) { cause -> cause.cause }.last().message}" }
        }

        assertTrue(definitions.size > 50)
        assertEquals(emptyList<String>(), failures)
    }
}
