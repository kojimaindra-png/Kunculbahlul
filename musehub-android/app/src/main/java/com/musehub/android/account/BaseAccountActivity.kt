package com.musehub.android.account

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.URLUtil
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.musehub.android.R
import com.musehub.android.data.AccountStore
import com.musehub.android.data.RoomStore
import com.musehub.android.data.SharedTask
import com.musehub.android.data.Templates
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * Layar akun bersama untuk kelima slot.
 *
 * ISOLASI SESI: tiap subclass berjalan di proses Android sendiri
 * (lihat AndroidManifest: android:process=":slotN"). Hal pertama yang
 * dilakukan onCreate — sebelum WebView apa pun dibuat di proses ini — adalah
 * WebView.setDataDirectorySuffix("slotN"), sehingga cookie, localStorage,
 * dan cache akun ini tersimpan di direktori terpisah dari akun lain.
 *
 * UI dibangun lewat kode (bukan inflated dari XML) supaya tidak ada WebView
 * yang terbuat sebelum suffix dipasang.
 */
abstract class BaseAccountActivity : AppCompatActivity() {

    /** Nomor slot akun ini, 1..5. Ditentukan oleh subclass. */
    protected abstract val slotIndex: Int

    private lateinit var webView: WebView
    private lateinit var statusText: TextView
    private var accountName: String = ""
    private var filePathCallback: ValueCallback<Array<Uri>>? = null

    private val fileChooserLauncher =
        registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
            filePathCallback?.onReceiveValue(
                if (uris.isEmpty()) null else uris.toTypedArray()
            )
            filePathCallback = null
        }

    // ---- Batch queue sederhana (per akun, berjalan di layar akun ini) ----
    private data class BatchItem(val prompt: String, var status: String = "menunggu", var note: String = "")

    private val batchHandler = Handler(Looper.getMainLooper())
    private var batchItems: List<BatchItem> = emptyList()
    private var batchRunning = false
    private var batchCancelled = false
    private var batchStatusView: TextView? = null

    @SuppressLint("SetJavaScriptEnabled")
    @Suppress("DEPRECATION") // databaseEnabled & onBackPressed versi lama, disengaja untuk MVP
    override fun onCreate(savedInstanceState: Bundle?) {
        // WAJIB pertama, sebelum super.onCreate selesai membangun apa pun dan
        // sebelum WebView dibuat: pasang suffix direktori data proses ini.
        try {
            WebView.setDataDirectorySuffix("slot$slotIndex")
        } catch (e: IllegalStateException) {
            // WebView sudah terlanjur dibuat di proses ini — isolasi tidak
            // terjamin. Gagal secara terang, jangan jalan diam-diam.
            super.onCreate(savedInstanceState)
            Toast.makeText(
                this,
                "Gagal memasang direktori sesi slot $slotIndex: ${e.message}",
                Toast.LENGTH_LONG
            ).show()
            finish()
            return
        }
        super.onCreate(savedInstanceState)

        accountName = intent.getStringExtra(EXTRA_NAME) ?: "Akun $slotIndex"
        val emailLabel = intent.getStringExtra(EXTRA_EMAIL) ?: ""
        title = accountName

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            )
        }

        val header = TextView(this).apply {
            text = if (emailLabel.isBlank()) "$accountName — slot $slotIndex"
                   else "$accountName ($emailLabel) — slot $slotIndex"
            textSize = 15f
            setPadding(24, 16, 24, 8)
        }
        root.addView(header)

        val buttonRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 0, 16, 8)
        }
        fun barButton(label: String, onClick: () -> Unit) = Button(this).apply {
            text = label
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener { onClick() }
        }
        buttonRow.addView(barButton(getString(R.string.send_prompt)) { showPromptDialog() })
        buttonRow.addView(barButton(getString(R.string.batch_queue)) { showBatchDialog() })
        buttonRow.addView(barButton(getString(R.string.reload)) { webView.reload() })
        root.addView(buttonRow)

        // Ruang Bersama: tugas dari akun lain + pikiran yang dibagikan.
        val roomRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(16, 0, 16, 8)
        }
        roomRow.addView(barButton("Tugas Saya") { showMyTasksDialog() })
        roomRow.addView(barButton("Pikiran Bersama") { showSharedThoughtsDialog() })
        roomRow.addView(barButton("+ Pikiran") { showAddThoughtDialog() })
        root.addView(roomRow)

        webView = WebView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
            )
        }
        root.addView(webView)

        statusText = TextView(this).apply {
            text = "Memuat muse.ai…"
            textSize = 12f
            setPadding(24, 8, 24, 16)
        }
        root.addView(statusText)
        setContentView(root)

        with(webView.settings) {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            allowContentAccess = true
            allowFileAccess = false
            loadWithOverviewMode = true
            useWideViewPort = true
            mediaPlaybackRequiresUserGesture = false
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)

        webView.webViewClient = object : WebViewClient() {
            override fun onPageFinished(view: WebView?, url: String?) {
                super.onPageFinished(view, url)
                val pending = try {
                    RoomStore(this@BaseAccountActivity).pendingTasksForSlot(slotIndex).size
                } catch (e: Exception) {
                    0
                }
                statusText.text = "Terbuka: ${url ?: ""}" +
                    if (pending > 0) " • Ada $pending tugas menunggu di Ruang Bersama — ketuk \"Tugas Saya\"."
                    else ""
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(
                webView: WebView?,
                filePathCallback: ValueCallback<Array<Uri>>?,
                fileChooserParams: FileChooserParams?
            ): Boolean {
                this@BaseAccountActivity.filePathCallback?.onReceiveValue(null)
                this@BaseAccountActivity.filePathCallback = filePathCallback
                val types = fileChooserParams?.acceptTypes
                    ?.filter { it.isNotBlank() }
                    ?.toTypedArray()
                    ?.takeIf { it.isNotEmpty() } ?: arrayOf("*/*")
                return try {
                    fileChooserLauncher.launch(types)
                    true
                } catch (e: Exception) {
                    this@BaseAccountActivity.filePathCallback = null
                    Toast.makeText(
                        this@BaseAccountActivity,
                        "Tidak bisa membuka pemilih file: ${e.message}",
                        Toast.LENGTH_LONG
                    ).show()
                    false
                }
            }
        }
        webView.setDownloadListener(
            DownloadListener { url, userAgent, contentDisposition, mimetype, _ ->
                downloadToAppFolder(url, userAgent, contentDisposition, mimetype)
            }
        )

        if (savedInstanceState == null) {
            webView.loadUrl(HOME_URL)
        } else {
            webView.restoreState(savedInstanceState)
        }
    }

    @Deprecated("Dipakai sengaja: perilaku back WebView sederhana untuk MVP")
    override fun onBackPressed() {
        if (::webView.isInitialized && webView.canGoBack()) {
            webView.goBack()
        } else {
            @Suppress("DEPRECATION")
            super.onBackPressed()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::webView.isInitialized) webView.saveState(outState)
    }

    override fun onDestroy() {
        batchCancelled = true
        batchHandler.removeCallbacksAndMessages(null)
        if (::webView.isInitialized) {
            webView.stopLoading()
            webView.destroy()
        }
        super.onDestroy()
    }

    // ------------------------------------------------------------------
    // Unduhan -> folder unduhan khusus aplikasi
    // ------------------------------------------------------------------
    private fun downloadToAppFolder(
        url: String, userAgent: String, contentDisposition: String?, mimetype: String?
    ) {
        if (url.startsWith("blob:") || url.startsWith("data:")) {
            // Sama seperti batasan desktop: blob/data tidak bisa diunduh
            // langsung; laporkan, jangan berpura-pura berhasil.
            Toast.makeText(
                this,
                "Unduhan blob/data tidak didukung langsung — pakai tombol download di situsnya.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: filesDir
        val fileName = URLUtil.guessFileName(url, contentDisposition, mimetype) ?: "unduhan"
        val target = File(dir, fileName)
        Toast.makeText(this, "Mengunduh $fileName…", Toast.LENGTH_SHORT).show()
        Thread {
            var ok = false
            var note = ""
            try {
                val conn = URL(url).openConnection() as HttpURLConnection
                conn.setRequestProperty("User-Agent", userAgent)
                CookieManager.getInstance().getCookie(url)?.let {
                    conn.setRequestProperty("Cookie", it)
                }
                conn.connect()
                conn.inputStream.use { input ->
                    FileOutputStream(target).use { out -> input.copyTo(out) }
                }
                ok = true
            } catch (e: Exception) {
                note = e.message ?: "error tidak diketahui"
            }
            runOnUiThread {
                if (ok) {
                    // v1.2 — ingatan media (pola memory.py MusangAPI):
                    // file hasil terakhir slot ini dicatat, supaya pikiran
                    // yang dibagikan dari akun ini bisa membawa file ini
                    // sebagai referensi untuk akun lain.
                    try {
                        RoomStore(this).recordLastResult(
                            slotIndex, fileName, target.absolutePath,
                            kindForFile(fileName, mimetype)
                        )
                    } catch (e: Exception) {
                        // Gagal mencatat bukan gagal unduh — lanjut saja.
                    }
                }
                Toast.makeText(
                    this,
                    if (ok) "Tersimpan: ${target.absolutePath}"
                    else "Unduhan gagal: $note",
                    Toast.LENGTH_LONG
                ).show()
            }
        }.start()
    }

    /** Jenis hasil dari nama file / MIME: "gambar", "video", atau "file". */
    private fun kindForFile(fileName: String, mimetype: String?): String {
        val mime = (mimetype ?: "").lowercase()
        val lower = fileName.lowercase()
        return when {
            mime.startsWith("image/") || lower.endsWith(".png") || lower.endsWith(".jpg") ||
                lower.endsWith(".jpeg") || lower.endsWith(".webp") || lower.endsWith(".gif") -> "gambar"
            mime.startsWith("video/") || lower.endsWith(".mp4") || lower.endsWith(".webm") ||
                lower.endsWith(".mov") -> "video"
            else -> "file"
        }
    }

    // ------------------------------------------------------------------
    // Dialog prompt tunggal (+ pilihan template)
    // ------------------------------------------------------------------
    private fun showPromptDialog(prefill: String = "") {
        val context = this
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 24, 40, 8)
        }
        val templateSpinner = Spinner(context)
        val templateNames = listOf("— pilih template (opsional) —") + Templates.ALL.map { it.name }
        templateSpinner.adapter =
            ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, templateNames)
        layout.addView(templateSpinner)

        val input = EditText(context).apply {
            hint = "Tulis prompt untuk $accountName…"
            minLines = 4
            gravity = Gravity.TOP
            setText(prefill)
        }
        layout.addView(input)

        templateSpinner.onItemSelectedListener =
            object : android.widget.AdapterView.OnItemSelectedListener {
                override fun onItemSelected(
                    parent: android.widget.AdapterView<*>?, view: android.view.View?,
                    position: Int, id: Long
                ) {
                    if (position > 0) input.setText(Templates.ALL[position - 1].prompt)
                }

                override fun onNothingSelected(parent: android.widget.AdapterView<*>?) {}
            }

        AlertDialog.Builder(context)
            .setTitle("Kirim Prompt — $accountName")
            .setView(layout)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Kirim") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isBlank()) {
                    Toast.makeText(context, "Prompt kosong, tidak dikirim.", Toast.LENGTH_SHORT).show()
                } else {
                    sendOne(text) { msg -> statusText.text = msg }
                }
            }
            .show()
    }

    private fun sendOne(prompt: String, onDone: (String) -> Unit) {
        statusText.text = "Mengirim prompt…"
        PromptSender.sendPrompt(webView, prompt) { result ->
            val msg = when (result) {
                is PromptSender.Result.Filled ->
                    if (result.sendClicked) "Prompt terkirim (tombol kirim diklik)."
                    else "Prompt terisi di composer, tetapi tombol kirim tidak ditemukan — tekan kirim di halaman bila perlu."
                is PromptSender.Result.Failed -> "GAGAL: ${result.message}"
            }
            if (result is PromptSender.Result.Failed) {
                AlertDialog.Builder(this)
                    .setTitle("Prompt tidak terkirim")
                    .setMessage(result.message)
                    .setPositiveButton("OK", null)
                    .show()
            }
            onDone(msg)
        }
    }

    // ------------------------------------------------------------------
    // Batch Queue sederhana: satu prompt per baris, berurutan + jeda
    // ------------------------------------------------------------------
    private fun showBatchDialog() {
        if (batchRunning) {
            Toast.makeText(this, "Batch sedang berjalan untuk akun ini.", Toast.LENGTH_SHORT).show()
            return
        }
        val context = this
        val store = AccountStore(applicationContext)
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 24, 40, 8)
        }
        val input = EditText(context).apply {
            hint = "Satu prompt per baris…"
            minLines = 6
            gravity = Gravity.TOP
        }
        layout.addView(input)
        val delayRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            val label = TextView(context).apply { text = "Jeda antar prompt (detik): " }
            addView(label)
            val delayInput = EditText(context).apply {
                setText((store.getDelayMs() / 1000).toString())
                inputType = android.text.InputType.TYPE_CLASS_NUMBER
                tag = "delay"
            }
            addView(delayInput)
        }
        layout.addView(delayRow)
        val status = TextView(context).apply {
            text = "Status item akan tampil di sini dan di bar bawah layar akun."
            textSize = 12f
            setPadding(0, 16, 0, 0)
        }
        layout.addView(status)
        batchStatusView = status

        AlertDialog.Builder(context)
            .setTitle("Batch Queue — $accountName")
            .setView(layout)
            .setNegativeButton("Tutup", null)
            .setPositiveButton("Jalankan") { _, _ ->
                val prompts = input.text.toString()
                    .lines().map { it.trim() }.filter { it.isNotBlank() }
                val delaySec = (delayRow.findViewWithTag<EditText>("delay")
                    ?.text?.toString()?.toLongOrNull() ?: 5L).coerceIn(0L, 120L)
                store.setDelayMs(delaySec * 1000)
                if (prompts.isEmpty()) {
                    Toast.makeText(context, "Tidak ada prompt di antrian.", Toast.LENGTH_SHORT).show()
                } else {
                    runBatch(prompts, delaySec * 1000)
                }
            }
            .show()
    }

    private fun runBatch(prompts: List<String>, delayMs: Long) {
        batchItems = prompts.map { BatchItem(it) }
        batchRunning = true
        batchCancelled = false
        runBatchItem(0, delayMs)
    }

    private fun runBatchItem(index: Int, delayMs: Long) {
        if (batchCancelled) {
            batchRunning = false
            renderBatchStatus()
            return
        }
        if (index >= batchItems.size) {
            batchRunning = false
            renderBatchStatus()
            statusText.text = "Batch selesai: " +
                "${batchItems.count { it.status == "done" }} berhasil, " +
                "${batchItems.count { it.status == "failed" }} gagal, " +
                "dari ${batchItems.size} item."
            return
        }
        val item = batchItems[index]
        item.status = "running"
        renderBatchStatus()
        PromptSender.sendPrompt(webView, item.prompt) { result ->
            when (result) {
                is PromptSender.Result.Filled -> {
                    item.status = "done"
                    item.note = if (result.sendClicked) "" else "terisi, tombol kirim tidak ditemukan"
                }
                is PromptSender.Result.Failed -> {
                    item.status = "failed"
                    item.note = result.message
                }
            }
            renderBatchStatus()
            batchHandler.postDelayed({ runBatchItem(index + 1, delayMs) }, delayMs)
        }
    }

    private fun renderBatchStatus() {
        if (batchItems.isEmpty()) return
        val text = batchItems.mapIndexed { i, item ->
            val preview = item.prompt.take(40).replace("\n", " ")
            val note = if (item.note.isBlank()) "" else " — ${item.note}"
            "${i + 1}. [${item.status}] $preview$note"
        }.joinToString("\n")
        batchStatusView?.text = text
        statusText.text = "Batch: " + text.replace("\n", " • ")
    }

    // ------------------------------------------------------------------
    // Ruang Bersama — tugas & pikiran antar akun
    // ------------------------------------------------------------------
    /** Daftar tugas yang masih menunggu akun ini. Ketuk satu untuk menjalankannya. */
    private fun showMyTasksDialog() {
        val store = RoomStore(this)
        val tasks = store.pendingTasksForSlot(slotIndex)
        if (tasks.isEmpty()) {
            Toast.makeText(
                this,
                "Tidak ada tugas menunggu untuk $accountName. " +
                    "Buat tugas baru dari layar utama > Ruang Bersama.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val previews = tasks.map { task ->
            val preview = task.prompt.take(60).replace("\n", " ")
            "Dari ${task.createdBy}: $preview"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Tugas Saya — $accountName (${tasks.size} menunggu)")
            .setItems(previews) { _, which ->
                showTaskDetailDialog(tasks[which])
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun showTaskDetailDialog(task: SharedTask) {
        val store = RoomStore(this)
        AlertDialog.Builder(this)
            .setTitle("Tugas dari ${task.createdBy}")
            .setMessage(task.prompt)
            .setNegativeButton("Batal", null)
            .setNeutralButton("Tandai selesai") { _, _ ->
                store.markTaskSlot(task.id, slotIndex, done = true)
                statusText.text = "Tugas ditandai selesai untuk $accountName."
                Toast.makeText(this, "Tugas ditandai selesai.", Toast.LENGTH_SHORT).show()
            }
            .setPositiveButton("Jalankan di akun ini") { _, _ ->
                statusText.text = "Menjalankan tugas bersama…"
                PromptSender.sendPrompt(webView, task.prompt) { result ->
                    when (result) {
                        is PromptSender.Result.Filled -> {
                            store.markTaskSlot(task.id, slotIndex, done = true)
                            val msg = if (result.sendClicked) {
                                "Tugas bersama terkirim & ditandai selesai untuk $accountName."
                            } else {
                                "Tugas terisi di composer (tombol kirim tidak ditemukan) & ditandai selesai."
                            }
                            statusText.text = msg
                            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                        }
                        is PromptSender.Result.Failed -> {
                            store.markTaskSlot(task.id, slotIndex, done = false)
                            statusText.text = "Tugas GAGAL: ${result.message}"
                            AlertDialog.Builder(this)
                                .setTitle("Tugas tidak terkirim")
                                .setMessage(result.message)
                                .setPositiveButton("OK", null)
                                .show()
                        }
                    }
                }
            }
            .show()
    }

    /** Semua pikiran yang dibagikan — dibaca supaya akun ini tidak mengulang dari nol. */
    private fun showSharedThoughtsDialog() {
        val thoughts = RoomStore(this).load().thoughts
        if (thoughts.isEmpty()) {
            Toast.makeText(
                this,
                "Belum ada pikiran dibagikan. Ketuk \"+ Pikiran\" untuk membagikan satu.",
                Toast.LENGTH_LONG
            ).show()
            return
        }
        val previews = thoughts.map { thought ->
            val ref = if (thought.hasReference()) " 📎 ${thought.referenceFileName}" else ""
            val sent = if (thought.wasSentTo(slotIndex)) " ✓ sudah dikirim ke Muse akun ini" else ""
            "${thought.author}: ${thought.text.take(60).replace("\n", " ")}$ref$sent"
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle("Pikiran Bersama (${thoughts.size})")
            .setItems(previews) { _, which ->
                showThoughtDetailDialog(thoughts[which])
            }
            .setNegativeButton("Tutup", null)
            .show()
    }

    /** Detail satu pikiran — v1.2: ada tombol "Kirim pikiran ini ke Muse".
     *  Pikiran dikirim ke Muse AKUN INI (yang layarnya sedang terbuka),
     *  lengkap dengan catatan kontinuitas dan, bila ada, referensi hasil
     *  terakhir akun asal (pola memory.py MusangAPI). */
    private fun showThoughtDetailDialog(thought: com.musehub.android.data.SharedThought) {
        val message = buildString {
            append(thought.text)
            if (thought.hasReference()) {
                append("\n\nReferensi (hasil terakhir dari ${thought.author}):\n")
                append("${thought.referenceFileName} (${thought.referenceKind})\n")
                append("Tersimpan di: ${thought.referencePath}")
            } else {
                append("\n\n(Tidak ada file referensi — akun asal belum mengunduh hasil apa pun, atau pikiran ini dibuat dari Ruang Bersama.)")
            }
            if (thought.wasSentTo(slotIndex)) {
                append("\n\nPikiran ini sudah pernah dikirim ke Muse akun ini.")
            }
        }
        AlertDialog.Builder(this)
            .setTitle("Dari ${thought.author}")
            .setMessage(message)
            .setNegativeButton("Tutup", null)
            .setPositiveButton("Kirim pikiran ini ke Muse") { _, _ ->
                sendThoughtToMuse(thought)
            }
            .show()
    }

    /** Prompt lanjutan untuk pikiran ini: teks pikiran + catatan
     *  kontinuitas ala MusangAPI (jaga tokoh/gaya/isi hasil sebelumnya),
     *  plus petunjuk file referensi bila ada. */
    private fun buildThoughtPrompt(thought: com.musehub.android.data.SharedThought): String {
        return buildString {
            append("[Lanjutan dari ${thought.author}]\n")
            append(thought.text)
            append("\n\n[Catatan kontinuitas — lanjutkan pekerjaan sebelumnya dari ${thought.author}. Jaga tokoh, gaya, dan isi yang sama dengan hasil terakhirnya, jangan mulai dari nol.]")
            if (thought.hasReference()) {
                append("\nReferensi: ${thought.referenceFileName} (${thought.referenceKind}) — file hasil terakhir ${thought.author}, tersimpan di folder Download aplikasi.")
            }
        }
    }

    /** Kirim pikiran ke Muse akun ini.
     *  - Tanpa referensi: prompt dikirim langsung seperti tugas biasa.
     *  - Dengan referensi: prompt hanya DIISI ke composer (tidak langsung
     *    dikirim), supaya pengguna bisa melampirkan dulu file referensi
     *    lewat tombol + / lampirkan di composer Muse, lalu menekan kirim
     *    sendiri. File TIDAK bisa dilampirkan otomatis oleh WebView —
     *    itu batasan yang dinyatakan jujur di sini, bukan kegagalan diam-diam.
     */
    private fun sendThoughtToMuse(thought: com.musehub.android.data.SharedThought) {
        val store = RoomStore(this)
        val prompt = buildThoughtPrompt(thought)
        if (thought.hasReference()) {
            statusText.text = "Mengisi pikiran ke composer — lampirkan dulu file referensinya…"
            PromptSender.fillPrompt(webView, prompt) { result ->
                when (result) {
                    is PromptSender.Result.Filled -> {
                        store.markThoughtSent(thought.id, slotIndex)
                        val msg = "Pikiran terisi di composer. Lampirkan file \"${thought.referenceFileName}\" lewat tombol + / lampirkan di composer Muse, lalu tekan kirim."
                        statusText.text = msg
                        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    }
                    is PromptSender.Result.Failed -> {
                        statusText.text = "Pikiran GAGAL dikirim: ${result.message}"
                        AlertDialog.Builder(this)
                            .setTitle("Pikiran tidak terkirim")
                            .setMessage(result.message)
                            .setPositiveButton("OK", null)
                            .show()
                    }
                }
            }
        } else {
            statusText.text = "Mengirim pikiran ke Muse…"
            PromptSender.sendPrompt(webView, prompt) { result ->
                when (result) {
                    is PromptSender.Result.Filled -> {
                        store.markThoughtSent(thought.id, slotIndex)
                        val msg = if (result.sendClicked) "Pikiran terkirim ke Muse $accountName."
                        else "Pikiran terisi di composer, tetapi tombol kirim tidak ditemukan — tekan kirim di halaman bila perlu."
                        statusText.text = msg
                        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    }
                    is PromptSender.Result.Failed -> {
                        statusText.text = "Pikiran GAGAL dikirim: ${result.message}"
                        AlertDialog.Builder(this)
                            .setTitle("Pikiran tidak terkirim")
                            .setMessage(result.message)
                            .setPositiveButton("OK", null)
                            .show()
                    }
                }
            }
        }
    }

    /** Bagikan pikiran / ide / hasil dari akun ini ke semua akun lain.
     *  v1.2: hasil terakhir akun ini (gambar/video yang terakhir diunduh)
     *  ikut tercatat sebagai referensi di pikiran itu — pola memory.py
     *  MusangAPI — supaya akun lain bisa melanjutkan dari hasil itu. */
    private fun showAddThoughtDialog() {
        val context = this
        val store = RoomStore(context)
        val lastResult = store.lastResultForSlot(slotIndex)
        val layout = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(40, 24, 40, 8)
        }
        val input = EditText(context).apply {
            hint = "Tulis pikiran / ide / hasil untuk akun lain…"
            minLines = 4
            gravity = Gravity.TOP
        }
        layout.addView(input)
        val refNote = TextView(context).apply {
            text = if (lastResult != null) {
                "Referensi yang akan ikut: ${lastResult.fileName} (${lastResult.kind}) — hasil terakhir akun ini."
            } else {
                "Belum ada hasil unduhan dari akun ini, jadi pikiran dibagikan sebagai teks saja."
            }
            textSize = 12f
            setPadding(0, 12, 0, 0)
        }
        layout.addView(refNote)
        AlertDialog.Builder(context)
            .setTitle("Bagikan Pikiran — $accountName")
            .setView(layout)
            .setNegativeButton("Batal", null)
            .setPositiveButton("Bagikan") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isBlank()) {
                    Toast.makeText(context, "Pikiran kosong, tidak dibagikan.", Toast.LENGTH_SHORT).show()
                } else {
                    // Baca ulang hasil terakhir saat tombol ditekan, supaya
                    // yang terlampir adalah yang benar-benar terbaru.
                    val ref = RoomStore(context).lastResultForSlot(slotIndex)
                    RoomStore(context).addThought(text, accountName, slotIndex, ref)
                    Toast.makeText(
                        context,
                        if (ref != null) "Pikiran dibagikan ke Ruang Bersama, dengan referensi ${ref.fileName}."
                        else "Pikiran dibagikan ke Ruang Bersama — akun lain bisa membacanya.",
                        Toast.LENGTH_LONG
                    ).show()
                }
            }
            .show()
    }

    companion object {
        const val EXTRA_NAME = "extra_name"
        const val EXTRA_EMAIL = "extra_email"
        const val HOME_URL = "https://muse.ai"

        fun intent(
            context: android.content.Context,
            slot: Int,
            name: String,
            emailLabel: String
        ): Intent {
            val cls = when (slot) {
                1 -> Slot1Activity::class.java
                2 -> Slot2Activity::class.java
                3 -> Slot3Activity::class.java
                4 -> Slot4Activity::class.java
                else -> Slot5Activity::class.java
            }
            return Intent(context, cls).apply {
                putExtra(EXTRA_NAME, name)
                putExtra(EXTRA_EMAIL, emailLabel)
            }
        }
    }
}
