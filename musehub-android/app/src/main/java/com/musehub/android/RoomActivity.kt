package com.musehub.android

import android.app.AlertDialog
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.musehub.android.data.AccountStore
import com.musehub.android.data.RoomStore
import com.musehub.android.data.SharedTask
import com.musehub.android.data.SharedThought
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Ruang Bersama — layar utama (proses default, tanpa WebView).
 *
 * Di sini semua akun bisa saling melihat:
 * - Tugas bersama: prompt yang dibuat sekali, ditugaskan ke satu / beberapa /
 *   semua akun. Tiap akun membuka layarnya sendiri lalu menjalankan tugas
 *   itu di WebView-nya (lihat BaseAccountActivity: "Tugas Saya").
 * - Pikiran bersama: catatan / ide / hasil pemikiran dari satu akun yang
 *   bisa dibaca akun lain, supaya akun berikutnya tidak mengulang dari nol.
 *
 * Layar ini tidak mengirim prompt sendiri — pengiriman tetap terjadi di
 * layar akun, di sesi login akun itu.
 */
class RoomActivity : AppCompatActivity() {

    private lateinit var roomStore: RoomStore
    private lateinit var accountStore: AccountStore
    private lateinit var tasksContainer: LinearLayout
    private lateinit var thoughtsContainer: LinearLayout
    private lateinit var summaryText: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        roomStore = RoomStore(this)
        accountStore = AccountStore(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val title = TextView(this).apply {
            text = "Ruang Bersama"
            textSize = 22f
            setPadding(24, 24, 24, 4)
        }
        root.addView(title)

        val subtitle = TextView(this).apply {
            text = "Tugas & pikiran yang dibagikan ke semua akun Muse kamu. " +
                "Sesi login tiap akun tetap terpisah."
            textSize = 13f
            setPadding(24, 0, 24, 8)
        }
        root.addView(subtitle)

        summaryText = TextView(this).apply {
            textSize = 13f
            setPadding(24, 0, 24, 8)
        }
        root.addView(summaryText)

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 0, 16, 8)
        }
        fun barButton(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onClick() }
        }
        buttonRow.addView(barButton("+ Tugas Baru") { showCreateTaskDialog() })
        buttonRow.addView(barButton("+ Pikiran Baru") { showCreateThoughtDialog() })
        buttonRow.addView(barButton("Muat Ulang") { refresh() })
        root.addView(buttonRow)

        val scroll = ScrollView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 8, 24, 24)
        }
        val tasksTitle = TextView(this).apply {
            text = "TUGAS BERSAMA"
            textSize = 15f
            setPadding(0, 8, 0, 8)
        }
        content.addView(tasksTitle)
        tasksContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(tasksContainer)

        val thoughtsTitle = TextView(this).apply {
            text = "PIKIRAN BERSAMA"
            textSize = 15f
            setPadding(0, 24, 0, 8)
        }
        content.addView(thoughtsTitle)
        thoughtsContainer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(thoughtsContainer)

        scroll.addView(content)
        root.addView(scroll)
        setContentView(root)
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    private fun refresh() {
        val data = roomStore.load()
        val accounts = accountStore.accounts()
        val nameBySlot = accounts.associate { it.slot to it.name }

        val pendingTotal = data.tasks.sumOf { t ->
            t.assignedSlots.count { slot -> t.statusFor(slot) == "menunggu" }
        }
        summaryText.text = "${data.tasks.size} tugas • $pendingTotal penugasan masih menunggu • " +
            "${data.thoughts.size} pikiran dibagikan"

        tasksContainer.removeAllViews()
        if (data.tasks.isEmpty()) {
            tasksContainer.addView(emptyNote("Belum ada tugas. Ketuk \"+ Tugas Baru\"."))
        }
        for (task in data.tasks) {
            tasksContainer.addView(taskView(task, nameBySlot))
        }

        thoughtsContainer.removeAllViews()
        if (data.thoughts.isEmpty()) {
            thoughtsContainer.addView(emptyNote("Belum ada pikiran. Ketuk \"+ Pikiran Baru\"."))
        }
        for (thought in data.thoughts) {
            thoughtsContainer.addView(thoughtView(thought))
        }
    }

    private fun emptyNote(text: String) = TextView(this).apply {
        this.text = text
        textSize = 13f
        setPadding(0, 4, 0, 12)
    }

    private fun taskView(task: SharedTask, nameBySlot: Map<Int, String>): LinearLayout {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 8, 0, 16)
        }
        val promptView = TextView(this).apply {
            text = task.prompt
            textSize = 14f
        }
        layout.addView(promptView)
        val assignedNames = task.assignedSlots.map { slot ->
            nameBySlot[slot] ?: "Akun slot $slot"
        }
        val meta = TextView(this).apply {
            text = "Dari: ${task.createdBy} • ${formatTime(task.createdAt)}\n" +
                "Untuk: ${assignedNames.joinToString(", ")}\n" +
                "Selesai: ${task.doneCount()}/${task.assignedSlots.size} akun" +
                task.assignedSlots.joinToString("") { slot ->
                    "\n  • ${nameBySlot[slot] ?: "slot $slot"}: ${task.statusFor(slot)}"
                }
            textSize = 12f
            setPadding(0, 4, 0, 8)
        }
        layout.addView(meta)
        val deleteButton = Button(this).apply {
            text = "Hapus tugas ini"
            setOnClickListener {
                AlertDialog.Builder(this@RoomActivity)
                    .setTitle("Hapus tugas?")
                    .setMessage("Tugas ini hilang dari Ruang Bersama untuk semua akun.")
                    .setNegativeButton("Batal", null)
                    .setPositiveButton("Hapus") { _, _ ->
                        roomStore.deleteTask(task.id)
                        refresh()
                    }
                    .show()
            }
        }
        layout.addView(deleteButton)
        return layout
    }

    private fun thoughtView(thought: SharedThought): LinearLayout {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 8, 0, 16)
        }
        val textView = TextView(this).apply {
            text = thought.text
            textSize = 14f
        }
        layout.addView(textView)
        val meta = TextView(this).apply {
            text = "${thought.author} • ${formatTime(thought.createdAt)}"
            textSize = 12f
            setPadding(0, 4, 0, 8)
        }
        layout.addView(meta)
        val deleteButton = Button(this).apply {
            text = "Hapus pikiran ini"
            setOnClickListener {
                roomStore.deleteThought(thought.id)
                refresh()
            }
        }
        layout.addView(deleteButton)
        return layout
    }

    private fun showCreateTaskDialog() {
        val accounts = accountStore.accounts()
        if (accounts.isEmpty()) {
            Toast.makeText(
                this,
                "Belum ada akun. Tambah akun dulu di layar utama.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 24, 40, 8)
        }
        val input = EditText(this).apply {
            hint = "Tulis tugas / prompt untuk akun lain…"
            minLines = 4
            gravity = Gravity.TOP
        }
        layout.addView(input)
        val assignLabel = TextView(this).apply {
            text = "Untuk akun mana? (centang)"
            textSize = 13f
            setPadding(0, 16, 0, 4)
        }
        layout.addView(assignLabel)
        // Checkbox per akun di dalam layout dialog sendiri (bukan
        // setMultiChoiceItems, supaya EditText di atas tidak hilang).
        val checkBoxes = accounts.map { acc ->
            android.widget.CheckBox(this).apply {
                text = "${acc.name} (slot ${acc.slot})"
                isChecked = true
            }
        }
        for (box in checkBoxes) layout.addView(box)

        AlertDialog.Builder(this)
            .setTitle("Tugas Baru — untuk akun mana?")
            .setView(layout)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Bagikan") { _, _ ->
                val prompt = input.text.toString().trim()
                if (prompt.isBlank()) {
                    Toast.makeText(this, "Tugas kosong, tidak dibagikan.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                val slots = accounts.filterIndexed { i, _ -> checkBoxes[i].isChecked }.map { it.slot }
                if (slots.isEmpty()) {
                    Toast.makeText(this, "Pilih minimal satu akun.", Toast.LENGTH_SHORT).show()
                    return@setPositiveButton
                }
                roomStore.addTask(prompt, "Ruang Bersama", slots)
                Toast.makeText(
                    this,
                    "Tugas dibagikan ke ${slots.size} akun. Buka layar akun itu lalu ketuk \"Tugas Saya\".",
                    Toast.LENGTH_LONG
                ).show()
                refresh()
            }
            .show()
    }

    private fun showCreateThoughtDialog() {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 24, 40, 8)
        }
        val input = EditText(this).apply {
            hint = "Tulis pikiran / ide / hasil yang mau dibagikan…"
            minLines = 4
            gravity = Gravity.TOP
        }
        layout.addView(input)
        AlertDialog.Builder(this)
            .setTitle("Pikiran Baru")
            .setView(layout)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Bagikan") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isBlank()) {
                    Toast.makeText(this, "Pikiran kosong, tidak dibagikan.", Toast.LENGTH_SHORT).show()
                } else {
                    roomStore.addThought(text, "Ruang Bersama", 0)
                    refresh()
                }
            }
            .show()
    }

    private fun formatTime(millis: Long): String {
        return try {
            SimpleDateFormat("dd MMM HH:mm", Locale("id")).format(Date(millis))
        } catch (e: Exception) {
            ""
        }
    }
}
