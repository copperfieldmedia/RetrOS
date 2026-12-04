package org.retros.console.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Credentials never enter DataStore, exported themes, logs, or backups. */
fun interface CredentialReader { fun read(name: String): String }
interface PrivateValueStore: CredentialReader {
    fun write(name: String,value: String)
    fun clear(prefix: String)
}
class CredentialVault(context: Context): PrivateValueStore {
    private val prefs=context.getSharedPreferences("private_credentials",Context.MODE_PRIVATE)
    private val alias="retros_accounts_v1"
    @Synchronized private fun key(): SecretKey {
        val ks=KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return (ks.getKey(alias,null) as? SecretKey) ?: KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(alias,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        }.generateKey()
    }
    override fun read(name: String): String {
        val encoded=prefs.getString(name,null) ?: return ""
        return runCatching { val bytes=Base64.decode(encoded,Base64.NO_WRAP); val cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(0,12))); String(cipher.doFinal(bytes.copyOfRange(12,bytes.size)),Charsets.UTF_8) }.getOrDefault("")
    }
    override fun write(name: String,value: String) {
        if (value.isBlank()) { prefs.edit().remove(name).commit(); return }
        val cipher=Cipher.getInstance("AES/GCM/NoPadding"); cipher.init(Cipher.ENCRYPT_MODE,key())
        check(prefs.edit().putString(name,Base64.encodeToString(cipher.iv+cipher.doFinal(value.toByteArray(Charsets.UTF_8)),Base64.NO_WRAP)).commit()) { "Could not save credentials." }
    }
    override fun clear(prefix: String) { prefs.edit().apply { prefs.all.keys.filter { it.startsWith(prefix+".") }.forEach { remove(it) } }.commit() }
    fun configured(prefix: String) = prefs.all.keys.any { it.startsWith(prefix+".") }
}
