package com.musehub.android.data

data class PromptTemplate(val name: String, val prompt: String)

/** Template prompt bawaan sederhana (setara fitur Template Prompt desktop,
 *  versi ringkas: belum bisa tambah/edit template sendiri di Android v1). */
object Templates {
    val ALL: List<PromptTemplate> = listOf(
        PromptTemplate(
            "Gambar — pemandangan",
            "Buatkan gambar pemandangan pegunungan saat matahari terbit, " +
                "gaya ilustrasi lembut, warna hangat, format vertikal 9:16."
        ),
        PromptTemplate(
            "Video — klip pendek",
            "Buatkan video pendek 5 detik: ombak pantai menyapu pasir perlahan, " +
                "kamera diam, suasana tenang, format vertikal 9:16."
        ),
        PromptTemplate(
            "Teks — caption",
            "Tuliskan 3 pilihan caption Instagram singkat dan ramah untuk foto " +
                "kopi di pagi hari, masing-masing maksimal 15 kata."
        ),
        PromptTemplate(
            "Audio — narasi",
            "Buatkan narasi suara perempuan berbahasa Indonesia, nada ceria: " +
                "\"Selamat pagi, mari mulai hari ini dengan semangat baru.\""
        )
    )
}
