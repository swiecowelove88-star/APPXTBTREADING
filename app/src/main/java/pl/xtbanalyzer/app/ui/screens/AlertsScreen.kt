package pl.xtbanalyzer.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pl.xtbanalyzer.app.domain.model.AlertPreferences
import pl.xtbanalyzer.app.ui.MainUiState
import pl.xtbanalyzer.app.ui.components.StatusPill
import pl.xtbanalyzer.app.ui.theme.XtbColors
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AlertsScreen(
    uiState: MainUiState,
    onUpdatePreferences: (AlertPreferences) -> Unit,
    onToggleWatched: (String) -> Unit,
    onSendTestNotification: () -> Unit
) {
    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) onSendTestNotification()
    }

    val prefs = uiState.alertPreferences

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(XtbColors.Background)
    ) {
        item {
            Column {
                Text("Powiadomienia push", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Sesje giełdowe, sygnały zmienności i wiadomości dla obserwowanych",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = XtbColors.Surface,
                border = BorderStroke(1.dp, XtbColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    AlertSwitchRow(
                        title = "Otwarcie i zamknięcie GPW",
                        subtitle = "09:00 i 17:00 (czas warszawski, dni robocze)",
                        checked = prefs.gpwOpenCloseEnabled,
                        help = "Dostaniesz powiadomienie, gdy zacznie się lub skończy sesja na GPW. Godziny są podane w czasie warszawskim; w dni bez sesji alert nie przyjdzie."
                    ) { onUpdatePreferences(prefs.copy(gpwOpenCloseEnabled = it)) }

                    AlertSwitchRow(
                        title = "Otwarcie i zamknięcie NYSE / NASDAQ",
                        subtitle = "09:30 i 16:00 ET (automatyczna korekta DST)",
                        checked = prefs.usOpenCloseEnabled,
                        help = "Powiadomienie informuje o początku lub końcu handlu w USA. ET oznacza czas Nowego Jorku; godziny letnie i zimowe są uwzględniane automatycznie."
                    ) { onUpdatePreferences(prefs.copy(usOpenCloseEnabled = it)) }

                    AlertSwitchRow(
                        title = "Ważne sygnały AI / zmienność",
                        subtitle = "Gdy kurs obserwowanego waloru przekroczy próg zmiany",
                        checked = prefs.priceSignalAlertsEnabled,
                        help = "Aplikacja sprawdza obserwowane instrumenty. Alert pojawia się, gdy dzienna zmiana przekroczy ustawiony próg. To informacja o ruchu ceny, nie polecenie kupna ani sprzedaży."
                    ) { onUpdatePreferences(prefs.copy(priceSignalAlertsEnabled = it)) }

                    if (prefs.priceSignalAlertsEnabled) {
                        Column {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Próg zmiany dziennej", style = MaterialTheme.typography.labelSmall)
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "${"%.1f".format(prefs.minPriceChangePercentAlert)}%",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = XtbColors.RedBright
                                    )
                                    HelpQuestion("Próg zmiany dziennej", "Próg określa, jak duży ruch ceny wywoła alert. Przy 3% powiadomienie pojawi się dla wzrostu co najmniej 3% albo spadku co najmniej 3% względem poprzedniego zamknięcia.")
                                }
                            }
                            Slider(
                                value = prefs.minPriceChangePercentAlert.toFloat(),
                                onValueChange = {
                                    onUpdatePreferences(prefs.copy(minPriceChangePercentAlert = it.toDouble()))
                                },
                                valueRange = 1f..10f,
                                colors = SliderDefaults.colors(
                                    thumbColor = XtbColors.RedBright,
                                    activeTrackColor = XtbColors.Red,
                                    inactiveTrackColor = XtbColors.Border
                                )
                            )
                        }
                    }

                    AlertSwitchRow(
                        title = "Istotne wiadomości rynkowe",
                        subtitle = "Alerty przy wyraźnym sentymencie dla obserwowanych",
                        checked = prefs.newsAlertsEnabled,
                        help = "Powiadomienie przychodzi dla nowego artykułu o obserwowanym instrumencie, gdy automatyczna analiza oznaczy jego wydźwięk jako pozytywny lub negatywny. Zawsze otwórz i przeczytaj źródło."
                    ) { onUpdatePreferences(prefs.copy(newsAlertsEnabled = it)) }
                }
            }
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = XtbColors.Surface,
                border = BorderStroke(1.dp, XtbColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Obserwowane instrumenty", style = MaterialTheme.typography.titleMedium)
                        HelpQuestion("Obserwowane instrumenty", "Alerty cenowe i wiadomości dotyczą tylko instrumentów zaznaczonych tutaj. Dotknij kafelka, aby włączyć albo wyłączyć obserwowanie.")
                    }
                    Text(
                        "Tylko zaznaczone walory wywołują alerty sygnałów i wiadomości.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        uiState.instruments.forEach { inst ->
                            FilterChip(
                                selected = inst.isWatched,
                                onClick = { onToggleWatched(inst.symbol) },
                                label = { Text(inst.xtbSymbol) },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = XtbColors.RedDarkContainer,
                                    selectedLabelColor = XtbColors.RedBright,
                                    containerColor = XtbColors.Background,
                                    labelColor = XtbColors.TextSecondary
                                ),
                                border = FilterChipDefaults.filterChipBorder(
                                    enabled = true,
                                    selected = inst.isWatched,
                                    borderColor = XtbColors.Border,
                                    selectedBorderColor = XtbColors.Red
                                )
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Button(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            onSendTestNotification()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = XtbColors.Red,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Icon(Icons.Rounded.NotificationsActive, contentDescription = null)
                    Spacer(modifier = Modifier.padding(4.dp))
                    Text("Wyślij testowe powiadomienie", fontWeight = FontWeight.Bold)
                }
                Text("Sprawdza, czy Android pozwala aplikacji wyświetlać powiadomienia.", style = MaterialTheme.typography.bodySmall, color = XtbColors.TextSecondary)
            }
        }

        item {
            Text("Ostatnie zdarzenia", style = MaterialTheme.typography.titleMedium)
        }

        items(uiState.alertHistory, key = { it.id }) { item ->
            val time = Instant.ofEpochMilli(item.timestampEpochMs)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("dd.MM HH:mm"))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = XtbColors.Surface,
                border = BorderStroke(1.dp, XtbColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        StatusPill(item.typeLabel, XtbColors.RedBright, XtbColors.RedDarkContainer)
                        Text(time, style = MaterialTheme.typography.bodySmall)
                    }
                    Text(item.title, style = MaterialTheme.typography.labelMedium)
                    Text(item.message, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun AlertSwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    help: String,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.labelMedium, color = XtbColors.TextPrimary, maxLines = 1)
                HelpQuestion(title, help)
            }
            Text(subtitle, style = MaterialTheme.typography.bodySmall)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = XtbColors.Red,
                uncheckedThumbColor = XtbColors.TextSecondary,
                uncheckedTrackColor = XtbColors.Border
            )
        )
    }
}

@Composable
private fun HelpQuestion(title: String, explanation: String) {
    var showHelp by remember(title) { mutableStateOf(false) }
    TextButton(onClick = { showHelp = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)) {
        Text("?", color = XtbColors.RedBright, fontWeight = FontWeight.Bold)
    }
    if (showHelp) {
        AlertDialog(
            onDismissRequest = { showHelp = false },
            title = { Text(title) },
            text = { Text(explanation) },
            confirmButton = { TextButton(onClick = { showHelp = false }) { Text("Rozumiem") } },
            containerColor = XtbColors.Surface
        )
    }
}
