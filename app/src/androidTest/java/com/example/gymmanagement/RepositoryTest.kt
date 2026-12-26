package com.example.gymmanagement

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.gymmanagement.database.GymDb
import com.example.gymmanagement.models.MemberDraft
import com.example.gymmanagement.models.Status
import com.example.gymmanagement.repositories.Backups
import com.example.gymmanagement.repositories.GymRepository
import java.time.LocalDate
import java.util.UUID
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RepositoryTest {
    private val context: Context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val names = mutableListOf<String>()
    private val helpers = mutableListOf<GymDb>()
    private lateinit var dbName: String
    private lateinit var helper: GymDb
    private lateinit var repo: GymRepository
    private var owner = 0L
    private val day = LocalDate.of(2026, 11, 22)
    private val email = "owner@example.com"
    private val pass = "test-password-884"
    private fun database(name: String = "test-${UUID.randomUUID()}.db") = GymDb(context, name).also { helpers.add(it); names.add(name) }
    @Before fun setup() { helper = database(); dbName = helper.databaseName!!; repo = GymRepository(helper); owner = repo.register("Gym Owner", email, "9876543210", pass) }
    @After fun cleanup() { helpers.forEach { it.close() }; names.distinct().forEach { context.deleteDatabase(it) } }
    private fun draft(phone: String = "9876543211", start: LocalDate = day) = MemberDraft("Test Member", phone, "", "", "", "", "", "$start", "")
    private fun add(phone: String = "9876543211", start: LocalDate = day, end: LocalDate? = null, paid: Long = 0L): Long =
        repo.addMember(owner, draft(phone, start), repo.plans(owner).first().id, start, end, 100_000, paid, "Cash", day)

    @Test fun accountLoginPasswordAndOwnerIsolation() {
        assertEquals(owner, repo.login(email.uppercase(), pass))
        assertThrows(IllegalArgumentException::class.java) { repo.login(email, "wrong") }
        assertThrows(IllegalArgumentException::class.java) { repo.register("Duplicate", email, "9876543210", pass) }
        repo.changePassword(owner, pass, "new-password-776")
        assertEquals(owner, repo.login(email, "new-password-776"))
        val id = add()
        val other = repo.register("Other Owner", "other@example.com", "9876543210", pass)
        assertTrue(repo.members(other).isEmpty())
        assertThrows(IllegalArgumentException::class.java) { repo.member(other, id) }
        assertThrows(IllegalArgumentException::class.java) { add("98765 43211") }
        repo.editMember(owner, id, draft().copy(name = "Edited Member"))
        helper.close()
        val reopened = GymRepository(database(dbName))
        assertEquals("Edited Member", reopened.member(owner, id)["name"])
        reopened.archiveMember(owner, id, true)
        assertTrue(reopened.member(owner, id).flag("archived"))
        reopened.archiveMember(owner, id, false)
        assertFalse(reopened.member(owner, id).flag("archived"))
    }
    @Test fun renewsWithoutOverwritingAndUsesCurrentTerm() {
        val id = add(end = day.plusDays(7))
        val plan = repo.plans(owner)[1].id
        repo.renew(owner, id, plan, day, null, 200_000, day)
        val terms = repo.memberships(owner, id)
        assertEquals(2, terms.size)
        assertEquals(day.plusDays(8).toString(), terms.first()["start"])
        assertEquals("Monthly", repo.current(terms, day)?.get("plan_name"))
        assertEquals("Quarterly", repo.members(owner, day.plusDays(8)).single()["plan_name"])
        assertEquals(Status.ACTIVE, repo.status(repo.current(terms, day), day))
    }
    @Test fun attendanceProtectsOpenVisitsAndCountsUniqueAttendees() {
        val active = add(); val expired = add("9876543212", day.minusDays(45), day.minusDays(2))
        val upcoming = add("9876543213", day.plusDays(1))
        assertThrows(IllegalArgumentException::class.java) { repo.checkIn(owner, expired, day, 1000) }
        assertThrows(IllegalArgumentException::class.java) { repo.checkIn(owner, upcoming, day, 1000) }
        assertThrows(IllegalArgumentException::class.java) { repo.checkOut(owner, active, 1000) }
        repo.checkIn(owner, active, day, 1000)
        assertThrows(IllegalArgumentException::class.java) { repo.checkIn(owner, active, day, 2000) }
        assertThrows(SQLiteConstraintException::class.java) {
            helper.writableDatabase.insertOrThrow("attendance", null, ContentValues().apply {
                put("owner", owner); put("member_id", active); put("day", day.toString()); put("in_at", 2000L)
            })
        }
        assertThrows(IllegalArgumentException::class.java) { repo.checkOut(owner, active, 999) }
        repo.checkOut(owner, active, 2000)
        repo.checkIn(owner, active, day, 3000)
        repo.checkOut(owner, active, 4000)
        assertEquals(2, repo.attendance(owner, day).size)
        val report = repo.report(owner, day, day, day)
        assertEquals(1L, report.today)
        assertEquals(2L, report.visits)
    }
    @Test fun paymentsReceiptsExpensesAndProfitAreConsistent() {
        val id = add(paid = 20_000)
        val term = repo.memberships(owner, id).single()
        val receipt = repo.recordPayment(owner, id, term.id, 30_000, "UPI", day)
        assertTrue(repo.payment(owner, receipt)["receipt"].startsWith("GD-"))
        assertEquals(50_000L, repo.payment(owner, receipt).number("remaining"))
        assertThrows(IllegalArgumentException::class.java) { repo.recordPayment(owner, id, term.id, 50_001, "Cash", day) }
        repo.recordPayment(owner, id, term.id, 50_000, "Cash", day)
        repo.saveExpense(owner, 0, day, 25_000, "Rent", "Hall")
        val exp = repo.expenses(owner, day, day).single()
        repo.saveExpense(owner, exp.id, day, 22_000, "Rent", "Hall")
        val report = repo.report(owner, day, day, day)
        assertEquals(100_000L, report.revenue)
        assertEquals(0L, report.pending)
        assertEquals(78_000L, report.revenue - report.expenses)
        repo.deleteExpense(owner, exp.id)
        assertTrue(repo.expenses(owner, day, day).isEmpty())
    }
    @Test fun restoresRelationshipsAndRefusesOverwriteOrMalformedData() {
        val id = add(paid = 20_000)
        repo.checkIn(owner, id, day, 1000)
        val archive = Backups(repo).create(owner)
        val dest = GymRepository(database())
        dest.register("Unrelated", "another@example.com", "9876543210", pass)
        val restored = dest.register("Gym Owner", email, "9876543210", pass)
        assertThrows(IllegalArgumentException::class.java) { Backups(dest).restore(restored, "not-json".toByteArray()) }
        assertTrue(dest.members(restored).isEmpty())
        Backups(dest).restore(restored, archive)
        assertEquals("Test Member", dest.members(restored, day).single()["name"])
        assertEquals(repo.payments(owner).single()["receipt"], dest.payments(restored).single()["receipt"])
        assertEquals(1, dest.attendance(restored, open = true).size)
        assertThrows(IllegalArgumentException::class.java) { Backups(dest).restore(restored, archive) }
        assertEquals(1, dest.members(restored).size)
    }
    @Test fun additiveUpgradePreservesExistingAccountAndMember() {
        val id = add(paid = 20_000)
        val sql = helper.writableDatabase
        sql.execSQL("DROP INDEX activity_recent")
        sql.execSQL("DROP INDEX maintenance_due")
        sql.version = 2
        // Rebuild the fixture as v2 on SQLite implementations that predate DROP COLUMN.
        sql.execSQL("DROP INDEX receipt_number")
        sql.execSQL("ALTER TABLE payments RENAME TO payments_v3")
        sql.execSQL("CREATE TABLE payments AS SELECT id,owner,member_id,membership_id,amount,remaining,method,day,paid_at,currency,gym_name,member_name FROM payments_v3")
        sql.execSQL("DROP TABLE payments_v3")
        sql.version = 1
        helper.close()
        val reopened = GymRepository(database(dbName))
        assertEquals(owner, reopened.login(email, pass))
        assertEquals("Test Member", reopened.member(owner, id)["name"])
        assertTrue(reopened.payments(owner).single()["receipt"].startsWith("GD-"))
    }
}
