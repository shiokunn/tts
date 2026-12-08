package dev.irodori.tts.core

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/** Records a reference clip as 48 kHz mono AAC in an MPEG-4 container. */
class AudioRecorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null

    val isRecording: Boolean get() = recorder != null

    fun start(): File {
        check(recorder == null) { "すでに録音中です" }
        val dir = File(context.filesDir, "ref").apply { mkdirs() }
        val file = File(dir, "rec_${System.currentTimeMillis()}.m4a")
        val created = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        created.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioSamplingRate(48_000)
            setAudioEncodingBitRate(128_000)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = created
        currentFile = file
        return file
    }

    fun stop(): File? {
        val active = recorder ?: return null
        recorder = null
        runCatching { active.stop() }
        runCatching { active.release() }
        val file = currentFile
        currentFile = null
        return file
    }

    fun cancel() {
        val active = recorder
        recorder = null
        if (active != null) {
            runCatching { active.stop() }
            runCatching { active.release() }
        }
        currentFile?.delete()
        currentFile = null
    }

    fun release() {
        val active = recorder
        recorder = null
        if (active != null) {
            runCatching { active.stop() }
            runCatching { active.release() }
        }
        currentFile = null
    }
}
