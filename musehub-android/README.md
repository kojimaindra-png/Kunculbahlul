# MuseHub Android — v1.1.0-room (Multi-Login + Ruang Bersama)

Versi Android dari **MuseHub MVP** desktop (Electron, di `../musehub-mvp/`).
Fokus versi Android pertama ini **hanya inti multi-login**: mengelola sampai
5 akun Muse milik sendiri, masing-masing dengan sesi login yang benar-benar
terpisah, plus kirim prompt dan Batch Queue sederhana per akun.

**v1.1 — Ruang Bersama (baru):** beberapa akun Muse kini saling terhubung
dan berbagi tugas & pikiran, tanpa menyatukan login mereka. Lihat
"Ruang Bersama" di bawah.

**Tidak ada fitur pembuatan akun massal** — sama seperti versi desktop,
aplikasi ini hanya mengelola akun yang memang milik pengguna sendiri.

## Ruang Bersama — akun saling berbagi tugas & pikiran

Cara pakai:

1. Di layar utama, ketuk **"Ruang Bersama — Tugas & Pikiran Antar Akun"**.
2. **+ Tugas Baru** — tulis satu prompt/tugas, pilih akun mana yang
   ditugasi (bisa satu, beberapa, atau semua). Tugas tersimpan dan
   terlihat oleh semua akun.
3. Buka layar salah satu akun yang ditugasi → status bawah layar akan
   menulis "Ada N tugas menunggu di Ruang Bersama". Ketuk **Tugas Saya**,
   pilih tugasnya, lalu **Jalankan di akun ini** — prompt dikirim lewat
   WebView akun itu, dan tugas ditandai selesai *untuk akun itu saja*.
   Akun lain tetap melihat tugasnya sebagai menunggu sampai mereka
   menjalankannya juga. Tombol **Tandai selesai** ada bila tugasnya
   ternyata sudah dikerjakan di luar aplikasi.
4. **Pikiran Bersama** — baca pikiran/ide/hasil yang dibagikan akun lain,
   supaya tidak mengulang dari nol. **+ Pikiran** (di layar akun) atau
   **+ Pikiran Baru** (di Ruang Bersama) untuk membagikan satu.

Cara kerja teknis: tugas & pikiran disimpan di satu file JSON lokal
(`filesDir/room.json`, kelas `RoomStore`) yang dibaca ulang dari disk
setiap kali dipakai — bukan SharedPreferences yang di-cache per proses.
Itu yang membuatnya terlihat lintas proses `:slot1`–`:slot5`. Yang
dibagikan hanya teks tugas/pikiran, pembuat, slot yang ditugasi, dan
status per slot. **Sesi login tetap terpisah total seperti v1.**

Batasan jujur v1.1:

- Berbagi ini **lokal di HP ini saja**, bukan server/cloud — akun di HP
  lain tidak melihatnya.
- Tugas **tidak jalan sendiri** di akun yang layarnya tertutup. Akun itu
  harus dibuka, lalu tugas dijalankan manual dari "Tugas Saya".
- Tidak ada chat real-time antar akun; yang dibagikan adalah tugas dan
  pikiran (teks), bukan percakapan dua arah yang live.

## Cara kerja multi-login (kenapa sesi tidak saling menimpa)

Di desktop, isolasi sesi memakai partition Electron per akun. Di Android
tidak ada partition, jadi dipakai cara ini:

1. Tiap slot akun (1–5) punya Activity sendiri: `Slot1Activity` …
   `Slot5Activity`, dinyatakan di `AndroidManifest.xml` dengan
   `android:process=":slotN"` yang **berbeda untuk tiap slot**.
2. Hal pertama yang dilakukan layar akun — sebelum WebView apa pun dibuat
   di proses itu — adalah memanggil
   `WebView.setDataDirectorySuffix("slotN")`.
3. Akibatnya cookie, localStorage, dan cache tiap akun tersimpan di
   direktori data WebView yang berbeda. Login akun A tidak terlihat oleh
   akun B, dan berpindah akun tidak perlu login ulang.
4. Bila suffix gagal dipasang (WebView sudah terlanjur dibuat di proses
   itu), layar akun **menutup diri dan menampilkan pesan gagal** — isolasi
   yang tidak terjamin tidak dijalankan diam-diam.

Konsekuensi yang perlu diketahui: syarat `setDataDirectorySuffix` membuat
`minSdk` aplikasi ini **28 (Android 9)**.

## Membuka & menjalankan di Android Studio

Syarat: Android Studio (disarankan Ladybug atau lebih baru) dengan
Android SDK 34 dan JDK 17 (sudah termasuk di Android Studio).

1. Buka Android Studio → **Open** → pilih folder proyek ini
   (`musehub-android/`).
2. Tunggu Gradle Sync selesai. Proyek ini memakai AGP 8.5.2, Kotlin 2.0.20,
   dan Gradle 8.7 (`gradle/wrapper/gradle-wrapper.properties`).
   Catatan: paket ini **belum menyertakan `gradlew`/`gradle-wrapper.jar`**
   karena mesin pembuatnya tidak mempunyai JDK/Gradle; Android Studio akan
   menawari membuat wrapper saat proyek dibuka, atau jalankan
   `gradle wrapper --gradle-version 8.7` sekali dari folder proyek bila
   Gradle tersedia di PATH.
3. Sambungkan HP (USB debugging aktif) atau buat emulator Android 9+.
4. Klik **Run ▶** — aplikasi terpasang sebagai "MuseHub".

## Cara pakai

1. Di layar utama, ketuk **+ Tambah Akun**, isi nama akun dan label email
   (label hanya penanda tampilan). Maksimal 5 akun; akun menempati slot
   bebas terkecil.
2. Ketuk akun untuk membukanya → login ke `https://muse.ai` di WebView
   akun itu (sekali saja; sesi tersimpan di slotnya).
3. **Kirim Prompt** — tombol di atas WebView membuka dialog: pilih template
   bawaan bila mau, tulis prompt, ketuk **Kirim**. Teks disisipkan ke
   composer chat lewat JavaScript dan tombol kirim halaman diklik bila
   ditemukan.
4. **Batch Queue** — tulis banyak prompt (satu per baris), atur jeda antar
   prompt (detik), ketuk **Jalankan**. Item berjalan berurutan; status tiap
   item (menunggu/running/done/failed + catatan) tampil di dialog dan di
   bar bawah layar akun.
5. **Hapus akun** — tekan lama akun di daftar. Data sesi slotnya ikut dicoba
   dihapus supaya akun baru yang menempati slot itu tidak mewarisi login
   lama; bila proses slot masih berjalan, penghapusan data bisa gagal dan
   aplikasi **mengatakannya terang-terangan** di pesan yang muncul.
6. Upload file dari halaman Muse didukung lewat pemilih file sistem.
   Unduhan dari halaman disimpan ke folder unduhan khusus aplikasi
   (`Android/data/com.musehub.android/files/Download/`).

## Fitur v1

- Daftar akun lokal (nama + label email), tersimpan di SharedPreferences.
- Maksimal 5 slot akun, proses Android terpisah per slot, direktori data
  WebView terpisah per slot (lihat di atas).
- WebView `https://muse.ai`: JavaScript & DOM storage aktif, upload file
  (`onShowFileChooser`), unduhan ke folder aplikasi.
- Kirim prompt lewat `evaluateJavascript` (cari textarea/contenteditable,
  set teks, dispatch event, klik tombol kirim bila ada).
- Batch Queue sederhana per akun dengan jeda yang bisa diatur dan status
  per item.
- 4 template prompt bawaan yang bisa dipilih dari dialog prompt.
- **Ruang Bersama (v1.1):** tugas bersama yang ditugaskan ke satu /
  beberapa / semua akun + pikiran bersama yang bisa dibaca semua akun
  (`RoomStore`, file `room.json` lintas proses; lihat di atas).

## Keterbatasan jujur (v1)

- **Belum ada file .apk** di paket ini. Mesin yang dipakai membuat proyek
  ini tidak mempunyai JDK/Gradle/Android SDK (sudah dicek), jadi proyek
  **belum pernah di-compile**; verifikasi yang dilakukan hanya pemeriksaan
  struktur proyek, XML well-formed, dan konsistensi nama paket/kelas.
  Build pertama harus dilakukan di Android Studio seperti langkah di atas,
  dan bila ada error compile, itu temuan pertama yang harus diperbaiki.
- **Video Assembler (FFmpeg) TIDAK termasuk** di Android v1, dan **Media
  Harvester penuh juga tidak** (yang ada hanya unduhan biasa dari halaman
  ke folder aplikasi, tanpa Vault dan tanpa dedup SHA-256 seperti desktop).
  Keduanya langkah berikutnya bila inti multi-login terbukti jalan.
- Group Room (broadcast/relay antar akun) versi desktop kini dibawa ke
  Android v1.1 sebagai **Ruang Bersama** — versi lokal & manual (tugas
  dijalankan dari layar akun masing-masing, bukan relay otomatis).
- Pengiriman prompt bergantung pada tampilan composer chat Muse. Bila
  composer tidak ditemukan, pengiriman **dilaporkan gagal dengan pesan
  jelas** — tidak diklaim berhasil. Bila teks terisi tetapi tombol kirim
  tidak ditemukan, statusnya dinyatakan apa adanya dan pengguna mungkin
  perlu menekan tombol kirim di halaman sendiri.
- Template belum bisa ditambah/diubah sendiri (baru bawaan).
- Batch Queue berjalan selama layar akun terbuka; menutup layar akun
  membatalkan sisa antrian.
- Unduhan `blob:`/`data:` tidak didukung langsung (sama seperti desktop) —
  aplikasi menampilkan pesan untuk memakai tombol download di situsnya.
- Menghapus akun berupaya menghapus data sesi slotnya, tetapi Android bisa
  menahan penghapusan bila proses slot masih hidup; pesan hasil penghapusan
  menyatakan berhasil/gagalnya apa adanya.

## Struktur proyek

```
musehub-android/
├── build.gradle.kts            # versi plugin (AGP 8.5.2, Kotlin 2.0.20)
├── settings.gradle.kts
├── gradle.properties
├── gradle/wrapper/gradle-wrapper.properties
└── app/
    ├── build.gradle.kts        # namespace/applicationId com.musehub.android, minSdk 28
    └── src/main/
        ├── AndroidManifest.xml # MainActivity + Slot1..5Activity (process :slotN)
        ├── java/com/musehub/android/
        │   ├── MuseHubApp.kt
        │   ├── MainActivity.kt          # daftar akun, tambah/hapus
        │   ├── data/
        │   │   ├── AccountStore.kt      # akun lokal + slot + jeda batch
        │   │   └── Templates.kt         # template prompt bawaan
        │   └── account/
        │       ├── BaseAccountActivity.kt # WebView per slot, prompt, batch, download, upload
        │       ├── PromptSender.kt        # sisip prompt ke composer via evaluateJavascript
        │       └── SlotActivities.kt      # Slot1..Slot5Activity
        └── res/ (layout, values, ikon)
```

## Status verifikasi saat dibuat

- Semua file XML (manifest, layout, values, drawable, mipmap) ter-parse
  sebagai XML well-formed.
- Nama paket konsisten: `namespace`/`applicationId` di `app/build.gradle.kts`,
  `package` di semua file Kotlin, dan referensi kelas di manifest semuanya
  `com.musehub.android`.
- Semua kelas Activity yang dirujuk manifest ada di sumber Kotlin
  (MainActivity, Slot1–Slot5Activity), dan nomor proses `:slotN` di manifest
  cocok dengan `slotIndex` di kelasnya.
- **Belum terverifikasi:** compile & jalan di perangkat — menunggu build
  pertama di Android Studio (lihat keterbatasan di atas).
