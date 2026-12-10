package dev.openuse.agent

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.view.Display
import android.view.accessibility.AccessibilityNodeInfo
import java.io.ByteArrayOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** The accessibility service seen as a Phone. All calls come from the MCP server's worker threads. */
class AndroidPhone(private val svc: AgentAccessibilityService) : Phone {
    private val executor = Executors.newSingleThreadExecutor()

    override fun foreground(): String? = svc.rootInActiveWindow?.packageName?.toString()

    // Top window first, so the first window containing a point is the one that receives the touch.
    private fun windows() = svc.windows.sortedByDescending { it.layer }

    override fun observe(): String {
        val out = StringBuilder()
        for (w in windows()) {
            val root = w.root ?: continue
            out.append("window ${root.packageName} ${Gate.oneLine(w.title?.toString() ?: "")}\n")
            val count = intArrayOf(0)
            dump(root, 1, out, count)
            if (count[0] >= MAX_NODES) out.append(Gate.TRUNCATED).append('\n')
        }
        return out.toString().ifEmpty { "no windows readable" }
    }

    private fun dump(n: AccessibilityNodeInfo, depth: Int, out: StringBuilder, count: IntArray) {
        if (!n.isVisibleToUser || count[0] >= MAX_NODES) return
        val text = if (n.isPassword) "•••" else n.text?.toString()
        val label = listOfNotNull(text, n.contentDescription?.toString()).joinToString(" / ")
        val r = Rect().also(n::getBoundsInScreen)
        val flags = listOfNotNull("clickable".takeIf { n.isClickable }, "editable".takeIf { n.isEditable }, "focused".takeIf { n.isFocused }, "heading".takeIf { n.isHeading }, "checked".takeIf { n.isChecked })
        val shown = label.isNotEmpty() || flags.isNotEmpty()
        if (shown) {
            count[0]++
            out.append("  ".repeat(depth)).append(Gate.oneLine(n.className?.toString()?.substringAfterLast('.').orEmpty())).append(" \"").append(Gate.oneLine(label.take(120))).append("\" [")
                .append("${r.left},${r.top},${r.right},${r.bottom}]").append(flags.joinToString("") { " $it" }).append('\n')
        }
        for (i in 0 until n.childCount) n.getChild(i)?.let { dump(it, if (shown) depth + 1 else depth, out, count) }
    }

    override fun targetAt(x: Int, y: Int): Target? {
        for (w in windows()) {
            val b = Rect().also(w::getBoundsInScreen)
            if (!b.contains(x, y)) continue
            val root = w.root ?: return Target(null, emptyList())
            val pkg = root.packageName?.toString()
            val hits = mutableListOf<AccessibilityNodeInfo>().also { hitsAt(root, x, y, it) }
            if (hits.isEmpty()) return Target(pkg, emptyList())
            return Target(pkg, hits.flatMap(::labelsFor).distinct(), hits.any { it.isPassword })
        }
        return null
    }

    // Every deepest node under the point, not just the first: sibling views overlap (a full-screen
    // container beside the real button), and the order the tree lists them in does not say which is on top.
    private fun hitsAt(n: AccessibilityNodeInfo, x: Int, y: Int, out: MutableList<AccessibilityNodeInfo>) {
        if (!Rect().also(n::getBoundsInScreen).contains(x, y)) return
        val before = out.size
        for (i in 0 until n.childCount) n.getChild(i)?.let { c -> if (c.isVisibleToUser) hitsAt(c, x, y, out) }
        if (out.size == before) out.add(n)
    }

    // Never truncated: the gate classifies every label, and a full-screen container listed first would push the real button's label out of a cap.
    // A tap lands on the nearest clickable ancestor, whose subtree holds the button's visible label.
    // With no clickable ancestor the point's own labels are all there is; walking a bare container's subtree would flag unrelated buttons.
    private fun labelsFor(hit: AccessibilityNodeInfo): List<String> {
        var n: AccessibilityNodeInfo? = hit
        repeat(6) { if (n?.isClickable == false) n = n?.parent }
        val button = n?.takeIf { it.isClickable }
        val out = mutableListOf<String>()
        fun walk(x: AccessibilityNodeInfo, d: Int) {
            listOfNotNull(x.text?.toString(), x.contentDescription?.toString(), x.viewIdResourceName).forEach(out::add)
            if (d < 4) for (i in 0 until x.childCount) x.getChild(i)?.let { walk(it, d + 1) }
        }
        if (button != null) walk(button, 0) else walk(hit, 4)
        return out
    }

    // Asked of the active app window: with the soft keyboard up, the keyboard's own window reports input focus.
    // refresh() bypasses the node cache: a gate or write read of the field must see the text just typed, not a cached copy.
    private fun focusedInput() = svc.rootInActiveWindow?.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)?.also { it.refresh() }

    override fun focusedField(): Target? {
        val n = focusedInput() ?: return null
        // The field's current text is left out: typing "send" must not make the next call a send.
        val current = if (n.isShowingHintText) "" else n.text?.toString().orEmpty()
        return Target(n.packageName?.toString(), listOfNotNull(n.hintText?.toString(), n.contentDescription?.toString(), n.viewIdResourceName), n.isPassword, current)
    }

    override fun tap(x: Int, y: Int) = gesture(Path().apply { moveTo(x.toFloat(), y.toFloat()) }, 50)

    override fun swipe(x1: Int, y1: Int, x2: Int, y2: Int, ms: Long) =
        gesture(Path().apply { moveTo(x1.toFloat(), y1.toFloat()); lineTo(x2.toFloat(), y2.toFloat()) }, ms.coerceIn(50, 5000))

    private fun gesture(path: Path, ms: Long): Boolean {
        val done = CountDownLatch(1)
        var ok = false
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, ms)).build()
        val posted = svc.dispatchGesture(g, object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(d: GestureDescription?) { ok = true; done.countDown() }
            override fun onCancelled(d: GestureDescription?) { done.countDown() }
        }, null)
        return posted && done.await(ms + 3000, TimeUnit.MILLISECONDS) && ok
    }

    override fun type(text: String, expectedCurrent: String): Boolean {
        val n = focusedInput() ?: return false
        val current = if (n.isShowingHintText) "" else n.text?.toString().orEmpty()
        // Reads right after a write can lag; without this check the gate's read and this one could differ and the written text escape the URL check.
        if (current != expectedCurrent) return false
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, current + text) }
        return n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
    }

    override fun back() = svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_BACK)
    override fun home() = svc.performGlobalAction(AccessibilityService.GLOBAL_ACTION_HOME)

    override fun screenshot(): Screenshot? {
        val done = CountDownLatch(1)
        var shot: Screenshot? = null
        svc.takeScreenshot(Display.DEFAULT_DISPLAY, executor, object : AccessibilityService.TakeScreenshotCallback {
            override fun onSuccess(r: AccessibilityService.ScreenshotResult) {
                val bmp = Bitmap.wrapHardwareBuffer(r.hardwareBuffer, r.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                r.hardwareBuffer.close()
                if (bmp != null) {
                    val out = ByteArrayOutputStream()
                    bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
                    shot = Screenshot(out.toByteArray(), bmp.width, bmp.height)
                }
                done.countDown()
            }
            override fun onFailure(code: Int) = done.countDown()
        })
        done.await(10, TimeUnit.SECONDS)
        return shot
    }

    override fun openApp(pkg: String, url: String?): Boolean {
        val intent = if (url != null) Intent(Intent.ACTION_VIEW, Uri.parse(url)).setPackage(pkg) else svc.packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) return false
        return try { svc.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: Exception) { false }
    }

    override fun listApps(): List<Pair<String, String>> {
        val pm = svc.packageManager
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(launcher, 0).map { it.activityInfo.packageName to it.loadLabel(pm).toString() }.distinct().sortedBy { it.second.lowercase() }
    }

    // OpenUse's own approval notifications are hidden so an agent cannot read how to answer them.
    override fun notifications(): List<Note> = Replies.notes().filter { it.pkg != svc.packageName }

    override fun reply(key: String, pkg: String, sender: String, shown: String, text: String) = Replies.send(key, pkg, sender, shown, text)

    override fun findContacts(name: String): List<String>? {
        if (svc.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) != android.content.pm.PackageManager.PERMISSION_GRANTED) return null
        val like = name.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        if (like.isEmpty()) return emptyList()
        val column = android.provider.ContactsContract.Contacts.DISPLAY_NAME
        return svc.contentResolver.query(android.provider.ContactsContract.Contacts.CONTENT_URI, arrayOf(column), "$column LIKE ? ESCAPE '\\'", arrayOf("%$like%"), column)
            ?.use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toList() }.orEmpty()
    }

    private companion object { const val MAX_NODES = 400 }
}
