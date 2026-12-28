package com.henry.vigia

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "personas")
data class Persona(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val nombre: String,
    val contacto: String = "",
    val embedding: FloatArray,
    val creadaEn: Long = System.currentTimeMillis()
)

