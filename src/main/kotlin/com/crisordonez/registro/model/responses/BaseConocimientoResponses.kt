package com.crisordonez.registro.model.responses

import java.time.LocalDateTime

/** Guía de la base de conocimiento del chatbot, tal como la ve el panel del admin. */
data class DocumentoConocimientoResponse(
    val archivo: String,
    val titulo: String,
    val fuente: String?,
    val anio: Int?,
    val tipo: String?,
    val nivelAutoridad: Int?,
    val url: String?,
    val activo: Boolean,
    /** procesando | listo | error */
    val estado: String,
    val error: String?,
    val fragmentos: Int,
    val paginas: Int?,
    val subidoPor: String?,
    val creadoEn: String?,
    val actualizadoEn: String?
)

data class SubidaDocumentoResponse(
    val archivo: String,
    val titulo: String,
    val paginas: Int?,
    val fragmentos: Int?,
    val mensaje: String
)

data class AuditoriaBaseConocimientoResponse(
    val fecha: LocalDateTime,
    val usuario: String,
    val accion: String,
    val archivo: String,
    val titulo: String?,
    val detalle: String?
)
