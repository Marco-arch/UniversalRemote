package br.com.universalremote.storage

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import br.com.universalremote.core.Credential
import br.com.universalremote.core.CredentialStore
import org.json.JSONObject
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class KeystoreCredentials(context: Context) : CredentialStore {
    private val prefs = context.getSharedPreferences("paired_devices", Context.MODE_PRIVATE)
    private val alias = "firetv.pairing.aes.v1"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    private fun id(deviceId: String) = MessageDigest.getInstance("SHA-256").digest(deviceId.toByteArray()).joinToString("") { "%02x".format(it) }
    override fun read(deviceId: String): Credential? {
        val encoded = prefs.getString(id(deviceId), null) ?: return null
        return try {
            val parts = encoded.split(':')
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)))
            cipher.updateAAD(deviceId.toByteArray())
            val json = JSONObject(String(cipher.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), Charsets.UTF_8))
            Credential(json.getString("token"), json.getString("fingerprint"))
        } catch (_: Exception) { forget(deviceId); null }
    }
    override fun save(deviceId: String, credential: Credential) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        cipher.updateAAD(deviceId.toByteArray())
        val json = JSONObject().put("token", credential.token).put("fingerprint", credential.fingerprint).toString()
        val encrypted = cipher.doFinal(json.toByteArray())
        check(prefs.edit().putString(id(deviceId), Base64.encodeToString(cipher.iv, Base64.NO_WRAP) + ":" + Base64.encodeToString(encrypted, Base64.NO_WRAP)).commit())
    }
    override fun forget(deviceId: String) { check(prefs.edit().remove(id(deviceId)).commit()) }
    override fun clear() { check(prefs.edit().clear().commit()) }
}
