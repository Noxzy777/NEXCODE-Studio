package com.x4r.nexcode.core.tools

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SecretRedactorTest {
    @Test fun `redacts short credential values by credential variable name`() {
        val source = "API_KEY=short-api-value\nACCESS_TOKEN: abc123-token\n"
        val redacted = SecretRedactor.redact(source)
        assertFalse(redacted.contains("short-api-value"))
        assertFalse(redacted.contains("abc123-token"))
        assertTrue(redacted.contains("API_KEY"))
        assertTrue(redacted.contains("[redacted]"))
    }

    @Test fun `redacts quoted credential values containing spaces`() {
        val source = "DB_PASSWORD=\"space password\"\nACCESS_TOKEN: 'token with spaces'\n"
        val redacted = SecretRedactor.redact(source)
        assertFalse(redacted.contains("space password"))
        assertFalse(redacted.contains("token with spaces"))
        assertTrue(redacted.contains("DB_PASSWORD=\"[redacted]\""))
        assertTrue(redacted.contains("ACCESS_TOKEN: '[redacted]'"))
    }

    @Test fun `redacts credential values in json objects`() {
        val source = "{\"API_KEY\":\"json-api-secret\", \"access_token\": \"token with spaces\"}"
        val redacted = SecretRedactor.redact(source)
        assertFalse(redacted.contains("json-api-secret"))
        assertFalse(redacted.contains("token with spaces"))
        assertTrue(redacted.contains("\"API_KEY\":\"[redacted]\""))
        assertTrue(redacted.contains("\"access_token\": \"[redacted]\""))
    }

    @Test fun `preserves ordinary non credential assignments`() {
        val source = "display_name=MainScreen\nversion=0.7.0\n"
        assertTrue(SecretRedactor.redact(source).contains("display_name=MainScreen"))
        assertTrue(SecretRedactor.redact(source).contains("version=0.7.0"))
    }
}
