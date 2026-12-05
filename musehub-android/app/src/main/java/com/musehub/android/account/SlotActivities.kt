package com.musehub.android.account

/**
 * Satu Activity kecil per slot akun. Masing-masing dinyatakan di
 * AndroidManifest dengan android:process=":slotN" yang berbeda, sehingga
 * BaseAccountActivity.onCreate di proses itu bisa memanggil
 * WebView.setDataDirectorySuffix("slotN") sebelum WebView dibuat —
 * cookie/storage tiap akun terpisah total.
 */
class Slot1Activity : BaseAccountActivity() {
    override val slotIndex: Int = 1
}

class Slot2Activity : BaseAccountActivity() {
    override val slotIndex: Int = 2
}

class Slot3Activity : BaseAccountActivity() {
    override val slotIndex: Int = 3
}

class Slot4Activity : BaseAccountActivity() {
    override val slotIndex: Int = 4
}

class Slot5Activity : BaseAccountActivity() {
    override val slotIndex: Int = 5
}
