package com.henry.vigia

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface PersonaDao {
    @Query("SELECT * FROM personas ORDER BY nombre ASC")
    fun todas(): Flow<List<Persona>>

    @Insert
    suspend fun insertar(persona: Persona): Long

    @Delete
    suspend fun borrar(persona: Persona)

    @Query("DELETE FROM personas")
    suspend fun borrarTodas()
}

