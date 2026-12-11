package dev.openuse.agent

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.io.File
import java.time.ZoneId

/** One inbox per process, shared by the MCP server, the screen and the batch alarm. */
object InboxHolder {
    @Volatile private var inbox: Inbox? = null

    fun get(ctx: Context): Inbox = inbox ?: synchronized(this) {
        inbox ?: Inbox(File(ctx.filesDir, "inbox.json"), FileAuditLog(File(ctx.filesDir, "audit.log")), onUrgent = { Notifier.urgent(ctx.applicationContext, it) }, runner = { a -> Replies.send(a.key, a.pkg, a.sender, a.shown, a.text) }, planRunner = { p -> PlanRunner.run(AndroidPlanner(ctx.applicationContext), p) },
            starter = { task -> if (TaskRunner.start(ctx, task)) null else "another task is running or held for the Mac; try again when it ends" }).also { inbox = it }
    }
}

object Notifier {
    private const val URGENT = "urgent"
    private const val BATCH = "batch"

    private fun post(ctx: Context, channel: String, importance: Int, id: Int, title: String, text: String) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(NotificationChannel(channel, if (channel == URGENT) "Urgent approvals" else "Approval batches", importance))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        nm.notify(id, Notification.Builder(ctx, channel).setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(text).setContentIntent(open).setAutoCancel(true).build())
    }

    // Approving from a notification would mean answering without reading the draft, so these only open the inbox.
    fun urgent(ctx: Context, item: Item) = post(ctx, URGENT, NotificationManager.IMPORTANCE_HIGH, 1000 + item.id, "Needs you soon: ${item.label}", item.preview.ifEmpty { item.app })
    fun batch(ctx: Context, digest: String) = post(ctx, BATCH, NotificationManager.IMPORTANCE_DEFAULT, 1, "Your inbox", digest)
}

/** Schedules the next batch notification. Inexact (a one-minute window) so no exact-alarm permission is needed. */
object Batches {
    private var scheduledFor: List<String>? = null

    /** Re-arms only when the owner's times changed, so calling it on every tool call is cheap. */
    @Synchronized
    fun ensure(ctx: Context, rules: Rules) {
        if (scheduledFor == rules.batchTimes) return
        scheduledFor = rules.batchTimes
        val alarms = ctx.getSystemService(AlarmManager::class.java)
        val pi = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, BatchReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val next = Inbox.nextBatch(System.currentTimeMillis(), rules.batchTimes, ZoneId.systemDefault())
        if (next == null) alarms.cancel(pi) else alarms.setWindow(AlarmManager.RTC_WAKEUP, next, 60_000, pi)
        Sweeps.arm(ctx, rules.batchTimes)
    }

    @Synchronized fun forget() { scheduledFor = null }
}

class BatchReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val inbox = InboxHolder.get(context)
        val notes = Sweeps.notes(context)
        val held = if (TaskRunner.heldText(context) == Sweeps.PROMPT) "sweep held, Mac off" else null
        Sweeps.digest(inbox.pending().size, Sweeps.doneSince(inbox.all(), notes.since), notes.email, notes.skipped ?: held)?.let { Notifier.batch(context, it) }
        notes.reset()
        Batches.forget()
        Batches.ensure(context, Rules.load(context.filesDir))
    }
}
