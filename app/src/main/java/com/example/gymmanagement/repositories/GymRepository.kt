package com.example.gymmanagement.repositories

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteDatabase
import com.example.gymmanagement.database.GymDb
import com.example.gymmanagement.models.*
import java.time.LocalDate

class GymRepository(private val helper: GymDb) {
    internal val db get() = helper.writableDatabase
    internal fun <T> transaction(block: () -> T): T {
        val database = db
        database.beginTransaction()
        return try { block().also { database.setTransactionSuccessful() } } finally { database.endTransaction() }
    }
    internal fun rows(sql: String, vararg args: Any): List<Row> = db.rawQuery(sql, args.map { it.toString() }.toTypedArray()).use { c ->
        buildList {
            while (c.moveToNext()) add(Row(c.columnNames.mapIndexed { i, key ->
                key to when (c.getType(i)) {
                    Cursor.FIELD_TYPE_INTEGER -> c.getLong(i)
                    Cursor.FIELD_TYPE_NULL -> null
                    else -> c.getString(i)
                }
            }.toMap()))
        }
    }
    private fun count(sql: String, vararg args: Any) = rows(sql, *args).first().number("n")
    internal fun values(fields: Map<String, Any?>) = ContentValues().apply {
        fields.forEach { (k, v) -> when (v) {
            null -> putNull(k)
            is Int -> put(k, v)
            is Long -> put(k, v)
            is String -> put(k, v)
            else -> error("Invalid value")
        } }
    }
    internal fun insert(table: String, vararg fields: Pair<String, Any?>) = db.insertOrThrow(table, null, values(fields.toMap()))
    private fun update(table: String, owner: Long, id: Long, fields: Map<String, Any?>) {
        require(db.update(table, values(fields), "owner=? AND id=?", arrayOf("$owner", "$id")) == 1) { "This record no longer exists." }
    }
    private fun log(owner: Long, title: String, detail: String) {
        insert("activity_log", "owner" to owner, "title" to title, "detail" to detail, "at" to System.currentTimeMillis())
    }
    fun activity(owner: Long) = rows("SELECT * FROM activity_log WHERE owner=? ORDER BY id DESC LIMIT 8", owner)
    fun register(name: String, email: String, phone: String, password: String): Long {
        val normalized = Rules.email(email)
        val fullName = Rules.name(name)
        val number = Rules.phone(phone)
        val encoded = Passwords.hash(password)
        return try { transaction {
            val owner = insert("users", "name" to fullName, "email" to normalized, "phone" to number, "password" to encoded)
            listOf(1 to "Monthly", 3 to "Quarterly", 6 to "Half-yearly", 12 to "Annual").forEach { (months, label) ->
                savePlan(owner, 0, label, months, 0, "", true)
            }
            owner
        } } catch (_: SQLiteConstraintException) { throw IllegalArgumentException("An account with this email already exists.") }
    }
    fun login(email: String, password: String): Long {
        val row = rows("SELECT id,password FROM users WHERE email=?", Rules.email(email)).firstOrNull()
        require(row != null && Passwords.verify(password, row["password"])) { "Email or password is incorrect." }
        return row.id
    }
    fun profile(owner: Long) = rows("SELECT id,name,email,phone,gym,address,gym_phone,currency,logo,dark,reminders FROM users WHERE id=?", owner).first()
    fun changePassword(owner: Long, old: String, next: String) {
        val encoded = rows("SELECT password FROM users WHERE id=?", owner).first()["password"]
        require(Passwords.verify(old, encoded)) { "Current password is incorrect." }
        val result = db.update("users", values(mapOf("password" to Passwords.hash(next))), "id=? AND password=?", arrayOf("$owner", encoded))
        require(result == 1) { "Password changed elsewhere. Try again." }
    }
    fun settings(owner: Long, name: String, phone: String, gym: String, address: String, gymPhone: String, currency: String, logo: String, dark: Boolean) = transaction {
        require(currency in listOf("INR", "USD", "EUR", "GBP")) { "Select a currency." }
        if (currency != profile(owner)["currency"]) {
            require(count("SELECT (SELECT COUNT(*) FROM memberships WHERE owner=?)+(SELECT COUNT(*) FROM expenses WHERE owner=?)+(SELECT COUNT(*) FROM trainers WHERE owner=? AND salary IS NOT NULL)+(SELECT COUNT(*) FROM equipment WHERE owner=? AND cost>0)+(SELECT COUNT(*) FROM membership_plans WHERE owner=? AND price>0) AS n", owner, owner, owner, owner, owner) == 0L) {
                "Currency cannot change after money amounts have been recorded."
            }
        }
        val data = mapOf("name" to Rules.name(name), "phone" to Rules.phone(phone), "gym" to Rules.name(gym, "Gym name"),
            "address" to address.trim(), "gym_phone" to if (gymPhone.isBlank()) "" else Rules.phone(gymPhone), "currency" to currency,
            "logo" to logo, "dark" to if (dark) 1 else 0)
        db.update("users", values(data), "id=?", arrayOf("$owner"))
    }
    fun reminderSettings(owner: Long, mask: Int) { db.update("users", values(mapOf("reminders" to (mask and 31))), "id=?", arrayOf("$owner")) }

    fun plans(owner: Long, activeOnly: Boolean = false) = rows("SELECT * FROM membership_plans WHERE owner=? ${if (activeOnly) "AND enabled=1" else ""} ORDER BY id", owner)
    fun savePlan(owner: Long, id: Long, name: String, months: Int, price: Long, description: String, enabled: Boolean): Long {
        require(months in 1..120) { "Enter a duration of 1 to 120 months." }
        require(price in 0..Rules.MAX_MONEY) { "Enter a valid price." }
        val data = mapOf("name" to Rules.name(name, "Plan name"), "months" to months, "price" to price,
            "description" to description.trim(), "enabled" to if (enabled) 1 else 0)
        return try {
            if (id == 0L) db.insertOrThrow("membership_plans", null, values(data + ("owner" to owner)))
            else id.also { update("membership_plans", owner, id, data) }
        } catch (_: SQLiteConstraintException) { throw IllegalArgumentException("A plan with this name already exists.") }
    }
    private fun memberRow(owner: Long, id: Long) = rows("SELECT * FROM members WHERE owner=? AND id=?", owner, id).firstOrNull()
        ?: throw IllegalArgumentException("This member no longer exists.")
    fun member(owner: Long, id: Long) = memberRow(owner, id)
    private val membershipQuery = """SELECT s.*, COALESCE((SELECT SUM(p.amount) FROM payments p
        WHERE p.owner=s.owner AND p.membership_id=s.id),0) AS paid FROM memberships s"""
    fun memberships(owner: Long, id: Long) = rows("$membershipQuery WHERE s.owner=? AND s.member_id=? ORDER BY s.start DESC,s.id DESC", owner, id)
    private fun memberFields(d: MemberDraft, today: LocalDate): Map<String, Any?> {
        val joined = Rules.date(d.joined)
        val birth = Rules.optionalDate(d.birth)
        require(birth.isEmpty() || LocalDate.parse(birth) <= today) { "Birth date cannot be in the future." }
        return mapOf("name" to Rules.name(d.name), "phone" to Rules.phone(d.phone), "email" to Rules.email(d.email, true),
            "gender" to d.gender.trim(), "birth" to birth, "emergency" to if (d.emergency.isBlank()) "" else Rules.phone(d.emergency),
            "address" to d.address.trim(), "joined" to joined.toString(), "photo" to d.photo)
    }
    private fun uniquePhone(owner: Long, phone: String, id: Long) {
        require(count("SELECT COUNT(*) AS n FROM members WHERE owner=? AND phone=? AND id<>?", owner, phone, id) == 0L) { "A member already uses this phone number." }
    }
    fun addMember(owner: Long, draft: MemberDraft, plan: Long, start: LocalDate, end: LocalDate?, fee: Long, paid: Long, method: String, today: LocalDate = LocalDate.now()): Long = transaction {
        val data = memberFields(draft, today)
        require(start >= Rules.date(draft.joined)) { "Membership cannot start before the joining date." }
        require(paid in 0..fee) { "Amount paid cannot exceed the membership fee." }
        uniquePhone(owner, data.getValue("phone").toString(), 0)
        val member = db.insertOrThrow("members", null, values(data + ("owner" to owner)))
        val membership = addMembership(owner, member, plan, start, end, fee)
        log(owner, "Member added", draft.name.trim())
        if (paid > 0) recordPayment(owner, member, membership, paid, method, today)
        member
    }
    fun editMember(owner: Long, id: Long, draft: MemberDraft) = transaction {
        val data = memberFields(draft, LocalDate.now())
        require(memberships(owner, id).all { it["start"] >= data.getValue("joined").toString() }) { "Joining date cannot be after a membership began." }
        uniquePhone(owner, data.getValue("phone").toString(), id)
        update("members", owner, id, data)
    }
    fun archiveMember(owner: Long, id: Long, archive: Boolean) = transaction {
        require(!archive || openVisit(owner, id) == null) { "Check this member out before archiving." }
        update("members", owner, id, mapOf("archived" to if (archive) 1 else 0))
        log(owner, if (archive) "Member archived" else "Member restored", memberRow(owner, id)["name"])
    }
    private fun addMembership(owner: Long, member: Long, plan: Long, start: LocalDate, customEnd: LocalDate?, fee: Long): Long {
        val p = plans(owner, true).firstOrNull { it.id == plan } ?: throw IllegalArgumentException("Choose an active membership plan.")
        val end = customEnd ?: Rules.end(start, p.number("months").toInt())
        require(end >= start && end.year <= 9998) { "Expiry must be on or after the start date and within the supported date range." }
        require(fee in 0..Rules.MAX_MONEY) { "Enter a valid membership fee." }
        require(count("SELECT COUNT(*) AS n FROM memberships WHERE owner=? AND member_id=? AND start<=? AND end>=?", owner, member, end, start) == 0L) { "Membership dates overlap an existing term." }
        return insert("memberships", "owner" to owner, "member_id" to member, "plan_id" to plan, "plan_name" to p["name"],
            "start" to start.toString(), "end" to end.toString(), "fee" to fee)
    }
    fun renew(owner: Long, member: Long, plan: Long, selected: LocalDate, end: LocalDate?, fee: Long, today: LocalDate = LocalDate.now()) = transaction {
        val m = memberRow(owner, member)
        require(!m.flag("archived")) { "Restore this member before renewing." }
        val latest = memberships(owner, member).firstOrNull()?.get("end")?.let(LocalDate::parse)
        val start = Rules.renewalStart(selected, latest, today)
        require(start.toString() >= m["joined"]) { "Membership cannot start before the joining date." }
        addMembership(owner, member, plan, start, end, fee).also { log(owner, "Membership renewed", m["name"]) }
    }
    fun current(history: List<Row>, today: LocalDate = LocalDate.now()): Row? {
        val day = today.toString()
        return history.firstOrNull { it["start"] <= day && it["end"] >= day }
            ?: history.filter { it["start"] > day }.minByOrNull { it["start"] }
            ?: history.firstOrNull()
    }
    fun status(term: Row?, today: LocalDate = LocalDate.now()) = if (term == null) Status.NONE else Rules.status(LocalDate.parse(term["start"]), LocalDate.parse(term["end"]), today)
    fun members(owner: Long, today: LocalDate = LocalDate.now()): List<Row> = rows("""SELECT m.id,m.name,m.phone,m.archived,
        s.id AS term_id,s.plan_name,s.start,s.end, COALESCE(b.pending,0) AS pending,
        EXISTS(SELECT 1 FROM attendance a WHERE a.owner=m.owner AND a.member_id=m.id AND a.out_at IS NULL) AS inside
        FROM members m LEFT JOIN memberships s ON s.id=(SELECT h.id FROM memberships h WHERE h.owner=m.owner AND h.member_id=m.id
            ORDER BY CASE WHEN h.start<=? AND h.end>=? THEN 0 WHEN h.start>? THEN 1 ELSE 2 END,
            CASE WHEN h.start>? THEN h.start END ASC,h.start DESC,h.id DESC LIMIT 1)
        LEFT JOIN (SELECT h.member_id,SUM(h.fee-IFNULL(p.paid,0)) AS pending FROM memberships h LEFT JOIN
            (SELECT membership_id,SUM(amount) AS paid FROM payments WHERE owner=? GROUP BY membership_id) p ON p.membership_id=h.id
            WHERE h.owner=? GROUP BY h.member_id) b ON b.member_id=m.id WHERE m.owner=? ORDER BY m.name COLLATE NOCASE""", today, today, today, today, owner, owner, owner)

    private fun openVisit(owner: Long, id: Long) = rows("SELECT * FROM attendance WHERE owner=? AND member_id=? AND out_at IS NULL", owner, id).firstOrNull()
    fun checkIn(owner: Long, id: Long, day: LocalDate = LocalDate.now(), now: Long = System.currentTimeMillis()) = transaction {
        val member = memberRow(owner, id)
        require(!member.flag("archived") && status(current(memberships(owner, id), day), day) == Status.ACTIVE) { "Only active members can check in." }
        require(openVisit(owner, id) == null) { "This member is already checked in." }
        insert("attendance", "owner" to owner, "member_id" to id, "day" to day.toString(), "in_at" to now)
        log(owner, "Checked in", member["name"])
    }
    fun checkOut(owner: Long, id: Long, now: Long = System.currentTimeMillis()) = transaction {
        val visit = openVisit(owner, id) ?: throw IllegalArgumentException("This member is not checked in.")
        require(now >= visit.number("in_at")) { "The device time is earlier than check-in." }
        update("attendance", owner, visit.id, mapOf("out_at" to now))
        log(owner, "Checked out", memberRow(owner, id)["name"])
    }
    fun attendance(owner: Long, day: LocalDate? = null, member: Long? = null, open: Boolean = false): List<Row> {
        val sql = StringBuilder("SELECT a.*,m.name FROM attendance a JOIN members m ON m.owner=a.owner AND m.id=a.member_id WHERE a.owner=?")
        val args = mutableListOf<Any>(owner)
        day?.let { sql.append(" AND a.day=?"); args.add(it) }
        member?.let { sql.append(" AND a.member_id=?"); args.add(it) }
        if (open) sql.append(" AND a.out_at IS NULL")
        return rows("$sql ORDER BY a.in_at DESC", *args.toTypedArray())
    }
    fun payment(owner: Long, id: Long) = rows("SELECT * FROM payments WHERE owner=? AND id=?", owner, id).first()
    fun payments(owner: Long, from: LocalDate? = null, to: LocalDate? = null, member: Long? = null): List<Row> {
        val sql = StringBuilder("SELECT * FROM payments WHERE owner=?")
        val args = mutableListOf<Any>(owner)
        from?.let { sql.append(" AND day>=?"); args.add(it) }
        to?.let { sql.append(" AND day<=?"); args.add(it) }
        member?.let { sql.append(" AND member_id=?"); args.add(it) }
        return rows("$sql ORDER BY day DESC,id DESC", *args.toTypedArray())
    }
    fun recordPayment(owner: Long, member: Long, membership: Long, amount: Long, method: String, day: LocalDate = LocalDate.now()): Long = transaction {
        require(method in Rules.methods) { "Select a payment method." }
        val m = memberRow(owner, member)
        val s = memberships(owner, member).firstOrNull { it.id == membership } ?: throw IllegalArgumentException("Choose a membership to pay.")
        val balance = Rules.balance(s.number("fee"), s.number("paid"))
        Rules.payment(amount, balance)
        val profile = profile(owner)
        insert("payments", "owner" to owner, "member_id" to member, "membership_id" to membership, "amount" to amount,
            "remaining" to (balance - amount), "method" to method, "day" to day.toString(), "paid_at" to System.currentTimeMillis(),
            "currency" to profile["currency"], "gym_name" to profile["gym"], "member_name" to m["name"],
            "receipt" to ("GD-" + java.util.UUID.randomUUID().toString().take(13).uppercase(java.util.Locale.ROOT))).also { log(owner, "Payment recorded", m["name"]) }
    }
    fun expenses(owner: Long, from: LocalDate, to: LocalDate) = rows("SELECT * FROM expenses WHERE owner=? AND day BETWEEN ? AND ? ORDER BY day DESC,id DESC", owner, from, to)
    fun saveExpense(owner: Long, id: Long, date: LocalDate, amount: Long, category: String, notes: String) {
        require(amount in 1..Rules.MAX_MONEY) { "Enter an expense greater than zero." }
        require(category in Rules.categories) { "Select a category." }
        saveOwned("expenses", owner, id, mapOf("day" to date.toString(), "amount" to amount, "category" to category, "description" to notes.trim()))
    }
    fun deleteExpense(owner: Long, id: Long) { db.delete("expenses", "owner=? AND id=?", arrayOf("$owner", "$id")) }
    private fun saveOwned(table: String, owner: Long, id: Long, fields: Map<String, Any?>): Long =
        if (id == 0L) db.insertOrThrow(table, null, values(fields + ("owner" to owner))) else id.also { update(table, owner, id, fields) }
    fun trainers(owner: Long) = rows("SELECT * FROM trainers WHERE owner=? ORDER BY name COLLATE NOCASE", owner)
    fun saveTrainer(owner: Long, id: Long, name: String, phone: String, email: String, specialty: String, joined: LocalDate, salary: Long?, availability: String) =
        saveOwned("trainers", owner, id, mapOf("name" to Rules.name(name), "phone" to Rules.phone(phone), "email" to Rules.email(email, true),
            "specialty" to specialty.trim(), "joined" to joined.toString(), "salary" to salary, "availability" to availability.trim()))
    fun assigned(owner: Long, trainer: Long) = rows("SELECT m.id,m.name,m.phone,m.archived FROM trainer_assignments t JOIN members m ON m.id=t.member_id AND m.owner=t.owner WHERE t.owner=? AND t.trainer_id=? ORDER BY m.name", owner, trainer)
    fun assignment(owner: Long, trainer: Long, member: Long, assign: Boolean) {
        if (assign) {
            require(!memberRow(owner, member).flag("archived")) { "Choose a member who is not archived." }
            db.insertWithOnConflict("trainer_assignments", null, values(mapOf("owner" to owner, "trainer_id" to trainer, "member_id" to member)), SQLiteDatabase.CONFLICT_IGNORE)
        } else db.delete("trainer_assignments", "owner=? AND trainer_id=? AND member_id=?", arrayOf("$owner", "$trainer", "$member"))
    }
    fun equipment(owner: Long) = rows("SELECT * FROM equipment WHERE owner=? ORDER BY name COLLATE NOCASE", owner)
    fun saveEquipment(owner: Long, id: Long, name: String, category: String, quantity: Int, purchased: String, cost: Long,
        condition: String, last: String, next: String, notes: String): Long = transaction {
        require(quantity in 1..100_000) { "Enter a quantity between 1 and 100,000." }
        val previous = equipment(owner).firstOrNull { it.id == id }
        val lastDate = Rules.optionalDate(last)
        val nextDate = Rules.optionalDate(next)
        require(lastDate.isBlank() || nextDate.isBlank() || nextDate >= lastDate) { "Next maintenance cannot be before the last maintenance date." }
        val equipmentId = saveOwned("equipment", owner, id, mapOf("name" to Rules.name(name), "category" to category.trim(), "quantity" to quantity,
            "purchased" to Rules.optionalDate(purchased), "cost" to cost, "condition" to condition, "last_service" to lastDate, "next_service" to nextDate, "notes" to notes.trim()))
        if (lastDate.isNotEmpty() && previous?.get("last_service") != lastDate) insert("equipment_maintenance", "owner" to owner, "equipment_id" to equipmentId, "day" to lastDate, "state" to "Serviced", "notes" to notes.trim())
        if (condition == "Under maintenance" && previous?.get("condition") != condition) insert("equipment_maintenance", "owner" to owner,
            "equipment_id" to equipmentId, "day" to LocalDate.now().toString(), "state" to condition, "notes" to notes.trim())
        equipmentId
    }
    fun maintenance(owner: Long, id: Long) = rows("SELECT * FROM equipment_maintenance WHERE owner=? AND equipment_id=? ORDER BY day DESC,id DESC", owner, id)
    fun serviceEquipment(owner: Long, id: Long, day: LocalDate, next: String, notes: String) = transaction {
        val nextDate = Rules.optionalDate(next)
        require(nextDate.isBlank() || nextDate >= day.toString()) { "Next maintenance cannot be before the service date." }
        update("equipment", owner, id, mapOf("last_service" to day.toString(), "next_service" to nextDate, "condition" to "Good"))
        insert("equipment_maintenance", "owner" to owner, "equipment_id" to id, "day" to day.toString(), "state" to "Serviced", "notes" to notes.trim())
    }
    fun report(owner: Long, from: LocalDate, to: LocalDate, today: LocalDate = LocalDate.now()): Report {
        require(from <= to) { "The end date must be on or after the start date." }
        val roster = members(owner, today)
        val visible = roster.filterNot { it.flag("archived") }
        val breakdown = visible.filter { status(it.takeIf { r -> r.number("term_id") > 0 }, today) == Status.ACTIVE }.groupingBy { it["plan_name"] }.eachCount()
        val dayCount = count("SELECT COUNT(DISTINCT member_id) AS n FROM attendance WHERE owner=? AND day=?", owner, today)
        val visits = count("SELECT COUNT(*) AS n FROM attendance WHERE owner=? AND day BETWEEN ? AND ?", owner, from, to)
        val revenue = count("SELECT COALESCE(SUM(amount),0) AS n FROM payments WHERE owner=? AND day BETWEEN ? AND ?", owner, from, to)
        val outgoings = count("SELECT COALESCE(SUM(amount),0) AS n FROM expenses WHERE owner=? AND day BETWEEN ? AND ?", owner, from, to)
        return Report(visible.size, visible.count { status(it.takeIf { r -> r.number("term_id") > 0 }, today) == Status.ACTIVE },
            visible.count { status(it.takeIf { r -> r.number("term_id") > 0 }, today) == Status.EXPIRED },
            visible.count { status(it.takeIf { r -> r.number("term_id") > 0 }, today) == Status.UPCOMING },
            dayCount, visits, revenue, outgoings, roster.sumOf { it.number("pending") }, breakdown)
    }
}

data class Report(val total: Int, val active: Int, val expired: Int, val upcoming: Int, val today: Long, val visits: Long,
    val revenue: Long, val expenses: Long, val pending: Long, val breakdown: Map<String, Int>)
