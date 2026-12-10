package com.x4r.nexcode.core.storage

import android.content.Context
import android.content.SharedPreferences
import android.util.Base64
import android.util.Log
import com.x4r.nexcode.core.providers.ProviderKeyVault
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Android Keystore (AES-256-GCM) vault for provider API keys.
 *
 * - One Keystore key (alias [KEY_ALIAS]); per-provider ciphertexts are stored
 *   in private SharedPreferences as Base64(iv + ciphertext).
 * - The raw key value is never written to disk, never logged, and never leaves
 *   this class except as a return value to the provider call site.
 * - Deleting a provider removes its ciphertext; forgetting a workspace does
 *   not touch the vault (keys are per-provider, not per-project).
 * - Authentication: the key does NOT require user authentication
 *   ([KeyGenParameterSpec.setUserAuthenticationRequired] is deliberately NOT
 *   set — provider calls happen in background/coroutines and would break).
 *   A future "modo paranoico" could offer an opt-in key with
 *   setUserAuthenticationRequired(true) + setUserAuthenticationParameters for
 *   read operations only, at the cost of prompting on every provider call.
 *   (0.9.9, M-05 — documented decision, not an oversight.)
 * - StrongBox: requested when the device offers it, with graceful fallback
 *   to the TEE when unavailable (0.9.9, M-05).
 * - Wipe limitation (0.9.9, L-13): deleting the master key / ciphertexts is
 *   a logical wipe — flash storage cannot guarantee physical erasure of the
 *   old bytes. The key material is gone from the Keystore, so the remaining
 *   ciphertext bytes are undecryptable.
 */
class KeystoreProviderKeyVault : ProviderKeyVault {

    private val prefs: SharedPreferences

    constructor(context: Context) : this(
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    )

    /**
     * Test seam (1.0.0, F-02/R-7): the migration marker logic is exercised
     * on the JVM with a fake [SharedPreferences]; the Android Keystore is
     * never touched by those tests. Production always uses the primary
     * constructor above.
     */
    internal constructor(prefs: SharedPreferences) {
        this.prefs = prefs
    }

    override fun put(keyRef: String, apiKey: String) {
        require(isValidKeyRef(keyRef)) { "Referência de chave inválida." }
        require(apiKey.isNotBlank()) { "A chave de API não pode ficar vazia." }
        val key = getOrCreateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(keyRef.toByteArray(Charsets.UTF_8))
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        iv.copyInto(combined)
        ciphertext.copyInto(combined, iv.size)
        check(prefs.edit().putString(ENTRY_PREFIX + keyRef, Base64.encodeToString(combined, Base64.NO_WRAP)).commit()) {
            "Não foi possível salvar a chave de API com segurança."
        }
    }

    override fun get(keyRef: String): String? =
        getInternal(keyRef, allowLegacyFallback = legacyFallbackAllowed())

    /**
     * R-7 (1.0.0): the deprecated no-AAD read fallback is attempted only
     * while the eager migration has NOT completed. On a device whose sweep
     * already verified every ciphertext as AAD-bound, the fallback is
     * effectively gone — the security benefit of removal without the risk of
     * orphaning keys of anyone who upgrades straight from 0.9.3.x. The
     * fallback itself is NOT removed in 1.0.0: the migration depends on it
     * to read 0.9.3 ciphertexts, and the marker is only trustworthy because
     * [migrateLegacyCiphertexts] re-derives it from verification on every
     * startup (F-02). Removal stays deferred to 1.1.0+ pending validation
     * on a device with real legacy data.
     */
    internal fun legacyFallbackAllowed(): Boolean = !hasCompletedAadMigration()

    private fun getInternal(keyRef: String, allowLegacyFallback: Boolean): String? {
        if (!isValidKeyRef(keyRef)) return null
        val encoded = prefs.getString(ENTRY_PREFIX + keyRef, null) ?: return null
        val combined = runCatching { Base64.decode(encoded, Base64.NO_WRAP) }.getOrNull() ?: return null
        if (combined.size <= GCM_IV_BYTES) return null
        val iv = combined.copyOfRange(0, GCM_IV_BYTES)
        val ciphertext = combined.copyOfRange(GCM_IV_BYTES, combined.size)
        val key = runCatching { getOrCreateKey() }.getOrNull() ?: return null
        val authenticated = runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(keyRef.toByteArray(Charsets.UTF_8))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull()
        if (authenticated != null) return authenticated

        // Migrate ciphertext written by 0.9.3 (which did not bind the provider
        // reference as GCM AAD) without making existing saved API keys unusable.
        // DEPRECATED fallback, kept in 0.9.9 on purpose and runtime-gated in
        // 1.0.0 (R-7, see [legacyFallbackAllowed]): removing it now would
        // orphan keys saved by 0.9.3 that were never read since. The eager
        // migration ([migrateLegacyCiphertexts]) re-ciphers them with AAD at
        // startup; removal of this fallback is documented for a later version
        // (1.1.0+), after which any remaining legacy ciphertext is invalidated
        // and the user is asked to retype the key.
        if (!allowLegacyFallback) return null
        val legacy = runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ciphertext), Charsets.UTF_8)
        }.getOrNull() ?: return null
        if (legacy.isNotBlank()) runCatching { put(keyRef, legacy) }
        return legacy
    }

    override fun delete(keyRef: String) {
        if (isValidKeyRef(keyRef)) prefs.edit().remove(ENTRY_PREFIX + keyRef).commit()
    }

    override fun has(keyRef: String): Boolean = isValidKeyRef(keyRef) && prefs.contains(ENTRY_PREFIX + keyRef)

    override fun listKeyRefs(): Set<String> =
        prefs.all.keys
            .filter { it.startsWith(ENTRY_PREFIX) }
            .map { it.removePrefix(ENTRY_PREFIX) }
            .filter(::isValidKeyRef)
            .toSet()

    override fun pruneOrphanedKeys(knownKeyRefs: Set<String>): Set<String> {
        val orphaned = findOrphanedKeyRefs(listKeyRefs(), knownKeyRefs)
        if (orphaned.isEmpty()) return emptySet()
        val editor = prefs.edit()
        orphaned.forEach { editor.remove(ENTRY_PREFIX + it) }
        editor.commit()
        return orphaned
    }

    /**
     * Eager AAD migration (0.9.9, M-05; hardened 1.0.0, F-02): every stored
     * ciphertext is read once through [getInternal] with the legacy fallback
     * unconditionally allowed — the sweep's job is to migrate, so a stale
     * marker must never block reading a legacy entry — which re-ciphers
     * legacy (no-AAD) entries with AAD. The sweep runs at every startup
     * (cheap: one read per stored key) and the [AAD_MIGRATION_DONE_KEY]
     * marker records that it completed, so a future version can tell whether
     * any 0.9.3 ciphertext was ever migrated before the deprecated no-AAD
     * fallback in [get] is removed. [get] also keeps migrating lazily on
     * first use regardless.
     *
     * F-02: the marker is NEVER preserved across an aborted sweep. If the
     * initial clear cannot be persisted, the sweep still runs and the marker
     * is re-derived from the actual per-entry verification below — returning
     * early would leave a stale `true` behind while a legacy entry may be
     * present (e.g. downgrade to 0.9.3 → save key → upgrade). Likewise, a
     * final write that fails while claiming completion drops the marker key
     * entirely (absent reads as "not migrated"). The only case the marker
     * can still lie is a device whose SharedPreferences refuses every write,
     * in which case nothing can be persisted at all and the failure is logged.
     */
    override fun migrateLegacyCiphertexts() {
        // Clear a previous success marker first: a process interruption during
        // this sweep must not leave stale "complete" state behind.
        if (!setMigrationMarker(false)) {
            Log.w(TAG, "AAD migration: could not clear the migration marker; the sweep continues and the marker is re-derived from verification.")
        }
        val verified = listKeyRefs().map { keyRef ->
            val plaintext = runCatching { getInternal(keyRef, allowLegacyFallback = true) }.getOrNull()
            plaintext != null && isAadCiphertextAuthenticated(keyRef)
        }
        // A failed/corrupt entry must never make the sweep look complete.
        // Keep the legacy no-AAD read fallback enabled until a later version
        // can safely handle every remaining entry.
        val complete = allAadMigrationsVerified(verified)
        if (!setMigrationMarker(complete)) {
            Log.w(TAG, "AAD migration: could not persist the migration marker (complete=$complete); the marker state is unknown and the legacy fallback stays enabled.")
            if (complete) clearMigrationMarker()
        }
    }

    /**
     * Persists the migration marker; false when the write could not be
     * persisted. The boolean value is the only thing ever written — no
     * keyRef, ciphertext or key material ever reaches this path.
     */
    private fun setMigrationMarker(value: Boolean): Boolean =
        runCatching { prefs.edit().putBoolean(AAD_MIGRATION_DONE_KEY, value).commit() }.getOrDefault(false)

    /** Best-effort removal of the marker key (absent reads as "not migrated"). */
    private fun clearMigrationMarker(): Boolean =
        runCatching { prefs.edit().remove(AAD_MIGRATION_DONE_KEY).commit() }.getOrDefault(false)

    private fun isAadCiphertextAuthenticated(keyRef: String): Boolean {
        if (!isValidKeyRef(keyRef)) return false
        val encoded = prefs.getString(ENTRY_PREFIX + keyRef, null) ?: return false
        val combined = runCatching { Base64.decode(encoded, Base64.NO_WRAP) }.getOrNull() ?: return false
        if (combined.size <= GCM_IV_BYTES) return false
        val key = runCatching { getOrCreateKey() }.getOrNull() ?: return false
        val iv = combined.copyOfRange(0, GCM_IV_BYTES)
        val ciphertext = combined.copyOfRange(GCM_IV_BYTES, combined.size)
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            cipher.updateAAD(keyRef.toByteArray(Charsets.UTF_8))
            cipher.doFinal(ciphertext)
            true
        }.getOrDefault(false)
    }

    /** True once an eager AAD migration sweep has completed at least once. */
    fun hasCompletedAadMigration(): Boolean = prefs.getBoolean(AAD_MIGRATION_DONE_KEY, false)

    override fun deleteMasterKey() {
        runCatching {
            val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            if (store.containsAlias(KEY_ALIAS)) store.deleteEntry(KEY_ALIAS)
        }
    }

    private fun isValidKeyRef(keyRef: String): Boolean = keyRef.matches(Regex("^[A-Za-z0-9._-]{1,128}$"))

    @Synchronized
    private fun getOrCreateKey(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = runCatching { store.getKey(KEY_ALIAS, null) as? SecretKey }.getOrNull()
        if (existing != null) return existing
        // StrongBox first (dedicated secure hardware when the device offers
        // it); fall back gracefully to the TEE when unavailable — a device
        // without StrongBox must still be able to store keys (0.9.9, M-05).
        // Re-check for an existing key before the fallback: a failed StrongBox
        // attempt must not leave us trying to create a duplicate alias.
        return runCatching { createKey(strongBox = true) }.getOrElse {
            runCatching { store.getKey(KEY_ALIAS, null) as? SecretKey }.getOrNull()
                ?: createKey(strongBox = false)
        }
    }

    private fun createKey(strongBox: Boolean): SecretKey {
        val generator = KeyGenerator.getInstance("AES", "AndroidKeyStore")
        val specBuilder = android.security.keystore.KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            android.security.keystore.KeyProperties.PURPOSE_ENCRYPT or
                android.security.keystore.KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(android.security.keystore.KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(android.security.keystore.KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
        // setIsStrongBoxBacked needs API 28 (lint NewApi, minSdk 26): on
        // API 26-27 skip it — the key is created in the TEE instead. The
        // StrongBox-first attempt in getOrCreateKey() would otherwise throw
        // NoSuchMethodError at key creation on those devices.
        if (strongBox && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
            specBuilder.setIsStrongBoxBacked(true)
        }
        generator.init(specBuilder.build())
        return generator.generateKey()
    }

    companion object {
        private const val TAG = "NexcodeKeyVault"
        const val KEY_ALIAS = "nexcode-provider-keys"
        const val PREFS_NAME = "nexcode_provider_keys"
        const val ENTRY_PREFIX = "key:"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_BYTES = 12
        const val GCM_TAG_BITS = 128
        /** Set once an eager AAD migration sweep has completed (0.9.9, M-05). */
        const val AAD_MIGRATION_DONE_KEY = "aad_migrated"
    }
}

/**
 * Pure orphan computation for the vault sweep (0.9.9, H-01): every stored
 * keyRef that no provider config references anymore. Unit-testable without
 * the Android Keystore.
 */
fun findOrphanedKeyRefs(storedKeyRefs: Set<String>, knownKeyRefs: Set<String>): Set<String> =
    storedKeyRefs - knownKeyRefs

/** Pure migration-status aggregation, testable without Android Keystore hardware. */
internal fun allAadMigrationsVerified(results: Iterable<Boolean>): Boolean = results.all { it }
