package com.tohavpn.tpult

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.net.wifi.WifiManager
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLSocket
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

/** One television found in the local Wi-Fi network (or entered by hand by IP). */
data class TvDevice(
    val name: String,
    val host: String,
    val port: Int = 6466
)

/** Result of a network operation. [message] is always safe to show to the user. */
data class NetworkOutcome(
    val success: Boolean,
    val message: String,
    val serverCode: String? = null
)

/**
 * Very small storage: the last paired TV only.
 * Ordinary SharedPreferences, nothing else.
 */
object TpultPrefs {
    private const val FILE_NAME = "tpult_prefs"
    private const val KEY_NAME = "paired_name"
    private const val KEY_HOST = "paired_host"
    private const val KEY_PORT = "paired_port"

    fun loadPaired(context: Context): TvDevice? {
        return try {
            val prefs = context.applicationContext.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            val name = prefs.getString(KEY_NAME, null)
            val host = prefs.getString(KEY_HOST, null)
            val port = prefs.getInt(KEY_PORT, 6466)
            if (name.isNullOrBlank() || host.isNullOrBlank()) {
                null
            } else {
                TvDevice(name = name, host = host, port = if (port > 0) port else 6466)
            }
        } catch (e: Exception) {
            null
        }
    }

    fun savePaired(context: Context, device: TvDevice) {
        try {
            context.applicationContext
                .getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_NAME, device.name)
                .putString(KEY_HOST, device.host)
                .putInt(KEY_PORT, device.port)
                .apply()
        } catch (e: Exception) {
            // Saving is best-effort only; never crash the remote screen because of it.
        }
    }

    fun clearPaired(context: Context) {
        try {
            context.applicationContext
                .getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
                .edit()
                .remove(KEY_NAME)
                .remove(KEY_HOST)
                .remove(KEY_PORT)
                .apply()
        } catch (e: Exception) {
            // Ignore: forgetting a TV must never crash the app.
        }
    }
}

/**
 * Local-network discovery of Android TV / Google TV remotes.
 *
 * Android TV advertises its remote service as "_androidtvremote2._tcp".
 * We only listen for that service type. Every failure is swallowed and
 * simply results in an (empty) list on screen, never in a crash.
 */
@Suppress("DEPRECATION")
class TvDiscovery(
    context: Context,
    private val onUpdate: (List<TvDevice>) -> Unit
) {
    private val appContext = context.applicationContext
    private val nsdManager = appContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private var multicastLock: WifiManager.MulticastLock? = null
    private val devicesByKey = LinkedHashMap<String, TvDevice>()
    private val resolving = mutableSetOf<String>()

    @Volatile
    private var running = false

    private val resolveListener = object : NsdManager.ResolveListener {
        override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
            try {
                resolving.remove(serviceInfo.serviceName)
            } catch (e: Exception) {
                // Ignore.
            }
        }

        override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
            try {
                resolving.remove(serviceInfo.serviceName)
                val name = serviceInfo.serviceName ?: "Android TV"
                val hostAddress = serviceInfo.host?.hostAddress
                if (hostAddress.isNullOrBlank()) return
                val device = TvDevice(
                    name = name,
                    host = hostAddress,
                    port = if (serviceInfo.port > 0) serviceInfo.port else 6466
                )
                val key = name + "|" + hostAddress + "|" + device.port
                devicesByKey[key] = device
                publish()
            } catch (e: Exception) {
                // Ignore a single bad service record.
            }
        }
    }

    private val discoveryListener = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) {
            // Nothing to do.
        }

        override fun onServiceFound(serviceInfo: NsdServiceInfo) {
            try {
                val manager = nsdManager ?: return
                val serviceName = serviceInfo.serviceName ?: return
                if (resolving.contains(serviceName)) return
                resolving.add(serviceName)
                try {
                    manager.resolveService(serviceInfo, resolveListener)
                } catch (e: Exception) {
                    resolving.remove(serviceName)
                }
            } catch (e: Exception) {
                // Ignore.
            }
        }

        override fun onServiceLost(serviceInfo: NsdServiceInfo) {
            try {
                val serviceName = serviceInfo.serviceName ?: return
                resolving.remove(serviceName)
                val keysToRemove = devicesByKey.entries
                    .filter { it.value.name == serviceName }
                    .map { it.key }
                keysToRemove.forEach { devicesByKey.remove(it) }
                if (keysToRemove.isNotEmpty()) publish()
            } catch (e: Exception) {
                // Ignore.
            }
        }

        override fun onDiscoveryStopped(serviceType: String) {
            running = false
        }

        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
            running = false
            try {
                nsdManager?.stopServiceDiscovery(this)
            } catch (e: Exception) {
                // Ignore.
            }
            publish()
        }

        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
            running = false
        }
    }

    fun start() {
        if (running) return
        val manager = nsdManager ?: return
        try {
            devicesByKey.clear()
            resolving.clear()
            try {
                val wifi = appContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
                if (multicastLock == null) {
                    multicastLock = wifi?.createMulticastLock("tpult-mdns")?.apply {
                        setReferenceCounted(false)
                    }
                }
                val lock = multicastLock
                if (lock != null && !lock.isHeld) {
                    lock.acquire()
                }
            } catch (e: Exception) {
                // Multicast lock is optional on many phones.
            }
            manager.discoverServices(
                "_androidtvremote2._tcp",
                NsdManager.PROTOCOL_DNS_SD,
                discoveryListener
            )
            running = true
            publish()
        } catch (e: Exception) {
            running = false
            publish()
        }
    }

    fun stop() {
        val wasRunning = running
        running = false
        if (wasRunning) {
            try {
                nsdManager?.stopServiceDiscovery(discoveryListener)
            } catch (e: Exception) {
                // Already stopped.
            }
        }
        try {
            val lock = multicastLock
            if (lock != null && lock.isHeld) {
                lock.release()
            }
        } catch (e: Exception) {
            // Ignore.
        }
    }

    private fun publish() {
        try {
            onUpdate(devicesByKey.values.toList())
        } catch (e: Exception) {
            // UI is gone; ignore.
        }
    }
}

/** Tiny hand-written protobuf helpers (length-prefixed messages, as used by the TV). */
private object Proto {
    fun varint(value: Int): ByteArray {
        var remaining = value
        val out = ByteArrayOutputStream()
        do {
            var byte = remaining and 0x7F
            remaining = remaining ushr 7
            if (remaining != 0) {
                byte = byte or 0x80
            }
            out.write(byte)
        } while (remaining != 0)
        return out.toByteArray()
    }

    fun tag(field: Int, wireType: Int): ByteArray = varint((field shl 3) or wireType)

    fun varintField(field: Int, value: Int): ByteArray = tag(field, 0) + varint(value)

    fun bytesField(field: Int, data: ByteArray): ByteArray =
        tag(field, 2) + varint(data.size) + data

    fun stringField(field: Int, value: String): ByteArray =
        bytesField(field, value.toByteArray(Charsets.UTF_8))

    fun framed(payload: ByteArray): ByteArray = varint(payload.size) + payload

    /** Reads the first varint field (field 1), which carries the message type. */
    fun parseMessageType(payload: ByteArray): Int? {
        var index = 0

        fun readVarint(): Long? {
            var result = 0L
            var shift = 0
            while (index < payload.size && shift <= 28) {
                val b = payload[index].toInt() and 0xFF
                index++
                result = result or ((b and 0x7F).toLong() shl shift)
                if ((b and 0x80) == 0) return result
                shift += 7
            }
            return null
        }

        while (index < payload.size) {
            val tagValue = readVarint() ?: return null
            val field = tagValue shr 3
            val wireType = (tagValue and 0x7).toInt()
            when (wireType) {
                0 -> {
                    val value = readVarint() ?: return null
                    if (field == 1L) return value.toInt()
                }
                2 -> {
                    val length = readVarint() ?: return null
                    index += length.toInt()
                    if (index > payload.size) return null
                }
                5 -> index += 4
                1 -> index += 8
                else -> return null
            }
        }
        return null
    }

    /** Best-effort extraction of a 4–8 digit pairing code from a message. */
    fun extractCode(payload: ByteArray): String? {
        val text = StringBuilder()
        for (byte in payload) {
            val c = byte.toInt().toChar()
            if (c.code in 32..126) text.append(c)
        }
        return Regex("\\d{4,8}").find(text.toString())?.value
    }
}

/**
 * Small client for the Android TV remote pairing prompt and for sending
 * key presses. All operations are blocking and must be called off the
 * main thread. Every failure becomes a [NetworkOutcome] with a readable
 * message — this class never throws to the UI.
 *
 * Pairing is only ever done with the code shown on the TV screen, which
 * the user types into the app by hand.
 */
class TvRemoteClient(private val device: TvDevice) {

    private class Connection(
        val socket: SSLSocket,
        val out: OutputStream,
        val input: InputStream
    )

    // TVs use self-signed certificates on the home network, so the first
    // pairing connection cannot rely on a public certificate authority.
    private val trustAllManager = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
            // Local pairing only.
        }

        override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
            // Local pairing only.
        }

        override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
    }

    /** Asks the TV to show a pairing code, if it sends one back. */
    fun requestPairingCode(): NetworkOutcome {
        var connection: Connection? = null
        return try {
            val activeConnection: Connection = connectTls()
            connection = activeConnection
            writeFramed(activeConnection, authStartMessage())
            val response = try {
                readFramed(activeConnection.input)
            } catch (e: SocketTimeoutException) {
                null
            }
            val code = response?.let { Proto.extractCode(it) }
            NetworkOutcome(
                success = true,
                message = "Запрос отправлен. Посмотрите код на экране ТВ и введите его ниже.",
                serverCode = code
            )
        } catch (e: Exception) {
            NetworkOutcome(success = false, message = failureMessage(e))
        } finally {
            closeQuietly(connection)
        }
    }

    /** Sends the code typed by the user (the code shown on the TV screen). */
    fun pair(userCode: String): NetworkOutcome {
        var connection: Connection? = null
        return try {
            val activeConnection: Connection = connectTls()
            connection = activeConnection
            writeFramed(activeConnection, authStartMessage())

            val firstType: Int? = try {
                Proto.parseMessageType(readFramed(activeConnection.input))
            } catch (e: SocketTimeoutException) {
                null
            }
            if (firstType == 3) {
                return NetworkOutcome(
                    success = false,
                    message = "Телевизор отклонил подключение. Поддерживаются Android TV и Google TV в той же Wi-Fi."
                )
            }

            writeFramed(activeConnection, authPairingCodeMessage(userCode.trim()))

            val secondPayload = try {
                readFramed(activeConnection.input)
            } catch (e: SocketTimeoutException) {
                return NetworkOutcome(
                    success = false,
                    message = "ТВ не подтвердил код. Проверьте код на экране ТВ, а также что телефон и ТВ в одной Wi-Fi сети."
                )
            }
            val secondType = Proto.parseMessageType(secondPayload)
            if (secondType == 3) {
                NetworkOutcome(
                    success = false,
                    message = "Код не подошёл. Введите код, показанный на экране телевизора."
                )
            } else {
                NetworkOutcome(success = true, message = "Подключено к телевизору " + device.name)
            }
        } catch (e: Exception) {
            NetworkOutcome(success = false, message = failureMessage(e))
        } finally {
            closeQuietly(connection)
        }
    }

    /** Sends one remote key press to the TV. */
    fun sendKey(keyCode: Int, keyIdentifier: Int = 0): NetworkOutcome {
        var connection: Connection? = null
        return try {
            val activeConnection: Connection = connectTls()
            connection = activeConnection
            writeFramed(activeConnection, startControlMessage())
            try {
                activeConnection.socket.soTimeout = 1500
                readFramed(activeConnection.input)
            } catch (e: SocketTimeoutException) {
                // The TV may simply not answer the greeting. Continue anyway.
            } finally {
                try {
                    activeConnection.socket.soTimeout = 3000
                } catch (e: Exception) {
                    // Ignore.
                }
            }
            writeFramed(activeConnection, firstSyncMessage())
            writeFramed(activeConnection, controlKeyMessage(keyCode, keyIdentifier))
            NetworkOutcome(success = true, message = "Отправлено на ТВ")
        } catch (e: Exception) {
            NetworkOutcome(success = false, message = failureMessage(e))
        } finally {
            closeQuietly(connection)
        }
    }

    private fun connectTls(): Connection {
        val plainSocket = Socket()
        plainSocket.connect(InetSocketAddress(device.host, device.port), 5000)
        plainSocket.soTimeout = 3000
        val sslContext = SSLContext.getInstance("TLS")
        sslContext.init(
            null,
            arrayOf<TrustManager>(trustAllManager),
            SecureRandom()
        )
        val sslSocket = sslContext.socketFactory.createSocket(
            plainSocket,
            device.host,
            device.port,
            true
        ) as SSLSocket
        sslSocket.soTimeout = 3000
        sslSocket.startHandshake()
        return Connection(sslSocket, sslSocket.outputStream, sslSocket.inputStream)
    }

    private fun writeFramed(connection: Connection, payload: ByteArray) {
        connection.out.write(Proto.framed(payload))
        connection.out.flush()
    }

    private fun readFramed(input: InputStream): ByteArray {
        var length = 0
        var shift = 0
        var readBytes = 0
        while (true) {
            val b = input.read()
            if (b == -1) throw IOException("Connection closed by TV")
            readBytes++
            length = length or ((b and 0x7F) shl shift)
            if ((b and 0x80) == 0) break
            shift += 7
            if (readBytes > 5 || shift > 28) throw IOException("Invalid message length")
        }
        if (length < 0 || length > 65536) throw IOException("Invalid message length")
        val data = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val read = input.read(data, offset, length - offset)
            if (read == -1) throw IOException("Connection closed by TV")
            offset += read
        }
        return data
    }

    private fun closeQuietly(connection: Connection?) {
        try {
            connection?.socket?.close()
        } catch (e: Exception) {
            // Ignore.
        }
    }

    private fun failureMessage(e: Exception): String {
        return when (e) {
            is UnknownHostException, is ConnectException, is SocketTimeoutException ->
                "Телевизор не найден. Проверьте Wi-Fi: телефон и ТВ должны быть в одной сети."
            else ->
                "Не удалось подключиться к ТВ. Поддерживаются Android TV и Google TV в той же Wi-Fi. " +
                    "Проверьте, что на ТВ разрешено сопряжение пульта, и попробуйте ещё раз."
        }
    }

    // ---- Messages -------------------------------------------------------
    // Field numbers follow the Android TV remote pairing/control messages:
    // message_type is field 1, START_PAIRING = 0, PAIRING_CODE = 2, ERROR = 3.

    private fun authStartMessage(): ByteArray {
        val startPairing = Proto.stringField(1, "TПульт") + Proto.varintField(2, 0)
        return Proto.varintField(1, 0) + Proto.bytesField(2, startPairing)
    }

    private fun authPairingCodeMessage(code: String): ByteArray {
        val pairingCode = Proto.bytesField(1, code.toByteArray(Charsets.US_ASCII))
        return Proto.varintField(1, 2) + Proto.bytesField(4, pairingCode)
    }

    private fun startControlMessage(): ByteArray {
        val startControl = Proto.stringField(1, "TПульт") + Proto.varintField(2, 2)
        return Proto.varintField(1, 0) + Proto.bytesField(2, startControl)
    }

    private fun firstSyncMessage(): ByteArray {
        val firstSync = Proto.varintField(1, 2)
        return Proto.varintField(1, 1) + Proto.bytesField(3, firstSync)
    }

    private fun controlKeyMessage(keyCode: Int, keyIdentifier: Int): ByteArray {
        // RemoteKey: 1 = key identifier, 2 = direction (short press),
        // 4 = key code (HOME=1, BACK=2, UP=3, DOWN=4, LEFT=5, RIGHT=6,
        // SELECT=7, VOLUME_UP=8, VOLUME_DOWN=9, VOLUME_MUTE=10, POWER=11).
        val remoteKey = Proto.varintField(1, keyIdentifier) +
            Proto.varintField(2, 0) +
            Proto.varintField(4, keyCode)
        val control = Proto.bytesField(1, remoteKey)
        return Proto.varintField(1, 2) + Proto.bytesField(4, control)
    }
}
