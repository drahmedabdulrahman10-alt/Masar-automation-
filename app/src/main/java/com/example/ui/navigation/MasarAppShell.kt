package com.example.ui.navigation

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.ui.MasarViewModel
import com.example.ui.screens.FlowBuilderScreen
import com.example.ui.screens.FlowsScreen
import com.example.ui.screens.LogsScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.TemplatesScreen
import kotlinx.serialization.Serializable

@Serializable data object FlowsRoute
@Serializable data object TemplatesRoute
@Serializable data object LogsRoute
@Serializable data object SettingsRoute
@Serializable data class FlowBuilderRoute(val flowId: String? = null)

private data class MasarTab(
    val label: String,
    val route: Any,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val masarTabs = listOf(
    MasarTab("المهام", FlowsRoute, Icons.Rounded.Bolt, Icons.Outlined.Bolt, "tab_flows"),
    MasarTab("القوالب", TemplatesRoute, Icons.Rounded.AutoAwesome, Icons.Outlined.AutoAwesome, "tab_templates"),
    MasarTab("السجل", LogsRoute, Icons.Rounded.History, Icons.Outlined.History, "tab_logs"),
    MasarTab("الإعدادات", SettingsRoute, Icons.Rounded.Settings, Icons.Outlined.Settings, "tab_settings")
)

@Composable
fun MasarAppShell(viewModel: MasarViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    var logsFilterFlowId by remember { mutableStateOf<String?>(null) }
    var logsFilterFlowName by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        viewModel.snackbarMessages.collect { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val isTopLevel = currentDestination?.let { dest ->
        dest.hasRoute<FlowsRoute>() ||
            dest.hasRoute<TemplatesRoute>() ||
            dest.hasRoute<LogsRoute>() ||
            dest.hasRoute<SettingsRoute>()
    } ?: true

    val navigateToTab: (Any) -> Unit = remember(navController) {
        { route: Any ->
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 700.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (isTopLevel && !useNavigationRail) {
                    NavigationBar {
                        masarTabs.forEach { tab ->
                            val selected = currentDestination?.hasRoute(tab.route::class) == true
                            NavigationBarItem(
                                selected = selected,
                                onClick = {
                                    if (tab.route == LogsRoute) {
                                        logsFilterFlowId = null
                                        logsFilterFlowName = null
                                    }
                                    navigateToTab(tab.route)
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }
            },
            floatingActionButton = {
                if (currentDestination?.hasRoute<FlowsRoute>() == true) {
                    ExtendedFloatingActionButton(
                        onClick = { navController.navigate(FlowBuilderRoute(flowId = null)) },
                        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
                        text = { Text("مهمة جديدة") },
                        modifier = Modifier.testTag("create_flow_fab")
                    )
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (isTopLevel && useNavigationRail) {
                    NavigationRail {
                        masarTabs.forEach { tab ->
                            val selected = currentDestination?.hasRoute(tab.route::class) == true
                            NavigationRailItem(
                                selected = selected,
                                onClick = {
                                    if (tab.route == LogsRoute) {
                                        logsFilterFlowId = null
                                        logsFilterFlowName = null
                                    }
                                    navigateToTab(tab.route)
                                },
                                icon = {
                                    Icon(
                                        imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                        contentDescription = tab.label
                                    )
                                },
                                label = { Text(tab.label) },
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }
                }

                NavHost(
                    navController = navController,
                    startDestination = FlowsRoute,
                    modifier = Modifier.weight(1f)
                ) {
                    composable<FlowsRoute> {
                        val onEditFlow = remember(navController) {
                            { id: String -> navController.navigate(FlowBuilderRoute(flowId = id)) }
                        }
                        val onViewFlowLogs = remember(navController, navigateToTab) {
                            { flow: com.example.domain.model.AutomationFlow ->
                                logsFilterFlowId = flow.id
                                logsFilterFlowName = flow.name
                                navigateToTab(LogsRoute)
                            }
                        }
                        val onOpenTemplates = remember(navigateToTab) { { navigateToTab(TemplatesRoute) } }
                        val onOpenSettings = remember(navigateToTab) { { navigateToTab(SettingsRoute) } }
                        FlowsScreen(
                            state = state,
                            onToggleEngine = viewModel::setEngineEnabled,
                            onToggleFlowEnabled = viewModel::toggleFlowEnabled,
                            onToggleFavorite = viewModel::toggleFlowFavorite,
                            onTestRunFlow = viewModel::testRunFlow,
                            onEditFlow = onEditFlow,
                            onDuplicateFlow = viewModel::duplicateFlow,
                            onShareFlow = viewModel::shareFlow,
                            onViewFlowLogs = onViewFlowLogs,
                            onDeleteFlow = viewModel::deleteFlow,
                            onOpenTemplates = onOpenTemplates,
                            onOpenSettings = onOpenSettings
                        )
                    }

                    composable<TemplatesRoute> {
                        TemplatesScreen(
                            onAddTemplate = { template ->
                                viewModel.addTemplateToMyFlows(template)
                                navigateToTab(FlowsRoute)
                            }
                        )
                    }

                    composable<LogsRoute> {
                        val onClearFlowFilter = remember {
                            {
                                logsFilterFlowId = null
                                logsFilterFlowName = null
                            }
                        }
                        LogsScreen(
                            logs = state.logs,
                            onClearLogs = viewModel::clearAllLogs,
                            filterFlowId = logsFilterFlowId,
                            filterFlowName = logsFilterFlowName,
                            onClearFlowFilter = onClearFlowFilter
                        )
                    }

                    composable<SettingsRoute> {
                        SettingsScreen(
                            state = state,
                            onRefreshPermissions = viewModel::refreshPermissionsHealth,
                            onRequestShizukuPermission = viewModel::requestShizukuPermission,
                            onTestShizuku = viewModel::testShizukuConnection,
                            onThemeModeChange = viewModel::setThemeMode,
                            onDynamicColorChange = viewModel::setUseDynamicColor,
                            onSelectQuickTileFlow = viewModel::setQuickTileFlowId,
                            onSaveVariable = viewModel::saveVariable,
                            onDeleteVariable = viewModel::deleteVariable,
                            onExportBackup = viewModel::exportBackup,
                            onImportBackup = viewModel::importBackup,
                            onImportFromClipboard = viewModel::importBackupFromClipboard
                        )
                    }

                    composable<FlowBuilderRoute> { entry ->
                        val args = entry.toRoute<FlowBuilderRoute>()
                        val existing = remember(args.flowId, state.flows) {
                            args.flowId?.let { id -> state.flows.firstOrNull { it.id == id } }
                        }
                        FlowBuilderScreen(
                            existingFlow = existing,
                            onBack = { navController.popBackStack() },
                            onSave = viewModel::saveFlow,
                            runningFlowIds = state.runningFlowIds,
                            onTestRunDraft = viewModel::testRunFlow
                        )
                    }
                }
            }
        }
    }
}
