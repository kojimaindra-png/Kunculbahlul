package com.musehub.android.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Ruang Bersama — tugas & pikiran yang dibagikan antar akun Muse.
 *
 * KENAPA FILE, BUKAN SharedPreferences:
 * Tiap slot akun jalan di proses Android sendiri (:slot1..:slot5), dan
 * SharedPreferences di-cache per proses — perubahan dari satu proses
 * belum tentu langsung terlihat di proses lain. File JSON di filesDir
 * (satu folder data aplikasi, UID sama untuk semua proses) dibaca ulang
 * dari disk setiap kali dipakai, jadi tugas/pikiran yang dibuat di satu
 * akun langsung terlihat di akun lain begitu layarnya dibuka / dimuat ulang.
 *
 * Yang dibagikan HANYA metadata tugas & pikiran (teks prompt, pembuat,
 * slot yang ditugasi, status per slot). Sesi login tetap terpisah per
 * slot seperti v1 — Ruang Bersama tidak pernah menyentuh cookie atau
 * menyatukan login antar akun.
 *
 * Batasan jujur: berbagi ini lokal di HP ini saja, bukan server/cloud.
 * Tugas tidak jalan sendiri di akun yang layarnya tertutup — akun itu
 * harus dibuka, lalu ketuk "Tugas Saya" > "Jalankan di akun ini".
 *
 * v1.2 — ingatan media (pola memory.py MusangAPI): tiap slot mengingat
 * file hasil TERAKHIR yang diunduhnya (gambar/video). Saat pikiran
 * dibagikan dari layar akun, hasil terakhir itu ikut tercatat sebagai
 * referensi di pikiran tersebut, supaya akun lain yang menerima pikiran
 * bisa melanjutkan dari hasil itu, bukan dari teks saja. Referensi ini
 * berupa nama + path file lokal; file-nya TIDAK dilampirkan otomatis
 * ke chat Muse — WebView tidak bisa melampirkan file ke composer Muse
 * secara programatik, jadi pengguna melampirkannya manual lewat tombol
 * + / lampirkan di composer (lihat BaseAccountActivity).
 */
data class SharedTask(
    val id: String,
    val prompt: String,
    val createdBy: String,
    val createdAt: Long,
    val assignedSlots: List<Int>,
    val doneSlots: List<Int>,
    val failedSlots: List<Int>,
    /** Tahap produksi studio animasi (0..5). 0 = Naskah, 1 = Storyboard,
     *  2 = Animasi, 3 = Suara, 4 = Edit, 5 = Selesai. Tugas lama (v1.1)
     *  yang belum punya tahap dibaca sebagai 0 (Naskah). */
    val stage: Int = 0
) {
    /** Status tugas ini untuk satu slot tertentu. */
    fun statusFor(slot: Int): String = when {
        slot in doneSlots -> "selesai"
        slot in failedSlots -> "gagal"
        else -> "menunggu"
    }

    fun isDoneFor(slot: Int): Boolean = slot in doneSlots
    fun doneCount(): Int = doneSlots.size
}

data class SharedThought(
    val id: String,
    val text: String,
    val author: String,
    val authorSlot: Int,
    val createdAt: Long,
    /** Referensi hasil terakhir akun asal (pola memory.py MusangAPI).
     *  Kosong bila pikiran dibuat dari Ruang Bersama atau akun asal belum
     *  pernah mengunduh hasil apa pun. Ini NAMA + PATH file lokal saja —
     *  file-nya TIDAK dikirim otomatis ke Muse (lihat BaseAccountActivity). */
    val referenceFileName: String = "",
    val referencePath: String = "",
    val referenceKind: String = "",
    val referenceSlot: Int = 0,
    /** Slot-slot yang sudah mengirim pikiran ini ke Muse-nya. */
    val sentSlots: List<Int> = emptyList()
) {
    fun hasReference(): Boolean = referenceFileName.isNotBlank()
    fun wasSentTo(slot: Int): Boolean = slot in sentSlots
}

/** Hasil terakhir satu slot — ingatan media ala MusangAPI memory.py.
 *  Di MusangAPI, ingatan ini berisi media/frame terakhir per conversation
 *  dan dipakai ulang sebagai referensi saat melanjutkan lintas akun.
 *  Di MuseHub (tanpa server & tanpa ffmpeg) yang dicatat adalah file
 *  hasil TERAKHIR yang diunduh slot itu ke folder Download aplikasi. */
data class LastResult(
    val slot: Int,
    val fileName: String,
    val filePath: String,
    val kind: String,
    val createdAt: Long
)

data class RoomData(
    val tasks: List<SharedTask>,
    val thoughts: List<SharedThought>,
    val lastResults: List<LastResult> = emptyList()
)

/**
 * Penyimpanan Ruang Bersama. Semua operasi membaca file dari disk lalu
 * menulisnya kembali secara atomik (file sementara + ganti nama), di
 * bawah satu lock supaya dua proses tidak menimpa satu sama lain.
 */
class RoomStore(context: Context) {

    private val roomFile: File = File(context.filesDir, ROOM_FILE)

    fun load(): RoomData {
        synchronized(LOCK) { return loadLocked() }
    }

    private fun loadLocked(): RoomData {
        if (!roomFile.exists()) return RoomData(emptyList(), emptyList())
        return try {
            val obj = JSONObject(roomFile.readText())
            val tasks = ArrayList<SharedTask>()
            val taskArr = obj.optJSONArray("tasks") ?: JSONArray()
            for (i in 0 until taskArr.length()) {
                val o = taskArr.getJSONObject(i)
                tasks.add(
                    SharedTask(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        prompt = o.optString("prompt", ""),
                        createdBy = o.optString("createdBy", ""),
                        createdAt = o.optLong("createdAt", 0L),
                        assignedSlots = o.optJSONArray("assignedSlots")?.toIntList()
                            ?: emptyList(),
                        doneSlots = o.optJSONArray("doneSlots")?.toIntList()
                            ?: emptyList(),
                        failedSlots = o.optJSONArray("failedSlots")?.toIntList()
                            ?: emptyList(),
                        stage = o.optInt("stage", 0)
                    )
                )
            }
            val thoughts = ArrayList<SharedThought>()
            val thoughtArr = obj.optJSONArray("thoughts") ?: JSONArray()
            for (i in 0 until thoughtArr.length()) {
                val o = thoughtArr.getJSONObject(i)
                thoughts.add(
                    SharedThought(
                        id = o.optString("id", UUID.randomUUID().toString()),
                        text = o.optString("text", ""),
                        author = o.optString("author", ""),
                        authorSlot = o.optInt("authorSlot", 0),
                        createdAt = o.optLong("createdAt", 0L),
                        referenceFileName = o.optString("referenceFileName", ""),
                        referencePath = o.optString("referencePath", ""),
                        referenceKind = o.optString("referenceKind", ""),
                        referenceSlot = o.optInt("referenceSlot", 0),
                        sentSlots = o.optJSONArray("sentSlots")?.toIntList()
                            ?: emptyList()
                    )
                )
            }
            val lastResults = ArrayList<LastResult>()
            val lastArr = obj.optJSONArray("lastResults") ?: JSONArray()
            for (i in 0 until lastArr.length()) {
                val o = lastArr.getJSONObject(i)
                lastResults.add(
                    LastResult(
                        slot = o.optInt("slot", 0),
                        fileName = o.optString("fileName", ""),
                        filePath = o.optString("filePath", ""),
                        kind = o.optString("kind", ""),
                        createdAt = o.optLong("createdAt", 0L)
                    )
                )
            }
            // Terbaru dulu, supaya yang baru dibuat langsung kelihatan.
            RoomData(
                tasks.sortedByDescending { it.createdAt },
                thoughts.sortedByDescending { it.createdAt },
                lastResults.sortedByDescending { it.createdAt }
            )
        } catch (e: Exception) {
            // File rusak -> mulai dari kosong, jangan crash aplikasi.
            RoomData(emptyList(), emptyList())
        }
    }

    private fun saveLocked(data: RoomData) {
        try {
            val obj = JSONObject()
            val taskArr = JSONArray()
            for (t in data.tasks) {
                taskArr.put(
                    JSONObject()
                        .put("id", t.id)
                        .put("prompt", t.prompt)
                        .put("createdBy", t.createdBy)
                        .put("createdAt", t.createdAt)
                        .put("assignedSlots", JSONArray(t.assignedSlots))
                        .put("doneSlots", JSONArray(t.doneSlots))
                        .put("failedSlots", JSONArray(t.failedSlots))
                        .put("stage", t.stage)
                )
            }
            obj.put("tasks", taskArr)
            val thoughtArr = JSONArray()
            for (th in data.thoughts) {
                thoughtArr.put(
                    JSONObject()
                        .put("id", th.id)
                        .put("text", th.text)
                        .put("author", th.author)
                        .put("authorSlot", th.authorSlot)
                        .put("createdAt", th.createdAt)
                        .put("referenceFileName", th.referenceFileName)
                        .put("referencePath", th.referencePath)
                        .put("referenceKind", th.referenceKind)
                        .put("referenceSlot", th.referenceSlot)
                        .put("sentSlots", JSONArray(th.sentSlots))
                )
            }
            obj.put("thoughts", thoughtArr)
            val lastArr = JSONArray()
            for (lr in data.lastResults) {
                lastArr.put(
                    JSONObject()
                        .put("slot", lr.slot)
                        .put("fileName", lr.fileName)
                        .put("filePath", lr.filePath)
                        .put("kind", lr.kind)
                        .put("createdAt", lr.createdAt)
                )
            }
            obj.put("lastResults", lastArr)
            val tmp = File(roomFile.parentFile, "$ROOM_FILE.tmp")
            tmp.writeText(obj.toString())
            // Ganti nama = atomik di filesystem yang sama.
            if (!tmp.renameTo(roomFile)) {
                roomFile.writeText(obj.toString())
            }
        } catch (e: Exception) {
            // Gagal simpan: pemanggil tidak dijanjikan apa-apa; data di
            // layar tetap tampil dari hasil load terakhir.
        }
    }

    /** Buat tugas baru. assignedSlots kosong = semua slot (1..5). */
    fun addTask(
        prompt: String,
        createdBy: String,
        assignedSlots: List<Int>,
        stage: Int = 0
    ): SharedTask {
        synchronized(LOCK) {
            val data = loadLocked()
            val task = SharedTask(
                id = UUID.randomUUID().toString(),
                prompt = prompt,
                createdBy = createdBy,
                createdAt = System.currentTimeMillis(),
                assignedSlots = if (assignedSlots.isEmpty()) (1..5).toList() else assignedSlots,
                doneSlots = emptyList(),
                failedSlots = emptyList(),
                stage = stage.coerceIn(STAGE_NAMES.indices)
            )
            saveLocked(data.copy(tasks = data.tasks + task))
            return task
        }
    }

    /** Pindahkan tugas ke tahap produksi lain (papan Kanban studio). */
    fun moveTaskStage(taskId: String, newStage: Int) {
        synchronized(LOCK) {
            val data = loadLocked()
            val updated = data.tasks.map { t ->
                if (t.id != taskId) t
                else t.copy(stage = newStage.coerceIn(STAGE_NAMES.indices))
            }
            saveLocked(data.copy(tasks = updated))
        }
    }

    fun addThought(text: String, author: String, authorSlot: Int): SharedThought {
        return addThought(text, author, authorSlot, null)
    }

    /** Buat pikiran baru. Bila [reference] diberikan (hasil terakhir akun
     *  asal), pikiran itu membawa referensi tersebut — pola memory.py
     *  MusangAPI: lanjutan lintas akun memakai media terakhir sebagai
     *  referensi, bukan teks saja. */
    fun addThought(
        text: String,
        author: String,
        authorSlot: Int,
        reference: LastResult?
    ): SharedThought {
        synchronized(LOCK) {
            val data = loadLocked()
            val thought = SharedThought(
                id = UUID.randomUUID().toString(),
                text = text,
                author = author,
                authorSlot = authorSlot,
                createdAt = System.currentTimeMillis(),
                referenceFileName = reference?.fileName ?: "",
                referencePath = reference?.filePath ?: "",
                referenceKind = reference?.kind ?: "",
                referenceSlot = reference?.slot ?: 0
            )
            saveLocked(data.copy(thoughts = data.thoughts + thought))
            return thought
        }
    }

    /** Catat file hasil terakhir satu slot (dipanggil saat unduhan dari
     *  slot itu berhasil). Hanya satu entri per slot yang disimpan. */
    fun recordLastResult(slot: Int, fileName: String, filePath: String, kind: String) {
        synchronized(LOCK) {
            val data = loadLocked()
            val entry = LastResult(
                slot = slot,
                fileName = fileName,
                filePath = filePath,
                kind = kind,
                createdAt = System.currentTimeMillis()
            )
            val kept = data.lastResults.filter { it.slot != slot } + entry
            saveLocked(data.copy(lastResults = kept))
        }
    }

    /** Hasil terakhir slot ini, atau null bila slot itu belum pernah
     *  mengunduh hasil apa pun. */
    fun lastResultForSlot(slot: Int): LastResult? {
        return load().lastResults.firstOrNull { it.slot == slot }
    }

    /** Tandai pikiran ini sudah dikirim ke Muse di satu slot. */
    fun markThoughtSent(thoughtId: String, slot: Int) {
        synchronized(LOCK) {
            val data = loadLocked()
            val updated = data.thoughts.map { th ->
                if (th.id != thoughtId) th
                else th.copy(sentSlots = (th.sentSlots + slot).distinct())
            }
            saveLocked(data.copy(thoughts = updated))
        }
    }

    /** Tandai tugas selesai / gagal untuk satu slot saja. */
    fun markTaskSlot(taskId: String, slot: Int, done: Boolean) {
        synchronized(LOCK) {
            val data = loadLocked()
            val updated = data.tasks.map { t ->
                if (t.id != taskId) {
                    t
                } else if (done) {
                    t.copy(
                        doneSlots = (t.doneSlots + slot).distinct(),
                        failedSlots = t.failedSlots - slot
                    )
                } else {
                    t.copy(
                        failedSlots = (t.failedSlots + slot).distinct(),
                        doneSlots = t.doneSlots - slot
                    )
                }
            }
            saveLocked(data.copy(tasks = updated))
        }
    }

    fun deleteTask(taskId: String) {
        synchronized(LOCK) {
            val data = loadLocked()
            saveLocked(data.copy(tasks = data.tasks.filter { it.id != taskId }))
        }
    }

    fun deleteThought(thoughtId: String) {
        synchronized(LOCK) {
            val data = loadLocked()
            saveLocked(data.copy(thoughts = data.thoughts.filter { it.id != thoughtId }))
        }
    }

    /** Tugas yang ditugaskan ke slot ini (assigned kosong = semua). */
    fun tasksForSlot(slot: Int): List<SharedTask> {
        return load().tasks.filter { t ->
            t.assignedSlots.isEmpty() || slot in t.assignedSlots
        }
    }

    /** Tugas yang masih menunggu dikerjakan oleh slot ini. */
    fun pendingTasksForSlot(slot: Int): List<SharedTask> {
        return tasksForSlot(slot).filter { !it.isDoneFor(slot) && it.statusFor(slot) != "gagal" }
    }

    companion object {
        private const val ROOM_FILE = "room.json"
        private val LOCK = Any()

        /** Tahap produksi studio animasi di papan Kanban Ruang Bersama. */
        val STAGE_NAMES = listOf(
            "Naskah", "Storyboard", "Animasi", "Suara", "Edit", "Selesai"
        )

        fun stageName(stage: Int): String =
            STAGE_NAMES.getOrElse(stage.coerceIn(STAGE_NAMES.indices)) { "Naskah" }
    }
}

private fun JSONArray.toIntList(): List<Int> {
    val out = ArrayList<Int>()
    for (i in 0 until length()) {
        out.add(optInt(i))
    }
    return out
}
