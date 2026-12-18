package com.crisordonez.registro.model.dtos

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty

/**
 * Contrato con el workflow "CLIAS | C Chat API" de n8n (POST /webhook/clias/chat).
 * session_id es el publicId de la SesionChat (UUID aleatorio): nunca datos de la paciente.
 */
data class ChatbotN8nRequest(
    @JsonProperty("session_id")
    val sessionId: String,
    val mensaje: String
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ChatbotN8nResponse(
    val respuesta: String? = null,
    val detalle: String? = null,
    val recurso: String? = null,
    val ruta: String? = null,
    val fuentes: List<ChatbotN8nFuente>? = null,
    @JsonProperty("interaccion_id")
    val interaccionId: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ChatbotN8nFuente(
    val tipo: String? = null,
    val id: String? = null,
    val etiqueta: String? = null,
    val url: String? = null
)
