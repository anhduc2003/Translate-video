package com.translatevideo.app.ui

import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.translatevideo.app.TranslateVideoApp
import com.translatevideo.app.service.ProcessingService
import com.translatevideo.app.ui.home.HomeScreen
import com.translatevideo.app.ui.job.JobScreen
import com.translatevideo.app.ui.library.LibraryScreen
import com.translatevideo.app.ui.settings.SettingsScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.withContext

private data class BottomDestination(
    val route: String,
    val label: String,
    val icon: ImageVector,
)

private val bottomDestinations = listOf(
    BottomDestination("home", "Tạo mới", Icons.Rounded.Home),
    BottomDestination("library", "Lịch sử", Icons.Rounded.History),
    BottomDestination("settings", "Cài đặt", Icons.Rounded.Settings),
)

@Composable
fun AppRoot(
    shareRequests: SharedFlow<Uri>,
    openJobRequests: SharedFlow<String>,
) {
    val navController = rememberNavController()
    val context = LocalContext.current
    val container = (context.applicationContext as TranslateVideoApp).container
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = currentRoute == "home" || currentRoute == "library" || currentRoute == "settings"

    fun navigateTopLevel(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(Unit) {
        openJobRequests.collect { jobId ->
            navController.navigate("job/$jobId") { launchSingleTop = true }
        }
    }

    LaunchedEffect(Unit) {
        shareRequests.collect { uri ->
            runCatching {
                val title = container.jobRepository.displayName(uri) ?: "Video"
                val id = withContext(Dispatchers.IO) {
                    container.jobRepository.createJob(uri, title, copyInput = true)
                }
                id to title
            }.onSuccess { (id, title) ->
                ProcessingService.start(context, id, title)
                navController.navigate("job/$id") { launchSingleTop = true }
            }.onFailure { error ->
                Toast.makeText(
                    context,
                    error.message ?: "Không thể mở video được chia sẻ.",
                    Toast.LENGTH_LONG,
                ).show()
            }
        }
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                ViDubBottomBar(
                    currentRoute = currentRoute,
                    onNavigate = ::navigateTopLevel,
                )
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = "home",
            modifier = Modifier.padding(padding),
        ) {
            composable("home") {
                HomeScreen(
                    onOpenJob = { jobId -> navController.navigate("job/$jobId") },
                    onOpenLibrary = { navigateTopLevel("library") },
                )
            }
            composable("library") {
                LibraryScreen(
                    onOpenJob = { jobId -> navController.navigate("job/$jobId") },
                    onGoHome = { navigateTopLevel("home") },
                )
            }
            composable("settings") {
                SettingsScreen()
            }
            composable(
                route = "job/{jobId}",
                arguments = listOf(navArgument("jobId") { type = NavType.StringType }),
            ) { entry ->
                val jobId = entry.arguments?.getString("jobId").orEmpty()
                JobScreen(
                    jobId = jobId,
                    onBack = { navController.popBackStack() },
                    onDeleted = { navController.popBackStack() },
                )
            }
        }
    }
}

@Composable
private fun ViDubBottomBar(
    currentRoute: String?,
    onNavigate: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    NavigationBar(
        containerColor = colors.surface,
        tonalElevation = 0.dp,
    ) {
        bottomDestinations.forEach { destination ->
            NavigationBarItem(
                selected = currentRoute == destination.route,
                onClick = { onNavigate(destination.route) },
                icon = { Icon(destination.icon, contentDescription = destination.label) },
                label = { Text(destination.label) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = colors.primary,
                    selectedTextColor = colors.primary,
                    indicatorColor = colors.primaryContainer,
                    unselectedIconColor = colors.onSurfaceVariant,
                    unselectedTextColor = colors.onSurfaceVariant,
                ),
            )
        }
    }
}
