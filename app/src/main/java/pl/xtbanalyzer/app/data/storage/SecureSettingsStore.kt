package pl.xtbanalyzer.app.data.storage

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import pl.xtbanalyzer.app.domain.model.AiProviderConfig
import pl.xtbanalyzer.app.domain.model.AiProviderType
import pl.xtbanalyzer.app.domain.model.AlertPreferences
import pl.xtbanalyzer.app.domain.model.EmailDeliveryMode
import pl.xtbanalyzer.app.domain.model.EmailSettings
import pl.xtbanalyzer.app.domain.model.MarketDataSettings
import pl.xtbanalyzer.app.security.CryptoManager
import pl.xtbanalyzer.app.security.SecretSanitizer

private val Context.securePrefsDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "xtb_analyzer_secure_prefs"
)

/**
 * Przechowuje ustawienia aplikacji w Jetpack DataStore.
 * Wszystkie klucze API i sekrety są szyfrowane przez AndroidKeyStore (AES-256-GCM)
 * przed zapisaniem na dysku i nigdy nie trafiają do logów ani kopii zapasowych.
 */
class SecureSettingsStore(
    private val context: Context,
    private val cryptoManager: CryptoManager = CryptoManager()
) {
    private val activeProviderKey = stringPreferencesKey("active_ai_provider")
    private val watchedSymbolsKey = stringSetPreferencesKey("watched_symbols")

    // Market data
    private val finnhubKeyEnc = stringPreferencesKey("finnhub_api_key_enc")
    private val twelveDataKeyEnc = stringPreferencesKey("twelve_data_api_key_enc")
    private val alphaVantageKeyEnc = stringPreferencesKey("alpha_vantage_api_key_enc")
    private val useStooqKey = booleanPreferencesKey("use_stooq_gpw")
    private val useGoogleRssKey = booleanPreferencesKey("use_google_news_rss")

    // Email
    private val emailRecipientKey = stringPreferencesKey("email_default_recipient")
    private val emailModeKey = stringPreferencesKey("email_delivery_mode")
    private val emailWebhookUrlKey = stringPreferencesKey("email_webhook_url")
    private val emailFromKey = stringPreferencesKey("email_from_address")
    private val emailApiKeyEnc = stringPreferencesKey("email_api_key_enc")

    // Alerts
    private val alertGpwKey = booleanPreferencesKey("alert_gpw_open_close")
    private val alertUsKey = booleanPreferencesKey("alert_us_open_close")
    private val alertSignalsKey = booleanPreferencesKey("alert_price_signals")
    private val alertNewsKey = booleanPreferencesKey("alert_news")
    private val alertMinMoveKey = doublePreferencesKey("alert_min_move_pct")

    private fun providerApiKey(type: AiProviderType) = stringPreferencesKey("ai_${type.name}_key_enc")
    private fun providerEndpointKey(type: AiProviderType) = stringPreferencesKey("ai_${type.name}_endpoint")
    private fun providerModelKey(type: AiProviderType) = stringPreferencesKey("ai_${type.name}_model")
    private fun providerDeploymentKey(type: AiProviderType) = stringPreferencesKey("ai_${type.name}_deployment")

    val activeProviderFlow: Flow<AiProviderType> = context.securePrefsDataStore.data.map { prefs ->
        val raw = prefs[activeProviderKey]
        runCatching { if (raw != null) AiProviderType.valueOf(raw) else AiProviderType.GROQ }
            .getOrDefault(AiProviderType.GROQ)
    }

    val providerConfigsFlow: Flow<List<AiProviderConfig>> = context.securePrefsDataStore.data.map { prefs ->
        val activeName = prefs[activeProviderKey] ?: AiProviderType.GROQ.name
        val activeType = runCatching { AiProviderType.valueOf(activeName) }.getOrDefault(AiProviderType.GROQ)

        AiProviderType.entries.map { type ->
            val plainKey = prefs[providerApiKey(type)]?.let { cryptoManager.decrypt(it) }.orEmpty()
            AiProviderConfig(
                type = type,
                hasApiKey = plainKey.isNotBlank(),
                maskedApiKey = SecretSanitizer.maskKey(plainKey),
                endpoint = prefs[providerEndpointKey(type)] ?: type.defaultEndpoint,
                model = prefs[providerModelKey(type)] ?: type.defaultModel,
                deploymentName = prefs[providerDeploymentKey(type)].orEmpty(),
                isActive = type == activeType
            )
        }
    }

    val watchedSymbolsFlow: Flow<Set<String>> = context.securePrefsDataStore.data.map { prefs ->
        prefs[watchedSymbolsKey] ?: DEFAULT_WATCHED
    }

    val marketDataSettingsFlow: Flow<MarketDataSettings> = context.securePrefsDataStore.data.map { prefs ->
        val finnhub = prefs[finnhubKeyEnc]?.let { cryptoManager.decrypt(it) }.orEmpty()
        val twelve = prefs[twelveDataKeyEnc]?.let { cryptoManager.decrypt(it) }.orEmpty()
        val alpha = prefs[alphaVantageKeyEnc]?.let { cryptoManager.decrypt(it) }.orEmpty()
        MarketDataSettings(
            hasFinnhubKey = finnhub.isNotBlank(),
            maskedFinnhubKey = SecretSanitizer.maskKey(finnhub),
            hasTwelveDataKey = twelve.isNotBlank(),
            maskedTwelveDataKey = SecretSanitizer.maskKey(twelve),
            hasAlphaVantageKey = alpha.isNotBlank(),
            maskedAlphaVantageKey = SecretSanitizer.maskKey(alpha),
            useStooqForGpw = prefs[useStooqKey] ?: true,
            useGoogleNewsRss = prefs[useGoogleRssKey] ?: true
        )
    }

    val emailSettingsFlow: Flow<EmailSettings> = context.securePrefsDataStore.data.map { prefs ->
        val mode = prefs[emailModeKey]?.let {
            runCatching { EmailDeliveryMode.valueOf(it) }.getOrNull()
        } ?: EmailDeliveryMode.INTENT
        val apiKey = prefs[emailApiKeyEnc]?.let { cryptoManager.decrypt(it) }.orEmpty()
        EmailSettings(
            defaultRecipient = prefs[emailRecipientKey].orEmpty(),
            mode = mode,
            webhookUrl = prefs[emailWebhookUrlKey] ?: "https://api.resend.com/emails",
            fromAddress = prefs[emailFromKey] ?: "XTB Analizator <onboarding@resend.dev>",
            hasApiKey = apiKey.isNotBlank(),
            maskedApiKey = SecretSanitizer.maskKey(apiKey)
        )
    }

    val alertPreferencesFlow: Flow<AlertPreferences> = context.securePrefsDataStore.data.map { prefs ->
        AlertPreferences(
            gpwOpenCloseEnabled = prefs[alertGpwKey] ?: true,
            usOpenCloseEnabled = prefs[alertUsKey] ?: true,
            priceSignalAlertsEnabled = prefs[alertSignalsKey] ?: true,
            newsAlertsEnabled = prefs[alertNewsKey] ?: true,
            minPriceChangePercentAlert = prefs[alertMinMoveKey] ?: 3.0
        )
    }

    suspend fun getDecryptedAiApiKey(type: AiProviderType): String {
        val enc = context.securePrefsDataStore.data.first()[providerApiKey(type)] ?: return ""
        return cryptoManager.decrypt(enc).orEmpty()
    }

    suspend fun getDecryptedFinnhubKey(): String {
        val enc = context.securePrefsDataStore.data.first()[finnhubKeyEnc] ?: return ""
        return cryptoManager.decrypt(enc).orEmpty()
    }

    suspend fun getDecryptedAlphaVantageKey(): String {
        val enc = context.securePrefsDataStore.data.first()[alphaVantageKeyEnc] ?: return ""
        return cryptoManager.decrypt(enc).orEmpty()
    }

    suspend fun getDecryptedTwelveDataKey(): String {
        val enc = context.securePrefsDataStore.data.first()[twelveDataKeyEnc] ?: return ""
        return cryptoManager.decrypt(enc).orEmpty()
    }

    suspend fun getDecryptedEmailApiKey(): String {
        val enc = context.securePrefsDataStore.data.first()[emailApiKeyEnc] ?: return ""
        return cryptoManager.decrypt(enc).orEmpty()
    }

    suspend fun saveAiProviderConfig(
        type: AiProviderType,
        newApiKey: String?, // null = nie zmieniaj istniejącego; "" = usuń
        endpoint: String,
        model: String,
        deploymentName: String,
        setAsActive: Boolean
    ) {
        context.securePrefsDataStore.edit { prefs ->
            when {
                newApiKey == null -> Unit
                newApiKey.isBlank() -> prefs.remove(providerApiKey(type))
                else -> prefs[providerApiKey(type)] = cryptoManager.encrypt(newApiKey.trim())
            }
            prefs[providerEndpointKey(type)] = endpoint.trim().ifBlank { type.defaultEndpoint }
            prefs[providerModelKey(type)] = model.trim().ifBlank { type.defaultModel }
            prefs[providerDeploymentKey(type)] = deploymentName.trim()
            if (setAsActive) {
                prefs[activeProviderKey] = type.name
            }
        }
    }

    suspend fun setActiveProvider(type: AiProviderType) {
        context.securePrefsDataStore.edit { prefs ->
            prefs[activeProviderKey] = type.name
        }
    }

    suspend fun clearAiApiKey(type: AiProviderType) {
        context.securePrefsDataStore.edit { prefs ->
            prefs.remove(providerApiKey(type))
        }
    }

    suspend fun saveMarketDataSettings(
        newFinnhubKey: String?,
        newTwelveDataKey: String?,
        newAlphaVantageKey: String?,
        useStooqForGpw: Boolean,
        useGoogleNewsRss: Boolean
    ) {
        context.securePrefsDataStore.edit { prefs ->
            when {
                newFinnhubKey == null -> Unit
                newFinnhubKey.isBlank() -> prefs.remove(finnhubKeyEnc)
                else -> prefs[finnhubKeyEnc] = cryptoManager.encrypt(newFinnhubKey.trim())
            }
            when {
                newTwelveDataKey == null -> Unit
                newTwelveDataKey.isBlank() -> prefs.remove(twelveDataKeyEnc)
                else -> prefs[twelveDataKeyEnc] = cryptoManager.encrypt(newTwelveDataKey.trim())
            }
            when {
                newAlphaVantageKey == null -> Unit
                newAlphaVantageKey.isBlank() -> prefs.remove(alphaVantageKeyEnc)
                else -> prefs[alphaVantageKeyEnc] = cryptoManager.encrypt(newAlphaVantageKey.trim())
            }
            prefs[useStooqKey] = useStooqForGpw
            prefs[useGoogleRssKey] = useGoogleNewsRss
        }
    }

    suspend fun saveEmailSettings(
        defaultRecipient: String,
        mode: EmailDeliveryMode,
        webhookUrl: String,
        fromAddress: String,
        newApiKey: String?
    ) {
        context.securePrefsDataStore.edit { prefs ->
            prefs[emailRecipientKey] = defaultRecipient.trim()
            prefs[emailModeKey] = mode.name
            prefs[emailWebhookUrlKey] = webhookUrl.trim().ifBlank { "https://api.resend.com/emails" }
            prefs[emailFromKey] = fromAddress.trim().ifBlank { "XTB Analizator <onboarding@resend.dev>" }
            when {
                newApiKey == null -> Unit
                newApiKey.isBlank() -> prefs.remove(emailApiKeyEnc)
                else -> prefs[emailApiKeyEnc] = cryptoManager.encrypt(newApiKey.trim())
            }
        }
    }

    suspend fun saveAlertPreferences(prefsModel: AlertPreferences) {
        context.securePrefsDataStore.edit { prefs ->
            prefs[alertGpwKey] = prefsModel.gpwOpenCloseEnabled
            prefs[alertUsKey] = prefsModel.usOpenCloseEnabled
            prefs[alertSignalsKey] = prefsModel.priceSignalAlertsEnabled
            prefs[alertNewsKey] = prefsModel.newsAlertsEnabled
            prefs[alertMinMoveKey] = prefsModel.minPriceChangePercentAlert.coerceIn(0.5, 20.0)
        }
    }

    suspend fun toggleWatchedSymbol(symbol: String) {
        context.securePrefsDataStore.edit { prefs ->
            val current = (prefs[watchedSymbolsKey] ?: DEFAULT_WATCHED).toMutableSet()
            if (symbol in current) current.remove(symbol) else current.add(symbol)
            prefs[watchedSymbolsKey] = current
        }
    }

    companion object {
        val DEFAULT_WATCHED = setOf("NVDA", "AAPL", "CDR.PL", "CSPX.UK")
    }
}
