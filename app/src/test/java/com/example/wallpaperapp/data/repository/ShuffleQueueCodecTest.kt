package com.example.wallpaperapp.data.repository

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Issue #79 part A: shuffle queues are JSON-encoded so arbitrary ID content (including
 * commas, e.g. custom-font file paths) round-trips, while legacy comma strings still read.
 */
class ShuffleQueueCodecTest {

    private fun roundTrip(ids: List<String>): List<String> =
        ShuffleQueueCodec.decode(ShuffleQueueCodec.encode(ids))

    @Test
    fun roundTrip_normalUuids() {
        val ids = listOf(
            "550e8400-e29b-41d4-a716-446655440000",
            "6ba7b810-9dad-11d1-80b4-00c04fd430c8"
        )
        assertEquals(ids, roundTrip(ids))
    }

    @Test
    fun roundTrip_idsContainingCommas() {
        // A custom-font path (the live trigger for this bug) and other comma-laden ids.
        val ids = listOf(
            "custom_/data/user/0/com.example.wallpaperapp/files/fonts/My, Font.ttf",
            "a,b,c",
            "plain"
        )
        val result = roundTrip(ids)
        assertEquals(ids, result)
        assertEquals("comma-bearing id must survive as a single element", 3, result.size)
    }

    @Test
    fun roundTrip_emptyList() {
        assertEquals(emptyList<String>(), roundTrip(emptyList()))
    }

    @Test
    fun roundTrip_singleElement() {
        assertEquals(listOf("builtin_sans"), roundTrip(listOf("builtin_sans")))
    }

    @Test
    fun decode_legacyCommaString_readsBack() {
        // Value persisted before JSON encoding existed.
        val legacy = "builtin_sans,builtin_serif_bold,builtin_mono_medium"
        assertEquals(
            listOf("builtin_sans", "builtin_serif_bold", "builtin_mono_medium"),
            ShuffleQueueCodec.decode(legacy)
        )
    }

    @Test
    fun decode_legacySingleId_readsBackAsOneElement() {
        // A lone legacy id is not valid JSON-array text, so it falls back to comma-split (one element).
        assertEquals(listOf("builtin_sans"), ShuffleQueueCodec.decode("builtin_sans"))
    }

    @Test
    fun decode_blank_isEmpty() {
        assertEquals(emptyList<String>(), ShuffleQueueCodec.decode(""))
    }

    @Test
    fun encode_usesJsonArray_notCommaJoin() {
        // Guards against regressing to joinToString(","): an id with a comma must NOT appear
        // as a bare comma-joined token.
        val encoded = ShuffleQueueCodec.encode(listOf("a,b"))
        assertEquals(listOf("a,b"), ShuffleQueueCodec.decode(encoded))
    }
}
