package com.crisordonez.registro.service

import com.crisordonez.registro.configuration.ChatbotProperties
import com.crisordonez.registro.model.dtos.ChatbotN8nRequest
import com.crisordonez.registro.model.dtos.ChatbotN8nResponse
import com.crisordonez.registro.model.errors.BadRequestException
import com.crisordonez.registro.model.errors.NotFoundException
import com.crisordonez.registro.model.errors.ServicioNoDisponibleException
import com.crisordonez.registro.model.requests.ChatbotMensajeRequest
import com.crisordonez.registro.model.responses.ChatbotMensajeResponse
import com.crisordonez.registro.model.responses.FuenteChatbotResponse
import com.crisordonez.registro.repository.SesionChatRepository
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import java.util.UUID

/**
 * Puente entre la app y el chatbot RAG (n8n).
 *
 * Privacidad: a n8n solo se envía el publicId de la SesionChat (UUID aleatorio por conversación) y el texto
 * del mensaje. Nunca el teléfono, la cédula, el nombre, el publicId de la cuenta ni el JWT.
 * El texto de los mensajes no se escribe en los logs (son datos de salud).
 */
@Service
class ChatbotService(
    private val sesionChatRepository: SesionChatRepository,
    @Qualifier("chatbotRestClient") private val chatbotRestClient: RestClient,
    private val chatbotProperties: ChatbotProperties
) : ChatbotServiceInterface {

    private val log = LoggerFactory.getLogger(this.javaClass)

    companion object {
        const val MAX_CARACTERES_MENSAJE = 1000
        const val MENSAJE_NO_DISPONIBLE =
            "El asistente no está disponible en este momento. Por favor, inténtalo de nuevo en unos minutos. " +
            "Si es una emergencia, llama al 911."
        private const val ETIQUETA_FAQ = "Respuesta validada CLIAS"
    }

    override fun enviarMensaje(
        sessionPublicId: UUID,
        nombreUsuario: String,
        request: ChatbotMensajeRequest
    ): ChatbotMensajeResponse {
        val mensaje = request.mensaje?.trim().orEmpty()
        if (mensaje.isEmpty()) throw BadRequestException("El mensaje es requerido")
        if (mensaje.length > MAX_CARACTERES_MENSAJE) {
            throw BadRequestException("El mensaje no puede superar $MAX_CARACTERES_MENSAJE caracteres")
        }

        // Solo sesiones de la usuaria autenticada; si es ajena se responde igual que si no existiera.
        val sesion = sesionChatRepository.findByPublicIdAndPacienteCuentaNombreUsuario(sessionPublicId, nombreUsuario)
            .orElseThrow { NotFoundException("La sesión de chatbot no existe") }
        if (sesion.tipo != "CHATBOT") throw BadRequestException("La sesión no es de tipo CHATBOT")

        if (!chatbotProperties.configurado) {
            log.error("Chatbot sin configurar: faltan app.chatbot.url o app.chatbot.api-key (CHATBOT_URL / CHATBOT_API_KEY)")
            throw ServicioNoDisponibleException(MENSAJE_NO_DISPONIBLE)
        }

        val inicio = System.currentTimeMillis()
        val respuesta = try {
            chatbotRestClient.post()
                .uri(chatbotProperties.url)
                .header("X-API-Key", chatbotProperties.apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON)
                .body(ChatbotN8nRequest(sessionId = sesion.publicId.toString(), mensaje = mensaje))
                .retrieve()
                .body(ChatbotN8nResponse::class.java)
        } catch (ex: RestClientException) {
            log.warn("Chatbot no disponible - SessionId: ${sesion.publicId} - ${ex.javaClass.simpleName}: ${ex.message?.take(200)}")
            throw ServicioNoDisponibleException(MENSAJE_NO_DISPONIBLE)
        }

        if (respuesta == null || respuesta.respuesta.isNullOrBlank()) {
            log.warn("Chatbot devolvió una respuesta vacía - SessionId: ${sesion.publicId}")
            throw ServicioNoDisponibleException(MENSAJE_NO_DISPONIBLE)
        }

        val ruta = respuesta.ruta ?: "desconocida"
        log.info("Mensaje de chatbot respondido - SessionId: ${sesion.publicId}, ruta: $ruta, ${System.currentTimeMillis() - inicio} ms")

        return ChatbotMensajeResponse(
            respuesta = respuesta.respuesta,
            detalle = respuesta.detalle?.takeIf { it.isNotBlank() },
            recurso = respuesta.recurso?.takeIf { it.isNotBlank() },
            ruta = ruta,
            fuentes = respuesta.fuentes.orEmpty().map { f ->
                FuenteChatbotResponse(
                    tipo = f.tipo ?: "desconocido",
                    etiqueta = f.etiqueta ?: if (f.tipo == "faq_validada") ETIQUETA_FAQ else null,
                    url = f.url
                )
            },
            interaccionId = respuesta.interaccionId
        )
    }
}
