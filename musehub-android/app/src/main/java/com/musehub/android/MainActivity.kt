package com.musehub.android

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.musehub.android.account.BaseAccountActivity
import com.musehub.android.data.Account
import com.musehub.android.data.AccountStore

/**
 * Layar utama: daftar akun (maks. 5), tambah/hapus, ketuk untuk membuka
 * layar akun pada slot/prosesnya sendiri. Layar ini tidak membuat WebView.
 */
class MainActivity : AppCompatActivity() {

    private lateinit var store: AccountStore
    private lateinit var adapter: AccountAdapter
    private lateinit var emptyText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = AccountStore(this)

        val listView = findViewById<ListView>(R.id.accountList)
        emptyText = findViewById(R.id.emptyText)
        adapter = AccountAdapter()
        listView.adapter = adapter

        listView.setOnItemClickListener { _, _, position, _ ->
            val acc = adapter.getItem(position)
            startActivity(
                BaseAccountActivity.intent(this, acc.slot, acc.name, acc.emailLabel)
            )
        }
        listView.setOnItemLongClickListener { _, _, position, _ ->
            confirmDelete(adapter.getItem(position))
            true
        }
        findViewById<Button>(R.id.addAccountButton).setOnClickListener { showAddDialog() }
        findViewById<Button>(R.id.roomButton).setOnClickListener {
            startActivity(Intent(this, RoomActivity::class.java))
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        adapter.submit(store.accounts())
        emptyText.visibility = if (adapter.count == 0) View.VISIBLE else View.GONE
    }

    private fun showAddDialog() {
        if (store.freeSlot() == null) {
            Toast.makeText(
                this,
                "Slot penuh: maksimal ${AccountStore.MAX_ACCOUNTS} akun. Hapus dulu akun yang tidak dipakai.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val nameInput = EditText(this).apply { hint = "Nama akun (mis. Akun Utama)" }
        val emailInput = EditText(this).apply {
            hint = "Label email (mis. dinah@gmail.com)"
            inputType = android.text.InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
        }
        layout.addView(nameInput)
        layout.addView(emailInput)

        AlertDialog.Builder(this)
            .setTitle("Tambah Akun")
            .setView(layout)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Simpan") { _, _ ->
                val acc = store.addAccount(
                    nameInput.text.toString().trim(),
                    emailInput.text.toString().trim()
                )
                if (acc == null) {
                    Toast.makeText(this, "Slot penuh, akun tidak ditambahkan.", Toast.LENGTH_LONG).show()
                } else {
                    Toast.makeText(
                        this,
                        "\"${acc.name}\" ditambahkan di slot ${acc.slot}. Ketuk untuk login pertama kali.",
                        Toast.LENGTH_LONG
                    ).show()
                    refresh()
                }
            }
            .show()
    }

    private fun confirmDelete(acc: Account) {
        AlertDialog.Builder(this)
            .setTitle("Hapus \"${acc.name}\"?")
            .setMessage(
                "Akun dihapus dari daftar. Data sesi login slot ${acc.slot} juga dicoba " +
                    "dihapus supaya akun lain yang memakai slot ini nanti tidak mewarisi " +
                    "login akun ini. Pastikan layar akun ini sudah ditutup sebelum menghapus."
            )
            .setNegativeButton("Batal", null)
            .setPositiveButton("Hapus") { _, _ ->
                store.removeAccount(acc.id)
                val cleaned = AccountStore.clearSlotWebViewData(this, acc.slot)
                Toast.makeText(
                    this,
                    if (cleaned) "Akun dihapus, data sesi slot ${acc.slot} dibersihkan."
                    else "Akun dihapus, TETAPI data sesi slot ${acc.slot} belum bersih " +
                        "(mungkin proses slot masih berjalan). Tutup layar akun lalu hapus data aplikasi bila perlu.",
                    Toast.LENGTH_LONG
                ).show()
                refresh()
            }
            .show()
    }

    private inner class AccountAdapter : BaseAdapter() {
        private var items: List<Account> = emptyList()

        fun submit(list: List<Account>) {
            items = list
            notifyDataSetChanged()
        }

        override fun getCount(): Int = items.size
        override fun getItem(position: Int): Account = items[position]
        override fun getItemId(position: Int): Long = items[position].slot.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val view = convertView ?: LayoutInflater.from(this@MainActivity)
                .inflate(R.layout.item_account, parent, false)
            val acc = items[position]
            view.findViewById<TextView>(R.id.accountName).text = acc.name
            view.findViewById<TextView>(R.id.accountMeta).text =
                listOf(acc.emailLabel, "slot ${acc.slot} • sesi terpisah")
                    .filter { it.isNotBlank() }.joinToString(" • ")
            return view
        }
    }
}
