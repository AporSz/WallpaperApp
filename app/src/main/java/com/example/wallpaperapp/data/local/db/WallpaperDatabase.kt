package com.example.wallpaperapp.data.local.db

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [QuoteEntity::class, ImageEntity::class, CustomFontEntity::class],
    version = 3,
    exportSchema = false
)
abstract class WallpaperDatabase : RoomDatabase() {
    abstract fun quoteDao(): QuoteDao
    abstract fun imageDao(): ImageDao
    abstract fun customFontDao(): CustomFontDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE quotes ADD COLUMN showQuotationMarks INTEGER NOT NULL DEFAULT 1")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // New custom-font registry table. Quotes/images tables are untouched.
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS custom_fonts (" +
                        "id TEXT NOT NULL PRIMARY KEY, " +
                        "displayName TEXT NOT NULL, " +
                        "filePath TEXT NOT NULL, " +
                        "dateAdded INTEGER NOT NULL)"
                )
            }
        }
    }
}
