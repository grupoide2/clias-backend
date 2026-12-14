package com.crisordonez.registro.service

import com.crisordonez.registro.model.requests.CambioActivoDocumentoRequest
import com.crisordonez.registro.model.requests.SubidaDocumentoRequest
import com.crisordonez.registro.model.responses.AuditoriaBaseConocimientoResponse
import com.crisordonez.registro.model.responses.DocumentoConocimientoResponse
import com.crisordonez.registro.model.responses.SubidaDocumentoResponse
import org.springframework.web.multipart.MultipartFile

interface BaseConocimientoServiceInterface {

    /** Guías de la base de conocimiento del chatbot, con su estado de procesamiento. */
    fun listar(): List<DocumentoConocimientoResponse>

    /** Sube una guía ya validada por el equipo de salud; n8n la fragmenta y vectoriza. */
    fun subir(archivo: MultipartFile?, request: SubidaDocumentoRequest, usuario: String): SubidaDocumentoResponse

    /** Activa o desactiva una guía (desactivada: el chat no la usa, pero se conserva). */
    fun cambiarActivo(request: CambioActivoDocumentoRequest, usuario: String): DocumentoConocimientoResponse

    /** Últimas acciones del panel (quién subió, activó o desactivó qué). */
    fun historial(): List<AuditoriaBaseConocimientoResponse>
}
