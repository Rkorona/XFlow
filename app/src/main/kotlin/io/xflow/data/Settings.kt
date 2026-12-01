package io.xflow.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.xflow.data.net.GitHubConfig
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 同步配置 —— ADR 0002 / D8。
 *
 * 只存 owner/repo/branch，不存整个 URL，避免出现把 PAT 拼进 URL 的写法。
 * PAT 用 Android Keystore 里的 AES-256-GCM 密钥加密后落 SharedPreferences，
 * 明文永不入盘、永不入日志。
 */
class Settings(context: Context) {

    private val prefs = context.getSharedPreferences("xflow", Context.MODE_PRIVATE)
    private val box = SecretBox()

    var owner: String
        get() = prefs.getString(KEY_OWNER, "") ?: ""
        set(value) { prefs.edit().putString(KEY_OWNER, value.trim()).apply() }

    var repo: String
        get() = prefs.getString(KEY_REPO, "") ?: ""
        set(value) { prefs.edit().putString(KEY_REPO, value.trim()).apply() }

    var branch: String
        get() = prefs.getString(KEY_BRANCH, "main").orEmpty().ifBlank { "main" }
        set(value) { prefs.edit().putString(KEY_BRANCH, value.trim().ifBlank { "main" }).apply() }

    var device: String
        get() = prefs.getString(KEY_DEVICE, null)
            ?: "android-${android.os.Build.MODEL}".lowercase().replace(Regex("[^a-z0-9.-]+"), "-")
                .also { prefs.edit().putString(KEY_DEVICE, it).apply() }
        set(value) { prefs.edit().putString(KEY_DEVICE, value.trim()).apply() }

    /** 仓库里 `collections.json` 之外无需额外配置；这里记住上次同步时间用于展示。 */
    var lastSyncAt: String?
        get() = prefs.getString(KEY_LAST_SYNC, null)
        set(value) { prefs.edit().putString(KEY_LAST_SYNC, value).apply() }

    /** 是否有 PAT。读失败（例如恢复备份后 Keystore 密钥丢失）返回 false。 */
    val hasToken: Boolean get() = !token.isNullOrBlank()

    var token: String?
        get() = prefs.getString(KEY_TOKEN, null)?.let { blob ->
            runCatching { box.decrypt(blob) }.getOrNull()
        }
        set(value) {
            prefs.edit().apply {
                if (value.isNullOrBlank()) {
                    remove(KEY_TOKEN)
                } else {
                    putString(KEY_TOKEN, box.encrypt(value.trim()))
                }
            }.apply()
        }

    fun config(): GitHubConfig? {
        val t = token
        if (owner.isBlank() || repo.isBlank() || t.isNullOrBlank()) return null
        return GitHubConfig(owner = owner, repo = repo, branch = branch, token = t)
    }

    val isConfigured: Boolean get() = config() != null

    private class SecretBox {
        private fun key(): SecretKey {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
            generator.init(
                KeyGenParameterSpec.Builder(
                    ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build(),
            )
            return generator.generateKey()
        }

        fun encrypt(plain: String): String {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key())
            val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            return Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + "." +
                Base64.encodeToString(ct, Base64.NO_WRAP)
        }

        fun decrypt(blob: String): String {
            val (ivPart, ctPart) = blob.split('.', limit = 2).let {
                require(it.size == 2) { "malformed secret" }
                it[0] to it[1]
            }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key(),
                GCMParameterSpec(128, Base64.decode(ivPart, Base64.NO_WRAP)),
            )
            return String(cipher.doFinal(Base64.decode(ctPart, Base64.NO_WRAP)), Charsets.UTF_8)
        }
    }

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "xflow-github-token"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_OWNER = "owner"
        const val KEY_REPO = "repo"
        const val KEY_BRANCH = "branch"
        const val KEY_DEVICE = "device"
        const val KEY_TOKEN = "token"
        const val KEY_LAST_SYNC = "last_sync"
    }
}
