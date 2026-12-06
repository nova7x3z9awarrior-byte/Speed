package com.example.musicspeed.feature

import androidx.activity.compose.BackHandler
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.musicspeed.feature.library.LibraryScreen
import com.example.musicspeed.feature.player.PlayerScreen
import kotlinx.serialization.Serializable

@Serializable object RouteLibrary
@Serializable object RoutePlayer

@Composable
fun MusicSpeedAppShell(
    viewModel: MainViewModel
) {
    val navController = rememberNavController()
    val statusMsg by viewModel.statusMessage.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(statusMsg) {
        statusMsg?.let { msg ->
            snackbarHostState.showSnackbar(msg, duration = SnackbarDuration.Short)
            viewModel.clearStatusMessage()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
            navController = navController,
            startDestination = RouteLibrary,
            modifier = Modifier.fillMaxSize()
        ) {
            composable<RouteLibrary> {
                LibraryScreen(
                    viewModel = viewModel,
                    onOpenPlayer = {
                        navController.navigate(RoutePlayer) {
                            launchSingleTop = true
                        }
                    }
                )
            }

            composable<RoutePlayer>(
                enterTransition = { slideInVertically { it } },
                exitTransition = { slideOutVertically { it } },
                popEnterTransition = { slideInVertically { it } },
                popExitTransition = { slideOutVertically { it } }
            ) {
                BackHandler {
                    if (!navController.popBackStack()) {
                        navController.navigate(RouteLibrary) { launchSingleTop = true }
                    }
                }
                PlayerScreen(
                    viewModel = viewModel,
                    onMinimizeToLibrary = {
                        if (!navController.popBackStack()) {
                            navController.navigate(RouteLibrary) { launchSingleTop = true }
                        }
                    }
                )
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter)
        )
    }
}
