package pl.xtbanalyzer.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import pl.xtbanalyzer.app.domain.model.EmailDeliveryMode
import pl.xtbanalyzer.app.domain.model.EmailSettings
import pl.xtbanalyzer.app.ui.theme.XtbColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmailComposerSheet(
    initialRecipient: String,
    initialSubject: String,
    emailSettings: EmailSettings,
    isSending: Boolean,
    previewProvider: (includeRecs: Boolean, includeRisk: Boolean, includeNews: Boolean) -> String,
    onDismiss: () -> Unit,
    onSend: (recipient: String, subject: String, includeRecs: Boolean, includeRisk: Boolean, includeNews: Boolean) -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var recipient by remember(initialRecipient) { mutableStateOf(initialRecipient) }
    var subject by remember(initialSubject) { mutableStateOf(initialSubject) }
    var includeRecs by remember { mutableStateOf(true) }
    var includeRisk by remember { mutableStateOf(true) }
    var includeNews by remember { mutableStateOf(true) }
    var showPreview by remember { mutableStateOf(false) }

    val isEmailValid = remember(recipient) {
        recipient.trim().matches(Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$"))
    }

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
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(Icons.Rounded.Email, contentDescription = null, tint = XtbColors.RedBright)
                Column {
                    Text("Wyślij raport na e-mail", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (emailSettings.mode == EmailDeliveryMode.WEBHOOK_API)
                            "Tryb: bezpośrednie API / Webhook"
                        else
                            "Tryb: aplikacja pocztowa (Intent)",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            OutlinedTextField(
                value = recipient,
                onValueChange = { recipient = it },
                label = { Text("Adres e-mail odbiorcy") },
                placeholder = { Text("np. jan.kowalski@domena.pl") },
                singleLine = true,
                isError = recipient.isNotBlank() && !isEmailValid,
                supportingText = {
                    if (recipient.isNotBlank() && !isEmailValid) {
                        Text("Podaj poprawny adres e-mail", color = XtbColors.Negative)
                    }
                },
                colors = redBlackTextFieldColors(),
                modifier = Modifier.fillMaxWidth()
            )

            OutlinedTextField(
                value = subject,
                onValueChange = { subject = it },
                label = { Text("Temat wiadomości") },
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
                Column(modifier = Modifier.padding(10.dp)) {
                    Text(
                        "Zawartość raportu",
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                    CheckOption("Rekomendacje AI i szacunki %", includeRecs) { includeRecs = it }
                    CheckOption("Ocena ryzyka i uzasadnienie", includeRisk) { includeRisk = it }
                    CheckOption("Wiadomości i sentyment mediów", includeNews) { includeNews = it }
                    CheckOption("Ostrzeżenie o ryzyku (wymagane)", true) {}
                }
            }

            TextButton(onClick = { showPreview = !showPreview }) {
                Text(
                    if (showPreview) "Ukryj podgląd treści" else "Pokaż podgląd treści",
                    color = XtbColors.RedBright
                )
            }

            if (showPreview) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = XtbColors.Background,
                    border = BorderStroke(1.dp, XtbColors.Border),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                ) {
                    Text(
                        text = previewProvider(includeRecs, includeRisk, includeNews),
                        style = MaterialTheme.typography.bodySmall,
                        color = XtbColors.TextSecondary,
                        modifier = Modifier
                            .padding(12.dp)
                            .verticalScroll(rememberScrollState())
                    )
                }
            }

            Spacer(modifier = Modifier.height(4.dp))

            Button(
                onClick = { onSend(recipient.trim(), subject.trim(), includeRecs, includeRisk, includeNews) },
                enabled = isEmailValid && subject.isNotBlank() && !isSending,
                colors = ButtonDefaults.buttonColors(
                    containerColor = XtbColors.Red,
                    contentColor = Color.White,
                    disabledContainerColor = XtbColors.Border
                ),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
            ) {
                if (isSending) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(20.dp)
                    )
                } else {
                    Text(
                        if (emailSettings.mode == EmailDeliveryMode.WEBHOOK_API) "Wyślij teraz" else "Otwórz w poczcie",
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun CheckOption(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth()
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(
                checkedColor = XtbColors.Red,
                uncheckedColor = XtbColors.TextMuted,
                checkmarkColor = Color.White
            )
        )
        Text(label, style = MaterialTheme.typography.bodyMedium, color = XtbColors.TextPrimary)
    }
}

@Composable
fun redBlackTextFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedBorderColor = XtbColors.Red,
    unfocusedBorderColor = XtbColors.Border,
    focusedLabelColor = XtbColors.RedBright,
    unfocusedLabelColor = XtbColors.TextMuted,
    focusedTextColor = XtbColors.TextPrimary,
    unfocusedTextColor = XtbColors.TextPrimary,
    cursorColor = XtbColors.RedBright,
    focusedContainerColor = XtbColors.Surface,
    unfocusedContainerColor = XtbColors.Surface
)
