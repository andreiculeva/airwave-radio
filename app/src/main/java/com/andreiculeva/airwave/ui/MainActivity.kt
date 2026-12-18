package com.andreiculeva.airwave.ui

import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.clickable
import com.andreiculeva.airwave.R
import androidx.compose.ui.res.stringResource
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.core.content.ContextCompat
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.andreiculeva.airwave.AirwaveApp
import com.andreiculeva.airwave.ui.components.MiniPlayer
import com.andreiculeva.airwave.ui.components.playerState
import com.andreiculeva.airwave.ui.screens.DirectoryScreen
import com.andreiculeva.airwave.ui.screens.ExploreScreen
import com.andreiculeva.airwave.ui.screens.HomeScreen
import com.andreiculeva.airwave.ui.screens.PlayerScreen
import com.andreiculeva.airwave.ui.screens.SearchScreen
import com.andreiculeva.airwave.ui.screens.SettingsScreen
import com.andreiculeva.airwave.ui.screens.StationListScreen
import com.andreiculeva.airwave.ui.theme.AirwaveTheme

class MainActivity : AppCompatActivity() {

    private val requestNotifications =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val graph = AirwaveApp.graph
        graph.player.connect()

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (savedInstanceState == null) {
            if (!handleIntent(intent) && graph.settings.resumeOnLaunch.value) graph.player.resumeLastIfIdle()
        }

        // fill in logos for stations added by link or imported from a playlist
        lifecycleScope.launch { runCatching { com.andreiculeva.airwave.data.Importer.fillMissingLogos() } }

        setContent {
            val theme by graph.settings.theme.collectAsState()
            val dynamic by graph.settings.dynamicColor.collectAsState()
            AirwaveTheme(theme, dynamic) { AirwaveRoot() }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** Opening a stream/playlist link with Airwave adds it as a station and plays it. */
    private fun handleIntent(intent: Intent?): Boolean {
        if (intent?.action != Intent.ACTION_VIEW) return false
        val url = intent.dataString ?: return false
        if (!url.startsWith("http", ignoreCase = true)) return false
        val name = intent.data?.lastPathSegment?.substringBeforeLast('.') ?: url
        val lib = AirwaveApp.graph.library
        val station = lib.favorites.value.firstOrNull { it.streamUrl == url } ?: lib.addCustomStation(name, url)
        AirwaveApp.graph.player.play(station)
        return true
    }
}

private data class Tab(val route: String, val label: Int, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", R.string.home, Icons.Rounded.Home),
    Tab("explore", R.string.search, Icons.Rounded.Search),
)

private fun enc(s: String): String = android.net.Uri.encode(s)

@Composable
fun AirwaveRoot() {
    val nav = rememberNavController()
    val player = playerState()
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    val backStack by nav.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    val openList: (String, String, String) -> Unit = { kind, value, title ->
        nav.navigate("list/$kind?value=${enc(value)}&title=${enc(title)}")
    }
    val openDirectory: (String) -> Unit = { type -> nav.navigate("directory/$type") }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            bottomBar = {
                Column {
                    MiniPlayer(player, onOpen = { showPlayer = true }, onToggle = { AirwaveApp.graph.player.togglePlay() })
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                        tabs.forEach { tab ->
                            val selected = backStack?.destination?.hierarchy?.any { it.route == tab.route } == true ||
                                (tab.route == "home" && currentRoute == null)
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    nav.navigate(tab.route) {
                                        popUpTo(nav.graph.findStartDestination().id) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                },
                                icon = { Icon(tab.icon, null) },
                                label = { Text(stringResource(tab.label)) },
                            )
                        }
                    }
                }
            },
        ) { padding ->
            NavHost(nav, startDestination = "home", modifier = Modifier.fillMaxSize()) {
                composable("home") {
                    HomeScreen(padding, onOpenSettings = { nav.navigate("settings") }, onOpenList = openList)
                }
                // Explore and search in one page: search bar on top, explore below
                composable("explore") { SearchScreen(padding, openList, openDirectory) }
                composable("settings") { SettingsScreen(padding) { nav.popBackStack() } }
                composable("directory/{type}") { entry ->
                    DirectoryScreen(entry.arguments?.getString("type") ?: "genres", padding, { nav.popBackStack() }, openList)
                }
                composable(
                    "list/{kind}?value={value}&title={title}",
                    arguments = listOf(
                        navArgument("kind") { type = NavType.StringType },
                        navArgument("value") { type = NavType.StringType; defaultValue = "" },
                        navArgument("title") { type = NavType.StringType; defaultValue = "" },
                    ),
                ) { entry ->
                    val args = entry.arguments
                    StationListScreen(
                        kind = args?.getString("kind") ?: "top",
                        value = args?.getString("value") ?: "",
                        title = args?.getString("title") ?: "",
                        contentPadding = padding,
                        onBack = { nav.popBackStack() },
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = showPlayer && player.station != null,
            enter = slideInVertically(tween(320)) { it } + fadeIn(),
            exit = slideOutVertically(tween(280)) { it } + fadeOut(),
        ) {
            // The player covers the whole screen: it must catch every touch, so nothing behind it
            // (like the Home tab) gets tapped by accident. Swipe down to close it.
            var dragY by remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { translationY = dragY.coerceAtLeast(0f) }
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                    ) { }
                    .draggable(
                        orientation = androidx.compose.foundation.gestures.Orientation.Vertical,
                        state = androidx.compose.foundation.gestures.rememberDraggableState { delta -> dragY = (dragY + delta).coerceAtLeast(0f) },
                        onDragStopped = { velocity ->
                            if (dragY > 250f || velocity > 1500f) showPlayer = false
                            dragY = 0f
                        },
                    ),
            ) {
                PlayerScreen(onClose = { showPlayer = false })
            }
        }
    }
    BackHandler(enabled = showPlayer) { showPlayer = false }

    // station options (long-press on any station, or the menu in the player)
    val menuStation by com.andreiculeva.airwave.ui.screens.StationMenu.target.collectAsState()
    menuStation?.let { com.andreiculeva.airwave.ui.screens.StationOptionsSheet(it) { com.andreiculeva.airwave.ui.screens.StationMenu.close() } }
}

private val androidx.navigation.NavDestination.hierarchy: Sequence<androidx.navigation.NavDestination>
    get() = generateSequence(this) { it.parent }
