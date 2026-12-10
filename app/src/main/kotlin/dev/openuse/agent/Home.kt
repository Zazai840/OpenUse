package dev.openuse.agent

import java.io.File

/** Pure rules of the home screen, kept apart from the views so they can be tested without a device. */
object Home {
    enum class Swipe { APPROVE, DENY, NONE }

    /** A drag past this share of the card's width counts; anything shorter springs back. */
    const val SWIPE_SHARE = 0.35f

    fun swipe(dx: Float, width: Float): Swipe = when {
        width <= 0f -> Swipe.NONE
        dx >= width * SWIPE_SHARE -> Swipe.APPROVE
        dx <= -width * SWIPE_SHARE -> Swipe.DENY
        else -> Swipe.NONE
    }

    /** Urgent items first, soonest lapse first; everything else in the order it arrived. */
    fun order(pending: List<Item>): List<Item> =
        pending.sortedWith(compareBy<Item> { it.expiresAt == null }.thenBy { it.expiresAt ?: 0L }.thenBy { it.createdAt }.thenBy { it.id })

    fun filterApps(apps: List<AppEntry>, query: String): List<AppEntry> =
        apps.filter { query.isBlank() || it.label.contains(query.trim(), ignoreCase = true) }.sortedBy { it.label.lowercase() }
}

data class AppEntry(val label: String, val pkg: String, val cls: String)

/** The one task waiting for the Mac relay to come back. A file so it survives the app being stopped; a second task is refused rather than queued behind it. */
class HeldTask(private val file: File) {
    @Synchronized fun text(): String? = file.takeIf { it.exists() }?.readText()?.takeIf { it.isNotBlank() }

    /** False when a task is already held. */
    @Synchronized fun hold(task: String): Boolean {
        if (text() != null) return false
        file.writeText(task)
        return true
    }

    @Synchronized fun clear() { file.delete() }
}
