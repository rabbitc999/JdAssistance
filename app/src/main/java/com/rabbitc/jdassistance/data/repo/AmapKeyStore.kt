package com.rabbitc.jdassistance.data.repo

import android.content.Context
import com.rabbitc.jdassistance.ai.provider.KeyVault
import java.io.File

/**
 * 高德 API Key：复用 AI Key 的 Keystore 加密，密文落 `filesDir/settings/amap_key.txt`。
 *
 * 明文不写日志、不进备份。读取失败（文件损坏 / Keystore 不可用）返回空串，
 * 调用方据此降级到手填，不让坏 Key 阻断核心流程。
 */
class AmapKeyStore(context: Context) {
    private val vault = KeyVault(context)
    private val file = File(context.applicationContext.filesDir, "settings/amap_key.txt")

    fun read(): String = runCatching {
        if (!file.exists()) "" else vault.decrypt(file.readText(Charsets.UTF_8)).trim()
    }.getOrDefault("")

    fun save(key: String) {
        file.parentFile?.mkdirs()
        file.writeText(vault.encrypt(key.trim()), Charsets.UTF_8)
    }

    fun clear() {
        if (file.exists()) file.delete()
    }

    fun configured(): Boolean = read().isNotBlank()
}
