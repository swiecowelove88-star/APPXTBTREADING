package pl.xtbanalyzer.app.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pl.xtbanalyzer.app.domain.model.AiProviderConfig
import pl.xtbanalyzer.app.domain.model.AiProviderStatus
import pl.xtbanalyzer.app.domain.model.AiProviderType
import pl.xtbanalyzer.app.domain.model.EmailDeliveryMode
import pl.xtbanalyzer.app.ui.MainUiState
import pl.xtbanalyzer.app.ui.components.AiProviderConfigSheet
import pl.xtbanalyzer.app.ui.components.StatusPill
import pl.xtbanalyzer.app.ui.components.redBlackTextFieldColors
import pl.xtbanalyzer.app.ui.theme.XtbColors
import pl.xtbanalyzer.app.BuildConfig

@Composable
fun SettingsScreen(
    uiState: MainUiState,
    onSaveAiProvider: (AiProviderType, String?, String, String, String, Boolean) -> Unit,
    onTestAiProvider: (AiProviderType, String?, String, String, String) -> Unit,
    onFetchAiModels: (AiProviderType, String?, String, String) -> Unit,
    onClearProviderKey: (AiProviderType) -> Unit,
    onClearTestMessage: () -> Unit,
    onSaveMarketData: (String?, String?, String?, Boolean, Boolean) -> Unit,
    onSaveEmailSettings: (String, EmailDeliveryMode, String, String, String?) -> Unit,
    onOpenDisclaimer: () -> Unit,
    borysekEnabled: Boolean = true,
    onBorysekEnabledChanged: (Boolean) -> Unit = {},
    borysekRoamEnabled: Boolean = false,
    onBorysekRoamChanged: (Boolean) -> Unit = {},
    onBorysekWalkNow: () -> Unit = {},
    onBorysekReset: () -> Unit = {}
) {
    var editingProvider by remember { mutableStateOf<AiProviderType?>(null) }

    // Market data form state
    var finnhubInput by remember { mutableStateOf("") }
    var showFinnhubKey by remember { mutableStateOf(false) }
    var twelveInput by remember { mutableStateOf("") }
    var alphaInput by remember { mutableStateOf("") }
    var useStooq by remember(uiState.marketDataSettings.useStooqForGpw) {
        mutableStateOf(uiState.marketDataSettings.useStooqForGpw)
    }
    var useRss by remember(uiState.marketDataSettings.useGoogleNewsRss) {
        mutableStateOf(uiState.marketDataSettings.useGoogleNewsRss)
    }

    // Email form state
    var emailRecipient by remember(uiState.emailSettings.defaultRecipient) {
        mutableStateOf(uiState.emailSettings.defaultRecipient)
    }
    var emailMode by remember(uiState.emailSettings.mode) {
        mutableStateOf(uiState.emailSettings.mode)
    }
    var webhookUrl by remember(uiState.emailSettings.webhookUrl) {
        mutableStateOf(uiState.emailSettings.webhookUrl)
    }
    var emailFrom by remember(uiState.emailSettings.fromAddress) {
        mutableStateOf(uiState.emailSettings.fromAddress)
    }
    var emailKeyInput by remember { mutableStateOf("") }
    var showEmailKey by remember { mutableStateOf(false) }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 92.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .background(XtbColors.Background)
    ) {
        item {
            Column {
                Text("Ustawienia", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Podpinanie dostawców AI, dane rynkowe i wysyłka e-mail",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        // Section 1: AI Providers (EXACT order & EXACT names)
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Dostawcy AI", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Tylko jeden dostawca jest aktywny naraz. Klucze API są maskowane i szyfrowane sprzętowo.",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        items(uiState.providerConfigs, key = { it.type.name }) { cfg ->
            ProviderRowCard(
                config = cfg,
                onConfigure = {
                    onClearTestMessage()
                    editingProvider = cfg.type
                }
            )
        }

        // Section 2: Market Data Sources
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text("Źródła danych rynkowych", style = MaterialTheme.typography.titleMedium)
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = XtbColors.Surface,
                border = BorderStroke(1.dp, XtbColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "XTB wyłączyło publiczne xAPI (14.03.2025). Aplikacja korzysta z legalnych źródeł zewnętrznych.",
                        style = MaterialTheme.typography.bodySmall,
                        color = XtbColors.TextSecondary
                    )

                    OutlinedTextField(
                        value = finnhubInput,
                        onValueChange = { finnhubInput = it },
                        label = {
                            Text(
                                if (uiState.marketDataSettings.hasFinnhubKey)
                                    "Finnhub API Key (${uiState.marketDataSettings.maskedFinnhubKey})"
                                else "Finnhub API Key (notowania USA + newsy)"
                            )
                        },
                        singleLine = true,
                        visualTransformation = if (showFinnhubKey) VisualTransformation.None else PasswordVisualTransformation(),
                        trailingIcon = {
                            IconButton(onClick = { showFinnhubKey = !showFinnhubKey }) {
                                Icon(
                                    if (showFinnhubKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                    contentDescription = "Pokaż/ukryj",
                                    tint = XtbColors.TextSecondary
                                )
                            }
                        },
                        colors = redBlackTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = twelveInput,
                        onValueChange = { twelveInput = it },
                        label = {
                            Text(
                                if (uiState.marketDataSettings.hasTwelveDataKey)
                                    "Twelve Data API Key (${uiState.marketDataSettings.maskedTwelveDataKey})"
                                else "Twelve Data API Key (opcjonalny)"
                            )
                        },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = redBlackTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    OutlinedTextField(
                        value = alphaInput,
                        onValueChange = { alphaInput = it },
                        label = { Text(if (uiState.marketDataSettings.hasAlphaVantageKey) "Alpha Vantage (${uiState.marketDataSettings.maskedAlphaVantageKey})" else "Alpha Vantage API Key (finanse i dywidendy)") },
                        supportingText = { Text("Dane są pobierane na żądanie. Darmowy plan może ograniczać liczbę zapytań i dostępność funkcji.") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        colors = redBlackTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    SimpleSwitchRow("Notowania GPW ze Stooq (bez klucza)", useStooq) { useStooq = it }
                    SimpleSwitchRow("Publiczne wiadomości Google News RSS", useRss) { useRss = it }

                    Button(
                        onClick = {
                            onSaveMarketData(
                                finnhubInput.takeIf { it.isNotBlank() },
                                twelveInput.takeIf { it.isNotBlank() },
                                alphaInput.takeIf { it.isNotBlank() },
                                useStooq,
                                useRss
                            )
                            finnhubInput = ""
                            twelveInput = ""
                            alphaInput = ""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
                        shape = RoundedCornerShape(11.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Zapisz źródła danych", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Section 3: Email Settings
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Text("Wysyłka raportów na e-mail", style = MaterialTheme.typography.titleMedium)
        }

        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = XtbColors.Surface,
                border = BorderStroke(1.dp, XtbColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = emailRecipient,
                        onValueChange = { emailRecipient = it },
                        label = { Text("Domyślny adres e-mail odbiorcy") },
                        singleLine = true,
                        colors = redBlackTextFieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        EmailDeliveryMode.entries.forEach { m ->
                            FilterChip(
                                selected = emailMode == m,
                                onClick = { emailMode = m },
                                label = {
                                    Text(
                                        if (m == EmailDeliveryMode.INTENT) "Intent (poczta)" else "API / Webhook"
                                    )
                                },
                                colors = FilterChipDefaults.filterChipColors(
                                    selectedContainerColor = XtbColors.Red,
                                    selectedLabelColor = Color.White,
                                    containerColor = XtbColors.Background,
                                    labelColor = XtbColors.TextSecondary
                                )
                            )
                        }
                    }

                    if (emailMode == EmailDeliveryMode.WEBHOOK_API) {
                        OutlinedTextField(
                            value = webhookUrl,
                            onValueChange = { webhookUrl = it },
                            label = { Text("Adres HTTPS API / Webhook (np. Resend)") },
                            singleLine = true,
                            colors = redBlackTextFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = emailFrom,
                            onValueChange = { emailFrom = it },
                            label = { Text("Nadawca (From)") },
                            singleLine = true,
                            colors = redBlackTextFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = emailKeyInput,
                            onValueChange = { emailKeyInput = it },
                            label = {
                                Text(
                                    if (uiState.emailSettings.hasApiKey)
                                        "Klucz API e-mail (${uiState.emailSettings.maskedApiKey})"
                                    else "Klucz API e-mail (Bearer)"
                                )
                            },
                            singleLine = true,
                            visualTransformation = if (showEmailKey) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showEmailKey = !showEmailKey }) {
                                    Icon(
                                        if (showEmailKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                        contentDescription = "Pokaż/ukryj",
                                        tint = XtbColors.TextSecondary
                                    )
                                }
                            },
                            colors = redBlackTextFieldColors(),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    Button(
                        onClick = {
                            onSaveEmailSettings(
                                emailRecipient,
                                emailMode,
                                webhookUrl,
                                emailFrom,
                                emailKeyInput.takeIf { it.isNotBlank() }
                            )
                            emailKeyInput = ""
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red),
                        shape = RoundedCornerShape(11.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Zapisz ustawienia e-mail", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        // Section 4: Maskotka Borysek
        item {
            Spacer(modifier = Modifier.height(6.dp))
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Maskotka Borysek (Twój Byczek AI)", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Złap byczka palcem i przesuń w dowolne miejsce — lewituje i macha nóżkami. Dotknij go, żeby zobaczyć, jak się zastanawia.",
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
                    SimpleSwitchRow(
                        label = "Pokazuj Boryska",
                        checked = borysekEnabled,
                        onCheckedChange = onBorysekEnabledChanged
                    )
                    Text(
                        "Wyłącz byczka, jeśli zasłania elementy ekranu. Włączysz go ponownie tutaj.",
                        style = MaterialTheme.typography.bodySmall,
                        color = XtbColors.TextSecondary
                    )
                    SimpleSwitchRow(
                        label = "Swobodny spacer po ekranie",
                        checked = borysekRoamEnabled,
                        onCheckedChange = onBorysekRoamChanged
                    )
                    Text(
                        "Borysek sam spaceruje po ekranie, zatrzymuje się i udaje, że analizuje rynek. Zawsze możesz go złapać i przenieść.",
                        style = MaterialTheme.typography.bodySmall,
                        color = XtbColors.TextSecondary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Button(
                            onClick = onBorysekWalkNow,
                            colors = ButtonDefaults.buttonColors(containerColor = XtbColors.Red, contentColor = Color.White),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text("Niech się przejdzie teraz", fontSize = 12.sp) }
                        OutlinedButton(
                            onClick = onBorysekReset,
                            border = BorderStroke(1.dp, XtbColors.Border),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.weight(1f)
                        ) { Text("Wróć do rogu", color = XtbColors.TextPrimary, fontSize = 12.sp) }
                    }
                }
            }
        }

        // Section 5: Security & Legal
        item {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = XtbColors.Surface,
                border = BorderStroke(1.dp, XtbColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, tint = XtbColors.RedBright, modifier = Modifier.size(18.dp))
                        Text("Bezpieczeństwo kluczy", style = MaterialTheme.typography.titleMedium)
                    }
                    Text(
                        "Wszystkie klucze API są szyfrowane za pomocą AndroidKeyStore (AES-256-GCM) i przechowywane wyłącznie lokalnie z wyłączoną kopią zapasową.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedButton(
                        onClick = onOpenDisclaimer,
                        border = BorderStroke(1.dp, XtbColors.Red.copy(alpha = 0.5f)),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Wyświetl ostrzeżenie o ryzyku inwestycyjnym", color = XtbColors.RedBright)
                    }
                }
            }
        }
        item {
            Text(
                text = "XTB Analizator · wersja ${BuildConfig.VERSION_NAME}",
                style = MaterialTheme.typography.labelSmall,
                color = XtbColors.TextMuted,
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 10.dp)
            )
        }
    }

    // Bottom sheet for configuring selected AI provider
    val activeModalConfig = editingProvider?.let { type ->
        uiState.providerConfigs.firstOrNull { it.type == type }
    }
    if (activeModalConfig != null) {
        AiProviderConfigSheet(
            config = activeModalConfig,
            isTesting = uiState.isTestingProvider,
            isLoadingModels = uiState.isLoadingModels,
            availableModels = uiState.availableModels,
            testResultMessage = uiState.providerTestMessage,
            onDismiss = {
                editingProvider = null
                onClearTestMessage()
            },
            onSave = { newKey, endpoint, model, deployment, setAsActive ->
                onSaveAiProvider(activeModalConfig.type, newKey, endpoint, model, deployment, setAsActive)
                editingProvider = null
            },
            onTest = { newKey, endpoint, model, deployment ->
                onTestAiProvider(activeModalConfig.type, newKey, endpoint, model, deployment)
            },
            onFetchModels = { newKey, endpoint, model ->
                onFetchAiModels(activeModalConfig.type, newKey, endpoint, model)
            },
            onClearKey = {
                onClearProviderKey(activeModalConfig.type)
            }
        )
    }
}

@Composable
private fun ProviderRowCard(
    config: AiProviderConfig,
    onConfigure: () -> Unit
) {
    val borderColor by animateColorAsState(
        targetValue = if (config.isActive) XtbColors.Red else XtbColors.Border,
        label = "providerBorder"
    )
    val bgColor by animateColorAsState(
        targetValue = if (config.isActive) XtbColors.RedDarkContainer.copy(alpha = 0.42f) else XtbColors.Surface,
        label = "providerBg"
    )

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = bgColor,
        border = BorderStroke(if (config.isActive) 1.5.dp else 1.dp, borderColor),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    text = config.type.displayName,
                    style = MaterialTheme.typography.titleMedium,
                    color = XtbColors.TextPrimary
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val (fg, bg) = when (config.status) {
                        AiProviderStatus.ACTIVE -> Color.White to XtbColors.Red
                        AiProviderStatus.CONFIGURED -> XtbColors.Positive to XtbColors.PositiveBg
                        AiProviderStatus.NOT_CONFIGURED -> XtbColors.TextMuted to XtbColors.SurfaceElevated
                    }
                    StatusPill(
                        text = if (config.isActive) "✓ Aktywny" else config.status.label,
                        textColor = fg,
                        backgroundColor = bg
                    )
                    if (config.hasApiKey) {
                        Text(
                            text = config.maskedApiKey,
                            style = MaterialTheme.typography.bodySmall,
                            color = XtbColors.TextMuted
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            OutlinedButton(
                onClick = onConfigure,
                border = BorderStroke(
                    1.dp,
                    if (config.isActive) XtbColors.RedBright else XtbColors.Border
                ),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    "Ustaw",
                    color = if (config.isActive) XtbColors.RedBright else XtbColors.TextPrimary,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun SimpleSwitchRow(label: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = XtbColors.TextPrimary, modifier = Modifier.weight(1f))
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
