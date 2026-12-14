package com.crisordonez.registro.model.dtos

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty

/**
 * Contrato con los workflows de n8n del panel "Base de conocimiento":
 *  - E: POST /webhook/clias/documentos (multipart) sube y procesa un PDF.
 *  - F: GET /webhook/clias/documentos lista; POST /webhook/clias/documentos/activo activa o desactiva.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
data class DocumentoN8n(
    val archivo: String? = null,
    val titulo: String? = null,
    val fuente: String? = null,
    val anio: Int? = null,
    val tipo: String? = null,
    @JsonProperty("nivel_autoridad")
    val nivelAutoridad: Int? = null,
    val url: String? = null,
    val aprobado: Boolean? = null,
    val activo: Boolean? = null,
    val estado: String? = null,
    val error: String? = null,
    val fragmentos: Int? = null,
    val paginas: Int? = null,
    @JsonProperty("subido_por")
    val subidoPor: String? = null,
    @JsonProperty("creado_en")
    val creadoEn: String? = null,
    @JsonProperty("actualizado_en")
    val actualizadoEn: String? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SubidaDocumentoN8n(
    val archivo: String? = null,
    val titulo: String? = null,
    val paginas: Int? = null,
    val fragmentos: Int? = null
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ErrorDocumentoN8n(
    val error: String? = null,
    val detalles: List<String>? = null,
    @JsonProperty("archivo_existente")
    val archivoExistente: String? = null
)

data class CambioActivoN8nRequest(
    val archivo: String,
    val activo: Boolean
)
