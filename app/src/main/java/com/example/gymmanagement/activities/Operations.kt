package com.example.gymmanagement.activities

import com.example.gymmanagement.models.Row
import com.example.gymmanagement.models.Rules
import com.example.gymmanagement.repositories.Report

internal fun MainActivity.plansPage(rows: List<Row>, reset: Boolean) = render(buildList {
    add(heading("Membership Plans", "Prices and durations", true)); add(action("Add Plan", true) { planForm() })
    rows.forEach { p -> add(card(p["name"], "${p.number("months")} mo · ${money(p.number("price"))}${p["description"].takeIf { it.isNotBlank() }?.let { "\n$it" }.orEmpty()}",
        if (p.flag("enabled")) "Active" else "Inactive") { planForm(p) }) }
}, reset)
private fun MainActivity.planForm(p: Row? = null) {
    val f = Form(this); val name = f.field("Plan name", p?.get("name").orEmpty()); val months = f.field("Duration in months", p?.get("months") ?: "1", NUMBER)
    val price = f.field("Price", Rules.decimal(p?.number("price") ?: 0), MONEY); val description = f.field("Description", p?.get("description").orEmpty())
    val enabled = f.check("Available for new memberships", p?.flag("enabled") ?: true)
    save(f, if (p == null) "Add Plan" else "Edit Plan", {
        repo.savePlan(owner, p?.id ?: 0, name.value, months.value.toIntOrNull() ?: 0, Rules.amount(price.value), description.value, enabled())
    }) { saved("Plan saved") }
}

internal fun MainActivity.expensesPage(rows: List<Row>, reset: Boolean) = render(buildList {
    add(heading("Expenses", "Gym spending", true)); add(card("Total Expenses", money(rows.sumOf { it.number("amount") })))
    add(action("Add Expense", true) { expenseForm() })
    add(action("${day(expenseFrom.toString())} – ${day(expenseTo.toString())}") { selectRange("Expense dates", expenseFrom, expenseTo) { from, to -> expenseFrom = from; expenseTo = to; reload() } })
    if (rows.isEmpty()) add(empty("No expenses in these dates."))
    rows.forEach { e -> add(card("${e["category"]} · ${money(e.number("amount"))}", "${day(e["day"])}${e["description"].takeIf(String::isNotBlank)?.let { "\n$it" }.orEmpty()}") { expenseForm(e) }) }
}, reset)
private fun MainActivity.expenseForm(e: Row? = null) {
    val f = Form(this); val date = f.date("Expense date", e?.get("day") ?: today.toString())
    val amount = f.field("Amount", e?.let { Rules.decimal(it.number("amount")) }.orEmpty(), MONEY)
    val category = f.select("Category", Rules.categories, Rules.categories.indexOf(e?.get("category")))
    val notes = f.field("Description", e?.get("description").orEmpty())
    if (e != null) f.box.addView(button("Delete Expense") {
        confirm("Delete this expense?", "This removes it from reports and cannot be undone.", "Delete") { change("Expense deleted") { repo.deleteExpense(owner, e.id) } }
        (f.box.getTag(com.example.gymmanagement.R.id.page) as? androidx.appcompat.app.AlertDialog)?.dismiss()
    })
    save(f, if (e == null) "Add Expense" else "Edit Expense", {
        repo.saveExpense(owner, e?.id ?: 0, Rules.date(date()), Rules.amount(amount.value), Rules.categories[category()], notes.value)
    }) { saved("Expense saved") }
}

internal fun MainActivity.trainersPage(rows: List<Row>, reset: Boolean) = render(buildList {
    add(heading("Trainers", "Staff and member assignments", true)); add(action("Add Trainer", true) { trainerForm() })
    if (rows.isEmpty()) add(empty("No trainers yet."))
    rows.forEach { t -> add(card(t["name"], listOf(t["specialty"], t["phone"], t["availability"]).filter(String::isNotBlank).joinToString(" · ")) { go("trainer", t.id) }) }
}, reset)
internal fun MainActivity.trainerPage(data: Pair<Row, List<Row>>, reset: Boolean) {
    val (t, members) = data
    render(buildList {
        add(heading(t["name"], t["specialty"], true))
        add(card("Trainer Details", listOf(t["phone"], t["email"], "Joined ${day(t["joined"])}", t["availability"],
            if (t.fields["salary"] != null) "Salary ${money(t.number("salary"))}" else "").filter(String::isNotBlank).joinToString("\n")))
        add(pairActions("Edit Trainer", "Assign Member", { trainerForm(t) }, {
            pickMember("Assign member", { row -> !row.flag("archived") && members.none { it.id == row.id } }) { member ->
                change("Member assigned") { repo.assignment(owner, t.id, member.id, true) }
            }
        }))
        add(section("Assigned Members")); if (members.isEmpty()) add(empty("No members assigned."))
        members.forEach { m -> add(card(m["name"], m["phone"], if (m.flag("archived")) "Archived" else "") {
            confirm("Remove assignment?", "${m["name"]} stays in your members list.", "Remove") { change("Assignment removed") { repo.assignment(owner, t.id, m.id, false) } }
        }) }
    }, reset)
}
private fun MainActivity.trainerForm(t: Row? = null) {
    val f = Form(this); fun value(key: String) = t?.get(key).orEmpty()
    val name = f.field("Trainer name", value("name")); val phone = f.field("Phone", value("phone"), PHONE)
    val email = f.field("Email", value("email"), EMAIL); val specialty = f.field("Specialization", value("specialty"))
    val joined = f.date("Joining date", value("joined").ifBlank { today.toString() })
    val salary = f.field("Salary (optional)", t?.takeIf { it.fields["salary"] != null }?.let { Rules.decimal(it.number("salary")) }.orEmpty(), MONEY)
    val available = f.field("Availability", value("availability"))
    save(f, if (t == null) "Add Trainer" else "Edit Trainer", {
        repo.saveTrainer(owner, t?.id ?: 0, name.value, phone.value, email.value, specialty.value, Rules.date(joined()), salary.value.takeIf(String::isNotBlank)?.let(Rules::amount), available.value)
    }) { saved("Trainer saved") }
}

private val conditions = listOf("Good", "Needs service", "Under maintenance", "Retired")
internal fun MainActivity.equipmentPage(rows: List<Row>, reset: Boolean) = render(buildList {
    add(heading("Equipment", "Inventory and maintenance", true)); add(action("Add Equipment", true) { equipmentForm() })
    val upcoming = rows.filter { it["next_service"].isNotEmpty() && it["next_service"] <= today.plusDays(7).toString() && it["condition"] != "Retired" }.sortedBy { it["next_service"] }
    if (upcoming.isNotEmpty()) { add(section("Maintenance Due")); upcoming.forEach { e -> add(card(e["name"], day(e["next_service"]), if (e["next_service"] < today.toString()) "Overdue" else "Due soon") { go("asset", e.id) }) } }
    add(section("All Equipment")); if (rows.isEmpty()) add(empty("No equipment yet."))
    rows.forEach { e -> add(card("${e["name"]} · ${e["quantity"]}", e["category"], e["condition"]) { go("asset", e.id) }) }
}, reset)
internal fun MainActivity.equipmentDetail(data: Pair<Row, List<Row>>, reset: Boolean) {
    val (e, history) = data
    render(buildList {
        add(heading(e["name"], e["category"], true)); add(card(e["condition"], listOf("Quantity: ${e["quantity"]}",
            "Purchase cost: ${money(e.number("cost"))}", e["purchased"].takeIf(String::isNotBlank)?.let { "Purchased: ${day(it)}" }.orEmpty(),
            e["last_service"].takeIf(String::isNotBlank)?.let { "Last serviced: ${day(it)}" }.orEmpty(),
            e["next_service"].takeIf(String::isNotBlank)?.let { "Next service: ${day(it)}" }.orEmpty(), e["notes"]).filter(String::isNotBlank).joinToString("\n")))
        add(pairActions("Edit Equipment", "Log Maintenance", { equipmentForm(e) }, { equipmentForm(e, service = true) }))
        if (e["condition"] != "Under maintenance") add(action("Mark Under Maintenance") {
            confirm("Mark under maintenance?", e["name"], "Mark") { change("Equipment marked under maintenance") {
                repo.saveEquipment(owner, e.id, e["name"], e["category"], e.number("quantity").toInt(), e["purchased"], e.number("cost"),
                    "Under maintenance", e["last_service"], e["next_service"], e["notes"])
            } }
        })
        add(section("Maintenance History")); if (history.isEmpty()) add(empty("No maintenance recorded."))
        history.forEach { h -> add(card(h["state"], "${day(h["day"])} ${h["notes"]}".trim())) }
    }, reset)
}
private fun MainActivity.equipmentForm(e: Row? = null, service: Boolean = false) {
    val f = Form(this); fun value(key: String) = e?.get(key).orEmpty()
    if (service && e != null) {
        val date = f.date("Serviced on", today.toString())
        val next = f.date("Next maintenance", value("next_service"), optional = true)
        val notes = f.field("Service notes")
        save(f, "Log Maintenance", { repo.serviceEquipment(owner, e.id, Rules.date(date()), next(), notes.value) }) { saved("Maintenance recorded") }
        return
    }
    val name = f.field("Equipment name", value("name")); val category = f.field("Category", value("category"))
    val qty = f.field("Quantity", value("quantity").ifBlank { "1" }, NUMBER); val bought = f.date("Purchase date", value("purchased"), optional = true)
    val cost = f.field("Purchase cost", Rules.decimal(e?.number("cost") ?: 0), MONEY); val condition = f.select("Condition", conditions, conditions.indexOf(value("condition")))
    val last = f.date("Last maintenance", value("last_service"), optional = true); val next = f.date("Next maintenance", value("next_service"), optional = true)
    val notes = f.field("Notes", value("notes"))
    save(f, if (e == null) "Add Equipment" else "Edit Equipment", {
        repo.saveEquipment(owner, e?.id ?: 0, name.value, category.value, qty.value.toIntOrNull() ?: 0, bought(), Rules.amount(cost.value), conditions[condition()], last(), next(), notes.value)
    }) { saved("Equipment saved") }
}

internal fun MainActivity.reportsPage(r: Report, reset: Boolean) {
    val lines = listOf("Total members" to "${r.total}", "Active members" to "${r.active}", "Expired memberships" to "${r.expired}", "Upcoming memberships" to "${r.upcoming}",
        "Today's attendees" to "${r.today}", "Visits in period" to "${r.visits}", "Money collected" to money(r.revenue), "Expenses" to money(r.expenses),
        "Estimated profit" to money(r.revenue - r.expenses), "Pending fees" to money(r.pending))
    val range = "${day(reportFrom.toString())} – ${day(reportTo.toString())}"
    val note = "Locally recorded summary, not an audited financial statement. Membership counts and pending fees are current snapshots."
    render(buildList {
        add(heading("Reports", range, true))
        add(pairActions("This Month", "Custom Dates", { reportFrom = month; reportTo = today; reload(true) }, {
            selectRange("Report dates", reportFrom, reportTo) { from, to -> reportFrom = from; reportTo = to; reload(true) }
        }))
        add(section("Money")); add(metricPair(lines[6], lines[7])); add(metricPair(lines[8], lines[9]))
        add(section("Members and Attendance")); lines.take(6).chunked(2).forEach { add(metricPair(it[0], it[1])) }
        add(section("Active Membership Plans")); if (r.breakdown.isEmpty()) add(empty("No active memberships."))
        r.breakdown.toSortedMap().forEach { (label, count) -> add(card(label, "$count active")) }
        add(empty(note)); add(pairActions("Export CSV", "Save PDF", {
            saveCsv("Gym-report", listOf(listOf("Period", range), listOf("Metric", "Value")) + lines.map { listOf(it.first, it.second) } +
                r.breakdown.map { listOf("Plan: ${it.key}", "${it.value}") } + listOf(listOf("Note", note)))
        }, { savePdf("Gym-report", listOf(profile["gym"], range) + lines.map { "${it.first}: ${it.second}" } + r.breakdown.map { "Plan: ${it.key}: ${it.value}" } + note) }))
    }, reset)
}
