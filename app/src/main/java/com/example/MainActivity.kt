package com.example

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.Science
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.service.AutoAdCloserService
import com.example.service.FloatingBubbleService
import com.example.ui.AdOverlayHost
import com.example.ui.DashboardScreen
import com.example.ui.FloatingControlBubbleOverlay
import com.example.ui.MainViewModel
import com.example.ui.RewardedScreen
import com.example.ui.RulesLogScreen
import com.example.ui.SandboxScreen
import com.example.ui.theme.ReklamKapaticiTheme

private enum class AppTab(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector
) {
    DASHBOARD("dashboard", R.string.nav_dashboard, Icons.Rounded.Dashboard, Icons.Outlined.Dashboard),
    SANDBOX("sandbox", R.string.nav_sandbox, Icons.Rounded.Science, Icons.Outlined.Science),
    REWARDED("rewarded", R.string.nav_rewarded, Icons.Rounded.CardGiftcard, Icons.Outlined.CardGiftcard),
    RULES("rules", R.string.nav_rules, Icons.Rounded.Tune, Icons.Outlined.Tune)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ReklamKapaticiTheme {
                ReklamKapaticiApp()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReklamKapaticiApp(
    viewModel: MainViewModel = viewModel()
) {
    val context = LocalContext.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var currentTab by rememberSaveable { mutableStateOf(AppTab.REWARDED) }
    val snackbarHostState = remember { SnackbarHostState() }

    val systemAccessibilityRunning by AutoAdCloserService.isRunning.collectAsStateWithLifecycle()
    val bubbleServiceRunning by FloatingBubbleService.isRunning.collectAsStateWithLifecycle()

    val systemAccessibilityActive = systemAccessibilityRunning || remember(currentTab) {
        isSystemAccessibilityEnabledForPackage(context)
    }
    val overlayPermissionGranted = remember(currentTab, bubbleServiceRunning) {
        Settings.canDrawOverlays(context)
    }

    LaunchedEffect(state.config.enabled) {
        AutoAdCloserService.setEngineEnabled(state.config.enabled)
    }

    LaunchedEffect(state.rewardedOnlyMode) {
        AutoAdCloserService.setRewardedOnlyMode(state.rewardedOnlyMode)
    }

    LaunchedEffect(state.statusBannerMessage) {
        val message = state.statusBannerMessage
        if (message != null) {
            snackbarHostState.showSnackbar(message)
            viewModel.consumeStatusBanner()
        }
    }

    val openAccessibilitySettings = {
        runCatching {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
        Unit
    }

    val toggleSystemBubble = {
        if (!Settings.canDrawOverlays(context)) {
            runCatching {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            }
        } else {
            val svcIntent = Intent(context, FloatingBubbleService::class.java)
            if (bubbleServiceRunning) {
                context.stopService(svcIntent)
            } else {
                context.startService(svcIntent)
            }
        }
        Unit
    }

    Box(modifier = Modifier.fillMaxSize()) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useRail = maxWidth >= 600.dp

            Scaffold(
                contentWindowInsets = WindowInsets.safeDrawing,
                topBar = {
                    CenterAlignedTopAppBar(
                        title = {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleLarge
                            )
                        },
                        colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                            containerColor = MaterialTheme.colorScheme.surface
                        )
                    )
                },
                snackbarHost = { SnackbarHost(snackbarHostState) },
                bottomBar = {
                    if (!useRail) {
                        NavigationBar {
                            AppTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    modifier = Modifier.testTag("nav_${tab.route}")
                                )
                            }
                        }
                    }
                }
            ) { innerPadding ->
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                ) {
                    if (useRail) {
                        NavigationRail(modifier = Modifier.fillMaxHeight()) {
                            AppTab.entries.forEach { tab ->
                                val selected = currentTab == tab
                                NavigationRailItem(
                                    selected = selected,
                                    onClick = { currentTab = tab },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = stringResource(tab.labelRes)
                                        )
                                    },
                                    label = { Text(stringResource(tab.labelRes)) },
                                    modifier = Modifier.testTag("rail_${tab.route}")
                                )
                            }
                        }
                    }

                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        val contentModifier = Modifier
                            .fillMaxSize()
                            .widthIn(max = 760.dp)

                        when (currentTab) {
                            AppTab.DASHBOARD -> DashboardScreen(
                                state = state,
                                systemAccessibilityActive = systemAccessibilityActive,
                                overlayPermissionGranted = overlayPermissionGranted,
                                bubbleServiceRunning = bubbleServiceRunning,
                                onToggleEngine = viewModel::toggleEngineEnabled,
                                onOpenAccessibilitySettings = openAccessibilitySettings,
                                onToggleSystemBubble = toggleSystemBubble,
                                onLaunchScenario = viewModel::launchScenario,
                                onBlacklistDecision = viewModel::blacklistDecision,
                                onNavigateToSandbox = { currentTab = AppTab.SANDBOX },
                                onNavigateToLogs = { currentTab = AppTab.RULES },
                                modifier = contentModifier
                            )

                            AppTab.SANDBOX -> SandboxScreen(
                                state = state,
                                onSelectScenario = viewModel::selectScenarioForInspector,
                                onLaunchScenario = viewModel::launchScenario,
                                onRunRedirectTest = viewModel::runRedirectRescueTest,
                                onSimulateUserExit = viewModel::simulateUserDeliberateExit,
                                onRunOcrFallbackTest = viewModel::runVisionOcrFallbackTest,
                                onRunAntiLoopTest = viewModel::runAntiLoopSpamTest,
                                onToggleTeachMode = viewModel::toggleTeachMode,
                                modifier = contentModifier
                            )

                            AppTab.REWARDED -> RewardedScreen(
                                snapshot = state.rewardedSnapshot,
                                rewardedOnlyMode = state.rewardedOnlyMode,
                                taughtButtons = state.taughtRewardButtons,
                                onToggleRewardedOnly = viewModel::setRewardedOnlyMode,
                                onToggleEnabled = viewModel::setRewardedEnabled,
                                onSelectMode = viewModel::setRewardedMode,
                                onToggleAskConfirm = viewModel::setRewardedAskConfirm,
                                onUpdateDailyLimit = viewModel::setRewardedDailyLimit,
                                onRunFullFlow = { viewModel.runRewardedFullFlow() },
                                onRunMediumScorePrompt = viewModel::runRewardedMediumScorePromptTest,
                                onRunPurchaseBlacklistTest = viewModel::runRewardedPurchaseBlacklistTest,
                                onRunBannerGuardTest = viewModel::runRewardedBannerGuardTest,
                                onRunNoRewardTest = viewModel::runRewardedNoRewardVerifyTest,
                                onTeachButton = viewModel::teachSampleRewardButton,
                                onRemoveTaught = viewModel::removeTaughtRewardButton,
                                onResetStats = viewModel::resetRewardedStats,
                                modifier = contentModifier
                            )

                            AppTab.RULES -> RulesLogScreen(
                                state = state,
                                onSelectProfile = viewModel::selectProfile,
                                onToggleAutoProfile = viewModel::toggleAutoProfile,
                                onToggleOcrFallback = viewModel::toggleOcrFallback,
                                onSetFilter = viewModel::setDecisionFilter,
                                onBlacklistDecision = viewModel::blacklistDecision,
                                onRemoveBlacklistRule = viewModel::removeBlacklistRule,
                                onClearMemory = viewModel::clearCloseMemory,
                                onAddMarker = viewModel::addMarker,
                                onRemoveMarker = viewModel::removeMarker,
                                onResetDefaults = viewModel::resetDefaults,
                                onClearLogs = viewModel::clearLogs,
                                modifier = contentModifier
                            )
                        }
                    }
                }
            }
        }

        // Uygulama içi sürüklenebilir, kenara yapışan akıllı kontrol baloncuğu
        FloatingControlBubbleOverlay(
            engineEnabled = state.config.enabled,
            teachModeActive = state.teachModeActive,
            rewardedEnabled = state.rewardedSnapshot.enabled,
            rewardedMode = state.rewardedSnapshot.mode,
            rewardedBubbleLabel = state.rewardedSnapshot.activeBubbleLabel,
            pendingRewardConfirm = state.rewardedSnapshot.pendingConfirmMatch,
            recentDecisions = state.smartDecisions,
            onSingleTapPauseResume = { viewModel.toggleEngineEnabled(!state.config.enabled) },
            onQuickPause15s = viewModel::quickPause15Seconds,
            onToggleTeachMode = viewModel::toggleTeachMode,
            onToggleRewardedEnabled = viewModel::setRewardedEnabled,
            onToggleRewardedMode = viewModel::toggleRewardedMode,
            onTeachRewardButton = viewModel::teachSampleRewardButton,
            onConfirmRewardClick = viewModel::confirmPendingRewardClick,
            onDismissRewardConfirm = viewModel::dismissPendingRewardConfirm
        )

        // Uygulama içi simüle reklam penceresi ve Öğretme Modu katmanı
        AdOverlayHost(
            overlayState = state.activeOverlay,
            teachModeActive = state.teachModeActive,
            onManualClose = viewModel::onOverlayManualClose
        )
    }
}

private fun isSystemAccessibilityEnabledForPackage(context: Context): Boolean {
    return runCatching {
        val enabledServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false
        val splitter = TextUtils.SimpleStringSplitter(':')
        splitter.setString(enabledServices)
        while (splitter.hasNext()) {
            val component = splitter.next()
            if (component.startsWith("${context.packageName}/", ignoreCase = true)) {
                return true
            }
        }
        false
    }.getOrDefault(false)
}
