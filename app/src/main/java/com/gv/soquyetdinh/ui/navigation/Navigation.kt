package com.gv.soquyetdinh.ui.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.gv.soquyetdinh.ui.PersonDetailScreen
import com.gv.soquyetdinh.ui.PersonsScreen
import com.gv.soquyetdinh.ui.ReaderScreen

@Composable
fun AppNavigation(
    sharedUris: List<Uri> = emptyList(),
    onClearSharedUris: () -> Unit = {}
) {
    val navController = rememberNavController()

    LaunchedEffect(sharedUris) {
        if (sharedUris.isNotEmpty()) {
            navController.popBackStack("persons", inclusive = false)
        }
    }

    NavHost(navController = navController, startDestination = "persons") {
        composable("persons") {
            PersonsScreen(
                sharedUris = sharedUris,
                onClearSharedUris = onClearSharedUris,
                onOpenPerson = { id -> navController.navigate("person/$id") }
            )
        }
        composable(
            route = "person/{personId}",
            arguments = listOf(navArgument("personId") { type = NavType.LongType })
        ) {
            PersonDetailScreen(
                onBack = { navController.popBackStack() },
                onOpenReader = { id -> navController.navigate("reader/$id") },
                onOpenDoc = { personId, docId -> navController.navigate("reader/$personId?docId=$docId") }
            )
        }
        composable(
            route = "reader/{personId}?docId={docId}",
            arguments = listOf(
                navArgument("personId") { type = NavType.LongType },
                navArgument("docId") {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            )
        ) {
            ReaderScreen(
                onBack = { navController.popBackStack() }
            )
        }
    }
}
