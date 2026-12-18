package com.crisordonez.registro.model.responses

/**
 * Respuesta del chatbot para la app.
 * - respuesta: texto principal (markdown).
 * - detalle: texto del botón "Más información" (puede ser null).
 * - recurso: nombre del PDF/imagen que la app muestra con /archivo/nombre/{nombre} (puede ser null).
 * - ruta: faq (respuesta validada) | rag (generada) | fijo (guardarraíl de crisis/violencia) | error.
 */
data class ChatbotMensajeResponse(
    val respuesta: String,
    val detalle: String?,
    val recurso: String?,
    val ruta: String,
    val fuentes: List<FuenteChatbotResponse>,
    val interaccionId: String?
)

data class FuenteChatbotResponse(
    val tipo: String,
    val etiqueta: String?,
    val url: String?
)
