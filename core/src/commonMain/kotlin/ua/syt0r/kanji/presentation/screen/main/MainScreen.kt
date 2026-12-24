package ua.syt0r.kanji.presentation.screen.main

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.collectLatest
import ua.syt0r.kanji.core.user_data.database.DatabaseMigrationState
import ua.syt0r.kanji.presentation.dialog.VersionChangeDialog
import ua.syt0r.kanji.presentation.getMultiplatformViewModel
import ua.syt0r.kanji.presentation.screen.main.features.MigrationDialog

@Composable
fun MainScreen() {

    val viewModel = getMultiplatformViewModel<MainContract.ViewModel>()
    val navigationState = rememberMainNavigationState()
    val migrationState = viewModel.migrationState.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    Scaffold(
        snackbarHost = {
            SnackbarHost(
                hostState = snackbarHostState,
                snackbar = { NotificationSnackbar(it) }
            )
        }
    ) {
        MainNavigation(navigationState)
    }

    val currentMigrationState = migrationState.value
    if (currentMigrationState is DatabaseMigrationState.Running) {
        MigrationDialog(
            currentState = currentMigrationState
        )
        return
    }

    if (viewModel.showVersionChangeDialog.value) {
        VersionChangeDialog { viewModel.showVersionChangeDialog.value = false }
        return
    }

    HandleSnackbarNotificationsLaunchedEffect(
        notifications = viewModel.notifications,
        snackbarHostState = snackbarHostState,
        navigationState = navigationState
    )

}

@Composable
private fun HandleSnackbarNotificationsLaunchedEffect(
    notifications: SharedFlow<MainSnackbarNotification>,
    snackbarHostState: SnackbarHostState,
    navigationState: MainNavigationState
) {
    LaunchedEffect(Unit) {
        notifications.collectLatest { notification ->
            val result = snackbarHostState.showSnackbar(notification)
            if (result == SnackbarResult.ActionPerformed) {
                val destination = notification.handleAction()
                if (destination != null) {
                    navigationState.navigate(destination)
                }
            }
        }
    }
}

@Composable
private fun NotificationSnackbar(snackbarData: SnackbarData) {
    val notification = snackbarData.visuals as MainSnackbarNotification
    when {
        notification.isError -> {
            Snackbar(
                snackbarData = snackbarData,
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
                actionColor = MaterialTheme.colorScheme.onErrorContainer,
                actionContentColor = MaterialTheme.colorScheme.onErrorContainer,
                dismissActionContentColor = MaterialTheme.colorScheme.onErrorContainer
            )
        }

        else -> {
            Snackbar(
                snackbarData = snackbarData,
                containerColor = MaterialTheme.colorScheme.surfaceDim,
                contentColor = MaterialTheme.colorScheme.onSurface,
                actionColor = MaterialTheme.colorScheme.primary,
                actionContentColor = MaterialTheme.colorScheme.primary,
                dismissActionContentColor = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
