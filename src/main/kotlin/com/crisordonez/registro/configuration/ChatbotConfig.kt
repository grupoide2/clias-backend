package com.crisordonez.registro.configuration

import org.springframework.beans.factory.annotation.Value
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.web.client.RestClient
import java.time.Duration

/**
 * Conexión con el chatbot RAG (workflow "CLIAS | C Chat API" de n8n).
 * La URL y la API key llegan por variables de entorno (CHATBOT_URL, CHATBOT_API_KEY); nunca van en el código.
 */
data class ChatbotProperties(
    val url: String,
    val apiKey: String,
    /** Webhooks de documentos del panel (workflows E y F). Vacío: se deriva de [url]. */
    private val documentosUrlConfigurada: String = ""
) {
    val configurado: Boolean
        get() = url.isNotBlank() && apiKey.isNotBlank()

    /** …/webhook/clias/documentos: misma base que el chat salvo que se configure otra. */
    val documentosUrl: String
        get() = documentosUrlConfigurada.ifBlank {
            if (url.endsWith("/clias/chat")) url.removeSuffix("/clias/chat") + "/clias/documentos" else ""
        }

    val documentosConfigurado: Boolean
        get() = documentosUrl.isNotBlank() && apiKey.isNotBlank()
}

@Configuration
class ChatbotConfig(
    @Value("\${app.chatbot.url:}") private val url: String,
    @Value("\${app.chatbot.api-key:}") private val apiKey: String,
    @Value("\${app.chatbot.documentos-url:}") private val documentosUrl: String,
    @Value("\${app.chatbot.connect-timeout:5s}") private val connectTimeout: Duration,
    @Value("\${app.chatbot.read-timeout:90s}") private val readTimeout: Duration
) {

    @Bean
    fun chatbotProperties(): ChatbotProperties = ChatbotProperties(url.trim(), apiKey.trim(), documentosUrl.trim())

    /**
     * Cliente HTTP/1.1 (HttpURLConnection). No se usa el HttpClient del JDK: por defecto intenta
     * HTTP/2 con "Upgrade: h2c" sobre http:// y el webhook de n8n nunca responde (la petición vence por timeout).
     */
    @Bean("chatbotRestClient")
    fun chatbotRestClient(builder: RestClient.Builder): RestClient {
        val settings = ClientHttpRequestFactorySettings.defaults()
            .withConnectTimeout(connectTimeout)
            .withReadTimeout(readTimeout)
        return builder
            .requestFactory(ClientHttpRequestFactoryBuilder.simple().build(settings))
            .build()
    }
}
