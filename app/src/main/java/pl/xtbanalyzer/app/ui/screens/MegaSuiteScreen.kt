package pl.xtbanalyzer.app.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pl.xtbanalyzer.app.domain.analysis.MegaTradingEngine
import pl.xtbanalyzer.app.ui.components.StatusPill
import pl.xtbanalyzer.app.ui.components.redBlackTextFieldColors
import pl.xtbanalyzer.app.ui.theme.XtbColors

private enum class MegaTab(val label: String) {
    SIGNALS("Sygnały"),
    MACRO("Makro"),
    BACKTEST("Backtest"),
    REBALANCE("Portfel 5/25"),
    BONDS("Obligacje"),
    XTB_CALC("XTB Konto")
}

@Composable
fun MegaSuiteScreen() {
    var activeTab by remember { mutableStateOf(MegaTab.SIGNALS) }
    var isRealMode by remember { mutableStateOf(false) }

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
                    Text("Scalone moduły z 14 repozytoriów", style = MaterialTheme.typography.bodySmall)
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
                shape = RoundedCornerShape(14.dp),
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
                            if (isRealMode) "Aktywny tryb kalkulacji REAL" else "Domyślny tryb DEMO",
                            style = MaterialTheme.typography.labelMedium
                        )
                        Text(
                            "Aplikacja działa analitycznie (nie składa zleceń bez potwierdzenia).",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = isRealMode,
                        onCheckedChange = { isRealMode = it },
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
                MegaTab.SIGNALS -> SignalsModuleCard()
                MegaTab.MACRO -> MacroModuleCard()
                MegaTab.BACKTEST -> BacktestModuleCard()
                MegaTab.REBALANCE -> RebalanceModuleCard()
                MegaTab.BONDS -> BondsModuleCard()
                MegaTab.XTB_CALC -> XtbCalcModuleCard()
            }
        }
    }
}

@Composable
private fun MacroModuleCard() {
    var out by remember { mutableStateOf<String?>(null) }
    ModuleCard("BullsAndBears: Kalendarz Makro", "Moduł z XTB-autoTrader-master (z filtrem unikalnych par walutowych).") {
        Button(
            onClick = {
                val res = MegaTradingEngine.scoreMacroEvents(
                    listOf(
                        MegaTradingEngine.MacroEventInput("NFP USA", "USD", true, 250.0, 180.0),
                        MegaTradingEngine.MacroEventInput("CPI EUR", "EUR", false, 2.9, 2.2),
                        MegaTradingEngine.MacroEventInput("Stopa NBP", "PLN", true, 5.25, 5.00)
                    )
                )
                out = "BULL: ${res.bullCurrencies.joinToString(", ")}\n" +
                    "BEAR: ${res.bearCurrencies.joinToString(", ")}\n" +
                    "Unikalne pary:\n" + res.uniquePairs.entries.joinToString("\n") { "• ${it.key}: ${it.value}" }
            },
            colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Przelicz siłę walut (przykładowy odczyt)", fontWeight = FontWeight.Bold) }
        if (out != null) Text(out!!, style = MaterialTheme.typography.bodyMedium, color = XtbColors.TextPrimary)
    }
}

@Composable
private fun BacktestModuleCard() {
    var out by remember { mutableStateOf<String?>(null) }
    ModuleCard("Backtester & Benchmarki", "Strategie z xtb_trading_bot + part_2 oraz benchmarki z open-portfel-main.") {
        Button(
            onClick = {
                var p = 100.0
                val sample = (1..60).map { i ->
                    val d = if (i % 10 < 5) -1.6 else 2.1
                    val o = p; val c = (p + d).coerceAtLeast(20.0); p = c
                    pl.xtbanalyzer.app.domain.analysis.Candle("2026-01-${((i - 1) % 28) + 1}", o, maxOf(o, c) + 0.5, minOf(o, c) - 0.5, c)
                }
                val r1 = MegaTradingEngine.backtestStrategy(sample, "rsi_bb")
                val r2 = MegaTradingEngine.backtestStrategy(sample, "contrarian")
                val bms = MegaTradingEngine.compareBenchmarks(r1?.totalReturnPct ?: 0.0)
                out = "RSI+BB: ${r1?.totalReturnPct}% (DD -${r1?.maxDrawdownPct}%, WR ${r1?.winRatePct}%)\n" +
                    "Contrarian: ${r2?.totalReturnPct}% (DD -${r2?.maxDrawdownPct}%)\n\n" +
                    "Benchmarki (1 rok):\n" + bms.joinToString("\n") { "• ${it.first}: ${it.second}%" }
            },
            colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Uruchom test strategii i benchmarków", fontWeight = FontWeight.Bold) }
        if (out != null) Text(out!!, style = MaterialTheme.typography.bodyMedium, color = XtbColors.TextPrimary)
    }
}

@Composable
private fun SignalsModuleCard() {
    var signalText by remember {
        mutableStateOf("XAUUSD BUY\nENTRADA: 2630\nSL: 2615\nTP1: 2635\nTP2: 2645\nTP3: 2660")
    }
    var parsedInfo by remember { mutableStateOf<String?>(null) }

    ModuleCard("K1NGBOT: Parser Telegram + Trailing SL", "Moduł z xapi-master (Break-Even +0.03% na TP1, Trailing na TP2+).") {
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
                        "Po ${tp1.stage} → Nowy SL: ${tp1.newStopLoss}\n" +
                        "Po ${tp2.stage} → Nowy SL: ${tp2.newStopLoss}"
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Parsuj i oblicz Trailing SL", fontWeight = FontWeight.Bold) }

        if (parsedInfo != null) {
            Text(parsedInfo!!, style = MaterialTheme.typography.bodyMedium, color = XtbColors.TextPrimary)
        }
    }
}

@Composable
private fun RebalanceModuleCard() {
    var akcje by remember { mutableStateOf("4000") }
    var obligacje by remember { mutableStateOf("6000") }
    var cash by remember { mutableStateOf("2000") }
    var out by remember { mutableStateOf<String?>(null) }

    ModuleCard("Rebalancing 5/25 (Water-Filling)", "Moduł z open-portfel-main (wagi docelowe: 60% Akcje / 40% Obligacje).") {
        OutlinedTextField(akcje, { akcje = it }, label = { Text("Wartość: Akcje / ETF (PLN)") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(obligacje, { obligacje = it }, label = { Text("Wartość: Obligacje (PLN)") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(cash, { cash = it }, label = { Text("Nowa dopłata do zainwestowania (PLN)") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.fillMaxWidth())
        Button(
            onClick = {
                val rows = MegaTradingEngine.rebalanceBuyOnly(
                    values = mapOf("Akcje" to (akcje.toDoubleOrNull() ?: 0.0), "Obligacje" to (obligacje.toDoubleOrNull() ?: 0.0)),
                    targets = listOf(
                        MegaTradingEngine.RebalanceTarget("Akcje", 60.0),
                        MegaTradingEngine.RebalanceTarget("Obligacje", 40.0)
                    ),
                    cash = cash.toDoubleOrNull() ?: 0.0
                )
                out = rows.joinToString("\n") {
                    "• ${it.tag}: obecnie ${it.actualPct}% (cel ${it.targetPct}% ±${it.bandPct}%) → dokup: +${it.delta} PLN [${it.status}]"
                }
            },
            colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Oblicz rebalancing", fontWeight = FontWeight.Bold) }
        if (out != null) Text(out!!, style = MaterialTheme.typography.bodyMedium, color = XtbColors.TextPrimary)
    }
}

@Composable
private fun BondsModuleCard() {
    var units by remember { mutableStateOf("100") }
    var rate1 by remember { mutableStateOf("6.6") }
    var margin by remember { mutableStateOf("2.0") }
    var cpi by remember { mutableStateOf("3.5") }
    var months by remember { mutableStateOf("36") }
    var ike by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }

    ModuleCard("Obligacje Skarbowe (EDO / COI / ROR)", "Moduł z rejestr-obligacji-main + obligacje-skarbowe-main.") {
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
            Text("Konto IKE / IKZE (bez podatku Belki 19%)", style = MaterialTheme.typography.bodySmall)
            Switch(checked = ike, onCheckedChange = { ike = it }, colors = SwitchDefaults.colors(checkedTrackColor = XtbColors.Red))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    val r = MegaTradingEngine.evaluatePolishBond(
                        type = "EDO",
                        units = units.toIntOrNull() ?: 1,
                        rate1Pct = rate1.toDoubleOrNull() ?: 6.0,
                        marginPct = margin.toDoubleOrNull() ?: 2.0,
                        cpiPct = cpi.toDoubleOrNull() ?: 3.5,
                        nbpRefPct = 5.25,
                        holdMonths = months.toIntOrNull() ?: 12,
                        isTaxFreeAccount = ike
                    )
                    result = "EDO netto: ${r.netTotalPln} PLN | Zysk netto: +${r.netProfitPln} PLN\n" +
                        "Opłata/szt.: ${r.feeUnitPln} PLN | Belka/szt.: ${r.taxUnitPln} PLN\n" +
                        "Stopa roczna netto: ${r.annualizedNetPct}% (realna: ${r.realAnnualPct}%)"
                },
                colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) { Text("Wycena EDO", fontWeight = FontWeight.Bold) }

            Button(
                onClick = {
                    val amt = (units.toDoubleOrNull() ?: 100.0) * 100.0
                    val ranked = MegaTradingEngine.rankPolishBonds(amt, months.toIntOrNull() ?: 36, cpi.toDoubleOrNull() ?: 3.5, 5.25, ike)
                    result = "Ranking „Co kupić?”:\n" + ranked.mapIndexed { idx, x ->
                        "${idx + 1}. ${x.type}: ${x.netTotalPln} PLN (+${x.netProfitPln} | ${x.annualizedNetPct}% p.a.)"
                    }.joinToString("\n")
                },
                colors = ButtonDefaults.buttonColors(containerColor = XtbColors.SurfaceElevated),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.weight(1f)
            ) { Text("Co kupić?", fontWeight = FontWeight.Bold, color = XtbColors.RedBright) }
        }
        if (result != null) Text(result!!, style = MaterialTheme.typography.bodyMedium, color = XtbColors.TextPrimary)
    }
}

@Composable
private fun XtbCalcModuleCard() {
    var openP by remember { mutableStateOf("2600") }
    var closeP by remember { mutableStateOf("2620") }
    var vol by remember { mutableStateOf("0.1") }
    var lev by remember { mutableStateOf("20") }
    var result by remember { mutableStateOf<String?>(null) }

    ModuleCard("Kalkulator XTB: Zysk / Depozyt / Prowizja", "Moduł z xapi-go-main (getProfitCalculation + getMarginTrade).") {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(openP, { openP = it }, label = { Text("Otwarcie") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
            OutlinedTextField(closeP, { closeP = it }, label = { Text("Zamknięcie") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(vol, { vol = it }, label = { Text("Wolumen (lot)") }, singleLine = true, colors = redBlackTextFieldColors(), modifier = Modifier.weight(1f))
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
                result = "Depozyt (Margin): ${r.requiredMargin}\n" +
                    "Zysk netto: ${r.netProfit} (ROI na marginie: ${r.returnOnMarginPct}%)\n" +
                    "Uwaga: XTB zamknęło publiczne xAPI 14.03.2025 — wynik jest szacunkiem lokalnym."
            },
            colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
            shape = RoundedCornerShape(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) { Text("Oblicz pozycję", fontWeight = FontWeight.Bold) }
        if (result != null) Text(result!!, style = MaterialTheme.typography.bodyMedium, color = XtbColors.TextPrimary)
    }
}

@Composable
private fun ModuleCard(title: String, subtitle: String, content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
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
