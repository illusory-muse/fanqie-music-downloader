package io.github.becomeillusory.fanqiemusic.data

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import io.github.becomeillusory.fanqiemusic.core.SameNamePolicy
import io.github.becomeillusory.fanqiemusic.core.SaveTargetKind
import io.github.becomeillusory.fanqiemusic.core.SmbConfig
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * 设置持久化。SMB 密码用 Android Keystore 里的 AES-GCM 密钥加密后存，
 * 明文不落盘、不打日志。
 */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var smb: SmbConfig
        get() = SmbConfig(
            host = prefs.getString("smb_host", "") ?: "",
            port = prefs.getInt("smb_port", 445),
            share = prefs.getString("smb_share", "") ?: "",
            username = prefs.getString("smb_user", "") ?: "",
            password = decrypt(prefs.getString("smb_pass_enc", null)),
            domain = prefs.getString("smb_domain", "") ?: "",
            dirPath = prefs.getString("smb_dir", "") ?: "",
        )
        set(value) {
            prefs.edit()
                .putString("smb_host", value.host)
                .putInt("smb_port", value.port)
                .putString("smb_share", value.share)
                .putString("smb_user", value.username)
                .putString("smb_pass_enc", encrypt(value.password))
                .putString("smb_domain", value.domain)
                .putString("smb_dir", value.dirPath)
                .apply()
        }

    var targetKind: SaveTargetKind
        get() = runCatching {
            SaveTargetKind.valueOf(prefs.getString("target_kind", "SMB") ?: "SMB")
        }.getOrDefault(SaveTargetKind.SMB)
        set(value) = prefs.edit().putString("target_kind", value.name).apply()

    /** 本地文件夹（SAF）授权的 tree URI 与显示名。 */
    var localTreeUri: String?
        get() = prefs.getString("local_tree_uri", null)
        set(value) = prefs.edit().putString("local_tree_uri", value).apply()

    var localTreeName: String
        get() = prefs.getString("local_tree_name", "") ?: ""
        set(value) = prefs.edit().putString("local_tree_name", value).apply()

    var sameNamePolicy: SameNamePolicy
        get() = runCatching {
            SameNamePolicy.valueOf(prefs.getString("same_name", "SKIP") ?: "SKIP")
        }.getOrDefault(SameNamePolicy.SKIP)
        set(value) = prefs.edit().putString("same_name", value.name).apply()

    /** 是否完成过首次连接向导。 */
    var setupDone: Boolean
        get() = prefs.getBoolean("setup_done", false)
        set(value) = prefs.edit().putBoolean("setup_done", value).apply()

    // ---- Keystore AES-GCM ----

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private fun encrypt(plain: String): String? {
        if (plain.isEmpty()) return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, secretKey())
            val iv = cipher.iv
            val cipherText = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            Base64.encodeToString(iv + cipherText, Base64.NO_WRAP)
        } catch (_: Exception) {
            null
        }
    }

    private fun decrypt(stored: String?): String {
        if (stored.isNullOrBlank()) return ""
        return try {
            val bytes = Base64.decode(stored, Base64.NO_WRAP)
            val iv = bytes.copyOfRange(0, 12)
            val cipherText = bytes.copyOfRange(12, bytes.size)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherText), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    companion object {
        private const val KEY_ALIAS = "fanqie_smb_password"
    }
}
