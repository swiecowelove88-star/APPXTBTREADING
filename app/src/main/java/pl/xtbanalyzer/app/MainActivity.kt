package pl.xtbanalyzer.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ShowChart
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import pl.xtbanalyzer.app.ui.MainViewModel
import pl.xtbanalyzer.app.ui.components.BorysekMascot
import pl.xtbanalyzer.app.ui.components.BorysekState
import pl.xtbanalyzer.app.ui.components.EmailComposerSheet
import pl.xtbanalyzer.app.ui.components.FullDisclaimerDialog
import pl.xtbanalyzer.app.ui.screens.AlertsScreen
import pl.xtbanalyzer.app.ui.screens.MarketScreen
import pl.xtbanalyzer.app.ui.screens.MegaSuiteScreen
import pl.xtbanalyzer.app.ui.screens.NewsScreen
import pl.xtbanalyzer.app.ui.screens.SettingsScreen
import pl.xtbanalyzer.app.ui.theme.XtbAnalyzerTheme
import pl.xtbanalyzer.app.ui.theme.XtbColors

enum class AppTab(val label: String, val icon: ImageVector) {
    MARKET("Rynek", Icons.Rounded.ShowChart),
    NEWS("Media", Icons.Rounded.Newspaper),
    SUITE("Suite", Icons.Rounded.AutoGraph),
    ALERTS("Alerty", Icons.Rounded.Notifications),
    SETTINGS("Ustawienia", Icons.Rounded.Settings)
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            XtbAnalyzerTheme {
                XtbAnalyzerRoot()
            }
        }
    }
}

@Composable
private fun XtbAnalyzerRoot(vm: MainViewModel = viewModel()) {
    val uiState by vm.uiState.collectAsStateWithLifecycle()
    var currentTab by remember { mutableStateOf(AppTab.MARKET) }
    var showDisclaimer by remember { mutableStateOf(false) }
    var emailSheetSymbols by remember { mutableStateOf<List<String>?>(null) }
    var showEmailSheet by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val appContext = LocalContext.current.applicationContext
    val borysek = remember {
        BorysekState(appContext.getSharedPreferences("borysek_prefs", Context.MODE_PRIVATE))
    }

    LaunchedEffect(uiState.userBannerMessage) {
        val msg = uiState.userBannerMessage
        if (!msg.isNullOrBlank()) {
            snackbarHostState.showSnackbar(msg)
            vm.dismissBanner()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    Scaffold(
        containerColor = XtbColors.Background,
        snackbarHost = {
            SnackbarHost(hostState = snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = XtbColors.SurfaceElevated,
                    contentColor = XtbColors.TextPrimary,
                    shape = RoundedCornerShape(12.dp)
                )
            }
        },
        bottomBar = {
            Column {
                HorizontalDivider(thickness = 1.dp, color = XtbColors.Border)
                NavigationBar(
                    containerColor = XtbColors.Surface,
                    tonalElevation = 0.dp
                ) {
                    AppTab.entries.forEach { tab ->
                        val selected = tab == currentTab
                        NavigationBarItem(
                            selected = selected,
                            onClick = { currentTab = tab },
                            icon = { Icon(tab.icon, contentDescription = tab.label) },
                            label = { Text(tab.label) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = XtbColors.RedBright,
                                selectedTextColor = XtbColors.TextPrimary,
                                indicatorColor = XtbColors.RedDarkContainer,
                                unselectedIconColor = XtbColors.TextMuted,
                                unselectedTextColor = XtbColors.TextMuted
                            )
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(XtbColors.Background)
                .padding(innerPadding)
        ) {
            AnimatedContent(
                targetState = currentTab,
                transitionSpec = {
                    (fadeIn(tween(190, easing = FastOutSlowInEasing)) +
                        slideInVertically(tween(190, easing = FastOutSlowInEasing)) { it / 28 })
                        .togetherWith(fadeOut(tween(130, easing = FastOutSlowInEasing)))
                },
                label = "tabTransition"
            ) { tab ->
                when (tab) {
                    AppTab.MARKET -> MarketScreen(
                        uiState = uiState,
                        onRefresh = vm::refreshAll,
                        onCategorySelected = vm::setCategory,
                        onSearchChanged = vm::setSearchQuery,
                        onToggleWatched = vm::toggleWatched,
                        onAnalyzeAi = vm::analyzeWithActiveAi,
                        onLoadChart = { symbol, interval -> vm.loadChart(symbol, interval, force = true) },
                        onOpenEmailReport = { symbols ->
                            emailSheetSymbols = symbols
                            showEmailSheet = true
                        },
                        onOpenDisclaimer = { showDisclaimer = true }
                    )

                    AppTab.NEWS -> NewsScreen(
                        uiState = uiState,
                        onRefresh = vm::refreshNews,
                        onSearchQueryChanged = vm::setNewsSearchQuery,
                        onSentimentFilterChanged = vm::setSentimentFilter,
                        onSendEmailDigest = { symbols ->
                            emailSheetSymbols = symbols
                            showEmailSheet = true
                        }
                    )

                    AppTab.SUITE -> MegaSuiteScreen(uiState)

                    AppTab.ALERTS -> AlertsScreen(
                        uiState = uiState,
                        onUpdatePreferences = vm::updateAlertPreferences,
                        onToggleWatched = vm::toggleWatched,
                        onSendTestNotification = vm::sendTestNotification
                    )

                    AppTab.SETTINGS -> SettingsScreen(
                        uiState = uiState,
                        onSaveAiProvider = vm::saveAiProvider,
                        onTestAiProvider = vm::testAiProvider,
                        onFetchAiModels = vm::fetchModelsForProvider,
                        onClearProviderKey = vm::clearProviderKey,
                        onClearTestMessage = vm::clearProviderTestMessage,
                        onSaveMarketData = vm::saveMarketDataSettings,
                        onSaveEmailSettings = vm::saveEmailSettings,
                        onOpenDisclaimer = { showDisclaimer = true },
                        borysekRoamEnabled = borysek.roamEnabled,
                        onBorysekRoamChanged = { borysek.setRoam(it) },
                        onBorysekWalkNow = { borysek.requestWalkNow() },
                        onBorysekReset = { borysek.requestReset() }
                    )
                }
            }
        }
    }

    BorysekMascot(
        state = borysek,
        symbols = uiState.instruments.map { it.symbol }.ifEmpty { listOf("NVDA", "XTB.PL", "EURUSD", "CDR.PL", "BTC") }
    )
    }

    if (showEmailSheet) {
        val defaultSubject = if (emailSheetSymbols.isNullOrEmpty()) {
            "Raport rynkowy XTB Analizator"
        } else {
            "Analiza AI: ${emailSheetSymbols!!.joinToString(", ")}"
        }
        EmailComposerSheet(
            initialRecipient = uiState.emailSettings.defaultRecipient,
            initialSubject = defaultSubject,
            emailSettings = uiState.emailSettings,
            isSending = uiState.isSendingEmail,
            previewProvider = { recs, risk, news ->
                vm.buildEmailPreview(emailSheetSymbols, recs, risk, news)
            },
            onDismiss = { showEmailSheet = false },
            onSend = { recipient, subject, recs, risk, news ->
                vm.sendEmailReport(recipient, subject, emailSheetSymbols, recs, risk, news) {
                    showEmailSheet = false
                }
            }
        )
    }

    if (showDisclaimer) {
        FullDisclaimerDialog(onDismiss = { showDisclaimer = false })
    }
}
