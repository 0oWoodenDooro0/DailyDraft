package com.dailydraft.app.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Book
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.Settings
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
import com.dailydraft.app.domain.model.ReviewDepth
import com.dailydraft.app.ui.editor.EditorRoute
import com.dailydraft.app.ui.insights.InsightsRoute
import com.dailydraft.app.ui.journal.JournalRoute
import com.dailydraft.app.ui.review.ReviewRoute
import com.dailydraft.app.ui.settings.SettingsRoute
import com.dailydraft.app.ui.vocab.VocabRoute

private data class TopLevelDestination(
    val route: Route,
    val label: String,
    val icon: ImageVector,
)

private val TopLevelDestinations =
    listOf(
        TopLevelDestination(Route.Journal, "Journal", Icons.Outlined.EditNote),
        TopLevelDestination(Route.Vocab, "Vocab", Icons.Outlined.Book),
        TopLevelDestination(Route.Insights, "Insights", Icons.Outlined.Insights),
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
        bottomBar = {
            if (showBottomBar) {
                DailyDraftBottomBar(
                    currentDestination = currentDestination,
                    onSelectDestination = { destination ->
                        navController.navigate(destination.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    },
                )
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Route.Journal,
            modifier = Modifier.padding(innerPadding),
        ) {
            dailyDraftNavGraph(navController = navController)
        }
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
    composable<Route.Journal> {
        JournalRoute(
            onOpenEditor = { entryId -> navController.navigate(Route.Editor(entryId = entryId)) },
            onOpenReview = { entryId -> navController.navigate(Route.Review(entryId = entryId)) },
        )
    }
    composable<Route.Vocab> {
        VocabRoute(
            onOpenSourceEntry = { entryId ->
                navController.navigate(Route.Editor(entryId = entryId))
            },
        )
    }
    composable<Route.Insights> {
        InsightsRoute()
    }
    composable<Route.Settings> {
        SettingsRoute()
    }
    composable<Route.Editor> { entry ->
        val route = entry.toRoute<Route.Editor>()
        EditorRoute(
            entryId = route.entryId,
            onBack = { navController.popBackStack() },
            onRequestReview = { entryId, depth ->
                navController.navigate(
                    Route.Review(
                        entryId = entryId,
                        reviewId = null,
                        requestedDepth = depth.name,
                    ),
                )
            },
            onViewReviews = { entryId ->
                navController.navigate(Route.Review(entryId = entryId))
            },
        )
    }
    composable<Route.Review> { entry ->
        val route = entry.toRoute<Route.Review>()
        val parsedDepth = ReviewDepth.entries.firstOrNull { it.name == route.requestedDepth }
        ReviewRoute(
            entryId = route.entryId,
            reviewId = route.reviewId,
            requestedDepth = parsedDepth,
            onBack = { navController.popBackStack() },
        )
    }
}
