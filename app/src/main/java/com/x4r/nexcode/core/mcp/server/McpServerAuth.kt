// NEXCODE Studio 1.0.0 — embedded MCP server: authentication.
//
// Loopback server auth (architecture §6.4): one opaque bearer token, 256
// bits from SecureRandom, generated per server start, stored ONLY in the
// Keystore vault ([com.x4r.nexcode.core.providers.ProviderKeyVault]) and in
// memory while the server runs. No OAuth server is embedded (disproportionate
// for a single-user loopback server), no TLS (loopback; a self-signed cert
// would add risk, not benefit), never a token in a URL.
// Comparison is constant-time (MessageDigest.isEqual). Revocation is
// immediate: the token is deleted from the vault and forgotten in memory.

package com.x4r.nexcode.core.mcp.server

import com.x4r.nexcode.core.providers.ProviderKeyVault
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

class McpServerAuth(private val vault: ProviderKeyVault) {

    /** The live token, in memory only while the server runs. Null when stopped/revoked. */
    @Volatile
    var currentToken: String? = null
        private set

    /**
     * Generates a fresh 256-bit token, stores it in the vault and activates
     * it. Call once per server start. Any previous token is replaced.
     */
    fun generateToken(): String {
        val bytes = ByteArray(TOKEN_BYTES)
        SecureRandom().nextBytes(bytes)
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        vault.put(TOKEN_KEY_REF, token)
        currentToken = token
        return token
    }

    /**
     * Loads the vault token into memory without rotating it (used when the
     * server restarts in the same session). Returns null when no token exists.
     */
    fun loadToken(): String? {
        val token = vault.get(TOKEN_KEY_REF)
        currentToken = token
        return token
    }

    /** Constant-time bearer check. Null/blank presentations always fail. */
    fun isValid(presented: String?): Boolean {
        val expected = currentToken ?: return false
        if (presented.isNullOrBlank()) return false
        val expectedBytes = expected.toByteArray(Charsets.UTF_8)
        val presentedBytes = presented.toByteArray(Charsets.UTF_8)
        return MessageDigest.isEqual(expectedBytes, presentedBytes)
    }

    /** Immediate revocation: vault + memory. A new token must be generated to restart. */
    fun revoke() {
        currentToken = null
        vault.delete(TOKEN_KEY_REF)
    }

    companion object {
        /** Vault keyRef for the embedded server token (matches the vault's keyRef regex). */
        const val TOKEN_KEY_REF = "mcp.server.token"
        const val TOKEN_BYTES = 32 // 256 bits
    }
}
