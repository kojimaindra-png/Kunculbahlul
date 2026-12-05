package com.musehub.android.account

import android.webkit.WebView
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pengirim prompt — padanan sender.js di versi desktop, diadaptasi ke WebView
 * Android lewat evaluateJavascript.
 *
 * Alur: cari composer chat Muse (textarea / contenteditable yang terlihat),
 * fokus, sisipkan teks (setter value bawaan untuk textarea, execCommand
 * insertText untuk contenteditable), dispatch event input/change, lalu klik
 * tombol kirim bila ditemukan.
 *
 * JUJUR: bila composer tidak ditemukan, hasilnya [Result.Failed] — pemanggil
 * wajib menampilkannya sebagai gagal. Tidak ada keberhasilan yang dikarang.
 */
object PromptSender {

    sealed class Result {
        /** Composer ditemukan. [sendClicked] false berarti teks terisi tetapi
         *  tombol kirim tidak ditemukan (pengguna mungkin perlu menekan
         *  tombol kirim sendiri di halaman). */
        data class Filled(val sendClicked: Boolean) : Result()

        data class Failed(val message: String) : Result()
    }

    fun sendPrompt(webView: WebView, prompt: String, onResult: (Result) -> Unit) {
        fillOrSend(webView, prompt, autoSend = true, onResult)
    }

    /** Isi composer dengan prompt TANPA mengklik tombol kirim.
     *  Dipakai v1.2 saat pikiran membawa referensi file: pengguna perlu
     *  melampirkan dulu file referensi itu lewat tombol + / lampirkan di
     *  composer Muse, baru menekan kirim sendiri. Hasilnya tetap
     *  [Result.Filled] bila composer ditemukan (sendClicked selalu false). */
    fun fillPrompt(webView: WebView, prompt: String, onResult: (Result) -> Unit) {
        fillOrSend(webView, prompt, autoSend = false, onResult)
    }

    private fun fillOrSend(
        webView: WebView,
        prompt: String,
        autoSend: Boolean,
        onResult: (Result) -> Unit
    ) {
        val quoted = JSONObject.quote(prompt)
        val js = """
            (function () {
              var text = $quoted;
              var autoSend = $autoSend;
              function visible(el) {
                if (!el) return false;
                var r = el.getBoundingClientRect();
                var s = window.getComputedStyle(el);
                return r.width > 0 && r.height > 0 && s.display !== 'none' && s.visibility !== 'hidden';
              }
              var candidates = document.querySelectorAll(
                'textarea, [contenteditable="true"], [contenteditable=""]');
              var el = null;
              for (var i = 0; i < candidates.length; i++) {
                if (visible(candidates[i]) && !candidates[i].disabled) { el = candidates[i]; break; }
              }
              if (!el) {
                return JSON.stringify({ found: false });
              }
              el.focus();
              if (el.tagName === 'TEXTAREA' || el.tagName === 'INPUT') {
                var proto = el.tagName === 'TEXTAREA'
                  ? window.HTMLTextAreaElement.prototype
                  : window.HTMLInputElement.prototype;
                var setter = Object.getOwnPropertyDescriptor(proto, 'value').set;
                setter.call(el, text);
                el.dispatchEvent(new Event('input', { bubbles: true }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
              } else {
                var sel = window.getSelection();
                var range = document.createRange();
                range.selectNodeContents(el);
                sel.removeAllRanges();
                sel.addRange(range);
                var ok = false;
                try { ok = document.execCommand('insertText', false, text); } catch (e) { ok = false; }
                if (!ok) {
                  el.textContent = text;
                }
                el.dispatchEvent(new InputEvent('input', { bubbles: true, inputType: 'insertText', data: text }));
                el.dispatchEvent(new Event('change', { bubbles: true }));
              }
              var clicked = false;
              if (autoSend) {
                var buttons = document.querySelectorAll('button, [role="button"]');
                for (var j = 0; j < buttons.length; j++) {
                  var b = buttons[j];
                  var label = ((b.getAttribute('aria-label') || '') + ' ' + (b.textContent || '')).toLowerCase();
                  if (visible(b) && !b.disabled &&
                      (label.indexOf('send') >= 0 || label.indexOf('kirim') >= 0)) {
                    b.click();
                    clicked = true;
                    break;
                  }
                }
              }
              return JSON.stringify({ found: true, sendClicked: clicked });
            })();
        """.trimIndent()

        webView.evaluateJavascript(js) { raw ->
            onResult(parseResult(raw))
        }
    }

    private fun parseResult(raw: String?): Result {
        if (raw.isNullOrBlank() || raw == "null") {
            return Result.Failed("Tidak ada jawaban dari halaman (JavaScript tidak berjalan).")
        }
        return try {
            // evaluateJavascript mengembalikan string JSON yang ter-quote;
            // decode lewat JSONArray supaya escape-nya dibuka dengan benar.
            val decoded = if (raw.startsWith("\"")) {
                JSONArray("[$raw]").getString(0)
            } else {
                raw
            }
            val obj = JSONObject(decoded)
            if (!obj.optBoolean("found")) {
                Result.Failed(
                    "Composer chat tidak ditemukan di halaman. " +
                        "Pastikan kamu sudah login dan halaman chat Muse terbuka penuh, lalu coba lagi."
                )
            } else {
                Result.Filled(sendClicked = obj.optBoolean("sendClicked"))
            }
        } catch (e: Exception) {
            Result.Failed("Gagal membaca hasil penyisipan prompt: ${e.message}")
        }
    }
}
