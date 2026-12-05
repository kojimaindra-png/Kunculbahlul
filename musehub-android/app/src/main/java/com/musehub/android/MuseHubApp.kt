package com.musehub.android

import android.app.Application

/**
 * Application aplikasi. Kelas ini sengaja TIDAK membuat WebView dan TIDAK
 * memanggil WebView.setDataDirectorySuffix(): suffix harus dipilih per slot
 * akun, dan itu dilakukan di BaseAccountActivity pada proses slot masing-masing
 * sebelum WebView pertamanya dibuat.
 */
class MuseHubApp : Application()
