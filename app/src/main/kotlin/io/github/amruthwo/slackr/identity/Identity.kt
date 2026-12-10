// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.slackr.identity

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import androidx.core.content.edit
import io.github.amruthwo.slackr.core.NodeKeys
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * This install's node identity. The Ed25519 seed is stored encrypted with an AES key that
 * lives in the Android Keystore and never leaves it. If the wrapped seed can't be opened (Keystore reset),
 * a new identity is made: peers just see a new node.
 */
object Identity {
    private const val KEY_ALIAS = "node-identity-wrap"
    private const val PREFS = "identity"
    lateinit var keys: NodeKeys
        private set
    val nodeId: String get() = keys.nodeId

    /** The key pair for private messages, derived from the identity seed (so it never needs storing on its own). */
    val dmKeys: io.github.amruthwo.slackr.core.crypto.Nacl.KeyPair by lazy {
        val seed = keys.exportSeed()
        try { io.github.amruthwo.slackr.core.DmBox.keyPairFromSeed(seed) } finally { seed.fill(0) }
    }

    fun init(context: Context) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val stored = sp.getString("seed", null)
        val opened = stored?.let { runCatching { NodeKeys.fromSeed(unwrap(it)) }.onFailure { e ->
            Log.w("Identity", "Couldn't open the stored identity; making a new one", e)
        }.getOrNull() }
        keys = opened ?: NodeKeys.generate().also { fresh ->
            val seed = fresh.exportSeed()
            sp.edit { putString("seed", wrap(seed)) }
            seed.fill(0)
        }
    }

    private fun wrapKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(
                KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .build()
            )
            generateKey()
        }
    }

    private fun wrap(seed: ByteArray): String {
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, wrapKey()) }
        val sealed = c.doFinal(seed)
        return Base64.encodeToString(c.iv + sealed, Base64.NO_WRAP)
    }

    private fun unwrap(text: String): ByteArray {
        val all = Base64.decode(text, Base64.NO_WRAP)
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, wrapKey(), GCMParameterSpec(128, all, 0, 12))
        return c.doFinal(all, 12, all.size - 12)
    }
}
