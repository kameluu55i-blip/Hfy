package com.omar.daghet

import android.content.Context
import android.graphics.*
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import java.io.*
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

object Files {
    fun image(c: Context, uri: Uri, out: File, level: Int, base: String): Pair<String, String> {
        val max = intArrayOf(4096, 2560, 1600)[level]
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(c.contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val long = maxOf(info.size.width, info.size.height)
            if (long > max) d.setTargetSize(info.size.width * max / long, info.size.height * max / long)
        }
        val alpha = bmp.hasAlpha()
        @Suppress("DEPRECATION")
        val format = if (alpha) Bitmap.CompressFormat.WEBP else Bitmap.CompressFormat.JPEG
        out.outputStream().use { bmp.compress(format, intArrayOf(85, 70, 50)[level], it) }
        bmp.recycle()
        return if (alpha) "${base}_small.webp" to "image/webp" else "${base}_small.jpg" to "image/jpeg"
    }

    // Each page becomes a JPEG inside a new, minimal PDF.
    fun pdf(c: Context, uri: Uri, out: File, level: Int, base: String): Pair<String, String> {
        val dpi = intArrayOf(150, 110, 80)[level]
        val quality = intArrayOf(80, 65, 45)[level]
        c.contentResolver.openFileDescriptor(uri, "r")!!.use { fd ->
            PdfRenderer(fd).use { pdf ->
                out.outputStream().buffered().use { stream ->
                    var pos = 0L
                    val offsets = sortedMapOf<Int, Long>()
                    fun write(b: ByteArray) { stream.write(b); pos += b.size }
                    fun text(s: String) = write(s.toByteArray(Charsets.ISO_8859_1))
                    fun obj(n: Int, body: String) { offsets[n] = pos; text("$n 0 obj\n$body\nendobj\n") }
                    val count = pdf.pageCount
                    text("%PDF-1.4\n")
                    obj(1, "<</Type/Catalog/Pages 2 0 R>>")
                    obj(2, "<</Type/Pages/Count $count/Kids[${(0 until count).joinToString(" ") { "${3 + it * 3} 0 R" }}]>>")
                    for (i in 0 until count) {
                        val page = pdf.openPage(i)
                        val pw = page.width
                        val ph = page.height
                        val bmp = Bitmap.createBitmap(pw * dpi / 72, ph * dpi / 72, Bitmap.Config.ARGB_8888)
                        bmp.eraseColor(Color.WHITE)
                        page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_PRINT)
                        page.close()
                        val jpg = ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }.toByteArray()
                        val n = 3 + i * 3
                        val draw = "q $pw 0 0 $ph 0 0 cm /I Do Q"
                        obj(n, "<</Type/Page/Parent 2 0 R/MediaBox[0 0 $pw $ph]/Resources<</XObject<</I ${n + 2} 0 R>>>>/Contents ${n + 1} 0 R>>")
                        obj(n + 1, "<</Length ${draw.length}>>\nstream\n$draw\nendstream")
                        offsets[n + 2] = pos
                        text("${n + 2} 0 obj\n<</Type/XObject/Subtype/Image/Width ${bmp.width}/Height ${bmp.height}/ColorSpace/DeviceRGB/BitsPerComponent 8/Filter/DCTDecode/Length ${jpg.size}>>\nstream\n")
                        write(jpg)
                        text("\nendstream\nendobj\n")
                        bmp.recycle()
                    }
                    val xref = pos
                    val total = offsets.size + 1
                    text("xref\n0 $total\n0000000000 65535 f \n")
                    offsets.values.forEach { text("%010d 00000 n \n".format(java.util.Locale.US, it)) }
                    text("trailer\n<</Size $total/Root 1 0 R>>\nstartxref\n$xref\n%%EOF\n")
                }
            }
        }
        return "${base}_small.pdf" to "application/pdf"
    }

    fun zip(c: Context, uri: Uri, out: File, name: String): Pair<String, String> {
        ZipOutputStream(out.outputStream().buffered()).use { z ->
            z.setLevel(Deflater.BEST_COMPRESSION)
            z.putNextEntry(ZipEntry(name))
            c.contentResolver.openInputStream(uri)!!.use { it.copyTo(z) }
            z.closeEntry()
        }
        return "$name.zip" to "application/zip"
    }
}
