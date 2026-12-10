package com.x4r.nexcode.core.storage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AadMigrationStatusTest {
    @Test fun `empty vault migration is complete`() {
        assertTrue(allAadMigrationsVerified(emptyList()))
    }

    @Test fun `migration is incomplete when any ciphertext is not verified`() {
        assertFalse(allAadMigrationsVerified(listOf(true, false, true)))
    }

    @Test fun `migration is complete only when every ciphertext is verified`() {
        assertTrue(allAadMigrationsVerified(listOf(true, true, true)))
    }
}
