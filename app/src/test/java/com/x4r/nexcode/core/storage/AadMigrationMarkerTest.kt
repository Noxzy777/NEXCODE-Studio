package com.x4r.nexcode.core.storage

import android.content.SharedPreferences
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 1.0.0, F-02 / R-7: the AAD migration marker must never claim a complete
 * migration while a legacy (or unreadable) entry is still present, and the
 * deprecated no-AAD fallback must be gated on that marker.
 *
 * The vault is exercised through its internal [SharedPreferences]
 * constructor, so no Android Keystore is involved: on the JVM every
 * ciphertext read fails (no Keystore provider), which is exactly the
 * "entry cannot be verified as AAD-bound" case the marker must report.
 */
class AadMigrationMarkerTest {

    /** Minimal fake: a backing map plus an editor whose commit() can be made to fail. */
    private class FakePrefs(initial: Map<String, Any?> = emptyMap()) : SharedPreferences {
        val store: MutableMap<String, Any?> = initial.toMutableMap()

        /** Number of upcoming commit()/apply() calls that fail (without applying). */
        var failNextCommits: Int = 0

        override fun getAll(): MutableMap<String, *> = store.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? =
            (store[key] as? String) ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? =
            (store[key] as? MutableSet<String>) ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = (store[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (store[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (store[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean =
            (store[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = store.containsKey(key)
        override fun edit(): SharedPreferences.Editor = FakeEditor()
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener?,
        ) = Unit

        private inner class FakeEditor : SharedPreferences.Editor {
            private val pending: MutableMap<String, Any?> = mutableMapOf()
            private val removals: MutableSet<String> = mutableSetOf()
            private var clearAll = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor =
                apply { pending[key!!] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor =
                apply { pending[key!!] = values }
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor =
                apply { pending[key!!] = value }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor =
                apply { pending[key!!] = value }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor =
                apply { pending[key!!] = value }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor =
                apply { pending[key!!] = value }
            override fun remove(key: String?): SharedPreferences.Editor =
                apply { removals += key!! }
            override fun clear(): SharedPreferences.Editor = apply { clearAll = true }
            override fun commit(): Boolean {
                if (failNextCommits > 0) {
                    failNextCommits--
                    return false
                }
                if (clearAll) store.clear()
                removals.forEach { store.remove(it) }
                store.putAll(pending)
                return true
            }
            override fun apply() {
                commit()
            }
        }
    }

    private fun vaultWith(vararg entries: Pair<String, Any?>): Pair<FakePrefs, KeystoreProviderKeyVault> {
        val prefs = FakePrefs(entries.toMap())
        return prefs to KeystoreProviderKeyVault(prefs)
    }

    @Test fun `empty vault migration completes and gates the fallback`() {
        val (_, vault) = vaultWith()
        assertFalse(vault.hasCompletedAadMigration())
        assertTrue(vault.legacyFallbackAllowed())

        vault.migrateLegacyCiphertexts()

        assertTrue("empty vault must migrate cleanly", vault.hasCompletedAadMigration())
        assertFalse("fallback must be off once migration completed", vault.legacyFallbackAllowed())
    }

    @Test fun `unreadable entry keeps marker false and fallback allowed`() {
        val (_, vault) = vaultWith("key:groq" to "not-a-real-ciphertext")
        vault.migrateLegacyCiphertexts()

        assertFalse("an entry that cannot be verified AAD-bound must not look migrated", vault.hasCompletedAadMigration())
        assertTrue(vault.legacyFallbackAllowed())
    }

    @Test fun `failing initial commit does not preserve a stale true marker`() {
        // F-02: pre-existing `true` + a legacy entry + the first commit fails.
        // The old code returned early here and left `true` behind.
        val (prefs, vault) = vaultWith(
            "aad_migrated" to true,
            "key:groq" to "not-a-real-ciphertext",
        )
        prefs.failNextCommits = 1
        vault.migrateLegacyCiphertexts()

        assertFalse("marker must be re-derived false, never a stale true", vault.hasCompletedAadMigration())
        assertTrue(vault.legacyFallbackAllowed())
    }

    @Test fun `marker is re-derived when a legacy entry appears after a completed migration`() {
        val (prefs, vault) = vaultWith()
        vault.migrateLegacyCiphertexts()
        assertTrue(vault.hasCompletedAadMigration())

        // Downgrade to 0.9.3, save a key, upgrade again: a legacy entry shows up.
        prefs.store["key:openai"] = "legacy-ciphertext-bytes"
        vault.migrateLegacyCiphertexts()

        assertFalse(vault.hasCompletedAadMigration())
        assertTrue(vault.legacyFallbackAllowed())
    }

    @Test fun `failed completion write drops the marker instead of leaving true`() {
        // F-02: the sweep says "complete" but the write cannot be persisted.
        // The marker must end up absent (== false), not a stale `true`.
        val (prefs, vault) = vaultWith("aad_migrated" to true)
        prefs.failNextCommits = 2 // initial clear fails, final `true` write fails
        vault.migrateLegacyCiphertexts()

        assertFalse(vault.hasCompletedAadMigration())
        assertFalse("marker key must be dropped, not left true", prefs.store.containsKey("aad_migrated"))
    }

    @Test fun `fallback is allowed while migration never completed`() {
        val (_, vault) = vaultWith()
        assertTrue(vault.legacyFallbackAllowed())
    }
}
