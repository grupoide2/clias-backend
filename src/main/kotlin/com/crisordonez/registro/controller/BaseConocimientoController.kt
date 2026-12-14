package com.crisordonez.registro.controller

import com.crisordonez.registro.model.requests.CambioActivoDocumentoRequest
import com.crisordonez.registro.model.requests.SubidaDocumentoRequest
import com.crisordonez.registro.model.responses.AuditoriaBaseConocimientoResponse
import com.crisordonez.registro.model.responses.DocumentoConocimientoResponse
import com.crisordonez.registro.model.responses.SubidaDocumentoResponse
import com.crisordonez.registro.service.BaseConocimientoServiceInterface
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.access.prepost.PreAuthorize
import org.springframework.security.core.Authentication
import org.springframework.web.bind.annotation.*
import org.springframework.web.multipart.MultipartFile

/** Panel "Base de conocimiento" del chatbot (clias-admin). */
@RestController
@RequestMapping("/admin/base-conocimiento")
@PreAuthorize("hasRole('ADMIN')")
class BaseConocimientoController(
    private val service: BaseConocimientoServiceInterface
) {

    @GetMapping("/documentos")
    fun listar(): ResponseEntity<List<DocumentoConocimientoResponse>> = ResponseEntity.ok(service.listar())

    /** Multipart: archivo (PDF) + titulo, fuente, anio, tipo, nivelAutoridad, url, confirmaValidacion. */
    @PostMapping("/documentos", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun subir(
        @RequestParam("archivo", required = false) archivo: MultipartFile?,
        @RequestParam(required = false) titulo: String?,
        @RequestParam(required = false) fuente: String?,
        @RequestParam(required = false) anio: Int?,
        @RequestParam(required = false) tipo: String?,
        @RequestParam(required = false) nivelAutoridad: Int?,
        @RequestParam(required = false) url: String?,
        @RequestParam(required = false) confirmaValidacion: Boolean?,
        authentication: Authentication
    ): ResponseEntity<SubidaDocumentoResponse> =
        ResponseEntity.status(HttpStatus.ACCEPTED).body(
            service.subir(
                archivo,
                SubidaDocumentoRequest(titulo, fuente, anio, tipo, nivelAutoridad, url, confirmaValidacion),
                authentication.name
            )
        )

    /** Body: {archivo, activo}. El nombre del archivo puede tener espacios, por eso no va en la ruta. */
    @PostMapping("/documentos/activo")
    fun cambiarActivo(
        @RequestBody request: CambioActivoDocumentoRequest,
        authentication: Authentication
    ): ResponseEntity<DocumentoConocimientoResponse> =
        ResponseEntity.ok(service.cambiarActivo(request, authentication.name))

    @GetMapping("/historial")
    fun historial(): ResponseEntity<List<AuditoriaBaseConocimientoResponse>> = ResponseEntity.ok(service.historial())
}
