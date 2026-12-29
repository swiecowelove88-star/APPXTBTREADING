package pl.xtbanalyzer.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import pl.xtbanalyzer.app.domain.model.DataSourceBadge
import pl.xtbanalyzer.app.domain.analysis.Candle
import pl.xtbanalyzer.app.domain.analysis.MegaTradingEngine
import pl.xtbanalyzer.app.domain.analysis.TechnicalIndicators
import pl.xtbanalyzer.app.domain.model.InstrumentAnalysis
import pl.xtbanalyzer.app.domain.model.MarketCategory
import pl.xtbanalyzer.app.domain.model.MarketInstrument
import pl.xtbanalyzer.app.domain.model.CompanyResearchData
import pl.xtbanalyzer.app.domain.model.MarketSessionState
import pl.xtbanalyzer.app.domain.model.RecommendationStance
import pl.xtbanalyzer.app.ui.AiTrackRecord
import pl.xtbanalyzer.app.ui.MainUiState
import pl.xtbanalyzer.app.ui.components.AnimatedMetricBar
import pl.xtbanalyzer.app.ui.components.CompactDisclaimerBanner
import pl.xtbanalyzer.app.ui.components.ProbabilityArcGauge
import pl.xtbanalyzer.app.ui.components.PulsingLiveDot
import pl.xtbanalyzer.app.ui.components.RiskBadge
import pl.xtbanalyzer.app.ui.components.SentimentBadge
import pl.xtbanalyzer.app.ui.components.ShimmerBox
import pl.xtbanalyzer.app.ui.components.StatusPill
import pl.xtbanalyzer.app.ui.components.redBlackTextFieldColors
import pl.xtbanalyzer.app.ui.theme.XtbColors
import kotlinx.coroutines.delay
import kotlin.math.abs

@Composable
fun MarketScreen(
    uiState: MainUiState,
    onRefresh: () -> Unit,
    onCategorySelected: (MarketCategory) -> Unit,
    onSearchChanged: (String) -> Unit,
    onToggleWatched: (String) -> Unit,
    onAnalyzeAi: (String) -> Unit,
    onLoadChart: (String, String, String) -> Unit,
    onLoadCompanyData: (String) -> Unit,
    onOpenEmailReport: (List<String>?) -> Unit,
    onOpenDisclaimer: () -> Unit,
    onAddCustomInstrument: (String, String) -> Unit
) {
    val activeProvider = uiState.providerConfigs.firstOrNull { it.isActive }
    val filtered = remember(uiState.instruments, uiState.selectedCategory, uiState.searchQuery) {
        uiState.instruments.filter { inst ->
            val catMatch = when (uiState.selectedCategory) {
                MarketCategory.ALL -> true
                MarketCategory.WATCHED -> inst.isWatched
                else -> inst.category == uiState.selectedCategory
            }
            val q = uiState.searchQuery.trim()
            val queryMatch = q.isBlank() ||
                inst.symbol.contains(q, ignoreCase = true) ||
                inst.name.contains(q, ignoreCase = true) ||
                inst.xtbSymbol.contains(q, ignoreCase = true)
            catMatch && queryMatch
        }
    }

    var expandedSymbol by remember { mutableStateOf<String?>(null) }
    var showHeatmap by remember { mutableStateOf(false) }
    var heatmapSymbol by remember { mutableStateOf<String?>(null) }
    var autoRefresh by remember { mutableStateOf(false) }
    var showAddTicker by remember { mutableStateOf(false) }
    var showAiAccuracy by remember { mutableStateOf(false) }
    var optionsCsvText by rememberSaveable { mutableStateOf("") }
    var optionsImportStatus by rememberSaveable { mutableStateOf("Brak wczytanych kontraktów. Wybierz eksport CSV z cenami.") }
    androidx.compose.runtime.LaunchedEffect(uiState.instruments) {
        if (expandedSymbol == null && uiState.instruments.isNotEmpty()) expandedSymbol = uiState.instruments.first().symbol
    }
    androidx.compose.runtime.LaunchedEffect(autoRefresh) {
        if (autoRefresh) {
            while (true) {
                delay(60_000)
                onRefresh()
            }
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(XtbColors.Background)
    ) {
        // Header
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text("XTB ", style = MaterialTheme.typography.headlineSmall, color = XtbColors.RedBright)
                        Text("Analizator", style = MaterialTheme.typography.headlineSmall)
                    }
                    Text(
                        text = "Aktywne AI: ${activeProvider?.type?.displayName ?: "Groq"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = XtbColors.TextSecondary
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    IconButton(onClick = { onOpenEmailReport(null) }) {
                        Icon(Icons.Rounded.Email, contentDescription = "Wyślij raport e-mail", tint = XtbColors.TextPrimary)
                    }
                    IconButton(onClick = onRefresh, enabled = !uiState.isRefreshingMarket) {
                        if (uiState.isRefreshingMarket) {
                            CircularProgressIndicator(
                                color = XtbColors.RedBright,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(20.dp)
                            )
                        } else {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Odśwież", tint = XtbColors.RedBright)
                        }
                    }
                }
            }
        }

        // Live market sessions
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                SessionCard(uiState.gpwSession, Modifier.weight(1f))
                SessionCard(uiState.usSession, Modifier.weight(1f))
            }
        }

        // Mandatory compact risk disclaimer
        item {
            CompactDisclaimerBanner(onClick = onOpenDisclaimer)
        }

        // Search
        item {
            OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchChanged,
                placeholder = { Text("Szukaj symbolu lub spółki (np. NVDA, CDR)...") },
                leadingIcon = {
                    Icon(Icons.Rounded.Search, contentDescription = null, tint = XtbColors.TextMuted)
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = redBlackTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )
        }

        // Category chips
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
            ) {
                MarketCategory.entries.forEach { cat ->
                    val selected = cat == uiState.selectedCategory
                    FilterChip(
                        selected = selected,
                        onClick = { onCategorySelected(cat) },
                        label = {
                            Text(
                                cat.label,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = XtbColors.Red,
                            selectedLabelColor = Color.White,
                            containerColor = XtbColors.Surface,
                            labelColor = XtbColors.TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = selected,
                            borderColor = XtbColors.Border,
                            selectedBorderColor = XtbColors.RedBright
                        )
                    )
                }
            }
        }

        // Duży przycisk heatmapy jest łatwy do trafienia na telefonie; pozostałe skróty mogą się przewijać.
        item {
            Column(verticalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = {
                        val next = !showHeatmap
                        showHeatmap = next
                        if (next) {
                            val pick = filtered.firstOrNull()?.symbol
                            heatmapSymbol = pick
                            if (pick != null) expandedSymbol = pick
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (showHeatmap) XtbColors.RedDarkContainer else XtbColors.Surface,
                        contentColor = if (showHeatmap) XtbColors.TextPrimary else XtbColors.RedBright
                    ),
                    border = BorderStroke(1.dp, if (showHeatmap) XtbColors.RedBright else XtbColors.BorderStrong),
                    shape = RoundedCornerShape(11.dp),
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(if (showHeatmap) "Heatmapa włączona · pokaż listę" else "Otwórz heatmapę rynku", fontWeight = FontWeight.Bold)
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    FilterChip(
                        selected = autoRefresh,
                        onClick = { autoRefresh = !autoRefresh },
                        label = { Text(if (autoRefresh) "Auto 60s: ON" else "Auto 60s", fontWeight = FontWeight.SemiBold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = XtbColors.RedDarkContainer,
                            selectedLabelColor = XtbColors.TextPrimary,
                            containerColor = XtbColors.Surface,
                            labelColor = XtbColors.TextSecondary
                        )
                    )
                    OutlinedButton(
                        onClick = { showAiAccuracy = true },
                        border = BorderStroke(1.dp, XtbColors.Border),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) { Text("Trafność AI", fontSize = 12.sp, color = XtbColors.TextPrimary) }
                    OutlinedButton(
                        onClick = { showAddTicker = true },
                        border = BorderStroke(1.dp, XtbColors.BorderStrong),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) { Text("+ Dodaj ticker", fontSize = 12.sp, color = XtbColors.RedBright) }
                }
            }
        }

        if (uiState.selectedCategory == MarketCategory.OPTIONS) {
            item {
                OptionsContractsPanel(
                    csvContent = optionsCsvText,
                    status = optionsImportStatus,
                    onImport = { csv, count ->
                        optionsCsvText = csv
                        optionsImportStatus = "Wczytano $count kontraktów z wybranego pliku."
                    },
                    onImportError = { optionsImportStatus = it }
                )
            }
        } else if (uiState.isRefreshingMarket && filtered.isEmpty()) {
            items(3) { ShimmerBox(height = 120.dp) }
        } else if (filtered.isEmpty()) {
            item {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = XtbColors.Surface,
                    border = BorderStroke(1.dp, XtbColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "Brak instrumentów pasujących do filtra.",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(24.dp)
                    )
                }
            }
        } else if (showHeatmap) {
            val selected = filtered.firstOrNull { it.symbol == heatmapSymbol } ?: filtered.first()
            item {
                HeatmapPanel(
                    instruments = filtered,
                    analyses = uiState.analyses,
                    selectedSymbol = selected.symbol,
                    onSelect = { sym ->
                        heatmapSymbol = sym
                        expandedSymbol = sym
                    }
                )
            }
            item {
                val analysis = uiState.analyses[selected.symbol]
                InstrumentCard(
                    instrument = selected,
                    analysis = analysis,
                    isExpanded = true,
                    isAnalyzing = selected.symbol in uiState.analyzingSymbols,
                    onClick = {},
                    onToggleWatched = { onToggleWatched(selected.symbol) },
                    onAnalyzeAi = { onAnalyzeAi(selected.symbol) },
                    onLoadChart = { interval, timeframe -> onLoadChart(selected.symbol, interval, timeframe) },
                    onLoadCompanyData = { onLoadCompanyData(selected.symbol) },
                    companyResearch = uiState.companyResearch[selected.symbol],
                    companyResearchLoading = selected.symbol in uiState.companyResearchLoading,
                    candles = uiState.chartCandles[selected.symbol].orEmpty(),
                    chartInterval = uiState.chartIntervals[selected.symbol] ?: "6mo",
                    chartTimeframe = uiState.chartTimeframes[selected.symbol] ?: "D1",
                    chartSource = uiState.chartSources[selected.symbol],
                    isRefreshingMarket = uiState.isRefreshingMarket,
                    onSendEmail = { onOpenEmailReport(listOf(selected.symbol)) }
                )
            }
        } else {
            items(filtered, key = { it.symbol }) { instrument ->
                val analysis = uiState.analyses[instrument.symbol]
                val isExpanded = expandedSymbol == instrument.symbol
                val isAnalyzing = instrument.symbol in uiState.analyzingSymbols

                InstrumentCard(
                    instrument = instrument,
                    analysis = analysis,
                    isExpanded = isExpanded,
                    isAnalyzing = isAnalyzing,
                    onClick = { expandedSymbol = if (isExpanded) null else instrument.symbol },
                    onToggleWatched = { onToggleWatched(instrument.symbol) },
                    onAnalyzeAi = { onAnalyzeAi(instrument.symbol) },
                    onLoadChart = { interval, timeframe -> onLoadChart(instrument.symbol, interval, timeframe) },
                    onLoadCompanyData = { onLoadCompanyData(instrument.symbol) },
                    companyResearch = uiState.companyResearch[instrument.symbol],
                    companyResearchLoading = instrument.symbol in uiState.companyResearchLoading,
                    candles = uiState.chartCandles[instrument.symbol].orEmpty(),
                    chartInterval = uiState.chartIntervals[instrument.symbol] ?: "6mo",
                    chartTimeframe = uiState.chartTimeframes[instrument.symbol] ?: "D1",
                    chartSource = uiState.chartSources[instrument.symbol],
                    isRefreshingMarket = uiState.isRefreshingMarket,
                    onSendEmail = { onOpenEmailReport(listOf(instrument.symbol)) }
                )
            }
        }
    }

    if (showAddTicker) {
        AddTickerDialog(
            onDismiss = { showAddTicker = false },
            onAdd = { symbol, name -> onAddCustomInstrument(symbol, name) }
        )
    }
    if (showAiAccuracy) {
        AiAccuracyDialog(
            records = uiState.aiTrackRecords,
            instruments = uiState.instruments,
            onDismiss = { showAiAccuracy = false }
        )
    }
}

private data class OptionContractRow(
    val underlying: String, val type: String, val strike: String, val expiry: String,
    val bid: String, val ask: String, val last: String, val volume: String,
    val openInterest: String, val currency: String
)

@Composable
private fun OptionsContractsPanel(
    csvContent: String,
    status: String,
    onImport: (String, Int) -> Unit,
    onImportError: (String) -> Unit
) {
    val context = LocalContext.current
    val contracts = remember(csvContent) { if (csvContent.isBlank()) emptyList() else runCatching { parseOptionContracts(csvContent) }.getOrDefault(emptyList()) }
    var searchText by remember { mutableStateOf("") }
    var typeFilter by remember { mutableStateOf("Wszystkie") }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: error("Nie można otworzyć pliku.")
            }.onSuccess { csv ->
                runCatching { parseOptionContracts(csv) }
                    .onSuccess { rows -> onImport(csv, rows.size) }
                    .onFailure { onImportError("Nie udało się odczytać CSV: ${it.message ?: "sprawdź format pliku"}") }
            }.onFailure { onImportError("Nie udało się otworzyć pliku: ${it.message ?: "błąd odczytu"}") }
        }
    }
    Surface(shape = RoundedCornerShape(16.dp), color = XtbColors.Surface, border = BorderStroke(1.dp, XtbColors.Border), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Opcje · zaimportowany łańcuch", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = XtbColors.TextPrimary)
            Text("Wczytaj własny eksport CSV. Ceny pochodzą z pliku i nie są pobierane z XTB.", style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary)
            Button(onClick = { picker.launch(arrayOf("text/*", "application/vnd.ms-excel", "application/octet-stream")) }, colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red), modifier = Modifier.fillMaxWidth()) {
                Text("Wczytaj CSV z kontraktami")
            }
            Text(status, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextMuted)
            Text("Wymagane nagłówki: underlying,type,strike,expiry. Dodatkowe: bid,ask,last,volume,openInterest,currency.", style = MaterialTheme.typography.labelSmall, color = XtbColors.TextSecondary)
            run {
                val visibleRows = contracts.filter { (typeFilter == "Wszystkie" || it.type == typeFilter) && it.underlying.contains(searchText, ignoreCase = true) }
                val avgSpread = visibleRows.mapNotNull { row -> row.bid.toDoubleOrNull()?.let { bid -> row.ask.toDoubleOrNull()?.let { ask -> ask - bid } } }.average().takeIf { it.isFinite() }
                Text("${visibleRows.size} kontraktów · CALL ${visibleRows.count { it.type == "CALL" }} · PUT ${visibleRows.count { it.type == "PUT" }} · średni spread ${avgSpread?.let { "%.2f".format(it) } ?: "—"}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = XtbColors.TextPrimary)
                OutlinedTextField(value = searchText, onValueChange = { searchText = it }, placeholder = { Text("Filtruj instrument bazowy") }, singleLine = true, modifier = Modifier.fillMaxWidth(), colors = redBlackTextFieldColors())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("Wszystkie", "CALL", "PUT").forEach { kind ->
                        FilterChip(selected = typeFilter == kind, onClick = { typeFilter = kind }, label = { Text(kind) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = XtbColors.Red, selectedLabelColor = Color.White, containerColor = XtbColors.Surface, labelColor = XtbColors.TextSecondary))
                    }
                }
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { listOf("BAZOWY", "TYP", "STRIKE", "TERMIN", "BID", "ASK", "SPREAD", "BREAK-EVEN*", "OSTATNIA", "WOLUMEN", "OI", "WALUTA").forEach { Text(it, color = XtbColors.TextMuted, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(78.dp)) } }
                        if (visibleRows.isEmpty()) {
                            Text("Brak kontraktów do pokazania. Wczytaj plik CSV z prawdziwymi notowaniami.", color = XtbColors.TextMuted, fontSize = 12.sp)
                        }
                        visibleRows.forEach { row ->
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                val bid = row.bid.toDoubleOrNull(); val ask = row.ask.toDoubleOrNull(); val strike = row.strike.toDoubleOrNull()
                                val spread = if (bid != null && ask != null) "%.2f".format(ask - bid) else "—"
                                val breakEven = if (ask != null && strike != null) "%.2f".format(if (row.type == "CALL") strike + ask else strike - ask) else "—"
                                listOf(row.underlying, row.type, row.strike, row.expiry, row.bid.ifBlank { "—" }, row.ask.ifBlank { "—" }, spread, breakEven, row.last.ifBlank { "—" }, row.volume.ifBlank { "—" }, row.openInterest.ifBlank { "—" }, row.currency.ifBlank { "—" }).forEach { value ->
                                    Text(value, color = XtbColors.TextPrimary, fontSize = 11.sp, modifier = Modifier.width(78.dp))
                                }
                            }
                        }
                    }
                }
            }
            Text("*Break-even: strike ± ask dla jednej jednostki, bez mnożnika kontraktu, prowizji i przewalutowania. CALL to prawo kupna, PUT to prawo sprzedaży. Aplikacja nie pobiera cen opcji z XTB.", style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary)
        }
    }
}

private fun parseOptionContracts(csv: String): List<OptionContractRow> {
    val lines = csv.removePrefix("\uFEFF").lineSequence().filter { it.isNotBlank() }.toList()
    require(lines.size > 1) { "Plik nie ma wierszy kontraktów." }
    val delimiter = if (lines.first().count { it == ';' } > lines.first().count { it == ',' }) ';' else ','
    fun cells(line: String): List<String> {
        val result = mutableListOf<String>()
        val cell = StringBuilder()
        var quoted = false
        var index = 0
        while (index < line.length) {
            val char = line[index]
            when {
                char == '"' && quoted && line.getOrNull(index + 1) == '"' -> {
                    cell.append('"')
                    index++
                }
                char == '"' -> quoted = !quoted
                char == delimiter && !quoted -> {
                    result += cell.toString().trim()
                    cell.clear()
                }
                else -> cell.append(char)
            }
            index++
        }
        result += cell.toString().trim()
        require(!quoted) { "Niedomknięty cudzysłów w wierszu CSV." }
        return result
    }
    fun norm(value: String) = value.lowercase().filterNot { it.isWhitespace() || it == '_' || it == '-' }
    val headers = cells(lines.first()).map(::norm)
    fun index(vararg aliases: String) = headers.indexOfFirst { it in aliases.map(::norm) }
    val ix = listOf(index("underlying", "instrument", "symbol", "instrumentbazowy"), index("type", "callput", "typ"), index("strike", "cenawykonania"), index("expiry", "expiration", "termin"))
    require(ix.all { it >= 0 }) { "Brak kolumn underlying, type, strike lub expiry." }
    fun value(row: List<String>, column: Int) = if (column < 0) "" else row.getOrNull(column).orEmpty()
    val bid = index("bid", "kupno"); val ask = index("ask", "sprzedaz"); val last = index("last", "price", "ostatnia"); val volume = index("volume", "wolumen"); val oi = index("openinterest", "oi"); val currency = index("currency", "waluta")
    return lines.drop(1).map(::cells).mapNotNull { row ->
        val type = value(row, ix[1]).uppercase()
        val strikeText = value(row, ix[2]).replace(',', '.')
        val strike = strikeText.toDoubleOrNull()
        val expiry = value(row, ix[3])
        if (type !in setOf("CALL", "PUT", "C", "P") || strike == null || strike <= 0.0 || expiry.isBlank() || value(row, ix[0]).isBlank()) null
        else OptionContractRow(value(row, ix[0]), if (type == "C") "CALL" else if (type == "P") "PUT" else type, strikeText, expiry, value(row, bid), value(row, ask), value(row, last), value(row, volume), value(row, oi), value(row, currency))
    }.also { require(it.isNotEmpty()) { "Nie znaleziono poprawnych kontraktów CALL/PUT." } }
}

@Composable
private fun HeatmapPanel(
    instruments: List<MarketInstrument>,
    analyses: Map<String, InstrumentAnalysis>,
    selectedSymbol: String?,
    onSelect: (String) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = XtbColors.Surface,
        border = BorderStroke(1.dp, XtbColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Heatmapa rynku (dzienna zmiana %)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("${instruments.size} inst.", style = MaterialTheme.typography.labelSmall, color = XtbColors.TextMuted)
            }
            Text(
                "Zieleń = wzrost, czerwień = spadek. Kliknij kafelek, aby zobaczyć wykres i decyzję TAK/NIE.",
                style = MaterialTheme.typography.bodySmall,
                color = XtbColors.TextSecondary
            )
            instruments.chunked(3).forEach { rowItems ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    rowItems.forEach { inst ->
                        val hasPrice = inst.lastPrice > 0.0 && inst.sourceBadge != DataSourceBadge.DEMO
                        val chg = inst.changePercent
                        val intensity = (0.14 + abs(chg) * 0.10).coerceAtMost(0.68).toFloat()
                        val tileBg = when {
                            !hasPrice -> XtbColors.SurfaceElevated
                            chg >= 0.0 -> XtbColors.Positive.copy(alpha = intensity)
                            else -> XtbColors.Negative.copy(alpha = intensity)
                        }
                        val tileBorder = if (inst.symbol == selectedSymbol) {
                            BorderStroke(1.5.dp, XtbColors.RedBright)
                        } else {
                            BorderStroke(1.dp, XtbColors.Border)
                        }
                        val a = analyses[inst.symbol]
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = tileBg,
                            border = tileBorder,
                            modifier = Modifier
                                .weight(1f)
                                .clickable { onSelect(inst.symbol) }
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 9.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    inst.xtbSymbol.take(10),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = XtbColors.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    if (hasPrice) "${if (chg >= 0) "+" else ""}${"%.2f".format(chg)}%" else "brak kursu",
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = if (hasPrice) XtbColors.TextPrimary else XtbColors.TextMuted,
                                    maxLines = 1
                                )
                                if (a != null) {
                                    Text(
                                        if (a.isYes) "TAK" else "NIE",
                                        fontSize = 9.sp,
                                        fontWeight = FontWeight.Black,
                                        color = if (a.isYes) XtbColors.Positive else XtbColors.Negative
                                    )
                                }
                            }
                        }
                    }
                    repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

@Composable
private fun VerdictDecisionBox(analysis: InstrumentAnalysis) {
    val yes = analysis.isYes
    val accent = if (yes) XtbColors.Positive else XtbColors.Negative
    val bg = if (yes) XtbColors.PositiveBg.copy(alpha = 0.55f) else XtbColors.NegativeBg.copy(alpha = 0.55f)
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = bg,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.6f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = if (analysis.isLiveAiResult) {
                    "Decyzja AI: ${if (yes) "TAK — warto rozważyć inwestycję" else "NIE — nie inwestuj teraz"}"
                } else {
                    "Werdykt wstępny (TAK/NIE): ${if (yes) "TAK — warto rozważyć" else "NIE — na razie odpuść"}"
                },
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = accent
            )
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                StatusPill(analysis.effectiveConfidenceLabel, accent, if (yes) XtbColors.PositiveBg else XtbColors.NegativeBg)
                StatusPill("% ryzyka: ${analysis.effectiveRiskPercent}%", XtbColors.TextPrimary, XtbColors.SurfaceElevated)
                StatusPill(
                    if (analysis.isLiveAiResult) "AI live" else "lokalnie",
                    XtbColors.TextSecondary,
                    XtbColors.SurfaceElevated
                )
            }
            Text(
                text = "ILE: ${analysis.effectiveAmountLabel}",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = XtbColors.TextPrimary
            )
            VerdictLine(
                label = if (yes) "Dlaczego TAK" else "Dlaczego NIE",
                text = if (yes) {
                    analysis.whyYes.ifBlank { analysis.justification }
                } else {
                    analysis.whyNot.ifBlank { analysis.justification }
                }
            )
            VerdictLine(
                label = if (yes) "Dlaczego NIE / na co uważać" else "Dlaczego TAK / co musiałoby się zmienić",
                text = if (yes) {
                    analysis.whyNot.ifBlank { analysis.keyRisks.joinToString("; ") }
                } else {
                    analysis.whyYes.ifBlank { "Poprawa trendu, wskaźników i sentymentu mediów." }
                }
            )
            VerdictLine(
                label = "Po co",
                text = analysis.purpose.ifBlank {
                    "Jasna decyzja screeningowa, czy instrument zasługuje na dalszą analizę. To nie jest zlecenie ani gwarancja zysku."
                }
            )
            VerdictLine(
                label = "Co zrobić",
                text = analysis.whatToDo.ifBlank {
                    if (yes) "Rozważ niewielką pozycję po potwierdzeniu sygnału; nie wchodź całością kapitału."
                    else "Nie otwieraj pozycji teraz — obserwuj instrument i wróć do analizy po poprawie sygnałów."
                }
            )
            VerdictLine(
                label = "Jak",
                text = analysis.howToDo.ifBlank {
                    if (yes) "Ustal limit ceny, stop-loss (np. 1,5–2× ATR lub 5–8% od wejścia) i wielkość pozycji tak, by strata nie przekraczała 1–2% kapitału."
                    else "Poczekaj na potwierdzenie trendu lub katalizator; ustaw alert cenowy i przeanalizuj ponownie."
                }
            )
            Text(
                "To szacunek modelu, nie porada inwestycyjna ani gwarancja zysku.",
                style = MaterialTheme.typography.labelSmall,
                color = XtbColors.TextMuted
            )
        }
    }
}

@Composable
private fun VerdictLine(label: String, text: String) {
    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = XtbColors.TextSecondary, fontWeight = FontWeight.Bold)
        Text(text, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextPrimary)
    }
}

@Composable
private fun AddTickerDialog(
    onDismiss: () -> Unit,
    onAdd: (String, String) -> Unit
) {
    var symbol by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = XtbColors.Surface,
        title = { Text("Dodaj własny ticker", color = XtbColors.TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Wpisz symbol, np. AMD, XTB.PL, BTC-USD, EURUSD=X lub SAP.DE. Notowanie pobierzemy automatycznie z Yahoo/Stooq.",
                    style = MaterialTheme.typography.bodySmall,
                    color = XtbColors.TextSecondary
                )
                OutlinedTextField(
                    value = symbol,
                    onValueChange = { symbol = it.uppercase() },
                    label = { Text("Symbol (ticker)") },
                    singleLine = true,
                    colors = redBlackTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nazwa (opcjonalnie)") },
                    singleLine = true,
                    colors = redBlackTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    if (symbol.isNotBlank()) {
                        onAdd(symbol, name)
                        onDismiss()
                    }
                },
                enabled = symbol.isNotBlank(),
                colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red)
            ) { Text("Dodaj") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Anuluj", color = XtbColors.TextSecondary) }
        }
    )
}

@Composable
private fun AiAccuracyDialog(
    records: List<AiTrackRecord>,
    instruments: List<MarketInstrument>,
    onDismiss: () -> Unit
) {
    val evaluated = records.map { rec ->
        val currentPrice = instruments.firstOrNull { it.symbol == rec.symbol }?.lastPrice ?: 0.0
        val changePct = if (rec.priceAtCall > 0.0 && currentPrice > 0.0) {
            ((currentPrice - rec.priceAtCall) / rec.priceAtCall) * 100.0
        } else null
        val hit = changePct?.let { pct -> if (rec.verdict == "TAK") pct > 0.0 else pct <= 0.0 }
        Triple(rec, changePct, hit)
    }
    val scored = evaluated.mapNotNull { it.third }
    val accuracyText = if (scored.isEmpty()) {
        "Brak jeszcze ocenionych prognoz — potrzeba aktualnego kursu dla zapisanych analiz."
    } else {
        "Skuteczność: ${scored.count { it }} / ${scored.size} (${(scored.count { it } * 100) / scored.size}%)"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = XtbColors.Surface,
        title = { Text("Trafność AI (dziennik)", color = XtbColors.TextPrimary) },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 380.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Text(accuracyText, style = MaterialTheme.typography.bodySmall, color = XtbColors.RedBright, fontWeight = FontWeight.Bold)
                Text(
                    "Przy TAK liczymy wzrost kursu od chwili oceny, przy NIE — spadek lub brak wzrostu.",
                    style = MaterialTheme.typography.labelSmall,
                    color = XtbColors.TextMuted
                )
                if (records.isEmpty()) {
                    Text(
                        "Brak zapisów. Kliknij „Analizuj AI” na instrumencie, aby zapisać cenę i werdykt.",
                        style = MaterialTheme.typography.bodySmall,
                        color = XtbColors.TextSecondary
                    )
                }
                evaluated.forEach { (rec, changePct, hit) ->
                    val mark = when (hit) {
                        true -> "✔ trafione"
                        false -> "✘ nietrafione"
                        null -> "… brak kursu"
                    }
                    val pctTxt = changePct?.let { "${if (it >= 0) "+" else ""}${"%.2f".format(it)}%" } ?: "brak danych"
                    val verdictTxt = rec.verdict.ifBlank { "?" }
                    Text(
                        "• ${rec.xtbSymbol} · $verdictTxt @ ${"%.2f".format(rec.priceAtCall)} → $pctTxt · $mark\n  ${rec.provider}",
                        style = MaterialTheme.typography.bodySmall,
                        color = when (hit) {
                            true -> XtbColors.Positive
                            false -> XtbColors.Negative
                            null -> XtbColors.TextSecondary
                        }
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Zamknij", color = XtbColors.TextPrimary) }
        }
    )
}

@Composable
private fun SessionCard(session: MarketSessionState, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = XtbColors.Surface,
        border = BorderStroke(
            1.dp,
            if (session.isOpen) XtbColors.Positive.copy(alpha = 0.35f) else XtbColors.Border
        ),
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                PulsingLiveDot(isActive = session.isOpen, size = 7.dp)
                Text(
                    session.exchange,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = session.statusText,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = if (session.isOpen) XtbColors.Positive else XtbColors.TextMuted
            )
            Text(
                text = session.nextEventText,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun InstrumentCard(
    instrument: MarketInstrument,
    analysis: InstrumentAnalysis?,
    isExpanded: Boolean,
    isAnalyzing: Boolean,
    onClick: () -> Unit,
    onToggleWatched: () -> Unit,
    onAnalyzeAi: () -> Unit,
    onLoadChart: (String, String) -> Unit,
    onLoadCompanyData: () -> Unit,
    companyResearch: CompanyResearchData?,
    companyResearchLoading: Boolean,
    candles: List<Candle>,
    chartInterval: String,
    chartTimeframe: String,
    chartSource: String?,
    isRefreshingMarket: Boolean,
    onSendEmail: () -> Unit
) {
    val isUp = instrument.changePercent >= 0.0
    val changeColor = if (isUp) XtbColors.Positive else XtbColors.Negative
    val sign = if (isUp) "+" else ""

    androidx.compose.runtime.LaunchedEffect(isExpanded, instrument.symbol) {
        if (isExpanded && candles.isEmpty()) onLoadChart(chartInterval, chartTimeframe)
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = XtbColors.Surface,
        border = BorderStroke(
            1.dp,
            if (isExpanded) XtbColors.Red.copy(alpha = 0.6f) else XtbColors.Border
        ),
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
            .clickable(onClick = onClick)
    ) {
        Column(
            modifier = Modifier
                .background(
                    if (isExpanded) {
                        Brush.verticalGradient(
                            listOf(XtbColors.RedDarkContainer.copy(alpha = 0.35f), XtbColors.Surface)
                        )
                    } else {
                        Brush.verticalGradient(listOf(XtbColors.Surface, XtbColors.Surface))
                    }
                )
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Top row
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(instrument.xtbSymbol, style = MaterialTheme.typography.titleMedium)
                        StatusPill(
                            text = instrument.sourceBadge.label,
                            textColor = if (instrument.sourceBadge == DataSourceBadge.DEMO)
                                XtbColors.Neutral else XtbColors.TextSecondary,
                            backgroundColor = if (instrument.sourceBadge == DataSourceBadge.DEMO)
                                XtbColors.NeutralBg else XtbColors.SurfaceElevated
                        )
                    }
                    Text(
                        instrument.name,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = if (instrument.lastPrice > 0 && instrument.sourceBadge != DataSourceBadge.DEMO) "${"%.2f".format(instrument.lastPrice)} ${instrument.currency}" else if (isRefreshingMarket) "Pobieranie kursu…" else "Brak kursu",
                        style = if (instrument.lastPrice > 0 && instrument.sourceBadge != DataSourceBadge.DEMO) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall,
                        color = if (instrument.lastPrice > 0 && instrument.sourceBadge != DataSourceBadge.DEMO) XtbColors.TextPrimary else XtbColors.TextMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = if (instrument.lastPrice > 0 && instrument.sourceBadge != DataSourceBadge.DEMO) "$sign${"%.2f".format(instrument.changePercent)}%" else "Odśwież rynek",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = if (instrument.lastPrice > 0 && instrument.sourceBadge != DataSourceBadge.DEMO) changeColor else XtbColors.TextMuted
                    )
                }

                IconButton(onClick = onToggleWatched, modifier = Modifier.size(36.dp)) {
                    Icon(
                        imageVector = if (instrument.isWatched) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = "Obserwuj",
                        tint = if (instrument.isWatched) XtbColors.RedBright else XtbColors.TextMuted
                    )
                }
            }

            // Summary badges — jawne TAK/NIE + kwota (ILE) juz na zwiniętej karcie
            if (analysis != null) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val verdictColor = if (analysis.isYes) XtbColors.Positive else XtbColors.Negative
                        val verdictBg = if (analysis.isYes) XtbColors.PositiveBg else XtbColors.NegativeBg
                        StatusPill(
                            text = if (analysis.isYes) "TAK" else "NIE",
                            textColor = verdictColor,
                            backgroundColor = verdictBg
                        )
                        StatusPill(
                            text = analysis.stance.label,
                            textColor = when (analysis.stance) {
                                RecommendationStance.CONSIDER_BUY -> XtbColors.Positive
                                RecommendationStance.WATCH -> XtbColors.TextPrimary
                                RecommendationStance.CAUTION -> XtbColors.Negative
                            },
                            backgroundColor = XtbColors.SurfaceElevated
                        )
                        RiskBadge(analysis.riskLevel)
                        Spacer(modifier = Modifier.weight(1f))
                        Text(
                            text = "Szansa ~${analysis.successChancePercent}%",
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            color = XtbColors.RedBright
                        )
                        Icon(
                            imageVector = if (isExpanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = null,
                            tint = XtbColors.TextMuted,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = "Decyzja: ${if (analysis.isYes) "TAK — inwestować" else "NIE — nie inwestować teraz"} · Ile: ${analysis.effectiveAmountLabel}",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (analysis.isYes) XtbColors.Positive else XtbColors.Negative,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "Ryzyko: ${analysis.effectiveRiskPercent}% · ${analysis.effectiveConfidenceLabel}",
                        fontSize = 11.sp,
                        color = XtbColors.TextSecondary
                    )
                }
            }

            // Expandable detail panel
            AnimatedVisibility(
                visible = isExpanded && analysis != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                if (analysis != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        VerdictDecisionBox(analysis)
                        PriceHistoryChart(candles, instrument.currency, chartSource, chartInterval, chartTimeframe, onLoadChart)
                        CompanyResearchPanel(companyResearch, companyResearchLoading, onLoadCompanyData)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(1.dp)
                                .background(XtbColors.Border)
                        )

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            ProbabilityArcGauge(
                                percent = analysis.successChancePercent,
                                accentColor = if (analysis.successChancePercent >= 55) XtbColors.RedBright else XtbColors.Neutral
                            )
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Row(
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text("Opłacalność (Zysk/Ryzyko)", style = MaterialTheme.typography.labelSmall)
                                    Text(
                                        "1 : ${"%.2f".format(analysis.riskRewardRatio)}",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = XtbColors.TextPrimary
                                    )
                                }
                                AnimatedMetricBar(
                                    fraction = analysis.profitabilityScore / 100f,
                                    color = XtbColors.RedBright
                                )
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        "Indeks: ${analysis.profitabilityScore}/100",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                    SentimentBadge(analysis.sentiment)
                                }
                            }
                        }

                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = XtbColors.Background,
                            border = BorderStroke(1.dp, XtbColors.Border),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Text(
                                    "Uzasadnienie (szacunek modelu — nie gwarancja)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = XtbColors.RedBright
                                )
                                Text(analysis.justification, style = MaterialTheme.typography.bodyMedium)
                                Spacer(modifier = Modifier.height(2.dp))
                                analysis.keyRisks.forEach { risk ->
                                    Text(
                                        "• $risk",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = XtbColors.TextSecondary
                                    )
                                }
                                Text(
                                    text = "Model: ${analysis.providerUsed}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = XtbColors.TextMuted
                                )
                            }
                        }

                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = onAnalyzeAi,
                                enabled = !isAnalyzing,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = XtbColors.Red,
                                    contentColor = Color.White
                                ),
                                shape = RoundedCornerShape(11.dp),
                                modifier = Modifier
                                    .weight(1.25f)
                                    .height(44.dp)
                            ) {
                                if (isAnalyzing) {
                                    CircularProgressIndicator(
                                        color = Color.White,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp)
                                    )
                                } else {
                                    Icon(
                                        Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Analizuj AI", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                }
                            }

                            OutlinedButton(
                                onClick = onSendEmail,
                                border = BorderStroke(1.dp, XtbColors.Border),
                                shape = RoundedCornerShape(11.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.Email,
                                    contentDescription = null,
                                    tint = XtbColors.TextPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("E-mail", color = XtbColors.TextPrimary, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CompanyResearchPanel(data: CompanyResearchData?, loading: Boolean, onLoad: () -> Unit) {
    var quarterly by remember { mutableStateOf(false) }
    Surface(shape = RoundedCornerShape(12.dp), color = XtbColors.Background, border = BorderStroke(1.dp, XtbColors.Border), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Dane finansowe i informacje o spółce", style = MaterialTheme.typography.titleSmall)
            Text("Rzeczywiste odpowiedzi dostawców. Brak wartości oznacza, że dostawca jej nie udostępnił.", style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary)
            if (data == null) {
                Button(onClick = onLoad, enabled = !loading, colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red)) {
                    if (loading) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = XtbColors.TextPrimary)
                    else Text("Pobierz finanse, dywidendy i profil")
                }
            } else {
                Text("Źródła: ${data.sources.ifEmpty { listOf("brak odpowiedzi") }.joinToString(" · ")}", style = MaterialTheme.typography.labelSmall, color = XtbColors.TextMuted)
                if (data.description.isNotBlank()) Text(data.description, style = MaterialTheme.typography.bodyMedium)
                val profileText = listOf("exchange" to "Giełda", "currency" to "Waluta", "country" to "Kraj", "weburl" to "Strona").mapNotNull { (key, label) -> data.profile[key]?.takeIf { it.isNotBlank() && it != "null" }?.let { "$label: $it" } }.joinToString(" · ")
                if (profileText.isNotBlank()) Text(profileText, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = !quarterly, onClick = { quarterly = false }, label = { Text("Roczne") })
                    FilterChip(selected = quarterly, onClick = { quarterly = true }, label = { Text("Kwartalne") })
                }
                @Composable fun report(title: String, rows: List<pl.xtbanalyzer.app.domain.model.CompanyFinancialReport>, names: List<Pair<String, String>>) {
                    Text(title, style = MaterialTheme.typography.labelLarge)
                    if (rows.isEmpty()) Text("Brak raportu od Alpha Vantage.", style = MaterialTheme.typography.bodySmall, color = XtbColors.TextMuted)
                    else rows.take(5).forEach { row ->
                        Text("Okres: ${row.period}", style = MaterialTheme.typography.labelSmall, color = XtbColors.TextSecondary)
                        names.forEach { (key, label) ->
                            val value = row.values[key]?.takeIf { it.isNotBlank() && it != "None" && it != "null" }
                            if (value != null) Text("$label: ${runCatching { java.text.NumberFormat.getNumberInstance(java.util.Locale("pl", "PL")).format(value.toBigDecimal()) }.getOrDefault(value)}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                report("Rachunek zysków i strat", if (quarterly) data.incomeQuarterly else data.incomeAnnual, listOf("totalRevenue" to "Przychody", "grossProfit" to "Zysk brutto", "operatingIncome" to "Zysk operacyjny", "netIncome" to "Zysk netto", "reportedEPS" to "EPS"))
                report("Bilans", if (quarterly) data.balanceQuarterly else data.balanceAnnual, listOf("totalAssets" to "Aktywa", "totalLiabilities" to "Zobowiązania", "totalShareholderEquity" to "Kapitał własny", "cashAndCashEquivalentsAtCarryingValue" to "Gotówka"))
                report("Przepływy pieniężne", if (quarterly) data.cashflowQuarterly else data.cashflowAnnual, listOf("operatingCashflow" to "Operacyjne", "capitalExpenditures" to "Nakłady inwestycyjne", "cashflowFromFinancing" to "Finansowanie"))
                Text("Dywidendy", style = MaterialTheme.typography.labelLarge)
                if (data.dividends.isEmpty()) Text("Brak danych dywidend od dostawcy.", style = MaterialTheme.typography.bodySmall, color = XtbColors.TextMuted)
                else data.dividends.take(8).forEach { Text("${it.date} · ${it.amount} ${it.currency}", style = MaterialTheme.typography.bodySmall) }
                Text("Rekomendacje analityków", style = MaterialTheme.typography.labelLarge)
                val r = data.recommendations
                if (r.isEmpty()) Text("Finnhub nie zwrócił rekomendacji dla tego instrumentu.", style = MaterialTheme.typography.bodySmall, color = XtbColors.TextMuted)
                else Text("${r["period"] ?: "Okres niepodany"} · kupuj ${(r["strongBuy"]?.toIntOrNull() ?: 0) + (r["buy"]?.toIntOrNull() ?: 0)} · trzymaj ${r["hold"] ?: "0"} · sprzedaj ${(r["sell"]?.toIntOrNull() ?: 0) + (r["strongSell"]?.toIntOrNull() ?: 0)}", style = MaterialTheme.typography.bodySmall)
                if (data.errors.isNotEmpty()) data.errors.forEach { Text(it, style = MaterialTheme.typography.labelSmall, color = XtbColors.Neutral) }
                Text("Alpha Vantage i Finnhub mają limity planów oraz różne pokrycie giełd. Dla GPW wartości mogą być niedostępne.", style = MaterialTheme.typography.labelSmall, color = XtbColors.TextMuted)
            }
        }
    }
}

@Composable
private fun PriceHistoryChart(candles: List<Candle>, currency: String, source: String?, interval: String, timeframe: String, onSelectInterval: (String, String) -> Unit) {
    val textMeasurer = rememberTextMeasurer()
    val pa = remember(candles) { MegaTradingEngine.analyzeChartPatterns(candles) }
    val snap = remember(candles) { TechnicalIndicators.calculate(candles) }
    val chartLayers = remember { mutableStateListOf("Średnie", "Bollinger", "Fibonacci", "Wsparcia/opory", "Formacje", "Wolumen", "RSI", "MACD", "Stochastic") }
    fun toggleLayer(layer: String) {
        if (layer in chartLayers) chartLayers.remove(layer) else chartLayers.add(layer)
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = XtbColors.Background,
        border = BorderStroke(1.dp, XtbColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Wykres świecowy · ${timeframe} · ${mapOf("1d" to "1 dzień", "5d" to "5 dni", "1mo" to "1 miesiąc", "3mo" to "3 miesiące", "6mo" to "6 miesięcy", "1y" to "1 rok", "2y" to "2 lata", "5y" to "5 lat", "max" to "maksimum")[interval] ?: interval}", style = MaterialTheme.typography.labelLarge)
                Text(source ?: if (candles.isEmpty()) "Pobieranie…" else "Cena ($currency)", style = MaterialTheme.typography.labelSmall, color = XtbColors.TextMuted)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                listOf(
                    "1d" to "1D", "5d" to "5D", "1mo" to "1M", "3mo" to "3M",
                    "6mo" to "6M", "1y" to "1Y", "2y" to "2Y", "5y" to "5Y", "max" to "MAX"
                ).forEach { (value, label) ->
                    FilterChip(selected = interval == value, onClick = { if (interval != value) onSelectInterval(value, timeframe) }, label = { Text(label) })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                listOf("M1", "M5", "M15", "M30", "H1", "H4", "D1", "W1", "MN1").forEach { value ->
                    FilterChip(selected = timeframe == value, onClick = { if (timeframe != value) onSelectInterval(interval, value) }, label = { Text(value) })
                }
            }
            Text("Warstwy wykresu", style = MaterialTheme.typography.labelSmall, color = XtbColors.TextMuted)
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                listOf("Średnie", "Bollinger", "Fibonacci", "Wsparcia/opory", "Formacje", "Wolumen", "RSI", "MACD", "Stochastic").forEach { layer ->
                    FilterChip(selected = layer in chartLayers, onClick = { toggleLayer(layer) }, label = { Text(layer, fontSize = 11.sp) }, colors = FilterChipDefaults.filterChipColors(selectedContainerColor = XtbColors.RedDarkContainer, selectedLabelColor = XtbColors.TextPrimary, containerColor = XtbColors.Surface, labelColor = XtbColors.TextSecondary))
                }
            }
            if (candles.size < 2) {
                Text(if (candles.isEmpty()) "Ładowanie historii cen…" else "Brak wystarczających danych historycznych", style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary, modifier = Modifier.padding(vertical = 26.dp))
            } else {
                val startOff = (candles.size - 90).coerceAtLeast(0)
                val visible = remember(candles) { candles.takeLast(90) }
                fun <T> slice(list: List<T>?): List<T> = if (list == null || startOff >= list.size) emptyList() else list.subList(startOff, list.size)
                val bbU = slice(pa?.bbUpperSeries)
                val bbL = slice(pa?.bbLowerSeries)
                val fmt = { v: Double? ->
                    when {
                        v == null -> "-"
                        kotlin.math.abs(v) >= 1000 -> "%.0f".format(v)
                        kotlin.math.abs(v) >= 10 -> "%.2f".format(v)
                        else -> "%.4f".format(v)
                    }
                }

                val activeLegend = buildList {
                    add("Świece OHLC")
                    if ("Średnie" in chartLayers) add("SMA/EMA")
                    if ("Bollinger" in chartLayers) add("Bollinger")
                    if ("Fibonacci" in chartLayers) add("Fibonacci")
                    if ("Wsparcia/opory" in chartLayers) add("wsparcia/opory")
                    if ("Formacje" in chartLayers) add("formacje")
                    if ("Wolumen" in chartLayers) add("wolumen")
                }.joinToString(" · ")
                Text(activeLegend, style = MaterialTheme.typography.labelSmall, color = XtbColors.TextSecondary)

                // 1) Główny wykres świecowy z wolumenem, osią cen i dat
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(245.dp)
                        .background(XtbColors.Surface, RoundedCornerShape(8.dp))
                ) {
                    val padL = 6.dp.toPx()
                    val padR = 50.dp.toPx()
                    val padT = 6.dp.toPx()
                    val padB = 16.dp.toPx()
                    val plotW = size.width - padL - padR
                    val plotH = size.height - padT - padB
                    val hasVol = "Wolumen" in chartLayers && visible.any { it.volume > 0L }
                    val priceH = if (hasVol) plotH * 0.8f else plotH
                    val volTop = padT + priceH + 4.dp.toPx()
                    val volH = if (hasVol) plotH * 0.18f else 0f

                    var minP = visible.minOf { it.low }
                    var maxP = visible.maxOf { it.high }
                    if ("Bollinger" in chartLayers) {
                        bbL.filterNotNull().minOrNull()?.let { minP = minOf(minP, maxOf(0.0, it)) }
                        bbU.filterNotNull().maxOrNull()?.let { maxP = maxOf(maxP, it) }
                    }
                    val rawSpan = (maxP - minP).takeIf { it > 0.0 } ?: 1.0
                    minP = maxOf(0.0, minP - rawSpan * 0.05)
                    maxP += rawSpan * 0.06
                    val span = (maxP - minP).takeIf { it > 0.0 } ?: 1.0
                    fun yOf(p: Double): Float = padT + priceH * (1f - ((p - minP) / span).toFloat())
                    val step = plotW / visible.size.toFloat()
                    fun xOf(i: Int): Float = padL + i * step + step / 2f
                    val dash = PathEffect.dashPathEffect(floatArrayOf(7f, 7f), 0f)
                    val axisStyle = TextStyle(color = Color(0xFF7F7F90), fontSize = 8.5.sp)
                    val labelH = 8.dp.toPx()

                    // Siatka + oś cen po prawej
                    for (g in 0..4) {
                        val price = minP + (maxP - minP) * g / 4.0
                        val gy = yOf(price)
                        drawLine(Color(0xFF1D1D28), Offset(padL, gy), Offset(padL + plotW, gy), strokeWidth = 1f)
                        val txt = when {
                            price >= 1000 -> "%.0f".format(price)
                            price >= 10 -> "%.2f".format(price)
                            else -> "%.4f".format(price)
                        }
                        drawText(textMeasurer, txt, Offset(padL + plotW + 4.dp.toPx(), gy - labelH * 0.6f), style = axisStyle)
                    }

                    // Poziomy Fibonacciego
                    if ("Fibonacci" in chartLayers) pa?.fibLevels?.forEach { (lbl, lv) ->
                        if (lv in minP..maxP) {
                            val isKey = lbl == "38.2%" || lbl == "50%" || lbl == "61.8%"
                            drawLine(
                                if (isKey) Color(0x99F59E0B) else Color(0x4494A3B8),
                                Offset(padL, yOf(lv)), Offset(padL + plotW, yOf(lv)),
                                strokeWidth = if (isKey) 1.6f else 1f, pathEffect = dash
                            )
                        }
                    }

                    // Klastrowane wsparcia / opory
                    if ("Wsparcia/opory" in chartLayers) pa?.srLevels?.forEach { (px, _, typ) ->
                        if (px in minP..maxP) {
                            drawLine(
                                if (typ == "Opór") Color(0x80EF233C) else Color(0x8022C55E),
                                Offset(padL, yOf(px)), Offset(padL + plotW, yOf(px)),
                                strokeWidth = 1.4f, pathEffect = dash
                            )
                        }
                    }

                    fun drawSeries(arr: List<Double?>, color: Color, width: Float) {
                        val path = Path()
                        var started = false
                        arr.forEachIndexed { idx, v ->
                            if (v != null) {
                                val x = xOf(idx)
                                val y = yOf(maxOf(0.0, v))
                                if (!started) { path.moveTo(x, y); started = true } else path.lineTo(x, y)
                            }
                        }
                        if (started) drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round))
                    }

                    // Bollinger
                    if ("Bollinger" in chartLayers) {
                        drawSeries(bbU, Color(0x66A6A6B2), 1.2f)
                        drawSeries(bbL, Color(0x66A6A6B2), 1.2f)
                    }

                    // Wolumen
                    if (hasVol) {
                        val maxV = visible.maxOf { it.volume }.coerceAtLeast(1L).toFloat()
                        visible.forEachIndexed { i, c ->
                            val vh = (c.volume / maxV) * volH
                            if (vh > 0f) {
                                drawRect(
                                    if (c.close >= c.open) Color(0x5922C55E) else Color(0x59E11D2E),
                                    Offset(xOf(i) - step * 0.3f, volTop + volH - vh),
                                    Size(maxOf(1.5f, step * 0.6f), vh)
                                )
                            }
                        }
                    }

                    // Świece OHLC
                    visible.forEachIndexed { i, c ->
                        val cx = xOf(i)
                        val col = if (c.close >= c.open) Color(0xFF22C55E) else Color(0xFFE11D2E)
                        drawLine(col, Offset(cx, yOf(c.high)), Offset(cx, yOf(c.low)), strokeWidth = 1.3f)
                        val top = minOf(yOf(c.open), yOf(c.close))
                        val bh = maxOf(1.5f, kotlin.math.abs(yOf(c.close) - yOf(c.open)))
                        drawRect(col, Offset(cx - step * 0.3f, top), Size(maxOf(1.5f, step * 0.6f), bh))
                    }

                    // Średnie i EMA
                    if ("Średnie" in chartLayers) {
                        drawSeries(slice(pa?.sma20Series), Color(0xFFF59E0B), 1.8f)
                        drawSeries(slice(pa?.sma50Series), Color(0xFF38BDF8), 1.8f)
                        drawSeries(slice(pa?.ema9Series), Color(0xFFA78BFA), 1.5f)
                        drawSeries(slice(pa?.ema21Series), Color(0xFFEC4899), 1.5f)
                    }

                    // Nakładki formacji cenowych
                    if ("Formacje" in chartLayers) pa?.chartPatterns?.forEach { pat ->
                        val pts = pat.points.map { (i, p) -> (i - startOff) to p }.filter { it.first in visible.indices }
                        if (pts.size >= 2) {
                            val col = when (pat.bias) {
                                "Bycza" -> Color(0xFF22C55E)
                                "Niedźwiedzia" -> Color(0xFFFF384A)
                                else -> Color(0xFFFBBF24)
                            }
                            val pPath = Path()
                            pts.forEachIndexed { k, (idx, price) ->
                                val x = xOf(idx)
                                val y = yOf(price)
                                if (k == 0) pPath.moveTo(x, y) else pPath.lineTo(x, y)
                                drawCircle(col, radius = 3f, center = Offset(x, y))
                            }
                            drawPath(pPath, col, style = Stroke(2f, pathEffect = dash))
                        }
                    }

                    // Linia i znacznik ostatniej ceny
                    val lastPx = visible.last().close
                    val ly = yOf(lastPx)
                    drawLine(Color(0x66FFFFFF), Offset(padL, ly), Offset(padL + plotW, ly), strokeWidth = 1.1f, pathEffect = dash)
                    val tagW = (padR - 6.dp.toPx()).coerceAtLeast(1f)
                    drawRoundRect(
                        Color(0xFFD91C2B),
                        Offset(padL + plotW + 2.dp.toPx(), ly - labelH * 0.9f),
                        Size(tagW, labelH * 1.8f),
                        CornerRadius(2.dp.toPx(), 2.dp.toPx())
                    )
                    val lastTxt = when {
                        lastPx >= 1000 -> "%.0f".format(lastPx)
                        lastPx >= 10 -> "%.2f".format(lastPx)
                        else -> "%.4f".format(lastPx)
                    }
                    drawText(
                        textMeasurer, lastTxt,
                        Offset(padL + plotW + 4.dp.toPx(), ly - labelH * 0.6f),
                        style = TextStyle(color = Color.White, fontSize = 8.5.sp)
                    )

                    // Oś dat
                    val dateStyle = TextStyle(color = Color(0xFF70707F), fontSize = 8.sp)
                    val dateY = size.height - labelH * 1.4f
                    drawText(textMeasurer, visible.first().date.take(10), Offset(padL, dateY), style = dateStyle)
                    drawText(textMeasurer, visible[visible.size / 2].date.take(10), Offset(padL + plotW * 0.44f, dateY), style = dateStyle)
                    val lastDate = visible.last().date.take(10)
                    val lastDateW = textMeasurer.measure(lastDate, dateStyle).size.width.toFloat()
                    drawText(textMeasurer, lastDate, Offset(padL + plotW - lastDateW, dateY), style = dateStyle)
                }

                // 2) RSI (14)
                if ("RSI" in chartLayers) Text("RSI (14): wykupienie >70 / wyprzedanie <30", style = MaterialTheme.typography.labelSmall, color = XtbColors.TextSecondary)
                if ("RSI" in chartLayers) {
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(62.dp)
                        .background(XtbColors.Surface, RoundedCornerShape(8.dp))
                        .padding(6.dp)
                ) {
                    val rsiS = slice(pa?.rsiSeries)
                    fun yR(v: Double) = size.height * (1f - (v / 100.0).toFloat())
                    drawLine(Color(0x66EF233C), Offset(0f, yR(70.0)), Offset(size.width, yR(70.0)), strokeWidth = 1.1f)
                    drawLine(Color(0x6622C55E), Offset(0f, yR(30.0)), Offset(size.width, yR(30.0)), strokeWidth = 1.1f)
                    val step = size.width / maxOf(1, rsiS.size).toFloat()
                    val path = Path()
                    var st = false
                    rsiS.forEachIndexed { idx, v ->
                        if (v != null) {
                            val x = idx * step + step / 2f
                            val y = yR(v)
                            if (!st) { path.moveTo(x, y); st = true } else path.lineTo(x, y)
                        }
                    }
                    if (st) drawPath(path, Color(0xFFFF384A), style = Stroke(2f))
                }
                }

                // 3) MACD Histogram (12, 26, 9)
                if ("MACD" in chartLayers) {
                Text("MACD Histogram (12, 26, 9)", style = MaterialTheme.typography.labelSmall, color = XtbColors.TextSecondary)
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(58.dp)
                        .background(XtbColors.Surface, RoundedCornerShape(8.dp))
                        .padding(6.dp)
                ) {
                    val mh = slice(pa?.macdHistSeries)
                    val maxAbs = maxOf(0.0001, mh.filterNotNull().maxOfOrNull { kotlin.math.abs(it) } ?: 1.0)
                    val mid = size.height / 2f
                    drawLine(Color(0xFF282838), Offset(0f, mid), Offset(size.width, mid), strokeWidth = 1f)
                    val step = size.width / maxOf(1, mh.size).toFloat()
                    mh.forEachIndexed { idx, v ->
                        if (v != null) {
                            val bh = ((v / maxAbs) * (mid - 3f)).toFloat()
                            drawRect(
                                if (v >= 0.0) Color(0xCC22C55E) else Color(0xCCE11D2E),
                                Offset(idx * step, if (v >= 0.0) mid - bh else mid),
                                Size(maxOf(2f, step * 0.6f), kotlin.math.abs(bh))
                            )
                        }
                    }
                }
                }

                // 4) Slow Stochastic (14, 3, 3)
                if ("Stochastic" in chartLayers) {
                Text("Slow Stochastic (14, 3, 3): %K(żółta) / %D(szara) · strefy 20 / 80", style = MaterialTheme.typography.labelSmall, color = XtbColors.TextSecondary)
                Canvas(
                    Modifier
                        .fillMaxWidth()
                        .height(62.dp)
                        .background(XtbColors.Surface, RoundedCornerShape(8.dp))
                        .padding(6.dp)
                ) {
                    val sk = slice(pa?.stochKSeries)
                    val sd = slice(pa?.stochDSeries)
                    fun yS(v: Double) = size.height * (1f - (v / 100.0).toFloat())
                    drawLine(Color(0x66EF233C), Offset(0f, yS(80.0)), Offset(size.width, yS(80.0)), strokeWidth = 1.1f)
                    drawLine(Color(0x6622C55E), Offset(0f, yS(20.0)), Offset(size.width, yS(20.0)), strokeWidth = 1.1f)
                    val step = size.width / maxOf(1, sk.size).toFloat()
                    fun plot(arr: List<Double?>, col: Color, w: Float) {
                        val path = Path()
                        var st = false
                        arr.forEachIndexed { idx, v ->
                            if (v != null) {
                                val x = idx * step + step / 2f
                                val y = yS(v)
                                if (!st) { path.moveTo(x, y); st = true } else path.lineTo(x, y)
                            }
                        }
                        if (st) drawPath(path, col, style = Stroke(w))
                    }
                    plot(sk, Color(0xFFF59E0B), 2f)
                    plot(sd, Color(0xFF94A3B8), 1.5f)
                }
                }

                // Siatka KPI jak na PC
                val kpis = listOf(
                    "Źródło świec" to "${source ?: "Auto"} (${candles.size})",
                    "Confluence / Trend" to "${snap?.confluenceScore ?: "-"}/100 · ${snap?.trendLabel ?: "-"}",
                    "RSI (14)" to fmt(snap?.rsi14),
                    "MACD / Sygnał" to "${fmt(snap?.macd)} / ${fmt(snap?.macdSignal)}",
                    "EMA 9 / EMA 21" to "${fmt(pa?.ema9)} / ${fmt(pa?.ema21)}",
                    "Stochastic %K / %D" to "${pa?.stochK?.let { "%.1f".format(it) } ?: "-"} / ${pa?.stochD?.let { "%.1f".format(it) } ?: "-"}",
                    "ADX (14) / +DI,-DI" to "${pa?.adx14?.let { "%.1f".format(it) } ?: "-"}${if (pa?.plusDI != null) " (${"%.1f".format(pa.plusDI)}/${"%.1f".format(pa.minusDI)})" else ""}",
                    "BB szerokość / Squeeze" to "${pa?.bbWidthPct?.let { "%.2f".format(it) } ?: "-"}%${if (pa?.bbSqueeze == true) " · SQUEEZE" else ""}",
                    "ATR (14) / Zmienność" to "${fmt(snap?.atr14)} (${snap?.atrPercent?.let { "%.2f".format(it) } ?: "-"}%)",
                    "Wsparcie / Opór (20)" to "${fmt(snap?.support20)} / ${fmt(snap?.resistance20)}",
                    "Fib 38.2% / 61.8%" to "${fmt(pa?.fib382)} / ${fmt(pa?.fib618)}",
                    "Ryzyko (ATR)" to (snap?.atrPercent?.let { if (it >= 3.2) "Wysokie" else if (it <= 1.25) "Niskie" else "Średnie" } ?: "-")
                )
                kpis.chunked(2).forEach { pair ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        pair.forEach { (lbl, valTxt) ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .background(XtbColors.Surface, RoundedCornerShape(8.dp))
                                    .padding(8.dp)
                            ) {
                                Text(lbl, style = MaterialTheme.typography.labelSmall, color = XtbColors.TextSecondary)
                                Text(valTxt, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = XtbColors.TextPrimary)
                            }
                        }
                        if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                    }
                }

                // Wykryte formacje cenowe
                val patterns = pa?.chartPatterns.orEmpty()
                if (patterns.isNotEmpty()) {
                    Text("Wykryte formacje cenowe", style = MaterialTheme.typography.labelMedium, color = XtbColors.TextPrimary)
                    patterns.take(4).forEach { p ->
                        val bCol = when (p.bias) {
                            "Bycza" -> Color(0xFF22C55E)
                            "Niedźwiedzia" -> Color(0xFFFF384A)
                            else -> Color(0xFFF59E0B)
                        }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(XtbColors.Surface, RoundedCornerShape(8.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(p.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = XtbColors.TextPrimary)
                                Text("${p.bias} · ${p.type}", style = MaterialTheme.typography.labelSmall, color = bCol)
                            }
                            Text(p.desc, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary)
                        }
                    }
                }

                if (!snap?.signals.isNullOrEmpty()) {
                    Text("Podsumowanie sygnałów", style = MaterialTheme.typography.labelMedium, color = XtbColors.TextPrimary)
                    snap!!.signals.forEach { s ->
                        Text("• $s", style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary)
                    }
                }

                Text("90 ostatnich świec · dane orientacyjne", style = MaterialTheme.typography.labelSmall, color = XtbColors.TextMuted)
            }
        }
    }
}

private fun calculateRsi(closes: List<Double>): Double? {
    if (closes.size < 15) return null
    val changes = closes.zipWithNext { a, b -> b - a }.takeLast(14)
    val gains = changes.filter { it > 0 }.sum() / 14.0
    val losses = changes.filter { it < 0 }.sum().let { -it } / 14.0
    if (losses == 0.0) return if (gains == 0.0) 50.0 else 100.0
    return 100.0 - (100.0 / (1.0 + gains / losses))
}

@Composable
private fun TechMetric(label: String, value: String, tint: Color, modifier: Modifier = Modifier) {
    Surface(modifier = modifier, color = XtbColors.Surface, shape = RoundedCornerShape(9.dp), border = BorderStroke(1.dp, XtbColors.Border)) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 7.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = XtbColors.TextMuted)
            Text(value, style = MaterialTheme.typography.labelLarge, color = tint, maxLines = 1)
        }
    }
}
