package dev.openuse.agent

import android.content.Context
import android.content.res.Configuration
import android.graphics.Color
import java.io.File

/** Text colours that keep AA contrast on the theme's own background in light and dark. */
fun Context.primaryColor(): Int = obtainStyledAttributes(intArrayOf(android.R.attr.textColorPrimary)).use { it.getColorStateList(0)!!.defaultColor }
fun Context.mutedColor(): Int = obtainStyledAttributes(intArrayOf(android.R.attr.textColorSecondary)).use { it.getColorStateList(0)!!.defaultColor }
private fun Context.night() = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
fun Context.errorColor(): Int = if (night()) Color.rgb(0xFF, 0x8A, 0x80) else Color.rgb(0xB7, 0x1C, 0x1C)
fun Context.okColor(): Int = if (night()) Color.rgb(0x81, 0xC7, 0x84) else Color.rgb(0x1B, 0x6E, 0x2E)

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
