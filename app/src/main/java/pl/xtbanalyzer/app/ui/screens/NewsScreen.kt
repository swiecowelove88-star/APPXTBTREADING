package pl.xtbanalyzer.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pl.xtbanalyzer.app.domain.model.NewsArticle
import pl.xtbanalyzer.app.domain.model.SentimentType
import pl.xtbanalyzer.app.ui.MainUiState
import pl.xtbanalyzer.app.ui.components.SentimentBadge
import pl.xtbanalyzer.app.ui.components.ShimmerBox
import pl.xtbanalyzer.app.ui.components.StatusPill
import pl.xtbanalyzer.app.ui.components.redBlackTextFieldColors
import pl.xtbanalyzer.app.ui.theme.XtbColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun NewsScreen(
    uiState: MainUiState,
    onRefresh: (String?) -> Unit,
    onSearchQueryChanged: (String) -> Unit,
    onSentimentFilterChanged: (SentimentType?) -> Unit,
    onSendEmailDigest: (List<String>?) -> Unit
) {
    val context = LocalContext.current
    var companyQuery by remember { mutableStateOf("") }
    var companyMenuOpen by remember { mutableStateOf(false) }
    val hotTopics = remember { listOf("XTB", "WIG20", "NVIDIA", "Fed", "Złoto", "Bitcoin", "Tesla") }
    val filtered = remember(uiState.news, uiState.selectedSentimentFilter) {
        if (uiState.selectedSentimentFilter == null) uiState.news
        else uiState.news.filter { it.sentiment == uiState.selectedSentimentFilter }
    }

    val posCount = uiState.news.count { it.sentiment == SentimentType.POSITIVE }
    val neuCount = uiState.news.count { it.sentiment == SentimentType.NEUTRAL }
    val negCount = uiState.news.count { it.sentiment == SentimentType.NEGATIVE }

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
                Column {
                    Text("Przegląd mediów", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        "Wiadomości rynkowe i sentyment (Finnhub / Google RSS)",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                Row {
                    IconButton(onClick = { onSendEmailDigest(null) }) {
                        Icon(Icons.Rounded.Email, contentDescription = "Wyślij przegląd e-mailem", tint = XtbColors.TextPrimary)
                    }
                    IconButton(onClick = { onRefresh(uiState.newsSearchQuery) }, enabled = !uiState.isRefreshingNews) {
                        if (uiState.isRefreshingNews) {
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

        // Live multi-source search bar
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = uiState.newsSearchQuery,
                        onValueChange = onSearchQueryChanged,
                        placeholder = { Text("Szukaj spółki lub tematu (np. XTB, NVDA)...") },
                        leadingIcon = { Icon(Icons.Rounded.Search, null, tint = XtbColors.TextMuted) },
                        singleLine = true,
                        shape = RoundedCornerShape(12.dp),
                        colors = redBlackTextFieldColors(),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        onClick = { onRefresh(uiState.newsSearchQuery) },
                        enabled = !uiState.isRefreshingNews,
                        colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text("Szukaj", fontWeight = FontWeight.Bold)
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState())
                ) {
                    hotTopics.forEach { topic ->
                        FilterChip(
                            selected = uiState.newsSearchQuery.equals(topic, ignoreCase = true),
                            onClick = {
                                onSearchQueryChanged(topic)
                                onRefresh(topic)
                            },
                            label = { Text(topic) },
                            colors = chipColors()
                        )
                    }
                }
                if (uiState.instruments.isNotEmpty()) {
                    Text("Wybierz firmę z katalogu Rynku albo wpisz ticker", style = MaterialTheme.typography.labelMedium, color = XtbColors.TextSecondary)
                    androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth()) {
                        OutlinedTextField(
                            value = companyQuery,
                            onValueChange = { companyQuery = it; companyMenuOpen = true },
                            placeholder = { Text("Np. XTB, NVIDIA, CD PROJEKT…") },
                            singleLine = true,
                            trailingIcon = {
                                IconButton(onClick = { companyMenuOpen = !companyMenuOpen }) {
                                    Icon(Icons.Rounded.ArrowDropDown, contentDescription = "Pokaż firmy z Rynku", tint = XtbColors.RedBright)
                                }
                            },
                            shape = RoundedCornerShape(12.dp),
                            colors = redBlackTextFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        val matches = uiState.instruments.filter { instrument ->
                            companyQuery.isBlank() || instrument.xtbSymbol.contains(companyQuery, true) || instrument.name.contains(companyQuery, true)
                        }.take(30)
                        DropdownMenu(
                            expanded = companyMenuOpen && matches.isNotEmpty(),
                            onDismissRequest = { companyMenuOpen = false },
                            modifier = Modifier.fillMaxWidth().heightIn(max = 320.dp)
                        ) {
                            matches.forEach { instrument ->
                                DropdownMenuItem(
                                    text = { Text("${instrument.xtbSymbol} · ${instrument.name}", maxLines = 1) },
                                    onClick = {
                                        companyQuery = "${instrument.xtbSymbol} · ${instrument.name}"
                                        companyMenuOpen = false
                                        onSearchQueryChanged(instrument.name)
                                        onRefresh(instrument.name)
                                    }
                                )
                            }
                        }
                    }
                }
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = XtbColors.SurfaceElevated,
                    border = BorderStroke(1.dp, XtbColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = uiState.newsSourcesStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = XtbColors.TextSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // Sentiment summary row
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                SentimentStatCard("Pozytywne", posCount, XtbColors.Positive, Modifier.weight(1f))
                SentimentStatCard("Neutralne", neuCount, XtbColors.Neutral, Modifier.weight(1f))
                SentimentStatCard("Negatywne", negCount, XtbColors.Negative, Modifier.weight(1f))
            }
        }

        val riskReport = uiState.newsRiskReport
        if (riskReport != null) {
            item {
                val (fg, bg) = when (riskReport.level) {
                    "Wysokie" -> XtbColors.Negative to XtbColors.NegativeBg
                    "Podwyższone" -> XtbColors.Neutral to XtbColors.SurfaceElevated
                    "Niskie" -> XtbColors.Positive to XtbColors.PositiveBg
                    else -> XtbColors.TextSecondary to XtbColors.SurfaceElevated
                }
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = XtbColors.Surface,
                    border = BorderStroke(1.dp, XtbColors.Border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Ryzyko wg mediów: ${riskReport.query}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                            StatusPill("Ryzyko: ${riskReport.level} (${riskReport.score}/100)", fg, bg)
                        }
                        Text(riskReport.summary, style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary)
                        riskReport.categories.forEach { cat ->
                            Text(
                                "- ${cat.name}: ${cat.hits} wzm. (${cat.example})",
                                style = MaterialTheme.typography.bodySmall,
                                color = XtbColors.TextPrimary
                            )
                        }
                    }
                }
            }
        }

        // Filter chips
        item {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState())
            ) {
                FilterChip(
                    selected = uiState.selectedSentimentFilter == null,
                    onClick = { onSentimentFilterChanged(null) },
                    label = { Text("Wszystkie") },
                    colors = chipColors()
                )
                SentimentType.entries.forEach { st ->
                    FilterChip(
                        selected = uiState.selectedSentimentFilter == st,
                        onClick = {
                            onSentimentFilterChanged(if (uiState.selectedSentimentFilter == st) null else st)
                        },
                        label = { Text(st.label) },
                        colors = chipColors()
                    )
                }
            }
        }

        if (uiState.isRefreshingNews && filtered.isEmpty()) {
            items(4) { ShimmerBox(height = 110.dp) }
        } else {
            items(filtered, key = { it.id }) { article ->
                NewsCard(
                    article = article,
                    onOpenSource = {
                        if (article.url.startsWith("http")) {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(article.url)))
                            }
                        }
                    },
                    onEmailArticle = {
                        onSendEmailDigest(article.relatedSymbols.takeIf { it.isNotEmpty() })
                    }
                )
            }
        }
    }
}

@Composable
private fun SentimentStatCard(label: String, count: Int, accent: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = XtbColors.Surface,
        border = BorderStroke(1.dp, XtbColors.Border),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp)
        ) {
            Text(count.toString(), style = MaterialTheme.typography.titleLarge, color = accent)
            Text(label, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun NewsCard(
    article: NewsArticle,
    onOpenSource: () -> Unit,
    onEmailArticle: () -> Unit
) {
    val timeText = remember(article.publishedAtEpochMs) {
        Instant.ofEpochMilli(article.publishedAtEpochMs)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("dd.MM HH:mm"))
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = XtbColors.Surface,
        border = BorderStroke(1.dp, XtbColors.Border),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                SentimentBadge(article.sentiment)
                article.relatedSymbols.take(2).forEach { sym ->
                    StatusPill(sym, XtbColors.TextPrimary, XtbColors.SurfaceElevated, XtbColors.Border)
                }
                Spacer(modifier = Modifier.weight(1f))
                Text(timeText, style = MaterialTheme.typography.bodySmall)
            }

            Text(article.title, style = MaterialTheme.typography.titleMedium)
            Text(article.summary, style = MaterialTheme.typography.bodyMedium)

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(article.source, style = MaterialTheme.typography.bodySmall, color = XtbColors.RedBright)
                Row {
                    if (article.url.startsWith("http")) {
                        TextButton(onClick = onOpenSource) {
                            Icon(Icons.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp), tint = XtbColors.TextSecondary)
                            Text(" Źródło", color = XtbColors.TextSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    TextButton(onClick = onEmailArticle) {
                        Icon(Icons.Rounded.Email, null, modifier = Modifier.size(16.dp), tint = XtbColors.RedBright)
                        Text(" Wyślij", color = XtbColors.RedBright, style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun chipColors() = FilterChipDefaults.filterChipColors(
    selectedContainerColor = XtbColors.Red,
    selectedLabelColor = Color.White,
    containerColor = XtbColors.Surface,
    labelColor = XtbColors.TextSecondary
)
