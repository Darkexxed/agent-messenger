package com.example.agentmessenger

import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.util.concurrent.atomic.AtomicBoolean

/** One foreground PCM source per recognition session; never writes audio to disk. */
internal class CallAudioSource : Closeable {
    val descriptor: ParcelFileDescriptor
    private val writer: ParcelFileDescriptor
    private val recording: AudioRecord
    private val running = AtomicBoolean(true)
    init {
        val pipe = ParcelFileDescriptor.createPipe()
        descriptor = pipe[0]; writer = pipe[1]
        val minimum = AudioRecord.getMinBufferSize(16000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        var created: AudioRecord? = null
        try {
            recording = AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
                .setAudioFormat(AudioFormat.Builder().setSampleRate(16000).setChannelMask(AudioFormat.CHANNEL_IN_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                .setBufferSizeInBytes(maxOf(minimum, 8192)).build()
            created = recording
            check(recording.state == AudioRecord.STATE_INITIALIZED) { "Microphone capture could not initialize." }
            recording.startRecording()
        } catch (error: Exception) { created?.release(); descriptor.close(); writer.close(); throw error }
        Thread({
            try {
                ParcelFileDescriptor.AutoCloseOutputStream(writer).use { output ->
                    val buffer = ByteArray(3200)
                    while (running.get()) {
                        val count = recording.read(buffer, 0, buffer.size)
                        if (count < 0) break
                        if (count > 0) output.write(buffer, 0, count)
                    }
                }
            } catch (_: Exception) { /* Closing the recognizer closes the pipe. */ }
            finally { running.set(false); try { recording.stop() } catch (_: Exception) {}; recording.release() }
        }, "AgentMessenger microphone").start()
    }
    override fun close() {
        if (running.getAndSet(false)) try { recording.stop() } catch (_: Exception) {}
        try { descriptor.close() } catch (_: Exception) {}
        try { writer.close() } catch (_: Exception) {}
    }
}
