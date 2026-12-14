package com.crisordonez.registro.model.entities

import jakarta.persistence.*
import java.time.LocalDateTime

/**
 * Registro de quién subió, activó o desactivó cada guía de la base de conocimiento del chatbot.
 * Los documentos viven en clias_rag (n8n); aquí solo queda la trazabilidad del panel.
 */
@Entity
@Table(name = "auditoria_base_conocimiento")
data class AuditoriaBaseConocimientoEntity(

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    var id: Long? = null,

    @Column(nullable = false)
    var fecha: LocalDateTime = LocalDateTime.now(),

    @Column(nullable = false, length = 100)
    var usuario: String,

    /** SUBIR | ACTIVAR | DESACTIVAR */
    @Column(nullable = false, length = 15)
    var accion: String,

    @Column(nullable = false, length = 255)
    var archivo: String,

    @Column(length = 500)
    var titulo: String? = null,

    @Column(columnDefinition = "TEXT")
    var detalle: String? = null
)
