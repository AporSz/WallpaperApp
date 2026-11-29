package com.example.wallpaperapp.domain.engine

sealed interface RenderResult<out B> {
    data class Success<out B>(val value: B) : RenderResult<B>
    data object PermanentUriError : RenderResult<Nothing>
    data class TransientError(val cause: Throwable? = null) : RenderResult<Nothing>
}
