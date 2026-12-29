package pl.xtbanalyzer.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.ui.Alignment
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import pl.xtbanalyzer.app.ui.MainViewModel
import pl.xtbanalyzer.app.ui.MainUiState
import pl.xtbanalyzer.app.ui.BorysekChatMessage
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
    var showBorysekChat by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }
    val appContext = LocalContext.current.applicationContext
    val borysek = remember {
        BorysekState(appContext.getSharedPreferences("borysek_prefs", Context.MODE_PRIVATE))
    }
    val focusedInstrument = uiState.instruments.firstOrNull { it.isWatched } ?: uiState.instruments.firstOrNull()
    val borysekContext = when (currentTab) {
        AppTab.MARKET -> buildString {
            append("Rynek. Filtr: ${uiState.selectedCategory.label}. ")
            if (focusedInstrument != null) append("Instrument ${focusedInstrument.xtbSymbol}, ${focusedInstrument.name}; kurs ${if (focusedInstrument.lastPrice > 0) "${focusedInstrument.lastPrice} ${focusedInstrument.currency}" else "brak bieżącego kursu"}; zmiana ${focusedInstrument.changePercent}%; źródło ${focusedInstrument.sourceBadge.label}. ")
            append("Na karcie instrumentu użytkownik widzi wykres, wskaźniki, ryzyka oraz jasną decyzję AI: TAK/NIE inwestować, ile PLN, dlaczego, po co, co i jak zrobić. Dostępna jest też Heatmapa rynku, auto-odświeżanie 60s, trafność AI i dodawanie własnego tickera.")
        }
        AppTab.NEWS -> "Media. Wyszukiwana fraza: ${uiState.newsSearchQuery.ifBlank { "wiadomości rynkowe" }}. Źródła: ${uiState.newsSourcesStatus}."
        AppTab.SUITE -> "Narzędzia XTB. Można wybrać wykres, skaner, backtest, obligacje, portfel lub kalkulator. Backtest sprawdza historyczne świece i porównuje strategię z kupnem i trzymaniem."
        AppTab.ALERTS -> "Alerty rynkowe. Użytkownik może ustawić obserwowane instrumenty, ruchy ceny i powiadomienia."
        AppTab.SETTINGS -> "Ustawienia aplikacji, dostawcy AI, źródeł kursów i powiadomień."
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
                        onLoadChart = { symbol, interval, timeframe -> vm.loadChart(symbol, interval, timeframe, force = true) },
                        onLoadCompanyData = { symbol -> uiState.instruments.firstOrNull { it.symbol == symbol }?.let(vm::loadCompanyResearch) },
                        onOpenEmailReport = { symbols ->
                            emailSheetSymbols = symbols
                            showEmailSheet = true
                        },
                        onOpenDisclaimer = { showDisclaimer = true },
                        onAddCustomInstrument = vm::addCustomInstrument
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
                        borysekEnabled = borysek.enabled,
                        onBorysekEnabledChanged = {
                            borysek.updateEnabled(it)
                            if (!it) showBorysekChat = false
                        },
                        borysekRoamEnabled = borysek.roamEnabled,
                        onBorysekRoamChanged = { borysek.setRoam(it) },
                        onBorysekWalkNow = { borysek.requestWalkNow() },
                        onBorysekReset = { borysek.requestReset() }
                    )
                }
            }
        }
    }

    if (borysek.enabled) {
        BorysekMascot(
        state = borysek,
        symbols = uiState.instruments.map { it.symbol }.ifEmpty { listOf("NVDA", "XTB.PL", "EURUSD", "CDR.PL", "BTC") }, marketBias = uiState.instruments.filter { it.lastPrice > 0.0 && it.sourceBadge != pl.xtbanalyzer.app.domain.model.DataSourceBadge.DEMO }.map { it.changePercent }.average().let { if (it.isNaN()) 0f else it.toFloat() },
            onTap = { showBorysekChat = true }
        )
    }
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
    if (showBorysekChat) {
        BorysekChatDialog(
            uiState = uiState,
            screenContext = borysekContext,
            onAsk = { question -> vm.askBorysek(question, borysekContext) },
            onClear = vm::clearBorysekChat,
            onDismiss = { showBorysekChat = false }
        )
    }
}

@Composable
private fun BorysekChatDialog(
    uiState: MainUiState,
    screenContext: String,
    onAsk: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit
) {
    var draft by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss) {
        Surface(
            modifier = Modifier.fillMaxWidth().heightIn(max = 620.dp),
            shape = RoundedCornerShape(20.dp),
            color = XtbColors.Surface,
            border = BorderStroke(1.dp, XtbColors.Red.copy(alpha = 0.7f))
        ) {
            Column(Modifier.padding(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Surface(shape = RoundedCornerShape(50), color = XtbColors.RedDarkContainer, border = BorderStroke(1.dp, XtbColors.Red), modifier = Modifier.size(42.dp)) {
                        Box(contentAlignment = Alignment.Center) { Text("B", color = XtbColors.RedBright, fontWeight = FontWeight.Black) }
                    }
                    Column(Modifier.weight(1f).padding(start = 9.dp)) {
                        Text("Borysek · Byczek AI", style = androidx.compose.material3.MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Jestem w: ${screenContext.substringBefore(".")}", style = androidx.compose.material3.MaterialTheme.typography.labelSmall, color = XtbColors.TextSecondary, maxLines = 1)
                    }
                    TextButton(onClick = onClear) { Text("Wyczyść") }
                }
                Text("Mogę wyjaśnić ekran lub odpowiedzieć prostym językiem.", style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp))
                if (uiState.borysekMessages.isEmpty()) {
                    Surface(color = XtbColors.Background, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(12.dp)) {
                            Text("${screenContext.take(260)}…", style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = XtbColors.TextPrimary)
                            TextButton(onClick = { onAsk("Wyjaśnij prostym językiem, co mogę zrobić na tym ekranie i od czego zacząć.") }) { Text("Wyjaśnij ten ekran") }
                        }
                    }
                }
                LazyColumn(Modifier.weight(1f, fill = false).heightIn(max = 330.dp).padding(vertical = 6.dp)) {
                    itemsIndexed(uiState.borysekMessages) { _, message ->
                        ChatBubble(message)
                    }
                    if (uiState.isBorysekThinking) {
                        item { Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(8.dp)) { CircularProgressIndicator(modifier = Modifier.size(16.dp), color = XtbColors.RedBright, strokeWidth = 2.dp); Text(" Borysek myśli…", color = XtbColors.TextSecondary) } }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(7.dp)) {
                    OutlinedTextField(value = draft, onValueChange = { draft = it }, placeholder = { Text("Zapytaj o rynek lub narzędzie…") }, enabled = !uiState.isBorysekThinking, singleLine = true, modifier = Modifier.weight(1f), shape = RoundedCornerShape(12.dp))
                    Button(onClick = { if (draft.isNotBlank()) { onAsk(draft); draft = "" } }, enabled = draft.isNotBlank() && !uiState.isBorysekThinking, colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red)) { Text("Wyślij") }
                }
            }
        }
    }
}

@Composable
private fun ChatBubble(message: BorysekChatMessage) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (message.fromUser) androidx.compose.foundation.layout.Arrangement.End else androidx.compose.foundation.layout.Arrangement.Start) {
        Surface(
            color = if (message.fromUser) XtbColors.RedDarkContainer else XtbColors.Background,
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier.width(280.dp).padding(vertical = 3.dp)
        ) { Text(message.text, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = XtbColors.TextPrimary, modifier = Modifier.padding(10.dp)) }
    }
}
