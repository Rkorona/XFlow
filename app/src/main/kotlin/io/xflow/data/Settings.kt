package io.xflow.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.xflow.data.net.GitHubConfig
import io.xflow.data.sync.SyncSettings
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 最近一次同步尝试的结果。
 *
 * 与 [Settings.lastSyncAt] 分开：[lastSyncAt] 只记**成功**时间；[SyncRecord] 失败也记，
 * 这样首页/设置页能回答「上次到底怎么了」，而不是只有一个绿色状态点。
 */
data class SyncRecord(
    val at: String,
    val ok: Boolean,
    val pulled: Int = 0,
    val pushed: Int = 0,
    val message: String? = null,
    val status: Int? = null,
    /** GitHub 限流恢复时间（epoch seconds），仅 403/429 时有值。 */
    val rateLimitReset: Long? = null,
) {
    fun toJson(): String = JSONObject().apply {
        put("at", at)
        put("ok", ok)
        put("pulled", pulled)
        put("pushed", pushed)
        put("message", message)
        put("status", status)
        put("rate_limit_reset", rateLimitReset)
    }.toString()

    companion object {
        fun fromJson(text: String): SyncRecord? = runCatching {
            val o = JSONObject(text)
            SyncRecord(
                at = o.optString("at"),
                ok = o.optBoolean("ok", false),
                pulled = o.optInt("pulled", 0),
                pushed = o.optInt("pushed", 0),
                message = if (o.isNull("message")) null else o.optString("message").ifBlank { null },
                status = if (o.isNull("status")) null else o.optInt("status"),
                rateLimitReset = if (o.isNull("rate_limit_reset")) null else o.optLong("rate_limit_reset"),
            )
        }.getOrNull()
    }
}

/**
 * 同步配置 —— ADR 0002 / D8。
 *
 * 只存 owner/repo/branch，不存整个 URL，避免出现把 PAT 拼进 URL 的写法。
 * PAT 用 Android Keystore 里的 AES-256-GCM 密钥加密后落 SharedPreferences，
 * 明文永不入盘、永不入日志。
 */
class Settings(context: Context) : SyncSettings {

    private val prefs = context.getSharedPreferences("xflow", Context.MODE_PRIVATE)
    private val box = SecretBox()
    private val _appThemeId = MutableStateFlow(normalizeThemeId(prefs.getString(KEY_APP_THEME, null)))
    val appThemeIdFlow: StateFlow<String> = _appThemeId.asStateFlow()

    var appThemeId: String
        get() = _appThemeId.value
        set(value) {
            val normalized = normalizeThemeId(value)
            prefs.edit().putString(KEY_APP_THEME, normalized).apply()
            _appThemeId.value = normalized
        }

    /** 空白/脏值一律回落到默认主题，别把无效 id 一路带到主题解析。 */
    private fun normalizeThemeId(raw: String?): String =
        raw?.trim().orEmpty().ifBlank { DEFAULT_APP_THEME }

    var owner: String
        get() = prefs.getString(KEY_OWNER, "") ?: ""
        set(value) { prefs.edit().putString(KEY_OWNER, value.trim()).apply() }

    var repo: String
        get() = prefs.getString(KEY_REPO, "") ?: ""
        set(value) { prefs.edit().putString(KEY_REPO, value.trim()).apply() }

    var branch: String
        get() = prefs.getString(KEY_BRANCH, "main").orEmpty().ifBlank { "main" }
        set(value) { prefs.edit().putString(KEY_BRANCH, value.trim().ifBlank { "main" }).apply() }

    /**
     * 本机标识。
     *
     * ADR D6 的 LWW 平局靠它决胜，所以"同型号手机"绝不能同 id。
     * 旧版本用的是 `android-${Build.MODEL}`，这里做一次性迁移：
     * 首次读到旧默认值时补一个随机后缀；备份恢复后 device 也随备份走的问题
     * 由备份规则排除 `xflow.xml` 解决（见 AndroidManifest / backup_rules）。
     */
    override var device: String
        get() {
            val stored = prefs.getString(KEY_DEVICE, null)
            if (!stored.isNullOrBlank()) {
                if (!prefs.getBoolean(KEY_DEVICE_MIGRATED, false)) {
                    val legacy = legacyDeviceName()
                    val migrated = if (stored == legacy) "$legacy-${randomSuffix()}" else stored
                    prefs.edit()
                        .putString(KEY_DEVICE, migrated)
                        .putBoolean(KEY_DEVICE_MIGRATED, true)
                        .apply()
                    return migrated
                }
                return stored
            }
            val fresh = "${legacyDeviceName()}-${randomSuffix()}"
            prefs.edit()
                .putString(KEY_DEVICE, fresh)
                .putBoolean(KEY_DEVICE_MIGRATED, true)
                .apply()
            return fresh
        }
        set(value) { prefs.edit().putString(KEY_DEVICE, value.trim()).apply() }

    /** 仓库里 `collections.json` 之外无需额外配置；这里记住上次**成功**同步时间。 */
    override var lastSyncAt: String?
        get() = prefs.getString(KEY_LAST_SYNC, null)
        set(value) { prefs.edit().putString(KEY_LAST_SYNC, value).apply() }

    /** 最近一次同步尝试（成功或失败）。UI 用它显示健康度/失败原因。 */
    override var lastSyncRecord: SyncRecord?
        get() = prefs.getString(KEY_LAST_RECORD, null)?.let(SyncRecord::fromJson)
        set(value) {
            prefs.edit().apply {
                if (value == null) remove(KEY_LAST_RECORD) else putString(KEY_LAST_RECORD, value.toJson())
            }.apply()
        }

    /**
     * 是否有 PAT。判断“密文是否存在”而不做 Keystore 解密：
     * 这个属性在设置页每次重组都会被调用，AES 解密不能放在主线程组合里。
     * 密文解不开（例如恢复备份后 Keystore 密钥丢失）会在实际同步时由 [config] 报错。
     */
    val hasToken: Boolean get() = !prefs.getString(KEY_TOKEN, null).isNullOrBlank()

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

    override fun config(): GitHubConfig? {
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

    private fun legacyDeviceName(): String =
        "android-${android.os.Build.MODEL}".lowercase().replace(Regex("[^a-z0-9.-]+"), "-")

    private fun randomSuffix(): String =
        UUID.randomUUID().toString().replace("-", "").take(6)

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "xflow-github-token"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val KEY_OWNER = "owner"
        const val KEY_REPO = "repo"
        const val KEY_BRANCH = "branch"
        const val KEY_DEVICE = "device"
        const val KEY_DEVICE_MIGRATED = "device_migrated"
        const val KEY_TOKEN = "token"
        const val KEY_LAST_SYNC = "last_sync"
        const val KEY_LAST_RECORD = "last_sync_record"
        const val KEY_APP_THEME = "app_theme"
        const val DEFAULT_APP_THEME = "silicon_teal"
    }
}
