package com.example.gymmanagement.repositories

import com.example.gymmanagement.models.Rules
import org.json.JSONArray
import org.json.JSONObject

class Backups(private val repo: GymRepository) {
    companion object { const val LIMIT = 24 * 1024 * 1024 }
    private data class Schema(val table: String, val text: String, val integers: String = "", val references: Map<String, String> = emptyMap(), val nullable: Set<String> = emptySet())
    private val schemas = listOf(
        Schema("members", "name phone email gender birth emergency address joined photo", "archived"),
        Schema("membership_plans", "name description", "months price enabled"),
        Schema("memberships", "plan_name start end", "fee", mapOf("member_id" to "members", "plan_id" to "membership_plans")),
        Schema("attendance", "day", "in_at out_at", mapOf("member_id" to "members"), setOf("out_at")),
        Schema("payments", "method day currency gym_name member_name receipt", "amount remaining paid_at", mapOf("member_id" to "members", "membership_id" to "memberships")),
        Schema("expenses", "day category description", "amount"),
        Schema("trainers", "name phone email specialty joined availability", "salary", nullable = setOf("salary")),
        Schema("trainer_assignments", "", references = mapOf("trainer_id" to "trainers", "member_id" to "members")),
        Schema("equipment", "name category purchased condition last_service next_service notes", "quantity cost"),
        Schema("equipment_maintenance", "day state notes", references = mapOf("equipment_id" to "equipment")),
        Schema("activity_log", "title detail", "at")
    )
    private val settings = listOf("name", "phone", "gym", "address", "gym_phone", "currency", "logo", "dark", "reminders")
    private fun keys(source: String) = source.split(' ').filter(String::isNotBlank)
    fun create(owner: Long): ByteArray = repo.transaction {
        val p = repo.profile(owner)
        val info = JSONObject().apply { settings.forEach { k -> put(k, p.fields[k]) } }
        val tables = JSONObject()
        schemas.forEach { s ->
            val array = JSONArray()
            repo.rows("SELECT * FROM ${s.table} WHERE owner=? ORDER BY id", owner).forEach { row ->
                array.put(JSONObject().apply { row.fields.filterKeys { it != "owner" }.forEach { (k, v) -> put(k, v ?: JSONObject.NULL) } })
            }
            tables.put(s.table, array)
        }
        JSONObject().put("format", "gym-desk").put("version", 1).put("email", p["email"]).put("profile", info).put("tables", tables)
            .toString().toByteArray(Charsets.UTF_8).also { require(it.size <= LIMIT) { "Backup exceeds the 24 MB limit." } }
    }
    fun restore(owner: Long, bytes: ByteArray) {
        require(bytes.size in 1..LIMIT) { "Choose a Gym Desk backup smaller than 24 MB." }
        try {
            val source = JSONObject(String(bytes, Charsets.UTF_8))
            require(source.getString("format") == "gym-desk" && source.getInt("version") == 1) { "This backup format is not supported." }
            repo.transaction {
                require(source.getString("email").equals(repo.profile(owner)["email"], true)) { "Sign in with the same email used to create this backup." }
                val tables = source.getJSONObject("tables")
                schemas.filter { it.table != "membership_plans" }.forEach { s ->
                    require(repo.rows("SELECT id FROM ${s.table} WHERE owner=? LIMIT 1", owner).isEmpty()) { "Restore is only available in an empty account. Existing records were not changed." }
                }
                val settings = source.getJSONObject("profile")
                val dark = int(settings, "dark"); val reminders = int(settings, "reminders")
                require(dark in 0..1 && reminders in 0..31)
                val settingsText = this.settings.filterNot { it == "dark" || it == "reminders" }.associateWith { string(settings, it) }
                repo.db.delete("membership_plans", "owner=?", arrayOf("$owner"))
                repo.settings(owner, settingsText.getValue("name"), settingsText.getValue("phone"), settingsText.getValue("gym"),
                    settingsText.getValue("address"), settingsText.getValue("gym_phone"), settingsText.getValue("currency"), settingsText.getValue("logo"), dark == 1L)
                repo.reminderSettings(owner, reminders.toInt())
                val ids = mutableMapOf<String, MutableMap<Long, Long>>()
                schemas.forEach { s ->
                    val index = mutableMapOf<Long, Long>(); ids[s.table] = index
                    val array = tables.getJSONArray(s.table)
                    for (i in 0 until array.length()) {
                        val json = array.getJSONObject(i); val id = int(json, "id")
                        require(id > 0 && id !in index)
                        val values = mutableMapOf<String, Any?>("owner" to owner)
                        keys(s.text).forEach { k -> values[k] = string(json, k) }
                        keys(s.integers).forEach { k -> values[k] = if (k in s.nullable && json.has(k) && json.isNull(k)) null else int(json, k) }
                        s.references.forEach { (k, target) -> values[k] = requireNotNull(ids[target]?.get(int(json, k))) }
                        validate(s.table, values, settingsText.getValue("currency"))
                        index[id] = repo.db.insertOrThrow(s.table, null, repo.values(values))
                    }
                }
                require(repo.rows("SELECT s.id FROM memberships s JOIN memberships t ON s.owner=t.owner AND s.member_id=t.member_id AND s.id<t.id AND s.start<=t.end AND s.end>=t.start WHERE s.owner=? LIMIT 1", owner).isEmpty()) { "Backup contains overlapping memberships." }
                require(repo.rows("SELECT s.id FROM memberships s JOIN members m ON m.id=s.member_id WHERE s.owner=? AND s.start<m.joined LIMIT 1", owner).isEmpty()) { "Backup contains memberships before joining." }
                require(repo.rows("SELECT s.id FROM memberships s JOIN payments p ON p.membership_id=s.id WHERE s.owner=? GROUP BY s.id HAVING SUM(p.amount)>s.fee LIMIT 1", owner).isEmpty()) { "Backup contains overpaid memberships." }
                require(repo.rows("SELECT p.id FROM payments p JOIN memberships s ON s.id=p.membership_id WHERE p.owner=? AND p.remaining<>s.fee-(SELECT SUM(q.amount) FROM payments q WHERE q.membership_id=s.id AND q.id<=p.id) LIMIT 1", owner).isEmpty()) { "Backup contains inconsistent receipts." }
            }
        } catch (e: Exception) {
            if (e is IllegalArgumentException && !e.message.isNullOrBlank()) throw e
            throw IllegalArgumentException("The backup is damaged or incomplete. No records were changed.", e)
        }
    }
    private fun string(obj: JSONObject, key: String) = (obj.get(key) as? String)?.also {
        require(it.length <= if (key in setOf("photo", "logo")) 300_000 else 10_000)
    } ?: error("Expected text")
    private fun int(obj: JSONObject, k: String): Long = when (val v = obj.get(k)) { is Int -> v.toLong(); is Long -> v; else -> error("Expected integer") }
    private fun validate(table: String, values: Map<String, Any?>, currency: String) {
        fun text(key: String) = values[key] as String
        when (table) {
            "members" -> { Rules.name(text("name")); require(text("phone") == Rules.phone(text("phone"))); Rules.email(text("email"), true); Rules.date(text("joined")); Rules.optionalDate(text("birth")) }
            "membership_plans" -> Rules.name(text("name"))
            "memberships" -> { Rules.date(text("start")); Rules.date(text("end")) }
            "attendance", "equipment_maintenance" -> Rules.date(text("day"))
            "payments" -> { Rules.date(text("day")); require(text("currency") == currency && text("receipt").isNotBlank()) }
            "expenses" -> { Rules.date(text("day")); require(text("category") in Rules.categories) }
            "trainers" -> { Rules.name(text("name")); Rules.phone(text("phone")); Rules.email(text("email"), true); Rules.date(text("joined")) }
            "equipment" -> { Rules.name(text("name")); listOf("purchased", "last_service", "next_service").forEach { Rules.optionalDate(text(it)) } }
        }
    }
}
