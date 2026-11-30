package com.crisordonez.registro.model.requests

/** Mensaje de la usuaria al chatbot. Se valida en ChatbotService (no vacío, máximo 1000 caracteres). */
data class ChatbotMensajeRequest(
    val mensaje: String? = null
)
