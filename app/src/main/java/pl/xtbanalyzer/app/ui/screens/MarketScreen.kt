package pl.xtbanalyzer.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.xtbanalyzer.app.domain.model.DataSourceBadge
import pl.xtbanalyzer.app.domain.model.InstrumentAnalysis
import pl.xtbanalyzer.app.domain.model.MarketCategory
import pl.xtbanalyzer.app.domain.model.MarketInstrument
import pl.xtbanalyzer.app.domain.model.MarketSessionState
import pl.xtbanalyzer.app.domain.model.RecommendationStance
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

@Composable
fun MarketScreen(
    uiState: MainUiState,
    onRefresh: () -> Unit,
    onCategorySelected: (MarketCategory) -> Unit,
    onSearchChanged: (String) -> Unit,
    onToggleWatched: (String) -> Unit,
    onAnalyzeAi: (String) -> Unit,
    onOpenEmailReport: (List<String>?) -> Unit,
    onOpenDisclaimer: () -> Unit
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

    var expandedSymbol by remember { mutableStateOf<String?>(uiState.instruments.firstOrNull()?.symbol) }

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

        if (uiState.isRefreshingMarket && filtered.isEmpty()) {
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
                    onSendEmail = { onOpenEmailReport(listOf(instrument.symbol)) }
                )
            }
        }
    }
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
    onSendEmail: () -> Unit
) {
    val isUp = instrument.changePercent >= 0.0
    val changeColor = if (isUp) XtbColors.Positive else XtbColors.Negative
    val sign = if (isUp) "+" else ""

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
                        text = "${"%.2f".format(instrument.lastPrice)} ${instrument.currency}",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "$sign${"%.2f".format(instrument.changePercent)}%",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        color = changeColor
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

            // Summary badges
            if (analysis != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    val (stanceColor, stanceBg) = when (analysis.stance) {
                        RecommendationStance.CONSIDER_BUY -> XtbColors.Positive to XtbColors.PositiveBg
                        RecommendationStance.WATCH -> XtbColors.TextPrimary to XtbColors.SurfaceElevated
                        RecommendationStance.CAUTION -> XtbColors.Negative to XtbColors.NegativeBg
                    }
                    StatusPill(analysis.stance.label, stanceColor, stanceBg)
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
            }

            // Expandable detail panel
            AnimatedVisibility(
                visible = isExpanded && analysis != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                if (analysis != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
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
