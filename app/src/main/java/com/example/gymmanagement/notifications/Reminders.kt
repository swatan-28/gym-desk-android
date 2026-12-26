package com.example.gymmanagement.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.*
import com.example.gymmanagement.R
import com.example.gymmanagement.activities.AuthActivity
import com.example.gymmanagement.activities.session
import com.example.gymmanagement.database.GymDb
import com.example.gymmanagement.repositories.GymRepository
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.concurrent.TimeUnit

object Reminders {
    private const val channel = "gym-reminders"
    private val descriptions = listOf("Memberships ending within 7 days", "Memberships ending within 3 days", "Expired memberships", "Pending fees", "Equipment maintenance due")
    fun schedule(context: Context) {
        val manager = WorkManager.getInstance(context)
        manager.enqueueUniquePeriodicWork("daily-gym-reminders", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ReminderWorker>(12, TimeUnit.HOURS).build())
        manager.enqueueUniqueWork("check-gym-reminders", ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<ReminderWorker>().build())
    }
    fun clear(context: Context) { context.getSystemService(NotificationManager::class.java).cancelAll() }
    internal fun deliver(context: Context) {
        val owner = context.session.getLong("owner", 0)
        if (owner == 0L || (Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)) return
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(channel, "Gym reminders", NotificationManager.IMPORTANCE_DEFAULT))
            if (manager.getNotificationChannel(channel).importance == NotificationManager.IMPORTANCE_NONE) return
        }
        GymDb(context).use { helper ->
            val repo = GymRepository(helper); val today = LocalDate.now()
            val mask = repo.profile(owner).number("reminders").toInt()
            val pendingIntent = PendingIntent.getActivity(context, 0, Intent(context, AuthActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            val tags = List(5) { mutableListOf<String>() }
            repo.members(owner, today).forEach { m ->
                if (!m.flag("archived") && m["end"].isNotBlank() && m["start"] <= today.toString()) {
                    val days = ChronoUnit.DAYS.between(today, LocalDate.parse(m["end"]))
                    val category = when (days) { in 4..7 -> 0; in 0..3 -> 1; in Long.MIN_VALUE..-1L -> 2; else -> -1 }
                    if (category >= 0) tags[category].add("membership:$category:${m.number("term_id")}")
                }
                if (m.number("pending") > 0) tags[3].add("fees:${m.id}:${today.toEpochDay() / 7}")
            }
            repo.equipment(owner).filter { it["condition"] != "Retired" && it["next_service"].isNotBlank() && it["next_service"] <= today.plusDays(7).toString() }
                .forEach { tags[4].add("equipment:${it.id}:${it["next_service"]}") }
            repo.transaction {
                if (context.session.getLong("owner", 0) != owner) return@transaction
                tags.forEachIndexed { type, candidates ->
                    if (mask and (1 shl type) != 0) {
                        val fresh = candidates.filter { tag -> repo.rows("SELECT id FROM notification_log WHERE owner=? AND tag=?", owner, tag).isEmpty() }
                        if (fresh.isNotEmpty()) {
                            val notification = NotificationCompat.Builder(context, channel).setSmallIcon(R.drawable.ic_visit)
                                .setContentTitle(descriptions[type]).setContentText("${fresh.size} to review in Gym Desk")
                                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setContentIntent(pendingIntent).setAutoCancel(true).build()
                            manager.notify(type + 1, notification)
                            fresh.forEach { tag -> repo.insert("notification_log", "owner" to owner, "tag" to tag) }
                        }
                    }
                }
            }
        }
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result = try { Reminders.deliver(applicationContext); Result.success() }
    catch (_: Exception) { if (runAttemptCount < 2) Result.retry() else Result.failure() }
}
