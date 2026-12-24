package pl.xtbanalyzer.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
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
import pl.xtbanalyzer.app.domain.model.AiProviderConfig
import pl.xtbanalyzer.app.domain.model.AiProviderStatus
import pl.xtbanalyzer.app.ui.theme.XtbColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AiProviderConfigSheet(
    config: AiProviderConfig,
    isTesting: Boolean,
    testResultMessage: String?,
    onDismiss: () -> Unit,
    onSave: (newApiKey: String?, endpoint: String, model: String, deployment: String, setAsActive: Boolean) -> Unit,
    onTest: (newApiKey: String?, endpoint: String, model: String, deployment: String) -> Unit,
    onClearKey: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var apiKeyInput by remember(config.type) { mutableStateOf("") }
    var showKey by remember { mutableStateOf(false) }
    var endpoint by remember(config.type, config.endpoint) { mutableStateOf(config.endpoint) }
    var model by remember(config.type, config.model) { mutableStateOf(config.model) }
    var deployment by remember(config.type, config.deploymentName) { mutableStateOf(config.deploymentName) }
    var setAsActive by remember(config.type, config.isActive) { mutableStateOf(config.isActive) }

    val prefixWarning = config.type.apiKeyPrefixWarning?.let { prefix ->
        apiKeyInput.isNotBlank() && !apiKeyInput.trim().startsWith(prefix)
    } ?: false

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = XtbColors.SurfaceElevated,
        contentColor = XtbColors.TextPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(config.type.displayName, style = MaterialTheme.typography.titleLarge)
                    Text(
                        text = if (config.hasApiKey)
                            "Zapisany klucz (zaszyfrowany): ${config.maskedApiKey}"
                        else
                            "Klucze szyfrowane w AndroidKeyStore (AES-256-GCM)",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                val (fg, bg) = when (config.status) {
                    AiProviderStatus.ACTIVE -> XtbColors.RedBright to XtbColors.RedDarkContainer
                    AiProviderStatus.CONFIGURED -> XtbColors.Positive to XtbColors.PositiveBg
                    AiProviderStatus.NOT_CONFIGURED -> XtbColors.TextMuted to XtbColors.Surface
                }
                StatusPill(
                    text = if (config.isActive) "✓ Aktywny" else config.status.label,
                    textColor = fg,
                    backgroundColor = bg
                )
            }

            // Masked API key field
            OutlinedTextField(
                value = apiKeyInput,
                onValueChange = { apiKeyInput = it },
                label = {
                    Text(
                        if (config.hasApiKey) "Nowy klucz API (zostaw puste, by zachować)"
                        else if (config.type.requiresApiKey) "Klucz API"
                        else "Klucz API (opcjonalny)"
                    )
                },
                placeholder = { Text(config.type.apiKeyHint) },
                singleLine = true,
                visualTransformation = if (showKey) VisualTransformation.None else PasswordVisualTransformation(),
                trailingIcon = {
                    IconButton(onClick = { showKey = !showKey }) {
                        Icon(
                            imageVector = if (showKey) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                            contentDescription = if (showKey) "Ukryj klucz" else "Pokaż klucz",
                            tint = XtbColors.TextSecondary
                        )
                    }
                },
                isError = prefixWarning,
                supportingText = {
                    if (prefixWarning) {
                        Text(
                            "Oczekiwany prefix klucza NVIDIA to „nvapi-”.",
                            color = XtbColors.Negative
                        )
                    }
                },
                colors = redBlackTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = endpoint,
                onValueChange = { endpoint = it },
                label = { Text("Adres endpointu API") },
                singleLine = true,
                colors = redBlackTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            if (config.type.requiresDeploymentField) {
                OutlinedTextField(
                    value = deployment,
                    onValueChange = { deployment = it },
                    label = { Text("Nazwa wdrożenia (Deployment)") },
                    placeholder = { Text("np. gpt-4o-mini") },
                    singleLine = true,
                    colors = redBlackTextFieldColors(),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            OutlinedTextField(
                value = model,
                onValueChange = { model = it },
                label = {
                    Text(
                        if (config.type.requiresDeploymentField) "Wersja API (api-version)"
                        else "Nazwa modelu"
                    )
                },
                singleLine = true,
                colors = redBlackTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            Surface(
                shape = RoundedCornerShape(12.dp),
                color = XtbColors.Surface,
                border = BorderStroke(1.dp, XtbColors.Border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Ustaw jako aktywnego dostawcę", style = MaterialTheme.typography.labelMedium)
                        Text(
                            "Tylko jeden dostawca AI może być aktywny naraz.",
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Switch(
                        checked = setAsActive,
                        onCheckedChange = { setAsActive = it },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = XtbColors.Red,
                            uncheckedThumbColor = XtbColors.TextSecondary,
                            uncheckedTrackColor = XtbColors.Border
                        )
                    )
                }
            }

            AnimatedVisibility(visible = !testResultMessage.isNullOrBlank()) {
                val isOk = testResultMessage?.startsWith("Połączenie działa") == true
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isOk) XtbColors.PositiveBg else XtbColors.NegativeBg,
                    border = BorderStroke(
                        1.dp,
                        (if (isOk) XtbColors.Positive else XtbColors.Negative).copy(alpha = 0.45f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(10.dp)
                    ) {
                        if (isOk) {
                            Icon(
                                Icons.Rounded.CheckCircle,
                                contentDescription = null,
                                tint = XtbColors.Positive,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Text(
                            text = testResultMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isOk) XtbColors.Positive else XtbColors.Negative
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                OutlinedButton(
                    onClick = {
                        onTest(
                            apiKeyInput.takeIf { it.isNotBlank() },
                            endpoint,
                            model,
                            deployment
                        )
                    },
                    enabled = !isTesting,
                    border = BorderStroke(1.dp, XtbColors.Border),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                ) {
                    if (isTesting) {
                        CircularProgressIndicator(
                            color = XtbColors.RedBright,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Text("Testuj", color = XtbColors.TextPrimary)
                    }
                }

                Button(
                    onClick = {
                        onSave(
                            apiKeyInput.takeIf { it.isNotBlank() },
                            endpoint,
                            model,
                            deployment,
                            setAsActive
                        )
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = XtbColors.Red,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1.3f)
                        .height(48.dp)
                ) {
                    Text("Zapisz konfigurację", fontWeight = FontWeight.Bold)
                }
            }

            if (config.hasApiKey) {
                TextButton(
                    onClick = onClearKey,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Icon(
                        Icons.Rounded.DeleteOutline,
                        contentDescription = null,
                        tint = XtbColors.Negative,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.size(6.dp))
                    Text("Usuń zapisany klucz API", color = XtbColors.Negative)
                }
            }
        }
    }
}
