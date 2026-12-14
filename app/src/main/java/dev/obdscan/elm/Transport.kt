package dev.obdscan.elm

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID

/** Raw byte pipe to an ELM327-compatible adapter. */
interface ObdTransport {
    val name: String
    suspend fun open()
    suspend fun write(data: ByteArray)
    /** Non-blocking: copies whatever is available into [buffer], returns 0 if nothing yet. */
    suspend fun readAvailable(buffer: ByteArray): Int
    fun close()
}

/** Classic Bluetooth (SPP / RFCOMM) – the protocol used by the common blue ELM327 dongles. */
@SuppressLint("MissingPermission") // BLUETOOTH_CONNECT is requested in MainActivity before connecting
class BluetoothSppTransport(private val device: BluetoothDevice, private val secure: Boolean = true) : ObdTransport {

    override val name: String = runCatching { device.name }.getOrNull() ?: device.address
    private var socket: BluetoothSocket? = null

    override suspend fun open() = withContext(Dispatchers.IO) {
        val s = try {
            (if (secure) device.createRfcommSocketToServiceRecord(SPP_UUID)
             else device.createInsecureRfcommSocketToServiceRecord(SPP_UUID)).also { it.connect() }
        } catch (e: IOException) {
            // Many clone adapters need the hidden channel-1 fallback.
            val m = device.javaClass.getMethod("createRfcommSocket", Int::class.javaPrimitiveType)
            (m.invoke(device, 1) as BluetoothSocket).also { it.connect() }
        }
        socket = s
    }

    override suspend fun write(data: ByteArray) = withContext(Dispatchers.IO) {
        val out = socket?.outputStream ?: throw IOException("Not connected")
        out.write(data)
        out.flush()
    }

    override suspend fun readAvailable(buffer: ByteArray): Int = withContext(Dispatchers.IO) {
        val input = socket?.inputStream ?: throw IOException("Not connected")
        val n = input.available()
        if (n <= 0) 0 else input.read(buffer, 0, minOf(n, buffer.size))
    }

    override fun close() {
        runCatching { socket?.close() }
        socket = null
    }

    companion object {
        val SPP_UUID: UUID = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB")
    }
}

/**
 * Wi-Fi ELM327 (the adapter is its own access point, usually 192.168.0.10:35000).
 * The adapter's network has no internet, so Android may prefer mobile data for new sockets:
 * the socket is created on the Wi-Fi network explicitly.
 */
class WifiTransport(private val context: Context, private val host: String, private val port: Int) : ObdTransport {

    override val name: String = "Wi-Fi $host:$port"
    private var socket: Socket? = null

    override suspend fun open() = withContext(Dispatchers.IO) {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        @Suppress("DEPRECATION")
        val wifi = cm?.allNetworks?.firstOrNull { n ->
            cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true
        } ?: throw IOException("Not connected to Wi-Fi – join the adapter's Wi-Fi network (often \"OBDII\" or \"WiFi_OBDII\") first")
        val s = wifi.socketFactory.createSocket()
        try {
            s.tcpNoDelay = true
            s.connect(InetSocketAddress(host, port), 5_000)
        } catch (e: IOException) {
            runCatching { s.close() }
            throw IOException("No adapter at $host:$port (${e.message})")
        }
        socket = s
    }

    override suspend fun write(data: ByteArray) = withContext(Dispatchers.IO) {
        val out = socket?.getOutputStream() ?: throw IOException("Not connected")
        out.write(data)
        out.flush()
    }

    override suspend fun readAvailable(buffer: ByteArray): Int = withContext(Dispatchers.IO) {
        val input = socket?.getInputStream() ?: throw IOException("Not connected")
        val n = input.available()
        if (n <= 0) 0 else input.read(buffer, 0, minOf(n, buffer.size))
    }

    override fun close() {
        runCatching { socket?.close() }
        socket = null
    }
}
