// Copyright (C) 2026 Omega Z Contributors
// SPDX-License-Identifier: GPL-3.0-or-later

package com.omegaz.linux.container

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.ParcelFileDescriptor
import android.util.Log
import java.io.File
import java.io.IOException

/**
 * Streams 48 kHz 16-bit stereo PCM written by guest PulseAudio/PipeWire to [fifo]
 * straight into an Android [AudioTrack]. Runs off the main thread until the session exits
 * or [stop] is invoked.
 */
class AudioPipe(private val fifo: File) {
    @Volatile private var stopped = false

    fun run() {
        while (!stopped && !fifo.exists()) Thread.sleep(200)
        if (stopped) return

        val format = AudioFormat.Builder()
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
            .setSampleRate(OmegaAudioConfig.SAMPLE_RATE)
            .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
            .build()
        val minBuffer = AudioTrack.getMinBufferSize(
            OmegaAudioConfig.SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT,
        )
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build(),
            )
            .setAudioFormat(format)
            .setBufferSizeInBytes(maxOf(minBuffer, BYTES_PER_SECOND / 10))
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        try {
            val pipe = ParcelFileDescriptor.open(fifo, ParcelFileDescriptor.MODE_READ_ONLY)
            ParcelFileDescriptor.AutoCloseInputStream(pipe).use { input ->
                Pty.fcntlInt(pipe.fd, F_SETPIPE_SZ, PIPE_BYTES)
                track.play()
                val buf = ByteArray(4096)
                while (!stopped) {
                    val n = input.read(buf)
                    if (n < 0) break
                    track.write(buf, 0, n)
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "AudioPipe ${fifo.path} closed", e)
        } finally {
            runCatching { track.release() }
        }
    }

    fun stop() {
        stopped = true
    }

    private companion object {
        const val TAG = "AudioPipe"
        const val BYTES_PER_SECOND = OmegaAudioConfig.SAMPLE_RATE * 2 * 2
        const val PIPE_BYTES = 16 * 1024
        const val F_SETPIPE_SZ = 1031
    }
}
