package com.example.gymmanagement

import com.example.gymmanagement.models.*
import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class RulesTest {
    private val start = LocalDate.of(2026, 11, 1)
    private val end = LocalDate.of(2026, 11, 30)

    @Test fun membershipBoundariesAreInclusive() {
        assertEquals(Status.UPCOMING, Rules.status(start, end, start.minusDays(1)))
        assertEquals(Status.ACTIVE, Rules.status(start, end, start))
        assertEquals(Status.ACTIVE, Rules.status(start, end, end))
        assertEquals(Status.EXPIRED, Rules.status(start, end, end.plusDays(1)))
    }
    @Test fun renewalAppendsToExistingTermsOtherwiseUsesSelection() {
        assertEquals(end.plusDays(1), Rules.renewalStart(start, end, end))
        assertEquals(end.plusDays(4), Rules.renewalStart(end.plusDays(4), end, end.plusDays(1)))
        assertEquals(end, Rules.end(start, 1))
    }
    @Test fun integerPaymentsDoNotLosePrecision() {
        assertEquals(3000L, Rules.amount("10.05") + Rules.amount("19.95"))
        assertEquals(2000L, Rules.balance(Rules.amount("50"), Rules.amount("30")))
        Rules.payment(2000L, 2000L)
        assertThrows(IllegalArgumentException::class.java) { Rules.payment(2001L, 2000L) }
        assertThrows(IllegalArgumentException::class.java) { Rules.payment(0, 2000) }
        assertThrows(IllegalArgumentException::class.java) { Rules.amount("-1") }
        assertThrows(IllegalArgumentException::class.java) { Rules.amount("12.001") }
    }
    @Test fun validatesDatesAndContact() {
        assertEquals("919876543210", Rules.phone("+91 98765-43210"))
        assertEquals("owner@example.com", Rules.email(" Owner@Example.com "))
        assertThrows(IllegalArgumentException::class.java) { Rules.phone("12") }
        assertThrows(IllegalArgumentException::class.java) { Rules.date("2026-02-29") }
    }
    @Test fun passwordHashUsesIndependentSaltsAndChecksCredentials() {
        val password = "example-pass-678"
        val hash = Passwords.hash(password)
        assertNotEquals(hash, Passwords.hash(password))
        assertFalse(hash.contains(password))
        assertTrue(Passwords.verify(password, hash))
        assertFalse(Passwords.verify("wrong password", hash))
        assertFalse(Passwords.verify(password, "not-a-hash"))
    }
}
