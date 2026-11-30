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
    val apiKey: String
) {
    val configurado: Boolean
        get() = url.isNotBlank() && apiKey.isNotBlank()
}

@Configuration
class ChatbotConfig(
    @Value("\${app.chatbot.url:}") private val url: String,
    @Value("\${app.chatbot.api-key:}") private val apiKey: String,
    @Value("\${app.chatbot.connect-timeout:5s}") private val connectTimeout: Duration,
    @Value("\${app.chatbot.read-timeout:90s}") private val readTimeout: Duration
) {

    @Bean
    fun chatbotProperties(): ChatbotProperties = ChatbotProperties(url.trim(), apiKey.trim())

    @Bean("chatbotRestClient")
    fun chatbotRestClient(builder: RestClient.Builder): RestClient {
        val settings = ClientHttpRequestFactorySettings.defaults()
            .withConnectTimeout(connectTimeout)
            .withReadTimeout(readTimeout)
        return builder
            .requestFactory(ClientHttpRequestFactoryBuilder.jdk().build(settings))
            .build()
    }
}
