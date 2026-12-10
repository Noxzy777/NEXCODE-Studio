package com.x4r.nexcode.core.tools

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * One test per rule family of [SecretRedactor] (0.9.9, L-10): the vendor
 * prefix rules guard the real provider keys, and until now no test covered
 * any of them — a regex regression would have shipped silently.
 *
 * All fixtures are synthetic (no real credentials). Gitleaks flags
 * secret-shaped fixtures as findings; these are false positives by design.
 */
class SecretRedactorPrefixesTest {

    @Test fun `redacts legacy OpenAI sk- keys`() {
        val key = "sk-abcdefghij1234567890abcdefghij1234567890abcd"
        val redacted = SecretRedactor.redact("my key is $key please help")
        assertFalse(redacted.contains(key))
        assertTrue(redacted.contains("[redacted]"))
    }

    @Test fun `redacts hyphenated OpenAI project keys`() {
        val key = "sk-proj-abcDEF1234567890xyz"
        val redacted = SecretRedactor.redact("key=$key")
        assertFalse(redacted.contains(key))
        assertTrue(redacted.contains("[redacted]"))
    }

    @Test fun `redacts Anthropic sk-ant- keys`() {
        val key = "sk-ant-api03-abcdefghijklmnopqrstuvwxyz0123456789ABCD"
        val redacted = SecretRedactor.redact("key=$key")
        assertFalse(redacted.contains(key))
        assertTrue(redacted.contains("[redacted]"))
    }

    @Test fun `redacts Groq gsk_ keys`() {
        val key = "gsk_abcdefghijklmnop1234567890"
        val redacted = SecretRedactor.redact("key=$key")
        assertFalse(redacted.contains(key))
        assertTrue(redacted.contains("[redacted]"))
    }

    @Test fun `redacts JWT tokens`() {
        val token = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0In0.SflKxwRJSMeKKF2QT4fwpMeJf36POk6yJV_adQssw5c"
        val redacted = SecretRedactor.redact("token: $token")
        assertFalse(redacted.contains(token))
        assertTrue(redacted.contains("[redacted]"))
    }

    @Test fun `redacts Bearer tokens`() {
        val redacted = SecretRedactor.redact("Authorization: Bearer abcdef1234567890")
        assertFalse(redacted.contains("abcdef1234567890"))
        assertFalse(redacted.contains("Bearer abcdef"))
        assertTrue(redacted.contains("[redacted]"))
    }

    @Test fun `redacts PEM private key blocks`() {
        val pem = "-----BEGIN RSA PRIVATE KEY-----\nMIIEowIBAAKCAQEA7fake\n-----END RSA PRIVATE KEY-----"
        val redacted = SecretRedactor.redact("key file:\n$pem")
        assertFalse(redacted.contains("MIIEowIBAAKCAQEA7fake"))
        assertFalse(redacted.contains("BEGIN RSA PRIVATE KEY"))
        assertTrue(redacted.contains("[redacted]"))
    }

    @Test fun `redacts userinfo credentials in URLs but keeps the host`() {
        val redacted = SecretRedactor.redact("see https://user:s3cretpass@example.com/v1 for details")
        assertFalse(redacted.contains("s3cretpass"))
        assertFalse(redacted.contains("user:"))
        assertTrue(redacted.contains("https://[redacted]@example.com/v1"))
    }

    @Test fun `does not swallow a bare SHA-1 hex string`() {
        val sha = "aabbccddeeff00112233445566778899aabbccdd"
        assertTrue(SecretRedactor.redact("commit $sha").contains(sha))
    }

    @Test fun `does not swallow a plain base64 blob`() {
        val blob = "TWFuIGlzIGRpc3Rpbmd1aXNoZWQgZnJvbSB0aGUgYmVhc3Rz"
        assertTrue(SecretRedactor.redact("data: $blob").contains(blob))
    }

    @Test fun `does not swallow a short gsk_ fragment`() {
        assertTrue(SecretRedactor.redact("prefix gsk_short here").contains("gsk_short"))
    }

    @Test fun `does not swallow a bare sk- prefix or Bearer without token`() {
        assertTrue(SecretRedactor.redact("the sk- prefix alone").contains("sk-"))
        assertTrue(SecretRedactor.redact("Authorization: Bearer").contains("Bearer"))
    }

    @Test fun `does not swallow a non-private PEM certificate block`() {
        val cert = "-----BEGIN CERTIFICATE-----\nMIIBfake\n-----END CERTIFICATE-----"
        assertTrue(SecretRedactor.redact(cert).contains("MIIBfake"))
    }

    @Test fun `does not swallow a JWT-shaped fragment without dots`() {
        val fragment = "eyJhbGciOiJIUzI1NiJ9"
        assertTrue(SecretRedactor.redact("header $fragment").contains(fragment))
    }
}
