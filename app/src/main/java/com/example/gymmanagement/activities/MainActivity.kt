package com.example.gymmanagement.activities

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.view.isVisible
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.example.gymmanagement.R
import com.example.gymmanagement.databinding.ActivityMainBinding
import com.example.gymmanagement.databinding.ItemRecordBinding
import com.example.gymmanagement.models.Row
import com.example.gymmanagement.models.Rules
import com.example.gymmanagement.models.Status
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Currency
import java.util.Locale

internal typealias Block = LinearLayout.() -> Unit

class MainActivity : DeskActivity() {
    private lateinit var binding: ActivityMainBinding
    private val adapter = PageAdapter()
    internal var owner = 0L
        private set
    internal lateinit var profile: Row
    internal val today get() = LocalDate.now()
    internal val month get() = today.withDayOfMonth(1)
    private var page = "home"
    private var item = 0L
    private var revision = 0
    private var ignoreNav = false
    private val parents = ArrayDeque<Pair<String, Long>>()
    internal var dateAction: ((Uri) -> Unit)? = null
    internal var fileAction: ((Uri) -> Unit)? = null
    internal var imageAction: ((Uri) -> Unit)? = null
    internal val createJson = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri -> uri?.let { fileAction?.invoke(it) }; fileAction = null }
    internal val createCsv = registerForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri -> uri?.let { fileAction?.invoke(it) }; fileAction = null }
    internal val createPdf = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri -> uri?.let { fileAction?.invoke(it) }; fileAction = null }
    internal val openBackup = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { dateAction?.invoke(it) }; dateAction = null }
    internal val openImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri -> uri?.let { imageAction?.invoke(it) }; imageAction = null }
    internal val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed: Boolean ->
        if (!allowed) message("Notifications are blocked in Android settings.") else com.example.gymmanagement.notifications.Reminders.schedule(applicationContext)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        owner = session.getLong("owner", 0)
        if (owner == 0L) { signOut(); return }
        page = savedInstanceState?.getString("page") ?: "home"; item = savedInstanceState?.getLong("item") ?: 0
        if (savedInstanceState != null) {
            val routeNames = savedInstanceState.getStringArrayList("routeNames").orEmpty()
            val routeIds = savedInstanceState.getLongArray("routeIds") ?: longArrayOf()
            parents.addAll(routeNames.zip(routeIds.asIterable()))
        }
        binding = ActivityMainBinding.inflate(layoutInflater); setContentView(binding.root); insets(binding.root)
        binding.page.layoutManager = LinearLayoutManager(this); binding.page.adapter = adapter; binding.page.itemAnimator = null
        binding.nav.setOnItemSelectedListener { menu ->
            if (!ignoreNav) { parents.clear(); page = routes.entries.first { it.value == menu.itemId }.key; item = 0; reload(true) }
            true
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { if (parents.isNotEmpty() || page != "home") backPage() else { isEnabled = false; onBackPressedDispatcher.onBackPressed() } }
        })
    }
    override fun onResume() { super.onResume(); if (::binding.isInitialized) reload() }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("page", page); outState.putLong("item", item)
        outState.putStringArrayList("routeNames", ArrayList(parents.map { it.first })); outState.putLongArray("routeIds", parents.map { it.second }.toLongArray())
        super.onSaveInstanceState(outState)
    }
    private val routes = mapOf("home" to R.id.nav_home, "members" to R.id.nav_members, "attendance" to R.id.nav_attendance, "payments" to R.id.nav_payments, "more" to R.id.nav_more)
    override fun busy(state: Boolean) { if (::binding.isInitialized) binding.busy.isVisible = state }
    internal fun go(route: String, id: Long = 0) { parents.addLast(page to item); page = route; item = id; reload(true) }
    private fun backPage() { val prev = parents.removeLastOrNull() ?: ("home" to 0L); page = prev.first; item = prev.second; reload(true) }
    internal fun signOut() { session.edit().remove("owner").apply(); com.example.gymmanagement.notifications.Reminders.clear(this); AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO); startActivity(Intent(this, AuthActivity::class.java)); finish() }
    internal fun <T> query(work: () -> T, then: (T) -> Unit) = run(work, then)
    internal fun change(text: String, work: () -> Unit) = run(work, { message(text); reload() })
    internal fun saved(label: String = "Saved") { message(label); reload() }
    internal fun confirm(title: String, body: String, label: String, action: () -> Unit) {
        MaterialAlertDialogBuilder(this).setTitle(title).setMessage(body).setNegativeButton("Cancel", null).setPositiveButton(label) { _, _ -> action() }.show()
    }
    internal fun money(n: Long, code: String = profile["currency"]): String {
        val locale = if (code == "INR") Locale("en", "IN") else Locale.US
        val formatter = java.text.NumberFormat.getCurrencyInstance(locale)
        formatter.currency = Currency.getInstance(code)
        return formatter.format(java.math.BigDecimal.valueOf(n, 2))
    }
    internal fun day(s: String) = runCatching { LocalDate.parse(s).format(DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH)) }.getOrDefault(s)
    internal fun stamp(n: Long) = Instant.ofEpochMilli(n).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("d MMM, h:mm a", Locale.ENGLISH))
    internal fun status(row: Row) = if (row.flag("archived")) "Archived" else repo.status(row.takeIf { it["start"].isNotEmpty() }).label

    private fun setNav() {
        val base = parents.firstOrNull()?.first ?: page
        ignoreNav = true; binding.nav.selectedItemId = routes[base] ?: when (page) { "member" -> R.id.nav_members; else -> R.id.nav_more }; ignoreNav = false
    }
    internal fun render(blocks: List<Block>, reset: Boolean = false) {
        adapter.blocks = blocks; adapter.notifyDataSetChanged()
        if (reset) binding.page.scrollToPosition(0)
    }
    internal fun reload(reset: Boolean = false) {
        setNav()
        val ticket = ++revision; val route = page; val id = item
        run({
            val p = repo.profile(owner)
            p to when (route) {
                "home" -> homeData()
                "members", "choose-renew" -> repo.members(owner)
                "member" -> memberData(id)
                "attendance" -> attendanceData()
                "payments" -> paymentsData()
                "plans" -> repo.plans(owner)
                "expenses" -> repo.expenses(owner, expenseFrom, expenseTo)
                "trainers" -> repo.trainers(owner)
                "trainer" -> repo.trainers(owner).first { it.id == id } to repo.assigned(owner, id)
                "equipment" -> repo.equipment(owner)
                "asset" -> repo.equipment(owner).first { it.id == id } to repo.maintenance(owner, id)
                "reports" -> repo.report(owner, reportFrom, reportTo)
                else -> Unit
            }
        }, { (p, data) ->
            if (ticket != revision) return@run
            profile = p
            val requested = if (p.flag("dark")) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
            if (delegate.localNightMode != requested) { delegate.localNightMode = requested }
            @Suppress("UNCHECKED_CAST")
            when (route) {
                "home" -> home(data as HomeData, reset)
                "members", "choose-renew" -> roster(data as List<Row>, route == "choose-renew", reset)
                "member" -> detail(data as MemberData, reset)
                "attendance" -> attendancePage(data as AttendanceData, reset)
                "payments" -> paymentsPage(data as PaymentsData, reset)
                "plans" -> plansPage(data as List<Row>, reset)
                "expenses" -> expensesPage(data as List<Row>, reset)
                "trainers" -> trainersPage(data as List<Row>, reset)
                "trainer" -> trainerPage(data as Pair<Row, List<Row>>, reset)
                "equipment" -> equipmentPage(data as List<Row>, reset)
                "asset" -> equipmentDetail(data as Pair<Row, List<Row>>, reset)
                "reports" -> reportsPage(data as com.example.gymmanagement.repositories.Report, reset)
                "settings" -> settingsPage(reset)
                else -> more(reset)
            }
        }) { why -> if (ticket == revision) render(listOf(heading("Could not load", why), action("Try again", true) { reload(true) }), true) }
    }
    internal var memberSearch = ""
    internal var memberFilter = "All"
    internal var memberSort = "Name"
    internal var attendanceDay = today
    internal var attendanceMode = "By date"
    internal var paymentFrom = month
    internal var paymentTo = today
    internal var expenseFrom = month
    internal var expenseTo = today
    internal var reportFrom = month
    internal var reportTo = today

    internal fun heading(title: String, subtitle: String = "", back: Boolean = false): Block = {
        if (back) addView(button("‹ Back") { backPage() })
        addView(text(title, 27f, true).also { androidx.core.view.ViewCompat.setAccessibilityHeading(it, true) })
        if (subtitle.isNotBlank()) addView(text(subtitle, 14f, muted = true))
    }
    internal fun section(title: String): Block = { addView(text(title, 19f, true).apply { setPadding(0, dp(5), 0, 0) }) }
    internal fun card(title: String, body: String = "", tag: String = "", click: (() -> Unit)? = null): Block = {
        val row = ItemRecordBinding.inflate(layoutInflater, this, false)
        row.content.addView(text(title, 16f, true))
        if (body.isNotBlank()) row.content.addView(text(body, 14f, muted = true).apply { setPadding(0, dp(3), 0, 0) })
        if (tag.isNotBlank()) row.content.addView(text(tag, 13f, true).apply { setPadding(0, dp(5), 0, 0); setTextColor(getColor(if (tag == "Active") R.color.good else R.color.accent)) })
        if (click != null) row.root.apply {
            foreground = android.util.TypedValue().let { value ->
                if (theme.resolveAttribute(android.R.attr.selectableItemBackground, value, true) && value.resourceId != 0)
                    androidx.appcompat.content.res.AppCompatResources.getDrawable(this@MainActivity, value.resourceId) else null
            }
            isFocusable = true; setOnClickListener { click() }
        }
        addView(row.root)
    }
    internal fun action(label: String, primary: Boolean = false, click: () -> Unit): Block = { addView(button(label, primary, click)) }
    internal fun pairActions(a: String, b: String, left: () -> Unit, right: () -> Unit): Block = {
        val line = LinearLayout(this@MainActivity)
        line.addView(button(a, action = left), LinearLayout.LayoutParams(0, -2, 1f).apply { marginEnd = dp(4) })
        line.addView(button(b, action = right), LinearLayout.LayoutParams(0, -2, 1f).apply { marginStart = dp(4) }); addView(line)
    }
    internal fun metricPair(a: Pair<String, String>, b: Pair<String, String>): Block = {
        val line = LinearLayout(this@MainActivity)
        for ((idx, metric) in listOf(a, b).withIndex()) {
            val row = ItemRecordBinding.inflate(layoutInflater, line, false)
            row.content.addView(text(metric.first, 14f, muted = true))
            row.content.addView(text(metric.second, 21f, true))
            line.addView(row.root, LinearLayout.LayoutParams(0, -1, 1f).apply { if (idx == 0) marginEnd = dp(5) else marginStart = dp(5) })
        }
        addView(line, LinearLayout.LayoutParams(-1, -2))
    }
    internal fun empty(text: String): Block = { addView(this@MainActivity.text(text, 14f, muted = true).apply { setPadding(0, dp(8), 0, dp(8)) }) }
    internal fun showList(title: String, items: List<String>, emptyMessage: String) {
        val builder = MaterialAlertDialogBuilder(this).setTitle(title).setPositiveButton("Done", null)
        if (items.isEmpty()) builder.setMessage(emptyMessage) else builder.setItems(items.toTypedArray()) { _, _ -> showList(title, items, emptyMessage) }
        builder.show()
    }
    internal fun pickMember(title: String, predicate: (Row) -> Boolean = { !it.flag("archived") }, selected: (Row) -> Unit) {
        query({ repo.members(owner) }) { rows ->
            val all = rows.filter(predicate)
            val form = Form(this); val input = form.field("Search name or phone")
            val list = ListView(this).apply { dividerHeight = dp(1); isNestedScrollingEnabled = true }
            form.box.setPadding(dp(16), 0, dp(16), 0); form.box.addView(list, LinearLayout.LayoutParams(-1, dp(245)))
            val dialog = MaterialAlertDialogBuilder(this).setTitle(title).setView(form.box).setNegativeButton("Cancel", null).create()
            var filtered = all
            fun refresh(value: String) {
                filtered = all.filter { it["name"].contains(value.trim(), true) || (value.any(Char::isDigit) && it["phone"].contains(value.filter(Char::isDigit))) }
                list.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, filtered.map { "${it["name"]} · ${it["phone"]}" }.ifEmpty { listOf("No matching members") })
            }
            refresh(""); input.addTextChangedListener(object : android.text.TextWatcher {
                override fun afterTextChanged(s: android.text.Editable?) { refresh(s?.toString().orEmpty()) }
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            })
            list.setOnItemClickListener { _, _, position, _ -> filtered.getOrNull(position)?.let { dialog.dismiss(); selected(it) } }
            dialog.show()
        }
    }
    internal fun selectRange(title: String, from: LocalDate, to: LocalDate, onRange: (LocalDate, LocalDate) -> Unit) {
        val f = Form(this); val start = f.date("From", from.toString()); val end = f.date("To", to.toString())
        val d = f.dialog(title); d.show()
        d.getButton(androidx.appcompat.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val a = Rules.date(start()); val b = Rules.date(end())
            if (a > b) message("The end date must follow the start date.") else { d.dismiss(); onRange(a, b) }
        }
    }
    private fun more(reset: Boolean) = render(listOf(heading("More", "Run your gym"),
        card("Membership Plans", "Set prices and durations") { go("plans") }, card("Expenses", "Record and review spending") { go("expenses") },
        card("Trainers", "Manage trainers and assignments") { go("trainers") }, card("Equipment", "Track upkeep and service dates") { go("equipment") },
        card("Reports", "Review your gym's numbers") { go("reports") }, card("Settings", "Gym profile, reminders and backup") { go("settings") }), reset)

    internal fun notifyUser(text: String) = message(text)
    private inner class PageAdapter : RecyclerView.Adapter<PageHolder>() {
        var blocks: List<Block> = emptyList()
        override fun getItemCount() = blocks.size
        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) = PageHolder(this@MainActivity.column().apply {
            layoutParams = RecyclerView.LayoutParams(-1, -2).apply { bottomMargin = dp(6) }
        })
        override fun onBindViewHolder(holder: PageHolder, position: Int) { holder.container.removeAllViews(); blocks[position](holder.container) }
    }
    private class PageHolder(val container: LinearLayout) : RecyclerView.ViewHolder(container)
}
