package com.example.wallpaperapp.data.local.db

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.example.wallpaperapp.domain.model.FontType
import com.example.wallpaperapp.domain.model.QuoteFont

@Entity(tableName = "custom_fonts")
data class CustomFontEntity(
    @PrimaryKey val id: String,
    val displayName: String,
    val filePath: String,
    val dateAdded: Long = System.currentTimeMillis()
) {
    // Populates customFilePath from the row so Prompt 3 can do the missing-file check
    // without a schema change. (No missing-file filtering here — that is Prompt 3.)
    fun toDomain(): QuoteFont = QuoteFont(
        id = id,
        name = displayName,
        type = FontType.CUSTOM_FILE,
        customFilePath = filePath
    )

    companion object {
        fun fromDomain(font: QuoteFont): CustomFontEntity = CustomFontEntity(
            id = font.id,
            displayName = font.name,
            filePath = font.customFilePath ?: ""
        )
    }
}
