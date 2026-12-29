package pl.xtbanalyzer.app.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import org.json.JSONArray
import pl.xtbanalyzer.app.data.remote.MarketDataRepository
import pl.xtbanalyzer.app.domain.analysis.Candle
import pl.xtbanalyzer.app.domain.analysis.MegaTradingEngine
import pl.xtbanalyzer.app.domain.analysis.TechnicalIndicators
import pl.xtbanalyzer.app.ui.components.StatusPill
import pl.xtbanalyzer.app.ui.MainUiState
import pl.xtbanalyzer.app.ui.components.redBlackTextFieldColors
import pl.xtbanalyzer.app.ui.theme.XtbColors
import java.time.LocalDate

private enum class MegaTab(val label: String) {
    CHART("Wykres"),
    SCANNER("Skaner"),
    SIGNALS("Sygnały"),
    MACRO("Makro"),
    BACKTEST("Backtest"),
    REBALANCE("Portfel 5/25"),
    BONDS("Obligacje"),
    CALC("Kalkulator"),
    XTB_CALC("XTB Konto"),
    GUIDE("Pomoc")
}

private val SUITE_TICKERS = listOf(
    Triple("NVDA", "NVDA", "nvda.us"),
    Triple("AAPL", "AAPL", "aapl.us"),
    Triple("MSFT", "MSFT", "msft.us"),
    Triple("TSLA", "TSLA", "tsla.us"),
    Triple("META", "META", "meta.us"),
    Triple("AMZN", "AMZN", "amzn.us"),
    Triple("XTB.PL", "XTB.WA", "xtb"),
    Triple("CDR.PL", "CDR.WA", "cdr"),
    Triple("PKO.PL", "PKO.WA", "pko"),
    Triple("PKN.PL", "PKN.WA", "pkn"),
    Triple("LPP.PL", "LPP.WA", "lpp"),
    Triple("ALE.PL", "ALE.WA", "ale"),
    Triple("US500", "^GSPC", "^spx"),
    Triple("US100", "^NDX", "^ndq"),
    Triple("DE40", "^GDAXI", "^dax"),
    Triple("WIG20", "^WIG20", "wig20"),
    Triple("GOLD", "GC=F", "xauusd"),
    Triple("SILVER", "SI=F", "xagusd"),
    Triple("OIL", "CL=F", "cl.f"),
    Triple("CSPX.UK", "CSPX.L", "cspx.uk"),
    Triple("EUNL.DE", "EUNL.DE", "eunl.de"),
    Triple("EURPLN", "EURPLN=X", "eurpln"),
    Triple("EURUSD", "EURUSD=X", "eurusd"),
    Triple("BTC", "BTC-USD", "btc.v"),
    Triple("ETH", "ETH-USD", "eth.v")
)

@Composable
fun MegaSuiteScreen(uiState: MainUiState) {
    var activeTab by remember { mutableStateOf(MegaTab.CHART) }
    var isRealMode by remember { mutableStateOf(false) }
    var showRealConfirm by remember { mutableStateOf(false) }
    val repo = remember { MarketDataRepository() }
    val appTickers = remember(uiState.instruments) {
        uiState.instruments.mapNotNull { instrument ->
            val yahoo = instrument.yahooSymbol?.takeIf { it.isNotBlank() } ?: instrument.xtbSymbol.takeIf { it.isNotBlank() }
            yahoo?.let { Triple(instrument.xtbSymbol, it, instrument.stooqCode.orEmpty()) }
        }.ifEmpty { SUITE_TICKERS }
    }

    if (showRealConfirm) {
        AlertDialog(
            onDismissRequest = { showRealConfirm = false },
            containerColor = XtbColors.Surface,
            title = { Text("Przełączenie na tryb REAL", color = XtbColors.TextPrimary) },
            text = {
                Text(
                    "Tryb REAL oznacza wyłącznie etykiety kalkulacji i symulacji. Aplikacja nie składa automatycznych zleceń ani nie łączy się z kontem transakcyjnym XTB. Czy potwierdzasz świadomość ryzyka utraty kapitału?",
                    color = XtbColors.TextSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = { isRealMode = true; showRealConfirm = false },
                    colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red)
                ) { Text("Potwierdzam") }
            },
            dismissButton = {
                TextButton(onClick = { isRealMode = false; showRealConfirm = false }) {
                    Text("Zostań w DEMO", color = XtbColors.TextSecondary)
                }
            }
        )
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(XtbColors.Background)
    ) {
        item {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Narzędzia XTB", style = MaterialTheme.typography.headlineSmall)
                    Text("Pełny pakiet analityczny v3.2", style = MaterialTheme.typography.bodySmall)
                }
                StatusPill(
                    text = if (isRealMode) "TRYB REAL" else "TRYB DEMO",
                    textColor = if (isRealMode) Color.White else XtbColors.Positive,
                    backgroundColor = if (isRealMode) XtbColors.Red else XtbColors.PositiveBg
                )
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = if (isRealMode) XtbColors.RedDarkContainer else XtbColors.Surface,
                border = BorderStroke(1.dp, if (isRealMode) XtbColors.Red else XtbColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (isRealMode) "Aktywny tryb oznaczeń REAL" else "Domyślny tryb DEMO",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            "Aplikacja działa analitycznie i nie składa zleceń.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = isRealMode,
                        onCheckedChange = { checked ->
                            if (checked) showRealConfirm = true else isRealMode = false
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = XtbColors.Red,
                            uncheckedThumbColor = XtbColors.Positive,
                            uncheckedTrackColor = XtbColors.Border
                        )
                    )
                }
            }
        }

        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                MegaTab.entries.forEach { tab ->
                    FilterChip(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        label = { Text(tab.label, fontWeight = FontWeight.SemiBold) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = XtbColors.Red,
                            selectedLabelColor = Color.White,
                            containerColor = XtbColors.Surface,
                            labelColor = XtbColors.TextSecondary
                        )
                    )
                }
            }
        }

        item {
            when (activeTab) {
                MegaTab.CHART -> ChartModuleCard(repo, appTickers)
                MegaTab.SCANNER -> ScannerModuleCard(repo, appTickers)
                MegaTab.SIGNALS -> SignalsModuleCard()
                MegaTab.MACRO -> MacroModuleCard()
                MegaTab.BACKTEST -> BacktestModuleCard(repo, appTickers)
                MegaTab.REBALANCE -> RebalanceModuleCard()
                MegaTab.BONDS -> BondsModuleCard()
                MegaTab.CALC -> CalcAndJournalCard()
                MegaTab.XTB_CALC -> XtbCalcModuleCard(repo, isRealMode)
                MegaTab.GUIDE -> GuideModuleCard()
            }
        }
    }
}

@Composable
private fun ChartModuleCard(repo: MarketDataRepository, tickers: List<Triple<String, String, String>>) {
    val scope = rememberCoroutineScope()
    var selectedTicker by remember(tickers) { mutableStateOf(tickers.firstOrNull()?.first.orEmpty()) }
    var tickerQuery by remember { mutableStateOf("") }
    var selectedRange by remember { mutableStateOf("6mo") }
    var selectedSource by remember { mutableStateOf("auto") }
    var candles by remember { mutableStateOf<List<Candle>>(emptyList()) }
    var lastSourceLabel by remember { mutableStateOf("") }
    var status by remember { mutableStateOf("Wybierz instrument, źródło oraz zakres i pobierz świece.") }
    var loading by remember { mutableStateOf(false) }
    var showSma by remember { mutableStateOf(true) }
    var showEma by remember { mutableStateOf(true) }
    var showBb by remember { mutableStateOf(true) }
    var showFib by remember { mutableStateOf(true) }
    var showSr by remember { mutableStateOf(true) }
    var showPatterns by remember { mutableStateOf(true) }
    var zoomBars by remember { mutableStateOf(0) }
    val ranges = listOf("1d" to "1D", "5d" to "5D", "1mo" to "1M", "3mo" to "3M", "6mo" to "6M", "1y" to "1R", "5y" to "5L", "max" to "MAX")
    val sources = listOf("auto" to "Auto", "yahoo" to "Yahoo", "stooq" to "Stooq", "binance" to "Binance", "kraken" to "Kraken", "coinbase" to "Coinbase", "bitstamp" to "Bitstamp", "okx" to "OKX", "coingecko" to "CoinGecko", "frankfurter" to "ECB FX")
    val visibleTickers = tickers.filter { it.first.contains(tickerQuery, ignoreCase = true) }

    ModuleCard("Wykres świecowy i analiza techniczna", "Pełny wykres jak na PC: SMA, EMA, Bollinger, Fibonacci, S/R, formacje, RSI, MACD, Stochastic i ADX.") {
        OutlinedTextField(value = tickerQuery, onValueChange = { tickerQuery = it }, singleLine = true, label = { Text("Znajdź dowolną spółkę z Rynku") }, modifier = Modifier.fillMaxWidth(), colors = redBlackTextFieldColors())
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            visibleTickers.forEach { (label, _, _) ->
                FilterChip(
                    selected = selectedTicker == label,
                    onClick = { selectedTicker = label },
                    label = { Text(label) }
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            sources.forEach { (id, lbl) ->
                FilterChip(
                    selected = selectedSource == id,
                    onClick = { selectedSource = id },
                    label = { Text(lbl) }
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            ranges.forEach { (id, lbl) ->
                FilterChip(
                    selected = selectedRange == id,
                    onClick = { selectedRange = id },
                    label = { Text(lbl) }
                )
            }
        }
        Button(
            onClick = {
                val (label, ySym, sSym) = tickers.firstOrNull { it.first == selectedTicker } ?: tickers.first()
                loading = true
                status = "Pobieram świece $label ($selectedSource / $selectedRange)..."
                scope.launch {
                    val (list, src) = repo.fetchCandleHistory(ySym, sSym, selectedRange, if (selectedRange == "max") 400 else 180, preferredSource = selectedSource)
                    candles = list
                    lastSourceLabel = src
                    loading = false
                    status = if (list.isEmpty()) {
                        "Nie udało się pobrać świec dla $label."
                    } else {
                        "Rynek rzeczywisty: $src · ${list.first().date} — ${list.last().date} (${list.size} świec)"
                    }
                }
            },
            enabled = !loading,
            colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (loading) "Ładowanie..." else "Pobierz wykres", fontWeight = FontWeight.SemiBold) }

        if (candles.size >= 5) {
            val paFull = remember(candles) { MegaTradingEngine.analyzeChartPatterns(candles) }
            val snap = remember(candles) { TechnicalIndicators.calculate(candles) }
            val startOff = remember(candles, zoomBars) {
                if (zoomBars > 0 && candles.size > zoomBars) candles.size - zoomBars else 0
            }
            val visCandles = remember(candles, startOff) { candles.subList(startOff, candles.size) }
            fun <T> sliceS(list: List<T>?): List<T> = if (list == null || startOff >= list.size) emptyList() else list.subList(startOff, list.size)

            // Przełączniki warstw wykresu jak na PC
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                FilterChip(selected = showSma, onClick = { showSma = !showSma }, label = { Text("SMA 20/50") })
                FilterChip(selected = showEma, onClick = { showEma = !showEma }, label = { Text("EMA 9/21") })
                FilterChip(selected = showBb, onClick = { showBb = !showBb }, label = { Text("Bollinger") })
                FilterChip(selected = showFib, onClick = { showFib = !showFib }, label = { Text("Fibonacci") })
                FilterChip(selected = showSr, onClick = { showSr = !showSr }, label = { Text("S/R") })
                FilterChip(selected = showPatterns, onClick = { showPatterns = !showPatterns }, label = { Text("Formacje") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                listOf(0 to "Wszystkie", 60 to "Ostatnie 60", 120 to "Ostatnie 120").forEach { (z, lbl) ->
                    FilterChip(selected = zoomBars == z, onClick = { zoomBars = z }, label = { Text(lbl) })
                }
            }

            // 1) Główny wykres świecowy (grid, Fib, S/R, BB, SMA, EMA, formacje, znaczniki)
            Text(
                "Świece: SMA20(żółta) · SMA50(błękit) · EMA9(fiolet) · EMA21(róż) · Fib(złota)",
                style = MaterialTheme.typography.labelSmall,
                color = XtbColors.TextSecondary
            )
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(255.dp)
                    .background(XtbColors.Background, RoundedCornerShape(8.dp))
                    .padding(horizontal = 6.dp, vertical = 10.dp)
            ) {
                val nonNeg = visCandles.all { it.low >= 0.0 }
                val bbU = sliceS(paFull?.bbUpperSeries)
                val bbL = sliceS(paFull?.bbLowerSeries)
                var minP = visCandles.minOf { it.low }
                var maxP = visCandles.maxOf { it.high }
                if (showBb) {
                    bbL.filterNotNull().minOrNull()?.let { minP = minOf(minP, if (nonNeg) maxOf(0.0, it) else it) }
                    bbU.filterNotNull().maxOrNull()?.let { maxP = maxOf(maxP, it) }
                }
                val rawSpan = (maxP - minP).takeIf { it > 0.0 } ?: 1.0
                minP = if (nonNeg) maxOf(0.0, minP - rawSpan * 0.05) else minP - rawSpan * 0.05
                maxP += rawSpan * 0.06
                val span = (maxP - minP).takeIf { it > 0.0 } ?: 1.0
                fun yOf(p: Double): Float = size.height * (1f - ((p - minP) / span).toFloat())
                val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)

                // Siatka pozioma
                for (g in 0..4) {
                    val gy = size.height * g / 4f
                    drawLine(Color(0xFF1E1E2A), Offset(0f, gy), Offset(size.width, gy), strokeWidth = 1f)
                }

                // Poziomy Fibonacciego
                if (showFib) {
                    paFull?.fibLevels?.forEach { (lbl, lv) ->
                        if (lv in minP..maxP) {
                            val isKey = lbl == "38.2%" || lbl == "50%" || lbl == "61.8%"
                            drawLine(
                                if (isKey) Color(0x99F59E0B) else Color(0x4494A3B8),
                                Offset(0f, yOf(lv)), Offset(size.width, yOf(lv)),
                                strokeWidth = if (isKey) 1.6f else 1f,
                                pathEffect = dash
                            )
                        }
                    }
                }

                // Klastrowane S/R
                if (showSr) {
                    paFull?.srLevels?.forEach { (px, _, typ) ->
                        if (px in minP..maxP) {
                            drawLine(
                                if (typ == "Opór") Color(0x80EF233C) else Color(0x8022C55E),
                                Offset(0f, yOf(px)), Offset(size.width, yOf(px)),
                                strokeWidth = 1.5f, pathEffect = dash
                            )
                        }
                    }
                }

                val step = size.width / visCandles.size.toFloat()
                fun drawSeries(arr: List<Double?>, color: Color, width: Float) {
                    val path = Path(); var started = false
                    arr.forEachIndexed { idx, v ->
                        if (v != null) {
                            val vv = if (nonNeg) maxOf(0.0, v) else v
                            val x = idx * step + step / 2f; val y = yOf(vv)
                            if (!started) { path.moveTo(x, y); started = true } else path.lineTo(x, y)
                        }
                    }
                    if (started) drawPath(path, color = color, style = Stroke(width = width))
                }

                if (showBb) {
                    drawSeries(bbU, Color(0x70A6A6B2), 1.4f)
                    drawSeries(bbL, Color(0x70A6A6B2), 1.4f)
                }

                // Świece OHLC
                visCandles.forEachIndexed { i, c ->
                    val cx = i * step + step / 2f
                    val col = if (c.close >= c.open) Color(0xFF22C55E) else Color(0xFFEF233C)
                    drawLine(col, Offset(cx, yOf(c.high)), Offset(cx, yOf(c.low)), strokeWidth = 1.7f)
                    val top = minOf(yOf(c.open), yOf(c.close))
                    val h = maxOf(2f, kotlin.math.abs(yOf(c.close) - yOf(c.open)))
                    drawRect(col, Offset(cx - step * 0.3f, top), Size(maxOf(2f, step * 0.6f), h))
                }

                if (showSma) {
                    drawSeries(sliceS(paFull?.sma20Series), Color(0xFFF59E0B), 2.2f)
                    drawSeries(sliceS(paFull?.sma50Series), Color(0xFF38BDF8), 2.2f)
                }
                if (showEma) {
                    drawSeries(sliceS(paFull?.ema9Series), Color(0xFFA78BFA), 2f)
                    drawSeries(sliceS(paFull?.ema21Series), Color(0xFFEC4899), 2f)
                }

                // Nakładki formacji cenowych (M, W, RGR, Trójkąt, Klin, Flaga)
                if (showPatterns) {
                    paFull?.chartPatterns?.forEach { pat ->
                        val pts = pat.points.map { (i, p) -> (i - startOff) to p }.filter { it.first in visCandles.indices }
                        if (pts.size >= 2) {
                            val col = when (pat.bias) {
                                "Bycza" -> Color(0xFF22C55E)
                                "Niedźwiedzia" -> Color(0xFFFF384A)
                                else -> Color(0xFFFBBF24)
                            }
                            val pPath = Path()
                            pts.forEachIndexed { k, (idx, price) ->
                                val x = idx * step + step / 2f; val y = yOf(price)
                                if (k == 0) pPath.moveTo(x, y) else pPath.lineTo(x, y)
                                drawCircle(col, radius = 4.5f, center = Offset(x, y))
                            }
                            drawPath(pPath, color = col, style = Stroke(width = 2.6f, pathEffect = dash))
                        }
                    }
                    // Kropki świecowych formacji
                    paFull?.candleMarkers?.forEach { (i, _, bias) ->
                        val idx = i - startOff
                        if (idx in visCandles.indices) {
                            val c = visCandles[idx]
                            val col = if (bias == "Bycza") Color(0xFF22C55E) else if (bias == "Niedźwiedzia") Color(0xFFFF384A) else Color(0xFF94A3B8)
                            val cy = if (bias == "Bycza") minOf(size.height - 4f, yOf(c.low) + 8f) else maxOf(4f, yOf(c.high) - 8f)
                            drawCircle(col, radius = 3.5f, center = Offset(idx * step + step / 2f, cy))
                        }
                    }
                }

                // Linia ostatniego kursu
                val ly = yOf(visCandles.last().close)
                drawLine(Color(0x99FFFFFF), Offset(0f, ly), Offset(size.width, ly), strokeWidth = 1.2f, pathEffect = dash)
            }

            // 2) RSI (14)
            Text("RSI (14): wykupienie >70 / wyprzedanie <30", style = MaterialTheme.typography.labelSmall, color = XtbColors.TextSecondary)
            Canvas(modifier = Modifier.fillMaxWidth().height(74.dp).background(XtbColors.Background, RoundedCornerShape(8.dp)).padding(6.dp)) {
                val rsiS = sliceS(paFull?.rsiSeries)
                fun yR(v: Double) = size.height * (1f - (v / 100.0).toFloat())
                drawLine(Color(0x55EF233C), Offset(0f, yR(70.0)), Offset(size.width, yR(70.0)), strokeWidth = 1.2f)
                drawLine(Color(0x5522C55E), Offset(0f, yR(30.0)), Offset(size.width, yR(30.0)), strokeWidth = 1.2f)
                val step = size.width / maxOf(1, rsiS.size).toFloat()
                val path = Path(); var st = false
                rsiS.forEachIndexed { idx, v ->
                    if (v != null) {
                        val x = idx * step + step / 2f; val y = yR(v)
                        if (!st) { path.moveTo(x, y); st = true } else path.lineTo(x, y)
                    }
                }
                if (st) drawPath(path, Color(0xFFFF384A), style = Stroke(2.2f))
            }

            // 3) MACD Histogram (12, 26, 9)
            Text("MACD Histogram (12, 26, 9)", style = MaterialTheme.typography.labelSmall, color = XtbColors.TextSecondary)
            Canvas(modifier = Modifier.fillMaxWidth().height(64.dp).background(XtbColors.Background, RoundedCornerShape(8.dp)).padding(6.dp)) {
                val mh = sliceS(paFull?.macdHistSeries)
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

            // 4) Slow Stochastic (14, 3, 3)
            Text("Slow Stochastic (14, 3, 3): %K(żółta) / %D(szara) · strefy 20 / 80", style = MaterialTheme.typography.labelSmall, color = XtbColors.TextSecondary)
            Canvas(modifier = Modifier.fillMaxWidth().height(68.dp).background(XtbColors.Background, RoundedCornerShape(8.dp)).padding(6.dp)) {
                val sk = sliceS(paFull?.stochKSeries)
                val sd = sliceS(paFull?.stochDSeries)
                fun yS(v: Double) = size.height * (1f - (v / 100.0).toFloat())
                drawLine(Color(0x50EF233C), Offset(0f, yS(80.0)), Offset(size.width, yS(80.0)), strokeWidth = 1.1f)
                drawLine(Color(0x5022C55E), Offset(0f, yS(20.0)), Offset(size.width, yS(20.0)), strokeWidth = 1.1f)
                val step = size.width / maxOf(1, sk.size).toFloat()
                fun plot(arr: List<Double?>, col: Color, w: Float) {
                    val path = Path(); var st = false
                    arr.forEachIndexed { idx, v ->
                        if (v != null) {
                            val x = idx * step + step / 2f; val y = yS(v)
                            if (!st) { path.moveTo(x, y); st = true } else path.lineTo(x, y)
                        }
                    }
                    if (st) drawPath(path, col, style = Stroke(w))
                }
                plot(sk, Color(0xFFF59E0B), 2f)
                plot(sd, Color(0xFF94A3B8), 1.6f)
            }

            // Siatka KPI jak na PC
            val kpis = listOf(
                "Źródło świec" to "$lastSourceLabel (${candles.size})",
                "Confluence / Trend" to "${snap?.confluenceScore ?: "-"}/100 · ${snap?.trendLabel ?: "-"}",
                "RSI (14)" to "${snap?.rsi14 ?: "-"}",
                "MACD / Sygnał" to "${snap?.macd ?: "-"} / ${snap?.macdSignal ?: "-"}",
                "EMA 9 / EMA 21" to "${paFull?.ema9 ?: "-"} / ${paFull?.ema21 ?: "-"}",
                "Stochastic %K / %D" to "${paFull?.stochK ?: "-"} / ${paFull?.stochD ?: "-"}",
                "ADX (14) / +DI,-DI" to "${paFull?.adx14 ?: "-"}${if (paFull?.plusDI != null) " (${paFull.plusDI}/${paFull.minusDI})" else ""}",
                "BB szerokość / Squeeze" to "${paFull?.bbWidthPct ?: "-"}%${if (paFull?.bbSqueeze == true) " · SQUEEZE" else ""}",
                "ATR (14) / Zmienność" to "${snap?.atr14 ?: "-"} (${snap?.atrPercent ?: "-"}%)",
                "Wsparcie / Opór (20)" to "${snap?.support20 ?: "-"} / ${snap?.resistance20 ?: "-"}",
                "Fib 38.2% / 61.8%" to "${paFull?.fib382 ?: "-"} / ${paFull?.fib618 ?: "-"}",
                "Ryzyko (ATR)" to (snap?.atrPercent?.let { if (it >= 3.2) "Wysokie" else if (it <= 1.25) "Niskie" else "Średnie" } ?: "-")
            )
            kpis.chunked(2).forEach { pair ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    pair.forEach { (lbl, valTxt) ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .background(XtbColors.Background, RoundedCornerShape(8.dp))
                                .padding(8.dp)
                        ) {
                            Text(lbl, style = MaterialTheme.typography.labelSmall, color = XtbColors.TextSecondary)
                            Text(valTxt, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = XtbColors.TextPrimary)
                        }
                    }
                }
            }

            // Formacje cenowe
            Text("Wykryte formacje cenowe (M, W, RGR, Trójkąt, Klin, Flaga)", style = MaterialTheme.typography.labelMedium, color = XtbColors.TextPrimary)
            if (paFull?.chartPatterns.isNullOrEmpty()) {
                Text("Brak wyraźnej formacji cenowej na bieżącym oknie świec.", style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary)
            } else {
                paFull!!.chartPatterns.forEach { p ->
                    val bCol = if (p.bias == "Bycza") Color(0xFF22C55E) else if (p.bias == "Niedźwiedzia") Color(0xFFFF384A) else Color(0xFFF59E0B)
                    Column(
                        modifier = Modifier.fillMaxWidth().background(XtbColors.Background, RoundedCornerShape(8.dp)).padding(9.dp),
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

            // Formacje świecowe
            Text("Ostatnie formacje świecowe", style = MaterialTheme.typography.labelMedium, color = XtbColors.TextPrimary)
            if (paFull?.candlestickPatterns.isNullOrEmpty()) {
                Text("Brak charakterystycznych świec w ostatnich 60 słupkach.", style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary)
            } else {
                paFull!!.candlestickPatterns.reversed().take(6).forEach { p ->
                    val bCol = if (p.bias == "Bycza") Color(0xFF22C55E) else if (p.bias == "Niedźwiedzia") Color(0xFFFF384A) else XtbColors.TextSecondary
                    Text("• [${p.bias}] ${p.name}: ${p.desc}", style = MaterialTheme.typography.bodySmall, color = bCol)
                }
            }

            // Klastrowane S/R
            if (!paFull?.srLevels.isNullOrEmpty()) {
                Text("Klastrowane poziomy S/R:", style = MaterialTheme.typography.labelMedium, color = XtbColors.TextPrimary)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    paFull!!.srLevels.forEach { (px, cnt, typ) ->
                        StatusPill(
                            text = "$typ $px (${cnt}×)",
                            textColor = if (typ == "Opór") XtbColors.RedBright else Color(0xFF4ADE80),
                            backgroundColor = if (typ == "Opór") Color(0x33EF233C) else Color(0x3322C55E)
                        )
                    }
                }
            }
            if (snap != null && snap.signals.isNotEmpty()) {
                Text("Podsumowanie sygnałów:", style = MaterialTheme.typography.labelMedium, color = XtbColors.TextPrimary)
                snap.signals.forEach { s ->
                    Text("• $s", style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary)
                }
            }
        }
        Text(status, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary)
    }
}

@Composable
private fun ScannerModuleCard(repo: MarketDataRepository, tickers: List<Triple<String, String, String>>) {
    val scope = rememberCoroutineScope()
    val holiday = remember { MegaTradingEngine.isMarketHoliday() }
    var out by remember { mutableStateOf("Kliknij Skanuj, aby sprawdzić RSI, SlowStoch i poziomy tygodniowe S/R.") }
    var running by remember { mutableStateOf(false) }

    ModuleCard("Skaner Multi-Ticker", "Kalendarz USA: ${holiday.second} (dziś: ${LocalDate.now()}).") {
        Button(
            onClick = {
                running = true
                out = "Skanowanie 6 instrumentów..."
                scope.launch {
                    val lines = mutableListOf<String>()
                    tickers.take(6).forEach { (label, ySym, sSym) ->
                        val (candles, src) = repo.fetchCandleHistory(ySym, sSym, "d", 70)
                        if (candles.size < 20) {
                            lines.add("[BRAK] $label ($src)")
                        } else {
                            val snap = TechnicalIndicators.calculate(candles)
                            val (sk, _) = MegaTradingEngine.computeSlowStoch(candles)
                            val (ws, wr) = MegaTradingEngine.weeklySupportResistance(candles)
                            val sig = when {
                                (snap?.rsi14 ?: 50.0) <= 36.0 -> "BUY"
                                (snap?.rsi14 ?: 50.0) >= 66.0 -> "SELL"
                                else -> "NEUTRAL"
                            }
                            lines.add("[$sig] $label | ${snap?.lastClose ?: "-"} | RSI ${snap?.rsi14 ?: "-"} | StochK ${sk ?: "-"} | S/R ${ws ?: "-"}/${wr ?: "-"}")
                        }
                    }
                    out = lines.joinToString("\n")
                    running = false
                }
            },
            enabled = !running,
            colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (running) "Skanuję..." else "Skanuj rynek teraz", fontWeight = FontWeight.SemiBold) }
        Text(out, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextPrimary)
    }
}

@Composable
private fun MacroModuleCard() {
    var jsonInput by remember {
        mutableStateOf(
            "[\n" +
                "  {\"title\":\"NFP USA\",\"currency\":\"USD\",\"betterUp\":true,\"actual\":250,\"forecast\":180},\n" +
                "  {\"title\":\"CPI EUR\",\"currency\":\"EUR\",\"betterUp\":false,\"actual\":2.9,\"forecast\":2.2},\n" +
                "  {\"title\":\"Stopa NBP\",\"currency\":\"PLN\",\"betterUp\":true,\"actual\":5.25,\"forecast\":5.00}\n" +
                "]"
        )
    }
    var out by remember { mutableStateOf<String?>(null) }

    ModuleCard("BullsAndBears: Kalendarz Makro", "Edytowalne publikacje (z filtrem unikalnych par walutowych).") {
        OutlinedTextField(
            value = jsonInput,
            onValueChange = { jsonInput = it },
            label = { Text("Wydarzenia (JSON)") },
            minLines = 4,
            colors = redBlackTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = {
                out = runCatching {
                    val arr = JSONArray(jsonInput)
                    val events = (0 until arr.length()).map { i ->
                        val o = arr.getJSONObject(i)
                        val dirOpt = if (o.has("betterUp")) o.optBoolean("betterUp") else null
                        MegaTradingEngine.resolveMacroEvent(
                            title = o.optString("title", "Wydarzenie"),
                            country = o.optString("country", ""),
                            currency = o.optString("currency", ""),
                            betterUp = dirOpt,
                            actual = o.optDouble("actual", 0.0),
                            forecast = o.optDouble("forecast", 0.0)
                        )
                    }
                    val res = MegaTradingEngine.scoreMacroEvents(events)
                    "BULL: ${res.bullCurrencies.joinToString(", ").ifBlank { "brak" }}\n" +
                        "BEAR: ${res.bearCurrencies.joinToString(", ").ifBlank { "brak" }}\n" +
                        "Unikalne pary:\n" + res.uniquePairs.entries.joinToString("\n") { "- ${it.key}: ${it.value}" }.ifBlank { "brak" }
                }.getOrElse { "Błąd formatu JSON: ${it.message}" }
            },
            colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Przelicz siłę walut", fontWeight = FontWeight.SemiBold) }
        OutlinedButton(
            onClick = {
                val cc = MegaTradingEngine.countryCurrencies.entries.joinToString(", ") { "${it.key}->${it.value}" }
                val dirs = MegaTradingEngine.macroDirections.entries.joinToString("\n") { "- ${it.key}: ${it.value}" }
                out = "WALUTY KRAJÓW:\n$cc\n\nKIERUNKI (${MegaTradingEngine.macroDirections.size}):\n$dirs"
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Słownik makro (kierunki i waluty)") }
        if (out != null) Text(out!!, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextPrimary)
    }
}

@Composable
private fun BacktestModuleCard(repo: MarketDataRepository, tickers: List<Triple<String, String, String>>) {
    val scope = rememberCoroutineScope()
    var selectedTicker by remember(tickers) { mutableStateOf(tickers.firstOrNull()?.first.orEmpty()) }
    var tickerQuery by remember { mutableStateOf("") }
    var strategy by remember { mutableStateOf("rsi_bb") }
    var curve by remember { mutableStateOf<List<Double>>(emptyList()) }
    var out by remember { mutableStateOf<String?>(null) }
    var running by remember { mutableStateOf(false) }

    val strategies = listOf("rsi_bb" to "RSI+BB", "rsi_cross" to "RSI Cross", "contrarian" to "Contrarian", "sma_cross" to "SMA 10/30")
    val visibleTickers = tickers.filter { it.first.contains(tickerQuery, ignoreCase = true) }

    ModuleCard("Backtester i krzywa kapitału", "Testuje strategię na pobranych świecach. Bez wystarczających danych wynik nie jest liczony.") {
        OutlinedTextField(value = tickerQuery, onValueChange = { tickerQuery = it }, singleLine = true, label = { Text("Znajdź dowolną spółkę z Rynku") }, modifier = Modifier.fillMaxWidth(), colors = redBlackTextFieldColors())
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            visibleTickers.forEach { (label, _, _) ->
                FilterChip(selected = selectedTicker == label, onClick = { selectedTicker = label }, label = { Text(label) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            strategies.forEach { (id, lbl) ->
                FilterChip(selected = strategy == id, onClick = { strategy = id }, label = { Text(lbl) })
            }
        }
        Button(
            onClick = {
                running = true
                val (label, ySym, sSym) = tickers.firstOrNull { it.first == selectedTicker } ?: tickers.first()
                scope.launch {
                    val (liveCandles, src) = repo.fetchCandleHistory(ySym, sSym, "d", 180)
                    val r = if (liveCandles.size >= 35) MegaTradingEngine.backtestStrategy(liveCandles, strategy) else null
                    val bms = MegaTradingEngine.compareBenchmarks(r?.totalReturnPct ?: 0.0)
                    curve = r?.equityCurve.orEmpty()
                    out = if (r == null) "Brak wyniku: źródło $src zwróciło ${liveCandles.size} świec; potrzeba co najmniej 35 rzeczywistych świec. Sprawdź symbol lub źródło danych." else {
                        "Źródło: $label ($src, ${liveCandles.size} świec)\nStrategia $strategy: ${r.totalReturnPct}% | Kup i trzymaj: ${r.buyAndHoldPct}%\nMax obsunięcie: -${r.maxDrawdownPct}% | Trafność: ${r.winRatePct}% (${r.tradesCount} transakcji)\n\n" +
                            "Benchmarki (1 rok, ref.):\n" + bms.joinToString("\n") { "- ${it.first}: ${it.second}%" }
                    }
                    running = false
                }
            },
            enabled = !running,
            colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) { Text(if (running) "Liczenie..." else "Uruchom backtest", fontWeight = FontWeight.SemiBold) }

        if (curve.size >= 3) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(120.dp)
                    .background(XtbColors.Background, RoundedCornerShape(8.dp))
                    .padding(8.dp)
            ) {
                val mn = curve.minOrNull() ?: 0.0
                val mx = curve.maxOrNull() ?: 1.0
                val sp = (mx - mn).takeIf { it > 0.0 } ?: 1.0
                val path = Path()
                curve.forEachIndexed { idx, v ->
                    val x = size.width * idx / (curve.size - 1).toFloat()
                    val y = size.height * (1f - ((v - mn) / sp).toFloat())
                    if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color = XtbColors.RedBright, style = Stroke(width = 3f))
            }
        }
        OutlinedButton(
            onClick = {
                running = true
                val (label, ySym, sSym) = tickers.firstOrNull { it.first == selectedTicker } ?: tickers.first()
                scope.launch {
                    val (liveCandles, src) = repo.fetchCandleHistory(ySym, sSym, "d", 260)
                    if (liveCandles.size < 35) {
                        out = "Brak rankingu: źródło $src zwróciło ${liveCandles.size} świec; potrzeba co najmniej 35 rzeczywistych świec."
                    } else {
                        val ranked = MegaTradingEngine.compareAllStrategies(liveCandles)
                        out = "RANKING 4 STRATEGII (OOS 70/30) — $label ($src, ${liveCandles.size} świec):\n" + ranked.mapIndexed { idx, r ->
                            "${idx + 1}. ${r.strategy}: ${r.totalReturnPct}% | IS:${r.inSampleReturnPct ?: "-"}% OOS:${r.outOfSampleReturnPct ?: "-"}% | DD:-${r.maxDrawdownPct}% | WR:${r.winRatePct}%"
                        }.joinToString("\n")
                    }
                    running = false
                }
            },
            enabled = !running,
            modifier = Modifier.fillMaxWidth()
        ) { Text("Porównaj 4 strategie (OOS 70/30)") }
        if (out != null) Text(out!!, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextPrimary)
    }
}

@Composable
private fun SignalsModuleCard() {
    var signalText by remember {
        mutableStateOf("XAUUSD BUY\nENTRADA: 2630\nSL: 2615\nTP1: 2635\nTP2: 2645\nTP3: 2660")
    }
    var parsedInfo by remember { mutableStateOf<String?>(null) }

    ModuleCard("K1NGBOT: Parser Telegram + Trailing SL", "Break-Even +0.03% na TP1, Trailing na TP2+.") {
        OutlinedTextField(
            value = signalText,
            onValueChange = { signalText = it },
            label = { Text("Wklej sygnał (XAUUSD / GOLD / EURUSD / BITCOIN)") },
            minLines = 4,
            colors = redBlackTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        Button(
            onClick = {
                val p = MegaTradingEngine.parseTelegramSignal(signalText)
                parsedInfo = if (p == null) {
                    "Nie rozpoznano formatu sygnału."
                } else {
                    val tp1 = MegaTradingEngine.calculateFamilyTrailingStop(p.side, p.entry, p.takeProfits.first(), p.stopLoss)
                    val tp2 = MegaTradingEngine.calculateFamilyTrailingStop(p.side, p.entry, p.takeProfits.getOrElse(1) { p.takeProfits.first() }, tp1.newStopLoss)
                    "Symbol: ${p.symbol} | ${p.side} @ ${p.entry} | SL: ${p.stopLoss}\n" +
                        "Poziomy TP (${p.takeProfits.size}): ${p.takeProfits.joinToString(", ")}\n" +
                        "Po ${tp1.stage} -> Nowy SL: ${tp1.newStopLoss}\n" +
                        "Po ${tp2.stage} -> Nowy SL: ${tp2.newStopLoss}"
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Parsuj i oblicz Trailing SL", fontWeight = FontWeight.SemiBold) }
        OutlinedButton(
            onClick = {
                val p = MegaTradingEngine.parseTelegramSignal(signalText)
                parsedInfo = if (p == null) "Nie rozpoznano sygnału do grupowania." else {
                    val pos = p.takeProfits.mapIndexed { idx, tp ->
                        MegaTradingEngine.OrderPositionInput(1001 + idx, p.symbol, p.side, p.entry, tp, p.stopLoss, 0.01, "KING_${p.entry}_TP${idx + 1}")
                    }
                    val fams = MegaTradingEngine.groupOrderFamilies(pos)
                    fams.joinToString("\n") { f ->
                        "Rodzina ${f.familyKey} (${f.count} zlec., vol ${f.totalVolume}) -> ${f.nextStage}, SL=${f.suggestedSl}"
                    }
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Grupuj rodziny zleceń (TP1/TP2/TP3)") }
        if (parsedInfo != null) Text(parsedInfo!!, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextPrimary)
    }
}

@Composable
private fun RebalanceModuleCard() {
    var akcje by remember { mutableStateOf("4000") }
    var wAkcje by remember { mutableStateOf("60") }
    var obligacje by remember { mutableStateOf("6000") }
    var wObl by remember { mutableStateOf("30") }
    var zloto by remember { mutableStateOf("1000") }
    var wZloto by remember { mutableStateOf("10") }
    var cash by remember { mutableStateOf("2000") }
    var minTrade by remember { mutableStateOf("250") }
    var mode by remember { mutableStateOf("buy") }
    var xirrIn by remember { mutableStateOf("2025-01-01,-10000\n2026-01-01,11200") }
    var twrIn by remember { mutableStateOf("2025-01-01,10000,0\n2025-06-01,12800,2000\n2026-01-01,13900,0") }
    var out by remember { mutableStateOf<String?>(null) }

    ModuleCard("Rebalancing 5/25, XIRR i TWR", "Edytowalne wagi, tryby buy / sell / full oraz minTrade.") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(akcje, { akcje = it }, label = { Text("Akcje PLN") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1.4f))
            OutlinedTextField(wAkcje, { wAkcje = it }, label = { Text("Waga %") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(obligacje, { obligacje = it }, label = { Text("Obligacje PLN") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1.4f))
            OutlinedTextField(wObl, { wObl = it }, label = { Text("Waga %") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(zloto, { zloto = it }, label = { Text("Złoto PLN") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1.4f))
            OutlinedTextField(wZloto, { wZloto = it }, label = { Text("Waga %") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(cash, { cash = it }, label = { Text("Gotówka PLN") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
            OutlinedTextField(minTrade, { minTrade = it }, label = { Text("Min. zlec. PLN") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("buy", "sell", "full").forEach { m ->
                FilterChip(selected = mode == m, onClick = { mode = m }, label = { Text(m.uppercase()) })
            }
        }
        Button(
            onClick = {
                val rows = MegaTradingEngine.rebalancePortfolio(
                    values = mapOf(
                        "Akcje" to (akcje.toDoubleOrNull() ?: 0.0),
                        "Obligacje" to (obligacje.toDoubleOrNull() ?: 0.0),
                        "Złoto" to (zloto.toDoubleOrNull() ?: 0.0)
                    ),
                    targets = listOf(
                        MegaTradingEngine.RebalanceTarget("Akcje", wAkcje.toDoubleOrNull() ?: 60.0),
                        MegaTradingEngine.RebalanceTarget("Obligacje", wObl.toDoubleOrNull() ?: 30.0),
                        MegaTradingEngine.RebalanceTarget("Złoto", wZloto.toDoubleOrNull() ?: 10.0)
                    ),
                    cash = cash.toDoubleOrNull() ?: 0.0,
                    mode = mode,
                    minTrade = minTrade.toDoubleOrNull() ?: 0.0
                )
                out = rows.joinToString("\n") {
                    "- ${it.tag}: ${it.actualPct}% (cel ${it.targetPct}% ±${it.bandPct}%) -> ${if (it.delta >= 0) "+" else ""}${it.delta} PLN [${it.status}]"
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
            shape = RoundedCornerShape(8.dp),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Oblicz rebalancing", fontWeight = FontWeight.SemiBold) }

        OutlinedTextField(xirrIn, { xirrIn = it }, label = { Text("XIRR (YYYY-MM-DD,kwota)") }, minLines = 2, colors = redBlackTextFieldColors(), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(twrIn, { twrIn = it }, label = { Text("TWR (YYYY-MM-DD,wartość,przepływ)") }, minLines = 2, colors = redBlackTextFieldColors(), modifier = Modifier.fillMaxWidth())
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val flows = xirrIn.lines().mapNotNull { ln ->
                        val p = ln.split(",", ";").map { it.trim() }
                        if (p.size >= 2) runCatching { LocalDate.parse(p[0]) to p[1].toDouble() }.getOrNull() else null
                    }
                    val res = MegaTradingEngine.calculateXirr(flows)
                    out = if (res != null) "XIRR (MWR rocznie): $res%" else "Brak zbieżnego wyniku XIRR."
                },
                modifier = Modifier.weight(1f)
            ) { Text("Licz XIRR") }
            OutlinedButton(
                onClick = {
                    val snaps = twrIn.lines().mapNotNull { ln ->
                        val p = ln.split(",", ";").map { it.trim() }
                        if (p.size >= 2) runCatching {
                            MegaTradingEngine.TwrSnapshot(LocalDate.parse(p[0]), p[1].toDouble(), p.getOrNull(2)?.toDoubleOrNull() ?: 0.0)
                        }.getOrNull() else null
                    }
                    val res = MegaTradingEngine.calculateTwr(snaps)
                    out = if (res != null) "TWR łączny: ${res.totalTwrPct}% | Rocznie: ${res.annualizedTwrPct}%" else "Za mało punktów TWR."
                },
                modifier = Modifier.weight(1f)
            ) { Text("Licz TWR") }
        }
        if (out != null) Text(out!!, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextPrimary)
    }
}

@Composable
private fun BondsModuleCard() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("xtb_bond_registry", Context.MODE_PRIVATE) }
    val saved = remember {
        mutableStateListOf<String>().apply {
            addAll(prefs.getStringSet("items", emptySet()) ?: emptySet())
        }
    }
    var bondType by remember { mutableStateOf("EDO") }
    var units by remember { mutableStateOf("100") }
    var rate1 by remember { mutableStateOf("6.6") }
    var margin by remember { mutableStateOf("2.0") }
    var cpi by remember { mutableStateOf("3.5") }
    var months by remember { mutableStateOf("36") }
    var oldType by remember { mutableStateOf("EDO") }
    var oldR1 by remember { mutableStateOf("5.0") }
    var oldM by remember { mutableStateOf("1.25") }
    var oldMonths by remember { mutableStateOf("24") }
    var ike by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }

    val types = listOf("EDO", "COI", "TOS", "DOR", "ROR", "OTS")

    ModuleCard("Obligacje Skarbowe", "Wycena, ranking, zamiana (Swap), rejestr i eksport .ics.") {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            types.forEach { t -> FilterChip(selected = bondType == t, onClick = { bondType = t }, label = { Text(t) }) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(units, { units = it }, label = { Text("Szt.") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
            OutlinedTextField(months, { months = it }, label = { Text("Miesiące") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(rate1, { rate1 = it }, label = { Text("1. okres %") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
            OutlinedTextField(margin, { margin = it }, label = { Text("Marża %") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
            OutlinedTextField(cpi, { cpi = it }, label = { Text("CPI %") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("Konto IKE / IKZE (bez Belki 19%)", style = MaterialTheme.typography.bodySmall)
            Switch(checked = ike, onCheckedChange = { ike = it }, colors = SwitchDefaults.colors(checkedTrackColor = XtbColors.Red))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val r = MegaTradingEngine.evaluatePolishBond(
                        type = bondType,
                        units = units.toIntOrNull() ?: 1,
                        rate1Pct = rate1.toDoubleOrNull() ?: 6.0,
                        marginPct = margin.toDoubleOrNull() ?: 2.0,
                        cpiPct = cpi.toDoubleOrNull() ?: 3.5,
                        nbpRefPct = 5.25,
                        holdMonths = months.toIntOrNull() ?: 12,
                        isTaxFreeAccount = ike
                    )
                    result = "$bondType netto: ${r.netTotalPln} PLN | Zysk: +${r.netProfitPln} PLN\n" +
                        "Opłata/szt.: ${r.feeUnitPln} PLN | Belka/szt.: ${r.taxUnitPln} PLN\n" +
                        "Stopa roczna netto: ${r.annualizedNetPct}% (realna: ${r.realAnnualPct}%)"
                },
                colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
                modifier = Modifier.weight(1f)
            ) { Text("Wycena $bondType") }
            OutlinedButton(
                onClick = {
                    val amt = (units.toDoubleOrNull() ?: 100.0) * 100.0
                    val ranked = MegaTradingEngine.rankPolishBonds(amt, months.toIntOrNull() ?: 36, cpi.toDoubleOrNull() ?: 3.5, 5.25, ike)
                    result = "Ranking:\n" + ranked.mapIndexed { idx, x ->
                        "${idx + 1}. ${x.type}: ${x.netTotalPln} PLN (+${x.netProfitPln} | ${x.annualizedNetPct}% p.a.)"
                    }.joinToString("\n")
                },
                modifier = Modifier.weight(1f)
            ) { Text("Co kupić?") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(oldType, { oldType = it.uppercase() }, label = { Text("Stara") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
            OutlinedTextField(oldR1, { oldR1 = it }, label = { Text("1.okr %") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
            OutlinedTextField(oldM, { oldM = it }, label = { Text("Marża %") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
            OutlinedTextField(oldMonths, { oldMonths = it }, label = { Text("Mies.") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val s = MegaTradingEngine.compareBondSwap(
                        oldType, units.toIntOrNull() ?: 100, oldR1.toDoubleOrNull() ?: 5.0, oldM.toDoubleOrNull() ?: 1.25, oldMonths.toIntOrNull() ?: 24,
                        bondType, rate1.toDoubleOrNull() ?: 6.6, margin.toDoubleOrNull() ?: 2.0, months.toIntOrNull() ?: 36,
                        cpi.toDoubleOrNull() ?: 3.5, 5.25, ike
                    )
                    result = "${s.verdict}\nRóżnica: ${if (s.differencePln >= 0) "+" else ""}${s.differencePln} PLN | Nowe sztuki: ${s.newUnits} (reszta ${s.remainderPln} PLN)"
                },
                modifier = Modifier.weight(1f)
            ) { Text("Swap") }
            OutlinedButton(
                onClick = {
                    val mat = LocalDate.now().plusMonths((months.toLongOrNull() ?: 36L)).toString()
                    saved.add("$bondType|$units|$mat")
                    prefs.edit().putStringSet("items", saved.toSet()).apply()
                    result = "Zapisano $bondType ($units szt., wykup $mat)."
                },
                modifier = Modifier.weight(1f)
            ) { Text("Zapisz") }
            OutlinedButton(
                onClick = {
                    val sched = MegaTradingEngine.bondSchedule(
                        bondType, units.toIntOrNull() ?: 100, rate1.toDoubleOrNull() ?: 6.6,
                        margin.toDoubleOrNull() ?: 2.0, cpi.toDoubleOrNull() ?: 3.5, 5.25, ike
                    )
                    result = "Harmonogram $bondType:\n" + sched.joinToString("\n") { (m, r) ->
                        "Rok ${m / 12} ($m m.): ${r.netTotalPln} PLN (+${r.netProfitPln} | ${r.annualizedNetPct}% p.a.)"
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text("Lata") }
            OutlinedButton(
                onClick = {
                    val list = if (saved.isNotEmpty()) {
                        saved.mapNotNull { row ->
                            val p = row.split("|")
                            if (p.size == 3) Triple(p[0], p[1].toIntOrNull() ?: 1, p[2]) else null
                        }
                    } else listOf(Triple(bondType, units.toIntOrNull() ?: 100, LocalDate.now().plusMonths(months.toLongOrNull() ?: 36L).toString()))
                    val ics = MegaTradingEngine.generateBondIcs(list)
                    shareText(ctx, "Kalendarz obligacji .ics", ics)
                },
                modifier = Modifier.weight(1f)
            ) { Text("ICS") }
        }
        if (saved.isNotEmpty()) {
            Text("Zapisane serie (${saved.size}): " + saved.joinToString(", ") { it.replace("|", " ") }, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary)
        }
        if (result != null) Text(result!!, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextPrimary)
    }
}

@Composable
private fun CalcAndJournalCard() {
    val ctx = LocalContext.current
    val prefs = remember { ctx.getSharedPreferences("xtb_journal_prefs", Context.MODE_PRIVATE) }
    val entries = remember {
        mutableStateListOf<String>().apply {
            addAll((prefs.getString("entries", "") ?: "").lines().filter { it.isNotBlank() })
        }
    }
    var cap by remember { mutableStateOf("10000") }
    var riskPct by remember { mutableStateOf("1.5") }
    var entry by remember { mutableStateOf("138.4") }
    var sl by remember { mutableStateOf("130.0") }
    var tp by remember { mutableStateOf("156.0") }
    var calcOut by remember { mutableStateOf<String?>(null) }
    var jSym by remember { mutableStateOf("") }
    var jNote by remember { mutableStateOf("") }

    ModuleCard("Kalkulator ryzyka i dziennik", "Wielkość pozycji, R:R, próg Break-Even i lokalne notatki.") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(cap, { cap = it }, label = { Text("Kapitał") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
            OutlinedTextField(riskPct, { riskPct = it }, label = { Text("Ryzyko %") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(entry, { entry = it }, label = { Text("Wejście") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
            OutlinedTextField(sl, { sl = it }, label = { Text("SL") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
            OutlinedTextField(tp, { tp = it }, label = { Text("TP") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
        }
        Button(
            onClick = {
                val res = TechnicalIndicators.calculatePositionSize(
                    capital = cap.toDoubleOrNull() ?: 0.0,
                    riskPercent = riskPct.toDoubleOrNull() ?: 0.0,
                    entryPrice = entry.toDoubleOrNull() ?: 0.0,
                    stopLossPrice = sl.toDoubleOrNull() ?: 0.0,
                    takeProfitPrice = tp.toDoubleOrNull() ?: 0.0,
                    isLong = (tp.toDoubleOrNull() ?: 0.0) >= (entry.toDoubleOrNull() ?: 0.0)
                )
                calcOut = if (res == null) "Sprawdź poprawność cen Wejścia, SL i TP." else {
                    "Jednostki: ${res.suggestedUnits} | Wartość: ${res.positionValue}\nMax strata: ${res.maxLossAmount} | Zysk pot.: ${res.potentialProfitAmount}\nR:R = 1:${res.riskRewardRatio} | Break-Even WR: ${res.breakEvenWinRatePercent}%"
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Oblicz pozycję", fontWeight = FontWeight.SemiBold) }
        if (calcOut != null) Text(calcOut!!, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextPrimary)

        OutlinedTextField(jSym, { jSym = it }, label = { Text("Symbol do dziennika") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(jNote, { jNote = it }, label = { Text("Notatka / teza") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.fillMaxWidth())
        OutlinedButton(
            onClick = {
                if (jNote.isNotBlank()) {
                    val line = "${LocalDate.now()} [${jSym.ifBlank { "RYNEK" }.uppercase()}] ${jNote.trim()}"
                    entries.add(0, line)
                    prefs.edit().putString("entries", entries.take(50).joinToString("\n")).apply()
                    jNote = ""
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Zapisz wpis w dzienniku") }
        entries.take(6).forEach { e ->
            Text("- $e", style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary)
        }
    }
}

@Composable
private fun XtbCalcModuleCard(repo: MarketDataRepository, isRealMode: Boolean) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var openP by remember { mutableStateOf("2600") }
    var closeP by remember { mutableStateOf("2620") }
    var vol by remember { mutableStateOf("0.1") }
    var lev by remember { mutableStateOf("20") }
    var anonMode by remember { mutableStateOf("none") }
    var csvInput by remember { mutableStateOf("") }
    var result by remember { mutableStateOf<String?>(null) }

    fun requireImportedOperations(): List<MegaTradingEngine.XtbOperation>? {
        if (csvInput.isBlank()) {
            result = "Wklej eksport historii operacji CSV, aby obliczyć wynik na swoich danych. Nie używam przykładowego portfela."
            return null
        }
        val parsed = MegaTradingEngine.parseBrokerCsvAuto(csvInput)
        if (parsed.operations.isEmpty()) {
            result = "Nie udało się odczytać operacji z CSV. Sprawdź eksport i spróbuj ponownie."
            return null
        }
        return parsed.operations
    }

    ModuleCard("XTB Konto, FIFO i Eksporty CSV", "Zysk/margin, symulator xAPI, FIFO + Wealthfolio/PP CSV.") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(openP, { openP = it }, label = { Text("Otwarcie") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
            OutlinedTextField(closeP, { closeP = it }, label = { Text("Zamknięcie") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(vol, { vol = it }, label = { Text("Lot") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
            OutlinedTextField(lev, { lev = it }, label = { Text("Dźwignia 1:X") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
        }
        Button(
            onClick = {
                val r = MegaTradingEngine.estimateXtbTrade(
                    side = "BUY",
                    openPrice = openP.toDoubleOrNull() ?: 0.0,
                    closePrice = closeP.toDoubleOrNull() ?: 0.0,
                    volume = vol.toDoubleOrNull() ?: 0.1,
                    contractSize = 100.0,
                    leverage = lev.toDoubleOrNull() ?: 20.0
                )
                result = "[${if (isRealMode) "REAL" else "DEMO"}] Depozyt: ${r.requiredMargin} | Zysk netto: ${r.netProfit} | ROI: ${r.returnOnMarginPct}%\n(xAPI publiczne wyłączone 14.03.2025)"
            },
            colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Oblicz pozycję", fontWeight = FontWeight.SemiBold) }

        OutlinedTextField(
            value = csvInput,
            onValueChange = { csvInput = it },
            label = { Text("Wklej CSV operacji XTB (opcjonalnie)") },
            minLines = 2,
            colors = redBlackTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            listOf("none", "money-only", "relative", "private-holdings").forEach { m ->
                FilterChip(selected = anonMode == m, onClick = { anonMode = m }, label = { Text(m) })
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val operations = requireImportedOperations() ?: return@OutlinedButton
                    val rev = MegaTradingEngine.fifoPortfolioReview(operations, anonymize = anonMode)
                    result = "FIFO ($anonMode, ${operations.size} oper.):\nP/L zrealizowany: ${rev.totalRealizedPl ?: "ukryty"}\nGotówka: ${rev.endingCash ?: "ukryta"} | Rekoncyliacja: ${rev.reconciliationOk ?: "-"}\nTax drag: ${rev.taxDragPct}%\n" +
                        rev.holdingsSummary.joinToString("\n")
                },
                modifier = Modifier.weight(1f)
            ) { Text("FIFO (auto CSV)") }
            OutlinedButton(
                onClick = {
                    val operations = requireImportedOperations() ?: return@OutlinedButton
                    val ann = MegaTradingEngine.annualReturnsBreakdown(operations)
                    result = "Wyniki roczne:\n" + ann.joinToString("\n") { y ->
                        "${y.year}: wpł ${y.deposits} | wypł ${y.withdrawals} | dyw ${y.dividends} | pod ${y.taxes} | netto ${y.netIncome}"
                    }
                },
                modifier = Modifier.weight(1f)
            ) { Text("Wyniki roczne") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = {
                    val operations = requireImportedOperations() ?: return@OutlinedButton
                    shareText(ctx, "Wealthfolio CSV", MegaTradingEngine.exportWealthfolioCsv(operations, "PLN"))
                },
                modifier = Modifier.weight(1f)
            ) { Text("Wealthfolio CSV") }
            OutlinedButton(
                onClick = {
                    val operations = requireImportedOperations() ?: return@OutlinedButton
                    val (p, a) = MegaTradingEngine.exportPortfolioPerformanceCsvs(operations, "PLN")
                    shareText(ctx, "Portfolio Performance CSV", "=== PORTFOLIO ===\n$p\n=== ACCOUNT ===\n$a")
                },
                modifier = Modifier.weight(1f)
            ) { Text("PP CSV (2)") }
        }
        OutlinedButton(
            onClick = {
                val operations = requireImportedOperations() ?: return@OutlinedButton
                scope.launch {
                    val fxMap = mutableMapOf<String, Double>()
                    operations.forEach { op ->
                        val c = op.currency.uppercase()
                        val d = op.date.take(10)
                        if (c != "PLN" && "$c:$d" !in fxMap) {
                            repo.fetchNbpRate(c, d)?.let { fxMap["$c:$d"] = it }
                        }
                    }
                    val missingCurrencies = operations.map { it.currency.uppercase() }.distinct().filter { currency ->
                        currency != "PLN" && operations.any { op ->
                            op.currency.equals(currency, ignoreCase = true) && "$currency:${op.date.take(10)}" !in fxMap && currency !in fxMap
                        }
                    }
                    if (missingCurrencies.isNotEmpty()) {
                        result = "Brak kursu NBP dla: ${missingCurrencies.joinToString(", ")}. Nie liczę PIT-38 na podstawie przybliżonych kursów. Spróbuj ponownie później."
                        return@launch
                    }
                    val p = MegaTradingEngine.estimatePit38(operations, fxMap)
                    val warn = if (p.fallbackFxUsed.isNotEmpty()) "\nKurs zapasowy: ${p.fallbackFxUsed.joinToString(", ")}" else ""
                    result = "SZACUNEK PIT-38 (FIFO PLN, 19% Belka):\n" +
                        "Przychód: ${p.revenuePln} zł | Koszt: ${p.costPln} zł | Dochód: ${p.incomePln} zł\n" +
                        "Podatek PIT-38: ${p.taxDuePln} zł | Zamkniętych: ${p.closedTradesCount}\n" +
                        "Dywidendy: ${p.dividendsGrossPln} zł | U źródła: ${p.withholdingTaxPln} zł | Do dopłaty: ${p.dividendsTaxDiffPln} zł$warn\n" +
                        "Uwaga: wynik orientacyjny — zweryfikuj z PIT-8C."
                }
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Szacunek PIT-38 (NBP)") }
        OutlinedButton(
            onClick = {
                result = "Symulacja xAPI — dane przykładowe, nie rachunek XTB:\n{balance: 10000, equity: 10240.5, margin: 1300, currency: PLN}\nPubliczne xAPI XTB jest zamknięte; ta funkcja nie odczytuje konta ani nie wysyła zleceń."
            },
            modifier = Modifier.fillMaxWidth()
        ) { Text("Symulator xAPI (dane przykładowe)") }
        if (result != null) Text(result!!, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextPrimary)
    }
}

@Composable
private fun GuideModuleCard() {
    var query by remember { mutableStateOf("") }
    val items = remember {
        listOf(
            "Start w 3 min" to "1. Wybierz spółkę w Rynek lub Wykres. 2. W Ustawieniach wklej klucz AI (domyślnie Groq), kliknij Pobierz modele i wybierz 1 model z listy. 3. W Narzędzia → XTB Konto wklej CSV z XTB, mBank lub Revolut.",
            "RSI (14)" to "Skala 0–100. Powyżej 70 oznacza wykupienie (ryzyko korekty), poniżej 30 wyprzedanie (szansa odbicia). W silnym trendzie używaj razem z SMA i MACD.",
            "MACD i Bollinger" to "MACD mierzy tempo trendu (EMA 12/26/9). Wstęgi Bollingera (SMA 20 ± 2 SD) pokazują zmienność i skrajne odchylenia ceny.",
            "ATR i SlowStoch" to "ATR (14) to średni zakres wahań jednej świecy (pomaga dobrać Stop Loss). SlowStoch (%K/%D) wykrywa przegrzanie (>80) i wyprzedanie (<20).",
            "Backtest OOS 70/30" to "Dzieli dane na 70% In-Sample (IS) i 30% Out-of-Sample (OOS). Duży zysk w IS i strata w OOS sugeruje przeuczenie strategii (overfitting).",
            "K1NGBOT Trailing SL" to "Po TP1 przesuwa SL na Break-Even (+0,03%), a po TP2+ na połowę drogi do ceny (+0,03%). Grupowanie rodzin łączy TP1/TP2/TP3 w jedno ryzyko.",
            "Makro BullsAndBears" to "Porównuje publikację (actual) z prognozą (forecast). Filtr par unikalnych usuwa podwójną ekspozycję na tę samą walutę (poprawione RO→RON).",
            "Rebalancing 5/25 i XIRR/TWR" to "Reagujesz przy odchyleniu ±5 pp lub ±25% wagi. XIRR uwzględnia moment wpłat; TWR usuwa ich wpływ do porównania z S&P 500 i MSCI World.",
            "Obligacje EDO/COI/TOS" to "EDO/COI są indeksowane CPI + marża, TOS mają stały %, DOR/ROR zależą od stopy NBP. IKE/IKZE znosi 19% Belki. Swap porównuje opłacalność zamiany serii.",
            "PIT-38 (NBP T-1)" to "Szacunek FIFO w PLN według średniego kursu NBP z tabeli A (T-1) dla zamkniętych pozycji i dywidend. Zawsze zweryfikuj z PIT-8C.",
            "Różnice między źródłami świec" to "Binance notuje BTC/USDT, Kraken/Coinbase BTC/USD; doby zamykają się o różnych porach (00:00 UTC vs 17:00 ET); Yahoo koryguje ceny o dywidendy.",
            "Bezpieczeństwo i xAPI" to "Publiczne xAPI zostało wyłączone przez XTB 14.03.2025. Aplikacja nie składa zleceń. Klucze są szyfrowane w AndroidKeyStore AES-256-GCM."
        )
    }
    val filtered = items.filter { (t, b) ->
        query.isBlank() || t.contains(query, ignoreCase = true) || b.contains(query, ignoreCase = true)
    }
    ModuleCard("Przewodnik i słownik", "Wyjaśnienie wszystkich zakładek, wskaźników i ograniczeń aplikacji.") {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Szukaj pojęcia (np. RSI, PIT-38, 5/25, EDO)") },
            singleLine = true,
            colors = redBlackTextFieldColors(),
            modifier = Modifier.fillMaxWidth()
        )
        filtered.forEach { (title, body) ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(XtbColors.Background, RoundedCornerShape(8.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(title, style = MaterialTheme.typography.labelMedium, color = XtbColors.RedBright)
                Text(body, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary)
            }
        }
    }
}

private fun shareText(ctx: Context, title: String, content: String) {
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"
        putExtra(Intent.EXTRA_SUBJECT, title)
        putExtra(Intent.EXTRA_TEXT, content)
    }
    ctx.startActivity(Intent.createChooser(intent, title))
}

@Composable
private fun ModuleCard(title: String, subtitle: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = XtbColors.Surface,
        border = BorderStroke(1.dp, XtbColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column {
                Text(title, style = MaterialTheme.typography.titleMedium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
            }
            content()
        }
    }
}
