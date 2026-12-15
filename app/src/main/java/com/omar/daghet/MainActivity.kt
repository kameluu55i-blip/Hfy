package com.omar.daghet

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.*
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.view.View
import android.view.WindowManager
import android.widget.*
import java.io.File
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var log: TextView
    private lateinit var pick: Button
    private lateinit var bar: ProgressBar
    private lateinit var levels: RadioGroup
    private val ui = Handler(Looper.getMainLooper())

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(48, 64, 48, 48)
        }
        root.addView(TextView(this).apply { text = "ضاغط الملفات"; textSize = 28f })
        root.addView(TextView(this).apply { text = "كل الضغط على جهازك، من غير إنترنت"; setPadding(0, 8, 0, 32) })
        levels = RadioGroup(this)
        listOf("خفيف (أعلى جودة)", "متوسط", "قوي (أصغر حجم)").forEachIndexed { i, t ->
            levels.addView(RadioButton(this).apply { id = i + 1; text = t })
        }
        levels.check(2)
        pick = Button(this).apply { text = "اختار ملفات"; setOnClickListener { choose() } }
        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100 }
        log = TextView(this).apply { setPadding(0, 32, 0, 0); setTextIsSelectable(true) }
        listOf(levels, pick, bar, log).forEach { root.addView(it) }
        setContentView(ScrollView(this).apply { fitsSystemWindows = true; addView(root) })
    }

    private fun choose() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
        }, 1)
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        if (res != RESULT_OK || data == null) return
        val clip = data.clipData
        val uris = if (clip != null) (0 until clip.itemCount).map { clip.getItemAt(it).uri }
                   else listOfNotNull(data.data)
        busy(true)
        next(uris, 0, levels.checkedRadioButtonId - 1)
    }

    private fun busy(b: Boolean) {
        pick.isEnabled = !b
        if (b) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun next(uris: List<Uri>, i: Int, level: Int) {
        if (i >= uris.size) { busy(false); log.append("\nخلصنا ✅ الملفات في Download/Daghet\n"); return }
        val uri = uris[i]
        var name = "file"
        var size = 0L
        contentResolver.query(uri, null, null, null, null)?.use {
            if (it.moveToFirst()) {
                name = it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                size = it.getLong(it.getColumnIndexOrThrow(OpenableColumns.SIZE))
            }
        }
        val mime = contentResolver.getType(uri) ?: "application/octet-stream"
        val base = name.substringBeforeLast('.')
        log.append("\n⏳ $name\n")
        bar.progress = 0

        fun finish(out: File?, outName: String, outMime: String, error: String?) {
            thread {
                val msg = try {
                    when {
                        out == null -> "❌ $error"
                        size > 0 && out.length() >= size -> "➖ مفيش توفير، الأصلي زي ما هو"
                        else -> { save(out, outName, outMime); "✅ ${mb(size)} ← ${mb(out.length())}" }
                    }
                } catch (e: Exception) { "❌ ${e.message}" }
                out?.delete()
                ui.post { log.append("$msg\n"); next(uris, i + 1, level) }
            }
        }

        val tmp = File(cacheDir, "out.tmp").apply { delete() }
        when {
            mime.startsWith("video/") -> MediaJob(this, uri, tmp, level, false, bar) { e ->
                finish(if (e == null) tmp else null, "${base}_small.mp4", "video/mp4", e) }.start()
            mime.startsWith("audio/") -> MediaJob(this, uri, tmp, level, true, bar) { e ->
                finish(if (e == null) tmp else null, "${base}_small.m4a", "audio/mp4", e) }.start()
            else -> thread {
                try {
                    val (outName, outMime) = when {
                        mime.startsWith("image/") && mime != "image/gif" && mime != "image/svg+xml" ->
                            Files.image(this, uri, tmp, level, base)
                        mime == "application/pdf" -> Files.pdf(this, uri, tmp, level, base)
                        else -> Files.zip(this, uri, tmp, name)
                    }
                    ui.post { finish(tmp, outName, outMime, null) }
                } catch (e: Throwable) {
                    ui.post { finish(null, "", "", e.message ?: "حصل خطأ") }
                }
            }
        }
    }

    private fun save(f: File, name: String, mime: String) {
        val v = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/Daghet")
        }
        val dest = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v)!!
        contentResolver.openOutputStream(dest)!!.use { o -> f.inputStream().use { it.copyTo(o) } }
    }

    private fun mb(b: Long) = "%.2f MB".format(b / 1048576.0)
}
