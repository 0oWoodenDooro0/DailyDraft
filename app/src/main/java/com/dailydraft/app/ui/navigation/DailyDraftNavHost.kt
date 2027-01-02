package com.dailydraft.app.ui.navigation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Today
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.dailydraft.app.ui.history.HistoryDetailRoute
import com.dailydraft.app.ui.history.HistoryRoute
import com.dailydraft.app.ui.settings.SettingsRoute
import com.dailydraft.app.ui.today.TodayRoute
import com.dailydraft.app.ui.vocab.VocabRoute

private data class TopLevelDestination(
    val route: Route,
    val label: String,
    val icon: ImageVector,
)

private val TopLevelDestinations =
    listOf(
        TopLevelDestination(Route.Today, "Today", Icons.Outlined.Today),
        TopLevelDestination(Route.Vocab, "Vocab", Icons.AutoMirrored.Outlined.MenuBook),
        TopLevelDestination(Route.History, "History", Icons.Outlined.History),
        TopLevelDestination(Route.Settings, "Settings", Icons.Outlined.Settings),
    )

@Composable
fun DailyDraftNavHost(modifier: Modifier = Modifier) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val showBottomBar =
        TopLevelDestinations.any { destination ->
            currentDestination?.hasRoute(destination.route::class) == true
        }

    Scaffold(
        modifier = modifier,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                DailyDraftBottomBar(
                    currentDestination = currentDestination,
                    onSelectDestination = { destination ->
                        navController.navigateToTopLevel(destination.route)
                    },
                )
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Route.Today,
            modifier =
                Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .consumeWindowInsets(innerPadding),
        ) {
            dailyDraftNavGraph(navController = navController)
        }
    }
}

private fun NavHostController.navigateToTopLevel(destination: Route) {
    navigate(destination) {
        popUpTo(graph.findStartDestination().id) {
            saveState = true
        }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun DailyDraftBottomBar(
    currentDestination: NavDestination?,
    onSelectDestination: (TopLevelDestination) -> Unit,
) {
    NavigationBar {
        TopLevelDestinations.forEach { destination ->
            val selected = currentDestination?.hasRoute(destination.route::class) == true
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectDestination(destination) },
                icon = { Icon(imageVector = destination.icon, contentDescription = destination.label) },
                label = { Text(text = destination.label) },
            )
        }
    }
}

private fun NavGraphBuilder.dailyDraftNavGraph(navController: NavHostController) {
    composable<Route.Today> {
        TodayRoute(
            onOpenSettings = { navController.navigateToTopLevel(Route.Settings) },
        )
    }
    composable<Route.Vocab> {
        VocabRoute(
            onOpenQuizDetail = { dateKey ->
                navController.navigate(Route.HistoryDetail(dateKey = dateKey))
            },
        )
    }
    composable<Route.History> {
        HistoryRoute(
            onOpenQuizDetail = { dateKey ->
                navController.navigate(Route.HistoryDetail(dateKey = dateKey))
            },
        )
    }
    composable<Route.HistoryDetail> { entry ->
        val route = entry.toRoute<Route.HistoryDetail>()
        HistoryDetailRoute(
            dateKey = route.dateKey,
            onBack = { navController.popBackStack() },
        )
    }
    composable<Route.Settings> {
        SettingsRoute()
    }
}
