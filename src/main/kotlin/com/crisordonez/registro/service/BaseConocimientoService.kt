package com.crisordonez.registro.service

import com.crisordonez.registro.configuration.ChatbotProperties
import com.crisordonez.registro.model.dtos.CambioActivoN8nRequest
import com.crisordonez.registro.model.dtos.DocumentoN8n
import com.crisordonez.registro.model.dtos.ErrorDocumentoN8n
import com.crisordonez.registro.model.dtos.SubidaDocumentoN8n
import com.crisordonez.registro.model.entities.AuditoriaBaseConocimientoEntity
import com.crisordonez.registro.model.errors.BadRequestException
import com.crisordonez.registro.model.errors.ConflictException
import com.crisordonez.registro.model.errors.NotFoundException
import com.crisordonez.registro.model.errors.ServicioNoDisponibleException
import com.crisordonez.registro.model.requests.CambioActivoDocumentoRequest
import com.crisordonez.registro.model.requests.SubidaDocumentoRequest
import com.crisordonez.registro.model.responses.AuditoriaBaseConocimientoResponse
import com.crisordonez.registro.model.responses.DocumentoConocimientoResponse
import com.crisordonez.registro.model.responses.SubidaDocumentoResponse
import com.crisordonez.registro.repository.AuditoriaBaseConocimientoRepository
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.stereotype.Service
import org.springframework.web.client.RestClient
import org.springframework.web.client.RestClientException
import org.springframework.web.multipart.MultipartFile
import java.text.Normalizer

/**
 * Panel "Base de conocimiento": el equipo de salud sube guías ya validadas y las activa o desactiva.
 * Los documentos viven en clias_rag y los procesa n8n (workflows E y F); aquí se valida, se reenvía
 * con la API key y se registra quién hizo qué.
 */
@Service
class BaseConocimientoService(
    @Qualifier("chatbotRestClient") private val restClient: RestClient,
    private val propiedades: ChatbotProperties,
    private val auditoria: AuditoriaBaseConocimientoRepository,
    private val objectMapper: ObjectMapper = jacksonObjectMapper()
) : BaseConocimientoServiceInterface {

    private val log = LoggerFactory.getLogger(this.javaClass)

    companion object {
        const val MAX_BYTES = 30L * 1024 * 1024
        const val NO_DISPONIBLE = "La base de conocimiento no está disponible en este momento. Inténtalo de nuevo en unos minutos."
        private val ESTADOS = setOf("procesando", "listo", "error")

        /** Hasta dónde se busca el inicio del PDF (la especificación tolera basura antes, hasta 1 KB). */
        private const val MAX_PREFIJO = 4096

        /**
         * El PDF dentro del archivo, o null si no hay uno. Algunos PDF descargados de revistas quedan
         * "envueltos" en una petición multipart guardada (--Boundary… antes de %PDF- y después de %%EOF):
         * los visores los abren, pero la extracción de texto puede fallar. Se envía solo de %PDF- al
         * último %%EOF. Las posiciones internas del PDF (xref) no cambian: son relativas a %PDF-.
         */
        fun extraerPdf(bytes: ByteArray): ByteArray? {
            val inicio = indiceDe(bytes, "%PDF-".toByteArray(), 0, minOf(bytes.size, MAX_PREFIJO))
            if (inicio < 0) return null
            val eof = "%%EOF".toByteArray()
            var fin = bytes.size
            val ultimoEof = ultimoIndiceDe(bytes, eof, inicio)
            if (ultimoEof >= 0) {
                fin = ultimoEof + eof.size
                if (fin < bytes.size && bytes[fin] == '\r'.code.toByte()) fin++
                if (fin < bytes.size && bytes[fin] == '\n'.code.toByte()) fin++
            }
            return if (inicio == 0 && fin == bytes.size) bytes else bytes.copyOfRange(inicio, fin)
        }

        private fun indiceDe(b: ByteArray, patron: ByteArray, desde: Int, hasta: Int): Int {
            for (i in desde..hasta - patron.size) {
                if (patron.indices.all { b[i + it] == patron[it] }) return i
            }
            return -1
        }

        private fun ultimoIndiceDe(b: ByteArray, patron: ByteArray, minimo: Int): Int {
            for (i in b.size - patron.size downTo minimo) {
                if (patron.indices.all { b[i + it] == patron[it] }) return i
            }
            return -1
        }

        /**
         * Página "Web Page Blocked!" del firewall institucional (no viene de n8n): devuelve
         * (Attack ID, Message ID) para que el administrador de red pueda ubicar el evento.
         */
        fun bloqueoFirewall(cuerpo: String): Pair<String, String>? {
            if (!cuerpo.contains("Web Page Blocked", ignoreCase = true)) return null
            val ataque = Regex("Attack ID:\\s*(\\d+)").find(cuerpo)?.groupValues?.get(1) ?: "?"
            val mensaje = Regex("Message ID:\\s*(\\d+)").find(cuerpo)?.groupValues?.get(1) ?: "?"
            return ataque to mensaje
        }

        /** Nombre seguro y estable: sin carpetas, sin tildes, solo [A-Za-z0-9._-], extensión .pdf. */
        fun nombreSeguro(original: String?): String {
            val base = (original ?: "").substringAfterLast('/').substringAfterLast('\\').trim()
            val sinTildes = Normalizer.normalize(base, Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            val sinExtension = sinTildes.replace(Regex("(?i)\\.pdf$"), "")
            val limpio = sinExtension.replace(Regex("[^A-Za-z0-9._-]+"), "_").trim('_', '.').take(150)
            return if (limpio.isEmpty()) "" else "$limpio.pdf"
        }
    }

    override fun listar(): List<DocumentoConocimientoResponse> {
        verificarConfiguracion()
        val documentos = try {
            restClient.get()
                .uri(propiedades.documentosUrl)
                .header("X-API-Key", propiedades.apiKey)
                .accept(MediaType.APPLICATION_JSON)
                .retrieve()
                .body(Array<DocumentoN8n>::class.java)
        } catch (ex: RestClientException) {
            log.warn("Base de conocimiento: no se pudo listar - ${ex.javaClass.simpleName}: ${ex.message?.take(200)}")
            throw ServicioNoDisponibleException(NO_DISPONIBLE)
        }
        return documentos.orEmpty().mapNotNull { it.aRespuesta() }
    }

    override fun subir(archivo: MultipartFile?, request: SubidaDocumentoRequest, usuario: String): SubidaDocumentoResponse {
        verificarConfiguracion()
        if (archivo == null || archivo.isEmpty) throw BadRequestException("Adjunta el PDF de la guía")
        if (archivo.size > MAX_BYTES) throw BadRequestException("El PDF no puede superar ${MAX_BYTES / (1024 * 1024)} MB")
        val bytes = extraerPdf(archivo.bytes) ?: throw BadRequestException("El archivo no es un PDF válido")
        val nombre = nombreSeguro(archivo.originalFilename)
        if (nombre.isEmpty()) throw BadRequestException("El nombre del archivo no es válido")

        val titulo = request.titulo?.trim().orEmpty()
        val fuente = request.fuente?.trim().orEmpty()
        val nivel = request.nivelAutoridad ?: 3
        val errores = buildList {
            if (titulo.isEmpty()) add("el título es obligatorio")
            if (titulo.length > 300) add("el título no puede superar 300 caracteres")
            if (fuente.isEmpty()) add("el organismo (fuente) es obligatorio")
            if (nivel !in 1..4) add("el nivel de autoridad debe estar entre 1 y 4")
            request.anio?.let { if (it !in 1950..2100) add("el año no es válido") }
            if (request.confirmaValidacion != true) add("confirma que el equipo de salud validó el documento")
        }
        if (errores.isNotEmpty()) throw BadRequestException(errores.joinToString("; ").replaceFirstChar { it.uppercase() })

        val campos = buildList {
            add("titulo" to titulo)
            add("fuente" to fuente)
            add("nivel_autoridad" to nivel.toString())
            add("subido_por" to usuario)
            request.anio?.let { add("anio" to it.toString()) }
            request.tipo?.trim()?.takeIf { it.isNotEmpty() }?.let { add("tipo" to it) }
            request.url?.trim()?.takeIf { it.isNotEmpty() }?.let { add("url" to it) }
        }.map { (k, v) -> k to v.replace(Regex("[\\r\\n]+"), " ") }
        val limite = "----clias" + java.util.UUID.randomUUID().toString().replace("-", "")
        val cuerpo = multipart(limite, campos, nombre, bytes)

        val subida = intercambiar("subir $nombre") {
            restClient.post()
                .uri(propiedades.documentosUrl)
                .header("X-API-Key", propiedades.apiKey)
                .contentType(MediaType.parseMediaType("multipart/form-data; boundary=$limite"))
                .body(cuerpo)
        }
        if (!subida.status.is2xxSuccessful) {
            log.warn("Base de conocimiento: n8n respondió ${subida.status.value()} al subir $nombre - ${subida.cuerpo.take(300)}")
        }
        bloqueoFirewall(subida.cuerpo)?.let { (ataque, mensaje) ->
            log.error("Base de conocimiento: el firewall institucional bloqueó la subida de $nombre " +
                "(Attack ID $ataque, Message ID $mensaje). Hace falta una excepción para el webhook de documentos.")
            throw ServicioNoDisponibleException(
                "El firewall de la universidad bloqueó la subida de este PDF (Attack ID $ataque, Message ID $mensaje). " +
                "Pide al administrador de red una excepción para el webhook de documentos del chatbot."
            )
        }
        when {
            subida.status.is2xxSuccessful -> Unit
            subida.status.value() == 409 -> {
                val existente = leer(subida.cuerpo, ErrorDocumentoN8n::class.java)?.archivoExistente
                throw ConflictException("Este PDF ya está cargado" + (existente?.let { " como \"$it\"" } ?: ""))
            }
            subida.status.value() == 400 -> throw BadRequestException(
                "n8n rechazó el documento: " + (leer(subida.cuerpo, ErrorDocumentoN8n::class.java)?.detalles
                    ?.joinToString("; ") ?: "datos inválidos")
            )
            // El fragmentado falla si el PDF no tiene texto (escaneado): n8n responde 500.
            subida.status.is5xxServerError -> throw BadRequestException(
                "No se pudo procesar el PDF. Verifica que tenga texto seleccionable (no escaneado)."
            )
            else -> throw ServicioNoDisponibleException(NO_DISPONIBLE)
        }
        val r = leer(subida.cuerpo, SubidaDocumentoN8n::class.java)

        registrar(usuario, "SUBIR", nombre, titulo,
            "fuente=$fuente; nivel=$nivel; páginas=${r?.paginas}; fragmentos=${r?.fragmentos}")
        log.info("Base de conocimiento: $usuario subió $nombre (${r?.paginas} páginas, ${r?.fragmentos} fragmentos)")
        return SubidaDocumentoResponse(
            archivo = nombre,
            titulo = titulo,
            paginas = r?.paginas,
            fragmentos = r?.fragmentos,
            mensaje = "Documento recibido. Se está procesando; estará disponible para el chat en unos minutos."
        )
    }

    override fun cambiarActivo(request: CambioActivoDocumentoRequest, usuario: String): DocumentoConocimientoResponse {
        verificarConfiguracion()
        val archivo = request.archivo?.trim().orEmpty()
        val activo = request.activo ?: throw BadRequestException("Indica si el documento queda activo")
        if (archivo.isEmpty()) throw BadRequestException("Indica el archivo del documento")

        val cambio = intercambiar("cambiar activo de $archivo") {
            restClient.post()
                .uri(propiedades.documentosUrl + "/activo")
                .header("X-API-Key", propiedades.apiKey)
                .contentType(MediaType.APPLICATION_JSON)
                .body(CambioActivoN8nRequest(archivo, activo))
        }
        when {
            cambio.status.is2xxSuccessful -> Unit
            cambio.status.value() == 404 -> throw NotFoundException("No existe el documento \"$archivo\"")
            cambio.status.value() == 400 -> throw BadRequestException("Datos inválidos para cambiar el documento")
            else -> throw ServicioNoDisponibleException(NO_DISPONIBLE)
        }
        val titulo = leer(cambio.cuerpo, DocumentoN8n::class.java)?.titulo
        registrar(usuario, if (activo) "ACTIVAR" else "DESACTIVAR", archivo, titulo, null)
        log.info("Base de conocimiento: $usuario ${if (activo) "activó" else "desactivó"} $archivo")

        return listar().firstOrNull { it.archivo == archivo }
            ?: throw NotFoundException("No existe el documento \"$archivo\"")
    }

    override fun historial(): List<AuditoriaBaseConocimientoResponse> =
        auditoria.findTop100ByOrderByFechaDesc().map {
            AuditoriaBaseConocimientoResponse(it.fecha, it.usuario, it.accion, it.archivo, it.titulo, it.detalle)
        }

    // ------------------------------------------------------------------------------------------

    private class Respuesta(val status: HttpStatusCode, val cuerpo: String)

    /** Ejecuta la petición sin lanzar por códigos 4xx/5xx: el llamador decide según el código. */
    private fun intercambiar(que: String, peticion: () -> RestClient.RequestBodySpec): Respuesta = try {
        peticion().exchange { _, res ->
            Respuesta(res.statusCode, res.body.readAllBytes().toString(Charsets.UTF_8))
        } ?: throw ServicioNoDisponibleException(NO_DISPONIBLE)
    } catch (ex: RestClientException) {
        log.warn("Base de conocimiento: no se pudo $que - ${ex.javaClass.simpleName}: ${ex.message?.take(200)}")
        throw ServicioNoDisponibleException(NO_DISPONIBLE)
    }

    /**
     * Cuerpo multipart armado a mano, como lo envía un navegador: los campos de texto van SIN
     * Content-Type (en UTF-8). Con Content-Type, el webhook de n8n los toma como archivos y llegan
     * vacíos; el conversor de Spring se lo agrega a cada parte, por eso no se usa.
     */
    private fun multipart(limite: String, campos: List<Pair<String, String>>, archivo: String, pdf: ByteArray): ByteArray {
        val salida = java.io.ByteArrayOutputStream(pdf.size + 2048)
        fun escribir(s: String) = salida.write(s.toByteArray(Charsets.UTF_8))
        for ((nombre, valor) in campos) {
            escribir("--$limite\r\nContent-Disposition: form-data; name=\"$nombre\"\r\n\r\n$valor\r\n")
        }
        escribir("--$limite\r\nContent-Disposition: form-data; name=\"archivo\"; filename=\"$archivo\"\r\n")
        escribir("Content-Type: application/pdf\r\n\r\n")
        salida.write(pdf)
        escribir("\r\n--$limite--\r\n")
        return salida.toByteArray()
    }

    private fun <T> leer(json: String, tipo: Class<T>): T? =
        runCatching { objectMapper.readValue(json, tipo) }.getOrNull()

    private fun verificarConfiguracion() {
        if (!propiedades.documentosConfigurado) {
            log.error("Base de conocimiento sin configurar: falta CHATBOT_URL (o CHATBOT_DOCUMENTOS_URL) o CHATBOT_API_KEY")
            throw ServicioNoDisponibleException(NO_DISPONIBLE)
        }
    }

    private fun registrar(usuario: String, accion: String, archivo: String, titulo: String?, detalle: String?) {
        auditoria.save(AuditoriaBaseConocimientoEntity(
            usuario = usuario.take(100), accion = accion, archivo = archivo.take(255),
            titulo = titulo?.take(500), detalle = detalle
        ))
    }

    private fun DocumentoN8n.aRespuesta(): DocumentoConocimientoResponse? {
        val archivo = archivo ?: return null
        return DocumentoConocimientoResponse(
            archivo = archivo,
            titulo = titulo ?: archivo,
            fuente = fuente,
            anio = anio,
            tipo = tipo,
            nivelAutoridad = nivelAutoridad,
            url = url,
            activo = activo ?: true,
            estado = estado?.takeIf { it in ESTADOS } ?: "procesando",
            error = error,
            fragmentos = fragmentos ?: 0,
            paginas = paginas,
            subidoPor = subidoPor,
            creadoEn = creadoEn,
            actualizadoEn = actualizadoEn
        )
    }
}
