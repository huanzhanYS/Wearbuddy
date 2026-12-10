package com.wearbuddy.nxym.data

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPair
import java.security.Signature
import java.security.interfaces.RSAPublicKey

/**
 * 内置 ADB 客户端，用于在 HarmonyOS 手表上自连本机 adbd 安装 APK。
 *
 * 思路与 WearOS 工具箱一致：开发者选项打开「无线调试」后 adbd 监听 5555，
 * 这里直接连 127.0.0.1:5555 完成认证，再用 `pm install` 装包，不需要电脑。
 *
 * 只实现安装所需的一条路径：CNXN / AUTH / OPEN / WRTE / CLSE，
 * 不声明 shell_v2，输出按原始字节流读取，避免解析 shell 协议头。
 */
/** 连不上目标地址（端口没监听 / 包被丢弃）：可以换下一个候选地址再试。 */
internal class AdbConnectFailed(val host: String, val port: Int, cause: Throwable) :
    IOException("连不上 $host:$port", cause)

internal class AdbSession(
    private val host: String,
    private val port: Int,
    private val key: KeyPair
) : Closeable {
    private var socket: Socket? = null
    private var input: DataInputStream? = null
    private var output: DataOutputStream? = null
    private var maxPayload = AdbProtocol.MAX_PAYLOAD
    private var nextLocalId = 1

    private companion object {
        /** 建立 TCP 的时间上限；连不上就别让安装干等。 */
        const val CONNECT_TIMEOUT_MS = 5_000
    }

    fun connect(authTimeoutMs: Int = 90_000) {
        val connection = Socket().apply {
            tcpNoDelay = true
            soTimeout = authTimeoutMs
        }
        try {
            // 端口没开时会立刻 ConnectException；有的 ROM 直接把包丢掉，
            // 于是 5 秒后是 SocketTimeoutException——两种都算"这个地址连不上"，
            // 交给调用方换下一个候选地址继续试。
            connection.connect(InetSocketAddress(host, port), CONNECT_TIMEOUT_MS)
        } catch (e: java.net.ConnectException) {
            runCatching { connection.close() }
            throw AdbConnectFailed(host, port, e)
        } catch (e: SocketTimeoutException) {
            runCatching { connection.close() }
            throw AdbConnectFailed(host, port, e)
        }
        socket = connection
        input = DataInputStream(BufferedInputStream(connection.getInputStream()))
        output = DataOutputStream(BufferedOutputStream(connection.getOutputStream()))

        send(AdbProtocol.A_CNXN, AdbProtocol.VERSION, AdbProtocol.MAX_PAYLOAD, "host::\u0000".toByteArray())
        var signed = false
        var publicKeySent = 0
        while (true) {
            val message = readMessage() ?: throw IOException("连接被设备关闭")
            when (message.command) {
                AdbProtocol.A_CNXN -> {
                    maxPayload = message.arg1.coerceIn(1024, 256 * 1024)
                    return
                }
                AdbProtocol.A_AUTH -> if (message.arg0 == AdbProtocol.AUTH_TOKEN) {
                    if (!signed) {
                        signed = true
                        send(AdbProtocol.A_AUTH, AdbProtocol.AUTH_SIGNATURE, 0, sign(message.payload))
                    } else {
                        // 签名不被认可：把公钥交给设备，手表会弹「允许 USB 调试」。
                        if (publicKeySent >= 2) throw IOException("ADB 授权被拒绝，请在开发者选项里撤销授权后重试")
                        publicKeySent++
                        send(AdbProtocol.A_AUTH, AdbProtocol.AUTH_RSAPUBLICKEY, 0, publicKeyPayload())
                    }
                }
                AdbProtocol.A_STLS -> throw IOException("设备要求 TLS 调试，当前通道不支持")
            }
        }
    }

    /** 把本地文件推到设备：`cat > 目标路径`，shell 自己写盘，省掉 sync 协议。 */
    fun push(file: File, remote: String): Boolean {
        val (local, remoteId) = open("shell:cat > $remote")
        var failure: String? = null
        try {
            file.inputStream().use { stream ->
                // 单次 WRTE 不超过对端接收窗口；64KB 在 2MB 更新包上是 30 多次往返。
                val buffer = ByteArray(minOf(maxPayload, 64 * 1024))
                while (true) {
                    val read = stream.read(buffer)
                    if (read < 0) break
                    send(AdbProtocol.A_WRTE, local, remoteId, buffer.copyOf(read))
                    awaitOkay(local) { failure = it }
                }
            }
        } finally {
            send(AdbProtocol.A_CLSE, local, remoteId)
        }
        // 等对端收尾；超时不算失败，cat 已经把数据刷下去。
        runCatching { waitClose(local, 3_000) }
        return failure == null
    }

    /** 执行一条 shell 命令，返回合并输出（命令里自行 `2>&1`）。 */
    fun shell(command: String, timeoutMs: Int = 180_000): String {
        socket?.soTimeout = timeoutMs
        val (local, remoteId) = open("shell:$command")
        val text = StringBuilder()
        while (true) {
            val message = readMessage() ?: break
            when {
                message.command == AdbProtocol.A_WRTE && message.arg1 == local -> {
                    text.append(String(message.payload, Charsets.UTF_8))
                    send(AdbProtocol.A_OKAY, local, message.arg0)
                }
                message.command == AdbProtocol.A_CLSE && message.arg1 == local -> break
            }
        }
        return text.toString()
    }

    override fun close() {
        runCatching { socket?.close() }
        socket = null
        input = null
        output = null
    }

    // ---------- 协议细节 ----------

    private fun open(service: String): Pair<Int, Int> {
        val local = nextLocalId++
        send(AdbProtocol.A_OPEN, local, 0, (service + "\u0000").toByteArray())
        while (true) {
            val message = readMessage() ?: throw IOException("连接被设备关闭")
            if (message.command == AdbProtocol.A_OKAY && message.arg1 == local) {
                return local to message.arg0
            }
            if (message.command == AdbProtocol.A_CLSE && message.arg1 == local) {
                throw IOException("设备拒绝了该命令")
            }
        }
    }

    private fun awaitOkay(local: Int, onError: (String) -> Unit) {
        while (true) {
            val message = readMessage() ?: throw IOException("写入过程中连接断开")
            when {
                message.command == AdbProtocol.A_OKAY && message.arg1 == local -> return
                message.command == AdbProtocol.A_CLSE && message.arg1 == local ->
                    throw IOException("写入被设备中断")
                message.command == AdbProtocol.A_WRTE && message.arg1 == local -> {
                    onError(String(message.payload, Charsets.UTF_8).trim())
                    send(AdbProtocol.A_OKAY, local, message.arg0)
                }
            }
        }
    }

    private fun waitClose(local: Int, timeoutMs: Int) {
        val connection = socket ?: return
        val previous = connection.soTimeout
        connection.soTimeout = timeoutMs
        try {
            while (true) {
                val message = readMessage() ?: return
                if (message.command == AdbProtocol.A_CLSE && message.arg1 == local) return
                if (message.command == AdbProtocol.A_WRTE && message.arg1 == local) {
                    send(AdbProtocol.A_OKAY, local, message.arg0)
                }
            }
        } catch (_: SocketTimeoutException) {
            // 正常：流已经写完，adbd 不一定回 CLSE。
        } finally {
            connection.soTimeout = previous
        }
    }

    private fun send(command: Int, arg0: Int, arg1: Int, payload: ByteArray = ByteArray(0)) {
        val stream = output ?: throw IOException("尚未连接")
        stream.write(AdbProtocol.header(command, arg0, arg1, payload.size, AdbProtocol.checksum(payload)))
        if (payload.isNotEmpty()) stream.write(payload)
        stream.flush()
    }

    private fun readMessage(): AdbProtocol.Message? {
        val stream = input ?: return null
        val header = ByteArray(24)
        try {
            stream.readFully(header)
        } catch (_: java.io.EOFException) {
            return null
        }
        val buffer = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
        val command = buffer.int
        val arg0 = buffer.int
        val arg1 = buffer.int
        val length = buffer.int
        buffer.int
        val magic = buffer.int
        if (magic != command.inv() || length < 0 || length > 1024 * 1024) {
            throw IOException("ADB 报文校验失败")
        }
        val payload = ByteArray(length)
        if (length > 0) stream.readFully(payload)
        return AdbProtocol.Message(command, arg0, arg1, payload)
    }

    private fun sign(token: ByteArray): ByteArray =
        Signature.getInstance("SHA1withRSA").run {
            initSign(key.private)
            update(token)
            sign()
        }

    private fun publicKeyPayload(): ByteArray =
        AdbProtocol.encodePublicKey(key.public as RSAPublicKey) +
            " wearbuddy@watch\u0000".toByteArray()
}
