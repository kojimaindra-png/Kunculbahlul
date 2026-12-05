package com.musehub.android.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Satu akun Muse milik pengguna. [slot] (1..5) menentukan proses Android
 *  dan direktori data WebView akun ini — slot tidak berubah selama akun ada. */
data class Account(
    val id: String,
    val name: String,
    val emailLabel: String,
    val slot: Int,
    val createdAt: Long
)

/**
 * Penyimpanan lokal sederhana (SharedPreferences + JSON), setara Store di
 * versi desktop. Hanya berjalan di proses utama.
 */
class AccountStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun accounts(): List<Account> {
        val raw = prefs.getString(KEY_ACCOUNTS, "[]") ?: "[]"
        val arr = try {
            JSONArray(raw)
        } catch (e: Exception) {
            return emptyList() // data rusak -> mulai dari kosong, seperti Store desktop
        }
        val out = ArrayList<Account>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                Account(
                    id = o.getString("id"),
                    name = o.getString("name"),
                    emailLabel = o.optString("emailLabel"),
                    slot = o.getInt("slot"),
                    createdAt = o.optLong("createdAt")
                )
            )
        }
        return out.sortedBy { it.slot }
    }

    private fun save(list: List<Account>) {
        val arr = JSONArray()
        for (a in list) {
            arr.put(
                JSONObject()
                    .put("id", a.id)
                    .put("name", a.name)
                    .put("emailLabel", a.emailLabel)
                    .put("slot", a.slot)
                    .put("createdAt", a.createdAt)
            )
        }
        prefs.edit().putString(KEY_ACCOUNTS, arr.toString()).apply()
    }

    /** Slot bebas terkecil 1..5, atau null bila semua 5 slot terpakai. */
    fun freeSlot(): Int? {
        val used = accounts().map { it.slot }.toSet()
        return (1..MAX_ACCOUNTS).firstOrNull { it !in used }
    }

    /** Tambah akun. Mengembalikan null bila slot sudah penuh (maks. 5). */
    fun addAccount(name: String, emailLabel: String): Account? {
        val slot = freeSlot() ?: return null
        val acc = Account(
            id = UUID.randomUUID().toString(),
            name = name.ifBlank { "Akun $slot" },
            emailLabel = emailLabel,
            slot = slot,
            createdAt = System.currentTimeMillis()
        )
        save(accounts() + acc)
        return acc
    }

    fun removeAccount(id: String) {
        save(accounts().filter { it.id != id })
    }

    fun getDelayMs(): Long = prefs.getLong(KEY_DELAY_MS, DEFAULT_DELAY_MS)

    fun setDelayMs(ms: Long) {
        prefs.edit().putLong(KEY_DELAY_MS, ms.coerceIn(0L, 120_000L)).apply()
    }

    companion object {
        const val MAX_ACCOUNTS = 5
        private const val PREFS = "musehub"
        private const val KEY_ACCOUNTS = "accounts"
        private const val KEY_DELAY_MS = "batch_delay_ms"
        private const val DEFAULT_DELAY_MS = 5_000L

        /**
         * Best-effort menghapus direktori data WebView milik [slot]
         * (app_webview_slotN di folder data aplikasi) supaya akun baru yang
         * menempati slot bekas tidak mewarisi sesi login akun lama.
         * Mengembalikan true bila tidak ada sisa direktori sesudahnya.
         * Bisa gagal bila proses slot itu masih berjalan — pemanggil wajib
         * melaporkan hasilnya apa adanya.
         */
        fun clearSlotWebViewData(context: Context, slot: Int): Boolean {
            val dataDir = context.applicationInfo.dataDir
            val candidates = listOf(
                File(dataDir, "app_webview_slot$slot"),
                File(dataDir, "app_webview/slot$slot")
            )
            var ok = true
            for (f in candidates) {
                if (f.exists() && !f.deleteRecursively()) ok = false
            }
            return ok && candidates.none { it.exists() }
        }
    }
}
