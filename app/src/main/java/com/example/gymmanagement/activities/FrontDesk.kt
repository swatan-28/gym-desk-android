package com.example.gymmanagement.activities

import android.content.Intent
import com.example.gymmanagement.models.*
import com.example.gymmanagement.repositories.Report
import com.google.android.material.dialog.MaterialAlertDialogBuilder

internal data class HomeData(val report: Report, val members: List<Row>, val activity: List<Row>)
internal data class MemberData(val record: Row, val terms: List<Row>, val visits: List<Row>, val payments: List<Row>)
internal data class AttendanceData(val rows: List<Row>, val inside: Int)
internal data class PaymentsData(val rows: List<Row>, val monthly: Long, val pending: Long, val today: Long)

internal fun MainActivity.homeData() = HomeData(repo.report(owner, month, today), repo.members(owner), repo.activity(owner))
internal fun MainActivity.memberData(id: Long) = MemberData(repo.member(owner, id), repo.memberships(owner, id), repo.attendance(owner, member = id), repo.payments(owner, member = id))
internal fun MainActivity.attendanceData(): AttendanceData {
    val open = repo.attendance(owner, open = true)
    return AttendanceData(if (attendanceMode == "Inside") open else repo.attendance(owner, attendanceDay), open.size)
}
internal fun MainActivity.paymentsData(): PaymentsData {
    val monthRows = repo.payments(owner, month, today)
    return PaymentsData(repo.payments(owner, paymentFrom, paymentTo), monthRows.sumOf { it.number("amount") },
        repo.members(owner).sumOf { it.number("pending") }, monthRows.count { it["day"] == today.toString() }.toLong())
}
internal fun MainActivity.home(data: HomeData, reset: Boolean) {
    val r = data.report; val members = data.members.filterNot { it.flag("archived") }
    val ending = members.count { status(it) == "Active" && it["end"] <= today.plusDays(7).toString() }
    val pending = data.members.count { it.number("pending") > 0 }
    render(buildList {
        add({
            val row = android.widget.LinearLayout(this@home).apply { gravity = android.view.Gravity.CENTER_VERTICAL }
            row.addView(photoView(profile["logo"], 44, true), android.widget.LinearLayout.LayoutParams(dp(44), dp(44)).apply { marginEnd = dp(11) })
            val titles = this@home.column().apply { addView(text(profile["gym"], 25f, true)); addView(text(day(today.toString()), 14f, muted = true)) }
            row.addView(titles, android.widget.LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(android.widget.ImageButton(this@home).apply {
                setImageResource(com.example.gymmanagement.R.drawable.ic_people)
                setColorFilter(getColor(com.example.gymmanagement.R.color.ink)); contentDescription = "Owner profile"
                setBackgroundResource(android.R.drawable.list_selector_background); setOnClickListener { go("settings") }
            }, android.widget.LinearLayout.LayoutParams(dp(48), dp(48)))
            addView(row); addView(text("Hello, ${profile["name"].substringBefore(' ')}", 17f, true).apply { setPadding(0, dp(13), 0, dp(3)) })
        })
        add(metricPair("Total Members" to "${r.total}", "Active Members" to "${r.active}"))
        add(metricPair("Today's Attendance" to "${r.today}", "Pending Fees" to money(r.pending)))
        add(section("Quick Actions"))
        add(pairActions("Add Member", "Mark Attendance", { editMember() }, { visitPicker() }))
        add(pairActions("Collect Payment", "Renew Membership", { paymentPicker() }, { pickMember("Renew membership") { renew(it.id) } }))
        add(section("Needs Your Attention"))
        add(card("Memberships Ending Soon", "$ending within the next 7 days") { memberFilter = "Ending soon"; go("members") })
        add(card("Expired Memberships", "${r.expired} members") { memberFilter = "Expired"; go("members") })
        add(card("Pending Member Payments", "$pending members with a balance") { memberFilter = "Pending fees"; go("members") })
        add(section("Recent Activity")); if (data.activity.isEmpty()) add(empty("No activity yet."))
        data.activity.forEach { add(card(it["title"], "${it["detail"]} · ${stamp(it.number("at"))}")) }
    }, reset)
}

internal fun MainActivity.roster(data: List<Row>, forRenewal: Boolean, reset: Boolean) {
    val filters = listOf("All", "Active", "Expired", "Upcoming", "Ending soon", "Pending fees", "Archived")
    fun show(resetScroll: Boolean) {
        val term = memberSearch.trim()
        val chosen = data.filter { row ->
            val s = status(row)
            val searchMatch = row["name"].contains(term, true) || (term.any(Char::isDigit) && row["phone"].contains(term.filter(Char::isDigit)))
            searchMatch && when (memberFilter) {
                "All" -> s != "Archived"
                "Ending soon" -> s == "Active" && row["end"] <= today.plusDays(7).toString()
                "Pending fees" -> row.number("pending") > 0
                else -> s == memberFilter
            }
        }.let { if (memberSort == "Expiry date") it.sortedBy { row -> row["end"] } else it }
        render(buildList {
            add(heading(if (forRenewal) "Renew Membership" else "Members", "${chosen.size} ${if (chosen.size == 1) "member" else "members"}", forRenewal))
            if (!forRenewal) add(action("Add Member", true) { editMember() })
            add(action(if (term.isBlank()) "Search name or phone" else "Search: $term") {
                val f = Form(this@roster); val input = f.field("Name or phone", term)
                val d = f.dialog("Search members"); d.show(); d.getButton(-1).apply {
                    text = "Search"; setOnClickListener { memberSearch = input.value; d.dismiss(); show(true) }
                }
            })
            add(pairActions("Show: $memberFilter", "Sort: $memberSort", {
                MaterialAlertDialogBuilder(this@roster).setTitle("Show members").setItems(filters.toTypedArray()) { _, i -> memberFilter = filters[i]; show(true) }.show()
            }, { MaterialAlertDialogBuilder(this@roster).setTitle("Sort members").setItems(arrayOf("Name", "Expiry date")) { _, i -> memberSort = if (i == 0) "Name" else "Expiry date"; show(true) }.show() }))
            if (chosen.isEmpty()) add(empty("No members match this view."))
            chosen.forEach { row -> add(card(row["name"], "${row["phone"]} · ${row["plan_name"]}\nEnds ${day(row["end"])}", status(row)) {
                if (forRenewal) renew(row.id) else go("member", row.id)
            }) }
        }, resetScroll)
    }
    show(reset)
}

internal fun MainActivity.detail(data: MemberData, reset: Boolean) {
    val m = data.record; val current = repo.current(data.terms)
    val due = data.terms.sumOf { Rules.balance(it.number("fee"), it.number("paid")) }
    render(buildList {
        add(heading(m["name"], m["phone"], true))
        if (m["photo"].isNotEmpty()) add({ addView(photoView(m["photo"], 80), android.widget.LinearLayout.LayoutParams(dp(80), dp(80))) })
        add(card(current?.get("plan_name") ?: "No membership", current?.let {
            "${day(it["start"])} to ${day(it["end"])}\nFee ${money(it.number("fee"))} · Paid ${money(it.number("paid"))}"
        }.orEmpty(), if (m.flag("archived")) "Archived" else repo.status(current).label))
        add(card("Pending Fees", "${money(due)} across all memberships"))
        add(pairActions("Edit Details", "Collect Payment", { editMember(m) }, { collect(m.id) }))
        if (!m.flag("archived")) add(action("Renew Membership", true) { renew(m.id) })
        add(pairActions("View Attendance", "Payment History", { showList("Attendance history", data.visits.map { visitText(it) }, "No visits yet.") }, {
            if (data.payments.isEmpty()) showList("Payment history", emptyList(), "No payments recorded.")
            else MaterialAlertDialogBuilder(this@detail).setTitle("Payment history").setItems(data.payments.map { "${money(it.number("amount"))} · ${day(it["day"])}" }.toTypedArray()) { _, i -> receipt(data.payments[i]) }.show()
        }))
        add(section("Personal Details"))
        add(card("Joined ${day(m["joined"])}", listOf("Email" to m["email"], "Gender" to m["gender"], "Birth date" to day(m["birth"]),
            "Emergency contact" to m["emergency"], "Address" to m["address"]).filter { it.second.isNotEmpty() }.joinToString("\n") { "${it.first}: ${it.second}" }))
        add(section("Membership History"))
        data.terms.forEach { term -> add(card(term["plan_name"], "${day(term["start"])} to ${day(term["end"])}\nFee ${money(term.number("fee"))} · Paid ${money(term.number("paid"))}", repo.status(term).label)) }
        val archived = m.flag("archived")
        add(action(if (archived) "Restore Member" else "Archive Member") {
            if (archived) change("Member restored") { repo.archiveMember(owner, m.id, false) }
            else confirm("Archive member?", "This hides the member from the active list. Memberships, payments and attendance stay on file.", "Archive") {
                change("Member archived") { repo.archiveMember(owner, m.id, true) }
            }
        })
    }, reset)
}

internal fun MainActivity.editMember(existing: Row? = null) {
    if (existing != null) memberForm(existing, emptyList()) else query({ repo.plans(owner, true) }) { plans ->
        if (plans.isEmpty()) confirm("No active plans", "Enable or create a membership plan first.", "Open plans") { go("plans") }
        else memberForm(null, plans)
    }
}
private fun MainActivity.memberForm(existing: Row?, plans: List<Row>) {
    val f = Form(this)
    fun existing(key: String) = existing?.get(key).orEmpty()
    val name = f.field("Full name", existing("name")); val phone = f.field("Phone number", existing("phone"), PHONE)
    val joining = f.date("Joining date", existing("joined").ifBlank { today.toString() })
    val term = if (existing == null) termForm(f, plans, today.toString()) else null
    val firstPaid = if (existing == null) f.field("Amount paid now", "0.00", MONEY) else null
    val method = if (existing == null) f.select("Payment method", Rules.methods) else null
    f.note("Optional details")
    val email = f.field("Email", existing("email"), EMAIL); val gender = f.field("Gender", existing("gender"))
    val birth = f.date("Date of birth", existing("birth"), optional = true)
    val emergency = f.field("Emergency contact", existing("emergency"), PHONE); val address = f.field("Address", existing("address"))
    val photo = imageField(f, "Profile photo", existing("photo"))
    var id = existing?.id ?: 0
    save(f, if (existing == null) "Add Member" else "Edit Details", {
        val draft = MemberDraft(name.value, phone.value, email.value, gender.value, birth(), emergency.value, address.value, joining(), photo())
        if (term == null) repo.editMember(owner, id, draft) else id = repo.addMember(owner, draft, term.plan(), Rules.date(term.start()),
            term.end().takeIf(String::isNotBlank)?.let(Rules::date), Rules.amount(term.fee.value), Rules.amount(firstPaid!!.value), Rules.methods[method!!()])
    }) { if (existing == null) { notifyUser("Member added"); go("member", id) } else saved("Member updated") }
}
private data class TermForm(val plan: () -> Long, val start: () -> String, val end: () -> String, val fee: com.google.android.material.textfield.TextInputEditText)
private fun MainActivity.termForm(f: Form, plans: List<Row>, start: String, fixed: Boolean = false): TermForm {
    lateinit var fee: com.google.android.material.textfield.TextInputEditText
    val plan = f.select("Membership plan", plans.map { "${it["name"]} · ${money(it.number("price"))}" }) { i -> fee.setText(Rules.decimal(plans[i].number("price"))) }
    val starts: () -> String = if (fixed) { f.note("Start date: ${day(start)} (after the last scheduled term)"); { start } } else f.date("Membership start", start)
    f.note("Leave expiry blank to use the plan duration.")
    val end = f.date("Custom expiry", optional = true)
    fee = f.field("Membership fee", Rules.decimal(plans.first().number("price")), MONEY)
    return TermForm({ plans[plan()].id }, starts, end, fee)
}
internal fun MainActivity.renew(memberId: Long) {
    query({ repo.plans(owner, true) to repo.memberships(owner, memberId) }) { (plans, terms) ->
        if (plans.isEmpty()) { notifyUser("Enable a membership plan first."); return@query }
        val latest = terms.firstOrNull()?.get("end")?.let(Rules::date)
        val f = Form(this); val start = Rules.renewalStart(today, latest, today)
        val term = termForm(f, plans, start.toString(), latest != null && latest >= today)
        save(f, "Renew Membership", {
            repo.renew(owner, memberId, term.plan(), Rules.date(term.start()), term.end().takeIf(String::isNotBlank)?.let(Rules::date), Rules.amount(term.fee.value))
        }) { saved("Membership renewed") }
    }
}

internal fun MainActivity.visitText(row: Row) = "In ${stamp(row.number("in_at"))}\n${if (row.number("out_at") == 0L) "Still inside" else "Out ${stamp(row.number("out_at"))}"}"
internal fun MainActivity.attendancePage(data: AttendanceData, reset: Boolean) = render(buildList {
    add(heading("Attendance", "${data.inside} currently inside")); add(action("Find a member", true) { visitPicker() })
    add(pairActions("By Date", "Currently Inside", { attendanceMode = "By date"; reload(true) }, { attendanceMode = "Inside"; reload(true) }))
    if (attendanceMode == "By date") add({ Form(this@attendancePage, this).date("Visit date", attendanceDay.toString()) {
        val label = findViewWithTag<android.widget.TextView>("Visit date").text.toString()
        attendanceDay = Rules.date(label.substringAfter(": ")); reload()
    } })
    add(section(if (attendanceMode == "By date") "Visits on ${day(attendanceDay.toString())}" else "Open visits"))
    if (data.rows.isEmpty()) add(empty("No visits to show."))
    data.rows.forEach { row ->
        val tap: (() -> Unit)? = if (row.number("out_at") == 0L) ({ checkout(row.number("member_id"), row["name"]) }) else null
        add(card(row["name"], visitText(row), if (tap == null) "Completed" else "Tap to check out", tap))
    }
}, reset)
private fun MainActivity.checkout(id: Long, name: String) = confirm("Check out $name?", "This ends the current visit.", "Check out") {
    change("Checked out") { repo.checkOut(owner, id) }
}
internal fun MainActivity.visitPicker() = pickMember("Mark attendance") { m ->
    if (m.flag("inside")) checkout(m.id, m["name"])
    else if (status(m) == "Active") confirm(m["name"], "Membership: Active", "Check in") { change("Checked in") { repo.checkIn(owner, m.id) } }
    else MaterialAlertDialogBuilder(this).setTitle(m["name"]).setMessage("Membership: ${status(m)}. Only active members can check in.").setPositiveButton("OK", null).show()
}

internal fun MainActivity.paymentsPage(data: PaymentsData, reset: Boolean) = render(buildList {
    add(heading("Payments", "Record money received at your gym")); add(metricPair("Collected This Month" to money(data.monthly), "Pending Fees" to money(data.pending)))
    add(card("Payments Today", "${data.today} recorded")); add(action("Collect Payment", true) { paymentPicker() })
    add(action("${day(paymentFrom.toString())} – ${day(paymentTo.toString())}") { selectRange("Payment dates", paymentFrom, paymentTo) { from, to -> paymentFrom = from; paymentTo = to; reload() } })
    add(section("Payment History")); if (data.rows.isEmpty()) add(empty("No payments in these dates."))
    data.rows.forEach { row -> add(card("${money(row.number("amount"), row["currency"])} · ${row["member_name"]}", "${day(row["day"])} · ${row["method"]}", "Receipt") { receipt(row) }) }
}, reset)
internal fun MainActivity.paymentPicker() = pickMember("Collect payment", { it.number("pending") > 0 }) { collect(it.id) }
internal fun MainActivity.collect(member: Long) {
    query({ repo.member(owner, member) to repo.memberships(owner, member).filter { it.number("fee") > it.number("paid") } }) { (m, terms) ->
        if (terms.isEmpty()) { notifyUser("There are no pending fees for this member."); return@query }
        val form = Form(this); form.note(m["name"])
        val labels = terms.map { "${it["plan_name"]} · ${day(it["start"])} · ${money(it.number("fee") - it.number("paid"))} due" }
        var currentAmount: com.google.android.material.textfield.TextInputEditText? = null
        val selected = form.select("Membership", labels) { i -> currentAmount?.setText(Rules.decimal(terms[i].number("fee") - terms[i].number("paid"))) }
        val amount = form.field("Amount received", Rules.decimal(terms.first().number("fee") - terms.first().number("paid")), MONEY)
        currentAmount = amount
        val method = form.select("Payment method", Rules.methods)
        form.note("Payments are recorded manually and are not verified by the app.")
        var id = 0L
        save(form, "Collect Payment", { id = repo.recordPayment(owner, member, terms[selected()].id, Rules.amount(amount.value), Rules.methods[method()]) }) {
            saved("Payment recorded"); query({ repo.payment(owner, id) }) { receipt(it) }
        }
    }
}
internal fun MainActivity.receipt(row: Row) {
    val lines = listOf(row["gym_name"], "Receipt ${row["receipt"]}", row["member_name"], "Received: ${money(row.number("amount"), row["currency"])}",
        "Date: ${day(row["day"])}", "Method: ${row["method"]}", "Remaining: ${money(row.number("remaining"), row["currency"])}", "Manually recorded payment")
    MaterialAlertDialogBuilder(this).setTitle("Payment receipt").setMessage(lines.joinToString("\n")).setPositiveButton("Done", null)
        .setNeutralButton("Share") { _, _ -> startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, lines.joinToString("\n")), "Share receipt")) }
        .setNegativeButton("Save PDF") { _, _ -> savePdf("Receipt-${row["receipt"]}", lines) }.show()
}
