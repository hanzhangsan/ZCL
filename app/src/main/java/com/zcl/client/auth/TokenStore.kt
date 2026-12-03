package com.zcl.client.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class StoredProfile(
    val name: String,
    val uuid: String,
    val accessToken: String,
    val refreshToken: String,
    val expiresAt: Long,
)

/**
 * Encrypted payload storage. The AES-256-GCM key never leaves AndroidKeyStore;
 * SharedPreferences only contains base64(iv || ciphertext) for each logical
 * key. The legacy single-profile slot is kept for migration.
 */
internal class AccountStorageException(message: String, cause: Exception? = null) :
    IllegalStateException(message, cause)

internal class TokenStore(context: Context) : AccountPayloads {
    private val prefs = context.getSharedPreferences("zcl.auth", Context.MODE_PRIVATE)

    fun save(profile: StoredProfile) {
        val json = JSONObject()
            .put("name", profile.name)
            .put("uuid", profile.uuid)
            .put("accessToken", profile.accessToken)
            .put("refreshToken", profile.refreshToken)
            .put("expiresAt", profile.expiresAt)
            .toString()
        saveJson(KEY_BLOB, json)
    }

    override fun load(): StoredProfile? {
        val json = loadJson(KEY_BLOB) ?: return null
        return try {
            val parsed = JSONObject(json)
            StoredProfile(
                name = parsed.optString("name"),
                uuid = parsed.optString("uuid"),
                accessToken = parsed.optString("accessToken"),
                refreshToken = parsed.optString("refreshToken"),
                expiresAt = parsed.optLong("expiresAt"),
            )
        } catch (error: org.json.JSONException) {
            throw AccountStorageException("旧版账户数据格式无效", error)
        }
    }

    override fun saveJson(key: String, json: String) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val ciphertext = cipher.doFinal(json.toByteArray(Charsets.UTF_8))
        val blob = ByteArray(cipher.iv.size + ciphertext.size)
        System.arraycopy(cipher.iv, 0, blob, 0, cipher.iv.size)
        System.arraycopy(ciphertext, 0, blob, cipher.iv.size, ciphertext.size)
        check(prefs.edit().putString(key, Base64.encodeToString(blob, Base64.NO_WRAP)).commit()) { "无法保存账户" }
    }

    override fun loadJson(key: String): String? {
        val encoded = prefs.getString(key, null) ?: return null
        return try {
            val blob = Base64.decode(encoded, Base64.NO_WRAP)
            if (blob.size <= IV_BYTES + 16) throw AccountStorageException("账户密文损坏")
            val iv = blob.copyOfRange(0, IV_BYTES)
            val ciphertext = blob.copyOfRange(IV_BYTES, blob.size)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(128, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        } catch (error: AccountStorageException) {
            throw error
        } catch (error: AEADBadTagException) {
            throw AccountStorageException("账户密文无法通过完整性校验", error)
        } catch (error: IllegalArgumentException) {
            throw AccountStorageException("账户密文格式无效", error)
        } catch (error: Exception) {
            throw AccountStorageException("账户加密存储当前不可用，请稍后重试", error)
        }
    }

    override fun removeJson(key: String) {
        check(prefs.edit().remove(key).commit()) { "无法更新账户存储" }
    }

    fun clear() {
        removeJson(KEY_BLOB)
    }

    private fun key(create: Boolean = true): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        if (!create) throw AccountStorageException("账户加密密钥当前不可用")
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

    private companion object {
        const val ANDROID_KEYSTORE = "AndroidKeyStore"
        const val ALIAS = "zcl.token.v1"
        const val KEY_BLOB = "profile"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_BYTES = 12
    }
}
