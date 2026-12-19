package io.github.yulbax.erkin

import android.content.ContentResolver
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.View
import android.view.ViewTreeObserver
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.lifecycleScope
import io.github.yulbax.erkin.data.server.ServerRepository
import io.github.yulbax.erkin.ui.screens.MainScreen
import io.github.yulbax.erkin.ui.theme.ERKINTheme
import io.github.yulbax.erkin.ui.theme.rememberDarkTheme
import io.github.yulbax.erkin.ui.theme.rememberPalette
import io.github.yulbax.erkin.ui.viewmodel.IncomingServer
import io.github.yulbax.erkin.ui.viewmodel.IncomingServers
import io.github.yulbax.erkin.ui.viewmodel.StoredDataCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.asSource
import kotlinx.io.buffered
import kotlin.time.TimeSource
import org.koin.android.ext.android.inject

class MainActivity : AppCompatActivity() {
    private val incoming: IncomingServers by inject()
    private val servers: ServerRepository by inject()
    private val stored: StoredDataCache by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        holdFirstFrameUntilLoaded()
        enableEdgeToEdge()
        if (savedInstanceState == null) receive(intent)
        setContent {
            val dark = rememberDarkTheme() ?: return@setContent
            LaunchedEffect(dark) {
                val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
            }
            ERKINTheme(darkTheme = dark, palette = rememberPalette()) {
                MainScreen()
            }
        }
    }

    private fun holdFirstFrameUntilLoaded() {
        val since = TimeSource.Monotonic.markNow()
        val cache = stored
        val content = findViewById<View>(android.R.id.content)
        content.viewTreeObserver.addOnPreDrawListener(object : ViewTreeObserver.OnPreDrawListener {
            override fun onPreDraw(): Boolean {
                val ready = cache.waitedEnough(since)
                if (ready) content.viewTreeObserver.removeOnPreDrawListener(this)
                return ready
            }
        })
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receive(intent)
    }

    private fun receive(intent: Intent?) {
        val uri = intent?.takeIf { it.action == Intent.ACTION_VIEW }?.data ?: return
        if (uri.scheme !in FILE_SCHEMES) {
            incoming.offer(IncomingServer.Link(uri.toString()))
            return
        }
        lifecycleScope.launch {
            val opened = withContext(Dispatchers.IO) {
                servers.readConfigFile { contentResolver.openInputStream(uri)?.asSource()?.buffered() }?.let { IncomingServer.File(it, displayName(uri)) }
            }
            opened?.let(incoming::offer)
        }
    }

    private fun displayName(uri: Uri): String? =
        runCatching {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')

    private companion object {
        val FILE_SCHEMES = setOf(ContentResolver.SCHEME_CONTENT, ContentResolver.SCHEME_FILE)
    }
}
