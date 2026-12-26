package com.marquee.app.ui

import android.Manifest
import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import com.marquee.app.app
import com.marquee.app.data.State
import kotlinx.coroutines.launch

enum class Tab(val label: String, val icon: ImageVector) {
    LIBRARY("Library", Icons.Default.VideoLibrary),
    FIND("Find", Icons.Default.Search),
    DOWNLOADS("Downloads", Icons.Default.Download),
    SETTINGS("Settings", Icons.Default.Settings),
}

class MainActivity : ComponentActivity() {
    private val askToNotify = registerForActivityResult(ActivityResultContracts.RequestPermission()) {}
    private var shared by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // The app is always dark, so the system's icons are always light.
        val bars = SystemBarStyle.dark(Color.TRANSPARENT)
        enableEdgeToEdge(bars, bars)
        if (savedInstanceState == null) {
            shared = intent.sharedText()
            if (Build.VERSION.SDK_INT >= 33) askToNotify.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent { MarqueeTheme { Surface { Main(shared) { shared = null } } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.sharedText()?.let { shared = it }
    }

    private fun Intent.sharedText() = if (action == Intent.ACTION_SEND) getStringExtra(Intent.EXTRA_TEXT) else null
}

@Composable
private fun Main(shared: String?, onSharedTaken: () -> Unit) {
    val app = LocalContext.current.app
    val library by app.store.library.collectAsState()
    var tab by rememberSaveable { mutableStateOf(Tab.LIBRARY) }
    var openTitle by rememberSaveable { mutableStateOf<Long?>(null) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var link by rememberSaveable { mutableStateOf("") }
    val messages = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val say: (String) -> Unit = { scope.launch { messages.showSnackbar(it) } }

    // A link shared from another app opens the same box as the add button, so nothing downloads by surprise.
    LaunchedEffect(shared) {
        if (shared != null) {
            link = shared
            adding = true
            onSharedTaken()
        }
    }
    BackHandler(tab != Tab.LIBRARY && openTitle == null) { tab = Tab.LIBRARY }

    val waiting = library.videos.count { it.state != State.READY }
    val select: (Tab) -> Unit = { tab = it; openTitle = null }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth > maxHeight
        Row(Modifier.fillMaxSize()) {
            if (wide) {
                NavigationRail(windowInsets = WindowInsets.safeDrawing) {
                    Tab.entries.forEach {
                        NavigationRailItem(tab == it, { select(it) }, { TabIcon(it, waiting) }, label = { Text(it.label) })
                    }
                }
            }
            Scaffold(
                modifier = Modifier.weight(1f),
                snackbarHost = { SnackbarHost(messages) },
                bottomBar = {
                    if (!wide) {
                        NavigationBar {
                            Tab.entries.forEach {
                                NavigationBarItem(tab == it, { select(it) }, { TabIcon(it, waiting) }, label = { Text(it.label) })
                            }
                        }
                    }
                },
                floatingActionButton = {
                    if (openTitle == null && (tab == Tab.LIBRARY || tab == Tab.DOWNLOADS)) {
                        FloatingActionButton({ adding = true }) { Icon(Icons.Default.Add, "Add a video") }
                    }
                },
            ) { padding ->
                Box(Modifier.padding(padding).fillMaxSize()) {
                    val title = openTitle?.let(library::title)
                    when {
                        title != null -> TitleScreen(title, library, say) { openTitle = null }
                        tab == Tab.LIBRARY -> LibraryScreen(library, onAdd = { adding = true }) { openTitle = it }
                        tab == Tab.FIND -> FindScreen(say, onSettings = { tab = Tab.SETTINGS })
                        tab == Tab.DOWNLOADS -> DownloadsScreen(library) { openTitle = it }
                        else -> SettingsScreen(say)
                    }
                }
            }
        }
    }

    if (adding) {
        AddDialog(link, { link = it }, say) {
            adding = false
            link = ""
        }
    }
}

@Composable
private fun TabIcon(tab: Tab, waiting: Int) {
    BadgedBox({ if (tab == Tab.DOWNLOADS && waiting > 0) Badge { Text("$waiting") } }) { Icon(tab.icon, null) }
}
