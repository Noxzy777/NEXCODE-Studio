package com.x4r.nexcode.core.ai

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * AI Control Center (1.0.0, spec §5.2/§6.4): classification of the error an
 * already-failed probe produced, redaction/capping of the stored detail, and
 * tolerant persistence of the per-provider last-test status.
 *
 * The classifier only re-reads an error that already happened — no new
 * network call, and no cause is claimed without evidence (unknown → OTHER).
 */
class ProviderTestStatusTest {

    // ---- Classification: HTTP status in the message HttpAiProvider builds ----

    @Test fun `HTTP 401 classifies as invalid key`() {
        val error = IllegalStateException("HTTP 401 do provedor Groq. {\"error\": \"invalid api key\"}")
        assertEquals(ProviderTestFailureCause.INVALID_KEY, classifyProviderError(error))
    }

    @Test fun `HTTP 404 classifies as model or endpoint`() {
        val error = IllegalStateException("HTTP 404 do provedor Groq. {\"error\": \"model not found\"}")
        assertEquals(ProviderTestFailureCause.MODEL_OR_ENDPOINT, classifyProviderError(error))
    }

    @Test fun `HTTP 400 classifies as model or endpoint`() {
        val error = IllegalStateException("HTTP 400 do provedor OpenAI. {\"error\": \"bad request\"}")
        assertEquals(ProviderTestFailureCause.MODEL_OR_ENDPOINT, classifyProviderError(error))
    }

    @Test fun `HTTP 429 classifies as rate limit`() {
        val error = IllegalStateException("HTTP 429 do provedor Groq. {\"error\": \"rate limit exceeded\"}")
        assertEquals(ProviderTestFailureCause.RATE_LIMIT, classifyProviderError(error))
    }

    @Test fun `HTTP 500 stays other`() {
        val error = IllegalStateException("HTTP 500 do provedor Groq. {\"error\": \"internal error\"}")
        assertEquals(ProviderTestFailureCause.OTHER, classifyProviderError(error))
    }

    // ---- Classification: exception types ----

    @Test fun `UnknownHostException classifies as offline DNS`() {
        assertEquals(
            ProviderTestFailureCause.OFFLINE_DNS,
            classifyProviderError(UnknownHostException("Unable to resolve host \"api.openai.com\""))
        )
    }

    @Test fun `SocketTimeoutException classifies as timeout`() {
        assertEquals(
            ProviderTestFailureCause.TIMEOUT,
            classifyProviderError(SocketTimeoutException("connect timed out"))
        )
    }

    @Test fun `provider total-time message classifies as timeout`() {
        val error = IllegalStateException("A resposta do provedor excedeu o tempo máximo de 600 segundos e foi interrompida.")
        assertEquals(ProviderTestFailureCause.TIMEOUT, classifyProviderError(error))
    }

    @Test fun `connection refused stays other with the detail kept`() {
        // Deliberate (spec §5.2): refused is not a DNS failure; the detail
        // carries the "Connection refused" text so the user can tell apart.
        val error = java.net.ConnectException("Connection refused")
        assertEquals(ProviderTestFailureCause.OTHER, classifyProviderError(error))
    }

    @Test fun `unknown error and null classify as other`() {
        assertEquals(ProviderTestFailureCause.OTHER, classifyProviderError(IllegalStateException("boom")))
        assertEquals(ProviderTestFailureCause.OTHER, classifyProviderError(null))
    }

    // ---- Factories: redaction and caps ----

    @Test fun `failure detail redacts a credential echoed in the error`() {
        // NAME=value shape (fake value, no real secret): the redactor must
        // strip it before the detail is persisted or shown.
        val error = IllegalStateException("HTTP 401 do provedor X. api_key=abcdefgh12345678")
        val status = ProviderTestStatus.fromFailure("p1", 123L, error)
        assertFalse(status.ok)
        assertEquals(ProviderTestFailureCause.INVALID_KEY, status.cause)
        assertFalse(status.detail!!.contains("abcdefgh12345678"))
        assertTrue(status.detail.contains("[redacted]"))
    }

    @Test fun `failure detail is capped at 300 chars`() {
        val error = IllegalStateException("HTTP 500 do provedor X. " + "z".repeat(500))
        val status = ProviderTestStatus.fromFailure("p1", 42L, error)
        assertTrue(status.detail!!.length <= ProviderTestStatus.MAX_DETAIL_CHARS)
    }

    @Test fun `success stores latency and a redacted response preview`() {
        val status = ProviderTestStatus.fromSuccess("p1", 250L, "OK")
        assertTrue(status.ok)
        assertEquals(250L, status.latencyMs)
        assertNull(status.cause)
        assertEquals("OK", status.detail)
        assertTrue(status.testedAtMillis > 0L)
    }

    // ---- Persistence: tolerant JSON round-trip ----

    @Test fun `statuses survive a JSON round-trip`() {
        val original = mapOf(
            "p1" to ProviderTestStatus("p1", true, 250L, null, "OK", 1_700_000_000_000L),
            "p2" to ProviderTestStatus("p2", false, 1300L, ProviderTestFailureCause.INVALID_KEY, "HTTP 401", 1_700_000_000_100L)
        )
        val parsed = parseProviderTestStatusesJson(serializeProviderTestStatuses(original))
        assertEquals(original, parsed)
    }

    @Test fun `one corrupted entry is dropped, the rest survive`() {
        val raw = """{"p1":{"ok":true,"latencyMs":10,"cause":null,"detail":"OK","testedAtMillis":1700000000000},"p2":"not-an-object"}"""
        val parsed = parseProviderTestStatusesJson(raw)
        assertEquals(1, parsed.size)
        assertTrue(parsed.containsKey("p1"))
        assertFalse(parsed.containsKey("p2"))
    }

    @Test fun `malformed document yields an empty map`() {
        assertTrue(parseProviderTestStatusesJson("this is not json").isEmpty())
        assertTrue(parseProviderTestStatusesJson(null).isEmpty())
    }

    @Test fun `entry without a timestamp is dropped`() {
        val raw = """{"p1":{"ok":true,"latencyMs":10,"cause":null,"detail":"OK","testedAtMillis":0}}"""
        assertTrue(parseProviderTestStatusesJson(raw).isEmpty())
    }
}
