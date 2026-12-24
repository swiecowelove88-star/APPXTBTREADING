package pl.xtbanalyzer.app.domain.model

import kotlinx.serialization.Serializable

/**
 * Dokładna lista dostawców AI w wymaganej kolejności i z wymaganymi nazwami.
 */
@Serializable
enum class AiProviderType(
    val displayName: String,
    val protocol: AiProtocol,
    val defaultEndpoint: String,
    val defaultModel: String,
    val requiresApiKey: Boolean,
    val requiresCustomEndpoint: Boolean,
    val requiresDeploymentField: Boolean = false,
    val apiKeyHint: String = "",
    val apiKeyPrefixWarning: String? = null
) {
    OPENAI(
        displayName = "OpenAI",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultEndpoint = "https://api.openai.com/v1",
        defaultModel = "gpt-4o-mini",
        requiresApiKey = true,
        requiresCustomEndpoint = false,
        apiKeyHint = "sk-..."
    ),
    DEEPSEEK(
        displayName = "DeepSeek",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultEndpoint = "https://api.deepseek.com",
        defaultModel = "deepseek-chat",
        requiresApiKey = true,
        requiresCustomEndpoint = false,
        apiKeyHint = "sk-..."
    ),
    GROQ(
        displayName = "Groq",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultEndpoint = "https://api.groq.com/openai/v1",
        defaultModel = "llama-3.3-70b-versatile",
        requiresApiKey = true,
        requiresCustomEndpoint = false,
        apiKeyHint = "gsk_..."
    ),
    GOOGLE_GEMINI(
        displayName = "Google (Gemini)",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultEndpoint = "https://generativelanguage.googleapis.com/v1beta/openai",
        defaultModel = "gemini-2.0-flash",
        requiresApiKey = true,
        requiresCustomEndpoint = false,
        apiKeyHint = "AIza..."
    ),
    OLLAMA(
        displayName = "Ollama",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultEndpoint = "http://10.0.2.2:11434/v1",
        defaultModel = "llama3.1:8b",
        requiresApiKey = false,
        requiresCustomEndpoint = true,
        apiKeyHint = "Opcjonalnie (np. dla proxy)"
    ),
    LM_STUDIO(
        displayName = "LM Studio",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultEndpoint = "http://10.0.2.2:1234/v1",
        defaultModel = "local-model",
        requiresApiKey = false,
        requiresCustomEndpoint = true,
        apiKeyHint = "Opcjonalnie"
    ),
    ANTHROPIC(
        displayName = "Anthropic (Claude)",
        protocol = AiProtocol.ANTHROPIC_MESSAGES,
        defaultEndpoint = "https://api.anthropic.com/v1",
        defaultModel = "claude-3-5-sonnet-20241022",
        requiresApiKey = true,
        requiresCustomEndpoint = false,
        apiKeyHint = "sk-ant-..."
    ),
    AZURE_OPENAI(
        displayName = "Azure OpenAI",
        protocol = AiProtocol.AZURE_OPENAI,
        defaultEndpoint = "https://TWOJ-ZASOB.openai.azure.com",
        defaultModel = "2024-10-21",
        requiresApiKey = true,
        requiresCustomEndpoint = true,
        requiresDeploymentField = true,
        apiKeyHint = "Klucz zasobu Azure OpenAI"
    ),
    AZURE_AI(
        displayName = "Azure AI",
        protocol = AiProtocol.AZURE_AI_INFERENCE,
        defaultEndpoint = "https://TWOJ-ENDPOINT.services.ai.azure.com/models",
        defaultModel = "gpt-4o-mini",
        requiresApiKey = true,
        requiresCustomEndpoint = true,
        apiKeyHint = "Klucz Azure AI Foundry"
    ),
    NVIDIA(
        displayName = "NVIDIA (klucze nvapi-)",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultEndpoint = "https://integrate.api.nvidia.com/v1",
        defaultModel = "meta/llama-3.1-70b-instruct",
        requiresApiKey = true,
        requiresCustomEndpoint = false,
        apiKeyHint = "nvapi-...",
        apiKeyPrefixWarning = "nvapi-"
    ),
    MISTRAL(
        displayName = "Mistral",
        protocol = AiProtocol.OPENAI_COMPATIBLE,
        defaultEndpoint = "https://api.mistral.ai/v1",
        defaultModel = "mistral-small-latest",
        requiresApiKey = true,
        requiresCustomEndpoint = false,
        apiKeyHint = "Klucz API Mistral"
    )
}

@Serializable
enum class AiProtocol {
    OPENAI_COMPATIBLE,
    ANTHROPIC_MESSAGES,
    AZURE_OPENAI,
    AZURE_AI_INFERENCE
}

enum class AiProviderStatus(val label: String) {
    ACTIVE("Aktywny"),
    CONFIGURED("Skonfigurowany"),
    NOT_CONFIGURED("Nieskonfigurowany")
}

data class AiProviderConfig(
    val type: AiProviderType,
    val hasApiKey: Boolean = false,
    val maskedApiKey: String = "",
    val endpoint: String = type.defaultEndpoint,
    val model: String = type.defaultModel,
    val deploymentName: String = "",
    val isActive: Boolean = false
) {
    val isConfigured: Boolean
        get() = when {
            type.requiresApiKey -> hasApiKey && endpoint.isNotBlank() &&
                (!type.requiresDeploymentField || deploymentName.isNotBlank())
            else -> endpoint.isNotBlank() && model.isNotBlank()
        }

    val status: AiProviderStatus
        get() = when {
            isActive -> AiProviderStatus.ACTIVE
            isConfigured -> AiProviderStatus.CONFIGURED
            else -> AiProviderStatus.NOT_CONFIGURED
        }
}
