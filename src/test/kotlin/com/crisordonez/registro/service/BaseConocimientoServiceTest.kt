package com.crisordonez.registro.service

import com.crisordonez.registro.configuration.ChatbotProperties
import com.crisordonez.registro.model.entities.AuditoriaBaseConocimientoEntity
import com.crisordonez.registro.model.errors.BadRequestException
import com.crisordonez.registro.model.errors.ConflictException
import com.crisordonez.registro.model.errors.NotFoundException
import com.crisordonez.registro.model.errors.ServicioNoDisponibleException
import com.crisordonez.registro.model.requests.CambioActivoDocumentoRequest
import com.crisordonez.registro.model.requests.SubidaDocumentoRequest
import com.crisordonez.registro.repository.AuditoriaBaseConocimientoRepository
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.mockito.ArgumentCaptor
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.any
import org.springframework.http.HttpMethod
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.json.JsonCompareMode
import org.springframework.test.web.client.MockRestServiceServer
import org.springframework.test.web.client.match.MockRestRequestMatchers.content
import org.springframework.test.web.client.match.MockRestRequestMatchers.header
import org.springframework.test.web.client.match.MockRestRequestMatchers.method
import org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo
import org.springframework.test.web.client.response.MockRestResponseCreators.withStatus
import org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess
import org.springframework.web.client.RestClient

class BaseConocimientoServiceTest {

    private val base = "http://n8n.test/webhook/clias"
    private val apiKey = "clave-de-prueba"
    private val usuario = "admin.salud"
    private val pdf = "%PDF-1.4\ncontenido".toByteArray()

    private lateinit var auditoria: AuditoriaBaseConocimientoRepository
    private lateinit var builder: RestClient.Builder
    private lateinit var servidor: MockRestServiceServer

    @BeforeEach
    fun preparar() {
        auditoria = mock(AuditoriaBaseConocimientoRepository::class.java)
        builder = RestClient.builder()
        servidor = MockRestServiceServer.bindTo(builder).build()
    }

    private fun servicio(propiedades: ChatbotProperties = ChatbotProperties("$base/chat", apiKey)) =
        BaseConocimientoService(builder.build(), propiedades, auditoria)

    private fun request(confirma: Boolean? = true, titulo: String? = "Guía de automuestreo") =
        SubidaDocumentoRequest(titulo = titulo, fuente = "MSP Ecuador", anio = 2026, tipo = "Manual / norma",
            nivelAutoridad = 1, url = null, confirmaValidacion = confirma)

    private fun archivo(nombre: String = "Guía de Automuestreo 2026.pdf", bytes: ByteArray = pdf) =
        MockMultipartFile("archivo", nombre, "application/pdf", bytes)

    private fun auditado(): AuditoriaBaseConocimientoEntity {
        val captor = ArgumentCaptor.forClass(AuditoriaBaseConocimientoEntity::class.java)
        verify(auditoria).save(captor.capture())
        return captor.value
    }

    @Test
    fun `la URL de documentos se deriva de la del chat salvo que se configure otra`() {
        assertEquals("$base/documentos", ChatbotProperties("$base/chat", apiKey).documentosUrl)
        assertEquals("http://otro/x", ChatbotProperties("$base/chat", apiKey, "http://otro/x").documentosUrl)
        assertFalse(ChatbotProperties("http://n8n.test/otra-ruta", apiKey).documentosConfigurado)
    }

    @Test
    fun `nombre de archivo seguro y estable`() {
        assertEquals("Guia_de_Automuestreo_2026.pdf", BaseConocimientoService.nombreSeguro("Guía de Automuestreo 2026.pdf"))
        assertEquals("manual.pdf", BaseConocimientoService.nombreSeguro("C:\\docs\\manual.PDF"))
        assertEquals("", BaseConocimientoService.nombreSeguro("¿?.pdf"))
    }

    @Test
    fun `extrae el PDF de un archivo envuelto en multipart y rechaza lo que no es PDF`() {
        val pdfReal = "%PDF-1.7\n1 0 obj\nstartxref\n123\n%%EOF\n"
        val envuelto = "--Boundary_152\r\nContent-Type: application/octet-stream\r\n\r\n$pdfReal\r\n--Boundary_152--\r\n"
        assertEquals(pdfReal, String(BaseConocimientoService.extraerPdf(envuelto.toByteArray())!!))
        // Un PDF normal se devuelve tal cual (mismo arreglo, sin copiar).
        val normal = pdfReal.toByteArray()
        assertTrue(BaseConocimientoService.extraerPdf(normal) === normal)
        assertEquals(null, BaseConocimientoService.extraerPdf("no es un pdf".toByteArray()))
        assertEquals(null, BaseConocimientoService.extraerPdf(("x".repeat(5000) + pdfReal).toByteArray()))
    }

    @Test
    fun `lista los documentos con la API key y normaliza el estado`() {
        servidor.expect(requestTo("$base/documentos"))
            .andExpect(method(HttpMethod.GET))
            .andExpect(header("X-API-Key", apiKey))
            .andRespond(withSuccess("""
                [{"archivo":"a.pdf","titulo":"Guía A","fuente":"OMS","anio":2022,"nivel_autoridad":2,"activo":true,
                  "estado":"listo","fragmentos":8,"paginas":4,"subido_por":"admin.salud","creado_en":"2026-12-01T21:13:14Z"},
                 {"archivo":"b.pdf","titulo":null,"activo":false,"estado":"raro","fragmentos":null},
                 {"titulo":"sin archivo"}]
                """.trimIndent(), MediaType.APPLICATION_JSON))

        val docs = servicio().listar()

        servidor.verify()
        assertEquals(2, docs.size)
        assertEquals("Guía A", docs[0].titulo)
        assertEquals(2, docs[0].nivelAutoridad)
        assertEquals("admin.salud", docs[0].subidoPor)
        assertEquals("b.pdf", docs[1].titulo)          // sin título: se muestra el archivo
        assertEquals("procesando", docs[1].estado)     // estado desconocido
        assertFalse(docs[1].activo)
        assertEquals(0, docs[1].fragmentos)
    }

    @Test
    fun `sube el PDF a n8n con un nombre seguro, quien lo subio, y lo audita`() {
        servidor.expect(requestTo("$base/documentos"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("X-API-Key", apiKey))
            .andExpect { req ->
                val cuerpo = (req as org.springframework.mock.http.client.MockClientHttpRequest).bodyAsString
                assertTrue(cuerpo.contains("filename=\"Guia_de_Automuestreo_2026.pdf\""), cuerpo)
                // Campos de texto SIN Content-Type: si lo llevan, el webhook de n8n los toma como archivos.
                assertTrue(cuerpo.contains("name=\"subido_por\"\r\n\r\n$usuario\r\n"), cuerpo)
                assertTrue(cuerpo.contains("name=\"titulo\"\r\n\r\nGuía de automuestreo\r\n"))   // UTF-8
                assertFalse(cuerpo.contains("text/plain"))
                assertTrue(cuerpo.contains("Content-Type: application/pdf\r\n\r\n%PDF-"))
            }
            .andRespond(withStatus(HttpStatus.ACCEPTED).contentType(MediaType.APPLICATION_JSON).body(
                """{"aceptado":true,"archivo":"Guia_de_Automuestreo_2026.pdf","paginas":12,"fragmentos":30}"""))

        val r = servicio().subir(archivo(), request(), usuario)

        servidor.verify()
        assertEquals("Guia_de_Automuestreo_2026.pdf", r.archivo)
        assertEquals(12, r.paginas)
        val a = auditado()
        assertEquals("SUBIR", a.accion)
        assertEquals(usuario, a.usuario)
        assertEquals("Guía de automuestreo", a.titulo)
    }

    @Test
    fun `sin confirmar la validacion, sin titulo o sin PDF valido no llama a n8n`() {
        val s = servicio()
        assertThrows<BadRequestException> { s.subir(archivo(), request(confirma = false), usuario) }
        assertThrows<BadRequestException> { s.subir(archivo(), request(titulo = "  "), usuario) }
        assertThrows<BadRequestException> { s.subir(archivo(bytes = "no es pdf".toByteArray()), request(), usuario) }
        assertThrows<BadRequestException> { s.subir(null, request(), usuario) }
        servidor.verify()   // ninguna petición esperada
        verify(auditoria, never()).save(any())
    }

    @Test
    fun `PDF repetido con otro nombre da 409 con el archivo existente`() {
        servidor.expect(requestTo("$base/documentos"))
            .andRespond(withStatus(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON)
                .body("""{"error":"duplicado","archivo_existente":"msp_2026_manual.pdf"}"""))

        val ex = assertThrows<ConflictException> { servicio().subir(archivo(), request(), usuario) }
        assertTrue(ex.message.contains("msp_2026_manual.pdf"))
        verify(auditoria, never()).save(any())
    }

    @Test
    fun `si el firewall institucional bloquea la subida se dice con sus identificadores`() {
        servidor.expect(requestTo("$base/documentos"))
            .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR).contentType(MediaType.TEXT_HTML).body(
                "<html><body>Web Page Blocked! The page cannot be displayed. URL: x Client IP: 1.2.3.4 " +
                "Attack ID: 20000008 Message ID: 001061152431</body></html>"))
        val ex = assertThrows<ServicioNoDisponibleException> { servicio().subir(archivo(), request(), usuario) }
        assertTrue(ex.message.contains("firewall"))
        assertTrue(ex.message.contains("20000008") && ex.message.contains("001061152431"))
        verify(auditoria, never()).save(any())
    }

    @Test
    fun `si n8n no puede procesar el PDF se explica que puede estar escaneado`() {
        servidor.expect(requestTo("$base/documentos"))
            .andRespond(withStatus(HttpStatus.INTERNAL_SERVER_ERROR))
        val ex = assertThrows<BadRequestException> { servicio().subir(archivo(), request(), usuario) }
        assertTrue(ex.message.contains("escaneado"))
    }

    @Test
    fun `desactiva un documento, lo audita y devuelve su estado`() {
        servidor.expect(requestTo("$base/documentos/activo"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(header("X-API-Key", apiKey))
            .andExpect(content().json("""{"archivo":"a.pdf","activo":false}""", JsonCompareMode.STRICT))
            .andRespond(withSuccess("""{"archivo":"a.pdf","titulo":"Guía A","activo":false}""", MediaType.APPLICATION_JSON))
        servidor.expect(requestTo("$base/documentos"))
            .andRespond(withSuccess("""[{"archivo":"a.pdf","titulo":"Guía A","activo":false,"estado":"listo","fragmentos":8}]""",
                MediaType.APPLICATION_JSON))

        val r = servicio().cambiarActivo(CambioActivoDocumentoRequest("a.pdf", false), usuario)

        servidor.verify()
        assertFalse(r.activo)
        val a = auditado()
        assertEquals("DESACTIVAR", a.accion)
        assertEquals("Guía A", a.titulo)
    }

    @Test
    fun `documento inexistente da 404 y n8n caido da 503`() {
        servidor.expect(requestTo("$base/documentos/activo"))
            .andRespond(withStatus(HttpStatus.NOT_FOUND).body("""{"error":"no_encontrado"}"""))
        assertThrows<NotFoundException> { servicio().cambiarActivo(CambioActivoDocumentoRequest("x.pdf", true), usuario) }

        assertThrows<ServicioNoDisponibleException> {
            servicio(ChatbotProperties("", "")).listar()
        }
    }
}
