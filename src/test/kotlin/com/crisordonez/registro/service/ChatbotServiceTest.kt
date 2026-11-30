package com.crisordonez.registro.service

import com.crisordonez.registro.configuration.ChatbotProperties
import com.crisordonez.registro.model.entities.PacienteEntity
import com.crisordonez.registro.model.entities.SesionChatEntity
import com.crisordonez.registro.model.errors.BadRequestException
import com.crisordonez.registro.model.errors.NotFoundException
import com.crisordonez.registro.model.errors.ServicioNoDisponibleException
import com.crisordonez.registro.model.requests.ChatbotMensajeRequest
import com.crisordonez.registro.repository.SesionChatRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withServerError
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient
import java.net.SocketTimeoutException
import java.time.LocalDateTime
import java.util.Optional
import java.util.UUID

class ChatbotServiceTest {

    private val url = "http://n8n.test/webhook/clias/chat"
    private val apiKey = "clave-de-prueba"
    private val usuario = "0999999999"

    private lateinit var repositorio: SesionChatRepository
    private lateinit var restClientBuilder: RestClient.Builder
    private lateinit var servidor: MockRestServiceServer
    private lateinit var sesion: SesionChatEntity

    @BeforeEach
    fun preparar() {
        repositorio = mock(SesionChatRepository::class.java)
        restClientBuilder = RestClient.builder()
        servidor = MockRestServiceServer.bindTo(restClientBuilder).build()
        sesion = SesionChatEntity(
            tipo = "CHATBOT",
            inicio = LocalDateTime.now(),
            fin = LocalDateTime.now(),
            paciente = mock(PacienteEntity::class.java)
        )
        `when`(repositorio.findByPublicIdAndPacienteCuentaNombreUsuario(sesion.publicId, usuario))
            .thenReturn(Optional.of(sesion))
    }

    private fun servicio(propiedades: ChatbotProperties = ChatbotProperties(url, apiKey)) =
        ChatbotService(repositorio, restClientBuilder.build(), propiedades)

    private fun enviar(mensaje: String?, sessionId: UUID = sesion.publicId, propiedades: ChatbotProperties = ChatbotProperties(url, apiKey)) =
        servicio(propiedades).enviarMensaje(sessionId, usuario, ChatbotMensajeRequest(mensaje))

    @Test
    fun `reenvía a n8n solo el id de sesión y el mensaje, con la API key, y mapea la respuesta`() {
        servidor.expect(requestTo(url))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("X-API-Key", apiKey))
            .andExpect(content().json(
                """{"session_id":"${sesion.publicId}","mensaje":"¿Y a qué edad debo hacerlo?"}""",
                JsonCompareMode.STRICT
            ))
            .andRespond(withSuccess(
                """
                {"session_id":"${sesion.publicId}","respuesta":"Entre los 30 y 65 años [1].","detalle":null,"recurso":"",
                 "ruta":"rag","score":0.74,"latencia_ms":2400,"interaccion_id":"42",
                 "fuentes":[{"n":1,"tipo":"faq_validada","id":"utter_automuestreo_edad"},
                            {"n":2,"tipo":"documento","id":"abc","etiqueta":"MSP Ecuador, 2026: Manual, p. 58","url":"https://salud.gob.ec/m.pdf"}]}
                """.trimIndent(),
                MediaType.APPLICATION_JSON
            ))

        val r = enviar("  ¿Y a qué edad debo hacerlo?  ")

        servidor.verify()
        assertEquals("Entre los 30 y 65 años [1].", r.respuesta)
        assertEquals("rag", r.ruta)
        assertEquals("42", r.interaccionId)
        assertNull(r.detalle)
        assertNull(r.recurso)
        assertEquals(2, r.fuentes.size)
        assertEquals("Respuesta validada CLIAS", r.fuentes[0].etiqueta)
        assertEquals("MSP Ecuador, 2026: Manual, p. 58", r.fuentes[1].etiqueta)
        assertEquals("https://salud.gob.ec/m.pdf", r.fuentes[1].url)
    }

    @Test
    fun `una respuesta de error de n8n (ruta error, HTTP 200) se devuelve tal cual`() {
        servidor.expect(requestTo(url)).andRespond(withSuccess(
            """{"respuesta":"En este momento no puedo responder tu pregunta.","ruta":"error","fuentes":[]}""",
            MediaType.APPLICATION_JSON
        ))

        val r = enviar("hola")

        assertEquals("error", r.ruta)
        assertEquals("En este momento no puedo responder tu pregunta.", r.respuesta)
    }

    @Test
    fun `sesión inexistente o de otra usuaria responde 404 sin llamar a n8n`() {
        assertThrows<NotFoundException> { enviar("hola", sessionId = UUID.randomUUID()) }
        servidor.verify()
    }

    @Test
    fun `sesión que no es de tipo CHATBOT responde 400`() {
        sesion.tipo = "EXAMEN"
        assertThrows<BadRequestException> { enviar("hola") }
        servidor.verify()
    }

    @Test
    fun `mensaje vacío o demasiado largo responde 400`() {
        assertThrows<BadRequestException> { enviar(null) }
        assertThrows<BadRequestException> { enviar("   ") }
        assertThrows<BadRequestException> { enviar("a".repeat(ChatbotService.MAX_CARACTERES_MENSAJE + 1)) }
        servidor.verify()
    }

    @Test
    fun `chatbot sin URL o sin API key responde 503 sin llamar a n8n`() {
        assertThrows<ServicioNoDisponibleException> { enviar("hola", propiedades = ChatbotProperties(url, "")) }
        assertThrows<ServicioNoDisponibleException> { enviar("hola", propiedades = ChatbotProperties("", apiKey)) }
        servidor.verify()
    }

    @Test
    fun `error 500 de n8n responde 503 con mensaje seguro`() {
        servidor.expect(requestTo(url)).andRespond(withServerError())

        val ex = assertThrows<ServicioNoDisponibleException> { enviar("hola") }
        assertEquals(ChatbotService.MENSAJE_NO_DISPONIBLE, ex.message)
    }

    @Test
    fun `timeout de n8n responde 503`() {
        servidor.expect(requestTo(url)).andRespond { throw SocketTimeoutException("Read timed out") }

        assertThrows<ServicioNoDisponibleException> { enviar("hola") }
    }

    @Test
    fun `respuesta vacía de n8n responde 503`() {
        servidor.expect(requestTo(url)).andRespond(withSuccess("{}", MediaType.APPLICATION_JSON))

        assertThrows<ServicioNoDisponibleException> { enviar("hola") }
    }
}
