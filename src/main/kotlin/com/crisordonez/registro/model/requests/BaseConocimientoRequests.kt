package com.crisordonez.registro.model.requests

/** Metadatos de una guía que se sube desde el panel (el PDF va aparte, en el multipart). */
data class SubidaDocumentoRequest(
    val titulo: String?,
    val fuente: String?,
    val anio: Int? = null,
    val tipo: String? = null,
    val nivelAutoridad: Int? = null,
    val url: String? = null,
    /** La persona confirma que el equipo de salud validó el documento: solo se suben guías validadas. */
    val confirmaValidacion: Boolean? = null
)

data class CambioActivoDocumentoRequest(
    val archivo: String?,
    val activo: Boolean?
)
