package com.crisordonez.registro.repository

import com.crisordonez.registro.model.entities.AuditoriaBaseConocimientoEntity
import org.springframework.data.repository.CrudRepository

interface AuditoriaBaseConocimientoRepository : CrudRepository<AuditoriaBaseConocimientoEntity, Long> {

    fun findTop100ByOrderByFechaDesc(): List<AuditoriaBaseConocimientoEntity>
}
