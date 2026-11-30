package com.crisordonez.registro.service

import com.crisordonez.registro.model.requests.ChatbotMensajeRequest
import com.crisordonez.registro.model.responses.ChatbotMensajeResponse
import java.util.UUID

interface ChatbotServiceInterface {

    /** Reenvía el mensaje de la usuaria al chatbot RAG y devuelve su respuesta. */
    fun enviarMensaje(sessionPublicId: UUID, nombreUsuario: String, request: ChatbotMensajeRequest): ChatbotMensajeResponse
}
