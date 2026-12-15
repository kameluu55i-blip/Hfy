package com.omar.daghet

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.widget.ProgressBar
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.effect.Presentation
import androidx.media3.transformer.*
import java.io.File

class MediaJob(
    private val ctx: Context, private val uri: Uri, private val out: File,
    private val level: Int, private val audioOnly: Boolean,
    private val bar: ProgressBar, private val done: (String?) -> Unit
) {
    fun start() {
        try {
            val audioRate = intArrayOf(128_000, 96_000, 64_000)[level]
            var videoRate = intArrayOf(5_000_000, 2_500_000, 1_000_000)[level]
            var height = 0
            val item = EditedMediaItem.Builder(MediaItem.fromUri(uri))

            if (audioOnly) item.setRemoveVideo(true) else {
                val r = MediaMetadataRetriever()
                r.setDataSource(ctx, uri)
                fun num(k: Int) = r.extractMetadata(k)?.toIntOrNull() ?: 0
                var w = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
                var h = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
                val rot = num(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)
                val source = num(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                r.release()
                if (rot == 90 || rot == 270) w = h.also { h = w }
                val cap = intArrayOf(1080, 720, 480)[level]
                val short = minOf(w, h)
                if (short > cap) height = (h.toLong() * cap / short).toInt() / 2 * 2
                val factor = doubleArrayOf(0.7, 0.45, 0.25)[level]
                if (source > 0) videoRate = minOf(videoRate, (source * factor).toInt()).coerceAtLeast(250_000)
            }
            if (height > 0) item.setEffects(Effects(emptyList(), listOf(Presentation.createForHeight(height))))

            val encoders = DefaultEncoderFactory.Builder(ctx)
                .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(videoRate).build())
                .setRequestedAudioEncoderSettings(AudioEncoderSettings.Builder().setBitrate(audioRate).build())
                .build()
            val handler = Handler(Looper.getMainLooper())
            var running = true
            val builder = Transformer.Builder(ctx)
                .setAudioMimeType(MimeTypes.AUDIO_AAC)
                .setEncoderFactory(encoders)
                .addListener(object : Transformer.Listener {
                    override fun onCompleted(c: Composition, result: ExportResult) { running = false; done(null) }
                    override fun onError(c: Composition, result: ExportResult, e: ExportException) {
                        running = false; done(e.errorCodeName)
                    }
                })
            if (!audioOnly) builder.setVideoMimeType(MimeTypes.VIDEO_H264)
            val transformer = builder.build()
            transformer.start(item.build(), out.absolutePath)

            val progress = ProgressHolder()
            handler.post(object : Runnable {
                override fun run() {
                    if (!running) return
                    if (transformer.getProgress(progress) == Transformer.PROGRESS_STATE_AVAILABLE)
                        bar.progress = progress.progress
                    handler.postDelayed(this, 500)
                }
            })
        } catch (e: Exception) { done(e.message ?: "الفيديو مش مدعوم") }
    }
}
