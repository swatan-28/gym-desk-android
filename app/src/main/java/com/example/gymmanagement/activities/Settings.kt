package com.example.gymmanagement.activities

import android.Manifest
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.util.Base64
import android.widget.ImageView
import com.example.gymmanagement.R
import com.example.gymmanagement.exports.ExportFiles
import com.example.gymmanagement.notifications.Reminders
import com.example.gymmanagement.repositories.Backups
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlin.math.max

internal fun MainActivity.settingsPage(reset: Boolean) = render(listOf(
    heading("Settings", "Gym and owner account", true),
    card(profile["gym"], listOf(profile["address"], profile["gym_phone"], profile["currency"]).filter(String::isNotBlank).joinToString("\n")) { profileForm() },
    card(profile["name"], "${profile["email"]}\n${profile["phone"]}") { profileForm() },
    action("Edit Gym and Owner Profile", true) { profileForm() },
    action("Change Password") { passwordForm() },
    action("Notification Preferences") { reminderForm() },
    action(if (profile.flag("dark")) "Switch to Light Theme" else "Switch to Dark Theme") {
        val p = profile
        change("Theme updated") { repo.settings(owner, p["name"], p["phone"], p["gym"], p["address"], p["gym_phone"], p["currency"], p["logo"], !p.flag("dark")) }
    },
    section("Data"),
    action("Create Backup") {
        confirm("Create a backup?", "The file includes private gym and member data and is not encrypted. Store it somewhere private.", "Choose file") {
            fileAction = { uri -> change("Backup saved") {
                val bytes = Backups(repo).create(owner)
                contentResolver.openOutputStream(uri, "wt")?.use { it.write(bytes) } ?: throw IllegalArgumentException("Could not open that backup destination.")
            } }
            createJson.launch("Gym-Desk-${today}.json")
        }
    },
    action("Restore Backup") {
        confirm("Restore a backup?", "Use the same owner email in an empty account. The backup replaces that account's profile settings and plans. Existing business records are never overwritten.", "Choose backup") {
            dateAction = { uri -> change("Backup restored") {
                val data = contentResolver.openInputStream(uri)?.use { it.readLimited(Backups.LIMIT) }
                    ?: throw IllegalArgumentException("Could not open that backup.")
                Backups(repo).restore(owner, data); Reminders.schedule(applicationContext)
            } }
            openBackup.launch(arrayOf("application/json", "application/octet-stream", "text/plain"))
        }
    },
    action("Export Members CSV") {
        query({ repo.members(owner) }) { roster ->
            saveCsv("Gym-members", listOf(listOf("Name", "Phone", "Plan", "Status", "Expiry", "Pending", "Currency")) + roster.map {
                listOf(it["name"], it["phone"], it["plan_name"], status(it), it["end"], com.example.gymmanagement.models.Rules.decimal(it.number("pending")), profile["currency"])
            })
        }
    },
    action("Export Payments CSV") {
        query({ repo.payments(owner) }) { rows ->
            saveCsv("Gym-payments", listOf(listOf("Receipt", "Member", "Date", "Method", "Amount", "Currency")) + rows.map {
                listOf(it["receipt"], it["member_name"], it["day"], it["method"], com.example.gymmanagement.models.Rules.decimal(it.number("amount")), it["currency"])
            })
        }
    },
    empty("Clearing app data or uninstalling removes records stored on this device. Keep a separate backup."),
    action("Log Out") { confirm("Log out?", "Your records stay on this device.", "Log out") { signOut() } }
), reset)

private fun MainActivity.profileForm() {
    val f = Form(this); val p = profile
    val name = f.field("Owner name", p["name"]); val phone = f.field("Owner phone", p["phone"], PHONE)
    val gym = f.field("Gym name", p["gym"]); val address = f.field("Gym address", p["address"])
    val gymPhone = f.field("Gym phone", p["gym_phone"], PHONE)
    val currencies = listOf("INR", "USD", "EUR", "GBP")
    val currency = f.select("Currency", currencies, currencies.indexOf(p["currency"]))
    val logo = imageField(f, "Gym logo", p["logo"])
    save(f, "Gym and Owner Profile", { repo.settings(owner, name.value, phone.value, gym.value, address.value, gymPhone.value, currencies[currency()], logo(), p.flag("dark")) }) { saved("Profile saved") }
}
private fun MainActivity.passwordForm() {
    val f = Form(this)
    val current = f.field("Current password", kind = PASSWORD)
    val next = f.field("New password", kind = PASSWORD)
    val confirmation = f.field("Confirm new password", kind = PASSWORD)
    save(f, "Change Password", { require(next.value == confirmation.value) { "New passwords do not match." }; repo.changePassword(owner, current.value, next.value) }) { saved("Password changed") }
}
private fun MainActivity.reminderForm() {
    val f = Form(this); val mask = profile.number("reminders").toInt()
    val labels = listOf("Membership ending within 7 days", "Membership ending within 3 days", "Expired memberships", "Pending fees", "Equipment maintenance")
    val checks = labels.mapIndexed { i, s -> f.check(s, mask and (1 shl i) != 0) }
    f.note("Reminders appear on this device. Android may delay delivery.")
    var newMask = 0
    save(f, "Notification Preferences", {
        newMask = checks.mapIndexed { i, checked -> if (checked()) 1 shl i else 0 }.sum()
        repo.reminderSettings(owner, newMask); Reminders.schedule(applicationContext)
    }) {
        saved("Preferences saved")
        if (newMask != 0 && Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != android.content.pm.PackageManager.PERMISSION_GRANTED) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

internal fun MainActivity.saveCsv(stem: String, rows: List<List<String>>) {
    fileAction = { uri -> change("CSV saved") {
        contentResolver.openOutputStream(uri, "wt")?.use { ExportFiles.csv(it, rows) } ?: throw IllegalArgumentException("Could not open the CSV destination.")
    } }
    createCsv.launch("$stem.csv")
}
internal fun MainActivity.savePdf(stem: String, lines: List<String>) {
    fileAction = { uri -> change("PDF saved") {
        contentResolver.openOutputStream(uri, "wt")?.use { ExportFiles.pdf(it, lines) } ?: throw IllegalArgumentException("Could not open the PDF destination.")
    } }
    createPdf.launch("$stem.pdf")
}
internal fun MainActivity.imageField(f: Form, label: String, start: String): () -> String {
    val data = java.util.concurrent.atomic.AtomicReference(start)
    val caption = text(if (start.isEmpty()) "No image selected" else "Image selected", 14f, muted = true)
    f.box.addView(caption)
    f.box.addView(button("Choose $label") {
        imageAction = { uri -> query({
            val bytes = contentResolver.openInputStream(uri)?.use { it.readLimited(15 * 1024 * 1024) }
            val bitmap = bytes?.let { decode(it, 320) } ?: throw IllegalArgumentException("Choose a supported image under 15 MB.")
            val sink = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 86, sink); bitmap.recycle()
            Base64.encodeToString(sink.toByteArray(), Base64.NO_WRAP)
        }) { encoded -> data.set(encoded); caption.text = "Image selected" } }
        openImage.launch("image/*")
    })
    f.box.addView(button("Remove $label") { data.set(""); caption.text = "No image selected" })
    return { data.get() }
}
internal fun MainActivity.photoView(encoded: String, size: Int, fallback: Boolean = false) = ImageView(this).apply {
    scaleType = ImageView.ScaleType.CENTER_CROP
    clipToOutline = true
    background = android.graphics.drawable.GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(getColor(R.color.tint)) }
    val bitmap = if (encoded.isBlank()) null else runCatching { decode(Base64.decode(encoded, Base64.DEFAULT), dp(size)) }.getOrNull()
    if (bitmap != null) setImageBitmap(bitmap) else if (fallback) setImageResource(R.drawable.ic_gym)
    importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
}
private fun decode(bytes: ByteArray, maxPixels: Int): Bitmap? {
    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    val bound = max(opts.outWidth, opts.outHeight)
    if (bound <= 0 || bound > 20_000) return null
    var sample = 1
    while (bound / sample > maxPixels * 2) sample *= 2
    val source = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
    val longest = max(source.width, source.height)
    if (longest <= maxPixels) return source
    return Bitmap.createScaledBitmap(source, max(1, source.width * maxPixels / longest), max(1, source.height * maxPixels / longest), true).also { if (it !== source) source.recycle() }
}
private fun InputStream.readLimited(limit: Int): ByteArray {
    val sink = ByteArrayOutputStream(); val buf = ByteArray(8192)
    while (true) {
        val n = read(buf); if (n < 0) break
        require(sink.size() + n <= limit) { "This file is too large." }
        sink.write(buf, 0, n)
    }
    return sink.toByteArray()
}
