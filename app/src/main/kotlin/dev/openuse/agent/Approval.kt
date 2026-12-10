package dev.openuse.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Asks the owner by notification; no answer, or notifications off, counts as Deny. */
class NotificationApprover(private val ctx: Context) : Approver {
    override fun ask(summary: String, timeoutSeconds: Long): Boolean {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return false
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Agent approvals", NotificationManager.IMPORTANCE_HIGH))
        val id = next.incrementAndGet()
        val answer = CompletableFuture<Boolean>()
        pending[id] = answer
        fun action(approve: Boolean) = PendingIntent.getBroadcast(
            ctx, id * 2 + if (approve) 1 else 0,
            Intent(ctx, ApprovalReceiver::class.java).putExtra(ID, id).putExtra(APPROVE, approve),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        nm.notify(id, Notification.Builder(ctx, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_alert)
            .setContentTitle("An agent wants to act")
            .setContentText(summary)
            .setStyle(Notification.BigTextStyle().bigText(summary))
            .addAction(Notification.Action.Builder(null, "Approve", action(true)).build())
            .addAction(Notification.Action.Builder(null, "Deny", action(false)).build())
            .setTimeoutAfter(timeoutSeconds * 1000)
            .build())
        return try { answer.get(timeoutSeconds, TimeUnit.SECONDS) } catch (_: Exception) { false } finally {
            pending.remove(id)
            nm.cancel(id)
        }
    }

    companion object {
        const val CHANNEL = "approvals"
        const val ID = "id"
        const val APPROVE = "approve"
        private val next = AtomicInteger()
        val pending = ConcurrentHashMap<Int, CompletableFuture<Boolean>>()
    }
}

class ApprovalReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        NotificationApprover.pending[intent.getIntExtra(NotificationApprover.ID, -1)]?.complete(intent.getBooleanExtra(NotificationApprover.APPROVE, false))
    }
}
