package com.example.wallpaperapp.data.local.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomFontDao {
    @Query("SELECT * FROM custom_fonts ORDER BY dateAdded DESC")
    suspend fun getAll(): List<CustomFontEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(font: CustomFontEntity)

    @Query("DELETE FROM custom_fonts WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("SELECT * FROM custom_fonts ORDER BY dateAdded DESC")
    fun observeAll(): Flow<List<CustomFontEntity>>
}
