package com.example.galleryakio.data

import java.text.Normalizer

/** Lowercase, strip diacritics (đ→d too) so "Đà Lạt", "da lat" and "DA LAT" all match. */
fun normalizeForSearch(s: String): String {
    val decomposed = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
    return decomposed.replace(Regex("\\p{Mn}+"), "").replace('đ', 'd')
}
