package com.multises.alici

import android.app.Activity
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Bundle
import android.view.Gravity
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder

class MainActivity : Activity() {

    private companion object {
        const val PORT = 5600
    }

    @Volatile private var running = false
    @Volatile private var socket: DatagramSocket? = null
    private var worker: Thread? = null
    private lateinit var durum: TextView
    private lateinit var dugme: Button

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val kok = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(48, 48, 48, 48)
        }
        val ipYazi = TextView(this).apply {
            textSize = 18f
            gravity = Gravity.CENTER
            text = "Bu telefonun IP adresi:\n" + yerelIp()
        }
        durum = TextView(this).apply {
            textSize = 18f
            gravity = Gravity.CENTER
            text = "Bağlantı kesildi"
            setPadding(0, 48, 0, 48)
        }
        dugme = Button(this).apply {
            text = "Başlat"
            setOnClickListener { if (running) dur() else baslat() }
        }
        kok.addView(ipYazi)
        kok.addView(durum)
        kok.addView(dugme)
        setContentView(kok)
    }

    override fun onDestroy() {
        dur()
        super.onDestroy()
    }

    private fun baslat() {
        running = true
        dugme.text = "Durdur"
        durum.text = "Dinleniyor..."
        worker = Thread { dinle() }.also { it.start() }
    }

    private fun dur() {
        running = false
        try { socket?.close() } catch (_: Exception) {}
        dugme.text = "Başlat"
        durum.text = "Bağlantı kesildi"
    }

    private fun durumYaz(s: String) {
        runOnUiThread { durum.text = s }
    }

    private fun dinle() {
        var track: AudioTrack? = null
        try {
            val s = DatagramSocket(null)
            s.reuseAddress = true
            s.receiveBufferSize = 32768 // small buffer: old packets are dropped instead of piling up latency
            s.soTimeout = 2000
            s.bind(InetSocketAddress(PORT))
            socket = s

            val buf = ByteArray(2048)
            val pkt = DatagramPacket(buf, buf.size)
            var rate = 0
            var ilk = true
            var sonSeq = 0
            var bagli = false

            while (running) {
                pkt.length = buf.size
                try {
                    s.receive(pkt)
                } catch (e: SocketTimeoutException) {
                    if (bagli) {
                        bagli = false
                        ilk = true
                        durumYaz("Bağlantı kesildi (ses gelmiyor)")
                    }
                    continue
                }
                if (pkt.length <= 8) continue

                val bb = ByteBuffer.wrap(buf, 0, pkt.length).order(ByteOrder.LITTLE_ENDIAN)
                val seq = bb.int
                val r = bb.int

                if (!ilk) {
                    val fark = seq - sonSeq
                    if (fark <= 0 && fark > -1000) continue // late or duplicate packet
                }
                ilk = false
                sonSeq = seq

                if (r != rate) {
                    track?.release()
                    track = yeniTrack(r)
                    track.play()
                    rate = r
                }
                if (!bagli) {
                    bagli = true
                    durumYaz("Bağlandı ($rate Hz)")
                }
                track?.write(buf, 8, pkt.length - 8)
            }
        } catch (e: Exception) {
            if (running) durumYaz("Hata: " + e.message)
        } finally {
            try { track?.stop() } catch (_: Exception) {}
            track?.release()
            try { socket?.close() } catch (_: Exception) {}
            running = false
            runOnUiThread { dugme.text = "Başlat" }
        }
    }

    private fun yeniTrack(rate: Int): AudioTrack {
        val min = AudioTrack.getMinBufferSize(
            rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT
        )
        return AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(rate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build()
            )
            .setBufferSizeInBytes(min * 2)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            .build()
    }

    private fun yerelIp(): String {
        return try {
            NetworkInterface.getNetworkInterfaces().asSequence()
                .flatMap { it.inetAddresses.asSequence() }
                .filter { !it.isLoopbackAddress && it is Inet4Address }
                .mapNotNull { it.hostAddress }
                .joinToString(", ")
                .ifEmpty { "Wi-Fi bağlı değil" }
        } catch (e: Exception) {
            "Bulunamadı"
        }
    }
}