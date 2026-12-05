package com.example.wallpaperapp.domain.repository

interface FontRepository {
    suspend fun saveCustomFont(uriString: String): String?
}
