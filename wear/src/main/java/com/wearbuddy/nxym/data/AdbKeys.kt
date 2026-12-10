package com.wearbuddy.nxym.data

import android.content.Context
import java.io.File
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.PKCS8EncodedKeySpec
import java.security.spec.X509EncodedKeySpec

/**
 * ADB 认证密钥。首次连接时 adbd 会弹「允许 USB 调试」，
 * 用户点允许后这把密钥会被记住，后续安装不再打扰。
 *
 * 私钥只存在应用私有目录，卸载即失效。
 */
internal object AdbKeys {
    private const val PRIVATE = "adbkey.pk8"
    private const val PUBLIC = "adbkey.pub"

    fun loadOrCreate(context: Context): KeyPair {
        val directory = File(context.filesDir, "adb")
        val privateFile = File(directory, PRIVATE)
        val publicFile = File(directory, PUBLIC)
        if (privateFile.isFile && publicFile.isFile) {
            runCatching {
                val factory = KeyFactory.getInstance("RSA")
                val privateKey = factory.generatePrivate(PKCS8EncodedKeySpec(privateFile.readBytes()))
                val publicKey = factory.generatePublic(X509EncodedKeySpec(publicFile.readBytes()))
                return KeyPair(publicKey, privateKey)
            }.onFailure {
                // 文件损坏时重新生成，旧密钥在设备侧自然失效。
                privateFile.delete()
                publicFile.delete()
            }
        }
        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        directory.mkdirs()
        privateFile.writeBytes(pair.private.encoded)
        publicFile.writeBytes(pair.public.encoded)
        return pair
    }
}
