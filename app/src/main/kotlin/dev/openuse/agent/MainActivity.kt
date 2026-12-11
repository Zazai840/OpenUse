package dev.openuse.agent

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Process
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs

/**
 * The phone's home screen: the waiting approval on top (one at a time; swipe right approves, swipe left asks, then denies),
 * the intent bar under it, and all apps one swipe up. The gate refuses agents any action in this window.
 */
class MainActivity : Activity() {
    private lateinit var inbox: Inbox
    private lateinit var warning: TextView
    private lateinit var inboxBox: LinearLayout
    private lateinit var field: EditText
    private lateinit var progress: TextView
    private lateinit var heldBox: LinearLayout
    private lateinit var drawer: LinearLayout
    private lateinit var appList: ListView
    private var apps = emptyList<AppEntry>()
    private var shown = emptyList<AppEntry>()
    private lateinit var speaker: Speaker
    private lateinit var flings: GestureDetector

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        inbox = InboxHolder.get(this)
        warning = TextView(this).apply {
            textSize = 14f; setTextColor(errorColor()); setPadding(0, dp(12), 0, dp(12)); minHeight = dp(48); gravity = Gravity.CENTER_VERTICAL
            setOnClickListener { startActivity(Intent(this@MainActivity, ReportActivity::class.java)) }
        }
        inboxBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        field = EditText(this).apply { hint = "Ask your phone"; setSingleLine(true); imeOptions = EditorInfo.IME_ACTION_SEND; minHeight = dp(48) }
        speaker = Speaker(this, { field.setText(it) }, { progress.text = it })
        val send = {
            if (TaskRunner.start(this, field.text.toString())) field.setText("")
            field.clearFocus()
            (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(field.windowToken, 0)
        }
        field.setOnEditorActionListener { _, id, _ -> if (id == EditorInfo.IME_ACTION_SEND) { send(); true } else false }
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(24), 0, 0)
            addView(field, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(Button(this@MainActivity).apply { text = "Speak"; isAllCaps = false; minHeight = dp(48); setOnClickListener { speaker.listen() } })
            addView(Button(this@MainActivity).apply { text = "Send"; isAllCaps = false; minHeight = dp(48); setOnClickListener { send() } })
        }
        progress = TextView(this).apply { textSize = 14f; setPadding(0, dp(8), 0, 0); setTextColor(mutedColor()) }
        heldBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val appsLink = TextView(this).apply {
            text = "Apps  ▴  swipe up"; textSize = 16f; gravity = Gravity.CENTER; minHeight = dp(56); setTextColor(mutedColor())
            setOnClickListener { openDrawer() }
        }
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(48), dp(16), dp(16))
            addView(warning); addView(inboxBox); addView(bar); addView(progress); addView(heldBox)
        }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(ScrollView(this@MainActivity).apply { addView(column) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(appsLink)
        }
        drawer = buildDrawer()
        setContentView(FrameLayout(this).apply {
            addView(page, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(drawer, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        })
        flings = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (e1 != null && vy < -1200 && abs(vy) > 2 * abs(vx) && e1.y - e2.y > dp(80)) openDrawer()
                return false
            }
        })
    }

    // The detector only watches; the views underneath still get every touch.
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (drawer.visibility != View.VISIBLE) flings.onTouchEvent(ev)
        return super.dispatchTouchEvent(ev)
    }

    override fun onResume() {
        super.onResume()
        Batches.ensure(this, Rules.load(filesDir))
        Summon.notify(this)
        TaskRunner.resumeHeld(this)
        inbox.onChange = { runOnUiThread { renderInbox() } }
        TaskRunner.onChange = { runOnUiThread { renderTask() } }
        val failing = Doctor.run(this).count { !it.ok }
        warning.text = if (failing == 0) "" else "$failing setup check${if (failing == 1) "" else "s"} failing. Tap for the report."
        warning.visibility = if (failing == 0) View.GONE else View.VISIBLE
        renderInbox(); renderTask()
    }

    override fun onPause() {
        inbox.onChange = null
        TaskRunner.onChange = null
        super.onPause()
    }

    override fun onDestroy() { speaker.destroy(); super.onDestroy() }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) = speaker.onPermission(grantResults)

    // Pressing Home while the drawer is open comes here, not to onCreate.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        closeDrawer()
    }

    // Back on the home screen does nothing; with the drawer open it closes the drawer.
    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { closeDrawer() }

    private fun renderTask() {
        progress.text = TaskRunner.lines.takeLast(4).joinToString("\n")
        heldBox.removeAllViews()
        TaskRunner.heldText(this)?.let { held ->
            heldBox.addView(TextView(this).apply { text = "Held until the Mac is back: ${held.take(80)}"; textSize = 14f; setTextColor(primaryColor()); setPadding(0, dp(8), 0, 0) })
            heldBox.addView(Button(this).apply { text = "Cancel"; isAllCaps = false; minHeight = dp(48); setOnClickListener { TaskRunner.cancelHeld(this@MainActivity) } })
        }
    }

    private fun renderInbox() {
        inboxBox.removeAllViews()
        val pending = Home.order(inbox.pending())
        if (pending.isEmpty()) {
            inboxBox.addView(TextView(this).apply { text = "Nothing is waiting for you."; textSize = 18f; setTextColor(mutedColor()); setPadding(0, dp(24), 0, dp(8)) })
        } else {
            inboxBox.addView(TextView(this).apply { text = if (pending.size == 1) "1 waiting" else "${pending.size} waiting"; textSize = 14f; setTextColor(mutedColor()) })
            card(pending.first())
        }
        // Undo is offered only where the phone can reverse it: nothing reads an agent-asked undo for calendar and clock items.
        for (item in inbox.all().filter { it.status == Status.DONE }) {
            inboxBox.addView(TextView(this).apply { text = "Done: ${item.preview}${item.failure?.let { " · undo failed: $it" } ?: ""}"; textSize = 14f; setTextColor(primaryColor()); setPadding(0, dp(12), 0, 0) })
            if (item.kind != "calendar" || item.undo != null) inboxBox.addView(Button(this).apply { text = "Undo"; isAllCaps = false; minHeight = dp(48); setOnClickListener { inbox.undo(item.id) } })
        }
        recentlyHandled()
    }

    private fun recentlyHandled() {
        val recent = inbox.all().filter { it.status !in setOf(Status.PENDING, Status.DONE) }.sortedByDescending { it.resolvedAt ?: it.createdAt }.take(5)
        if (recent.isEmpty()) return
        inboxBox.addView(TextView(this).apply { text = "Recently handled"; textSize = 14f; setTextColor(mutedColor()); setPadding(0, dp(16), 0, 0) })
        for (item in recent) inboxBox.addView(TextView(this).apply {
            val sent = if (item.status == Status.RAN) item.edited ?: item.preview else item.preview
            text = "${if (item.status == Status.RAN) (if (item.plan != null) "done" else "sent") else item.status.name.lowercase().replace('_', ' ')} · ${item.label.ifEmpty { item.kind }}${if (sent.isNotEmpty()) " · " + sent.take(60) else ""}${item.failure?.let { " · $it" } ?: ""}"
            textSize = 14f; setTextColor(mutedColor()); setPadding(0, dp(4), 0, 0)
        })
    }

    private fun card(item: Item) {
        val tint = GradientDrawable().apply { cornerRadius = dp(16).toFloat(); setColor(floating()) }
        val body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(16), dp(16), dp(16)); background = tint
            val urgent = item.expiresAt?.let { "Urgent, lapses ${DateUtils.getRelativeTimeSpanString(it)}" }
            if (urgent != null) addView(TextView(this@MainActivity).apply { text = urgent; textSize = 14f; setTextColor(errorColor()) })
            addView(TextView(this@MainActivity).apply { text = item.label; textSize = 20f; setTextColor(primaryColor()); setPadding(0, dp(4), 0, 0) })
            addView(TextView(this@MainActivity).apply { text = "${item.kind} · ${item.app}"; textSize = 14f; setTextColor(mutedColor()) })
            item.action?.let { a -> addView(TextView(this@MainActivity).apply { text = "${a.sender} wrote: ${a.shown}"; textSize = 14f; setTextColor(mutedColor()); setPadding(0, dp(12), 0, 0) }) }
            item.failure?.let { f -> addView(TextView(this@MainActivity).apply { text = "Not started: $f"; textSize = 14f; setTextColor(errorColor()); setPadding(0, dp(12), 0, 0) }) }
            if (item.preview.isNotEmpty()) addView(TextView(this@MainActivity).apply { text = item.preview; textSize = 16f; setTextColor(primaryColor()); setPadding(0, dp(12), 0, 0) })
            addView(TextView(this@MainActivity).apply { text = "Swipe right to approve, left to deny"; textSize = 12f; setTextColor(mutedColor()); setPadding(0, dp(12), 0, 0) })
        }
        body.setOnTouchListener(swipeListener(body, tint, item))
        inboxBox.addView(body, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(8), 0, 0) }
        // Equal shares of the row: wrapped content cut "Deny" in half on a narrow screen.
        fun choice(label: String, onClick: () -> Unit) = row.addView(Button(this).apply { text = label; isAllCaps = false; textSize = 14f; minWidth = 0; minimumWidth = 0; minHeight = dp(56); setOnClickListener { onClick() } }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        choice("Approve") { inbox.approve(item.id) }
        if (item.plan == null) choice("Edit") { edit(item) }
        choice("Deny") { inbox.deny(item.id) }
        inboxBox.addView(row)
    }

    private fun floating(): Int = TypedValue().let { tv -> theme.resolveAttribute(android.R.attr.colorBackgroundFloating, tv, true); tv.data }

    private fun swipeListener(card: View, tint: GradientDrawable, item: Item): View.OnTouchListener {
        var downX = 0f
        var dragging = false
        val slop = android.view.ViewConfiguration.get(this).scaledTouchSlop
        return View.OnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downX = e.rawX; dragging = false; true }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    if (!dragging && abs(dx) > slop) { dragging = true; v.parent.requestDisallowInterceptTouchEvent(true) }
                    if (dragging) {
                        card.translationX = dx
                        val strength = (abs(dx) / (card.width * Home.SWIPE_SHARE)).coerceIn(0f, 1f)
                        val edge = if (dx > 0) Color.rgb(0x1B, 0x8A, 0x3A) else Color.rgb(0xC6, 0x28, 0x28)
                        tint.setColor(blend(floating(), edge, strength * 0.5f))
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val decision = if (e.actionMasked == MotionEvent.ACTION_UP && dragging) Home.swipe(e.rawX - downX, card.width.toFloat()) else Home.Swipe.NONE
                    if (decision == Home.Swipe.APPROVE) card.animate().translationX(card.width.toFloat()).setDuration(160).withEndAction { inbox.approve(item.id) }.start()
                    else {
                        card.animate().translationX(0f).setDuration(160).start()
                        tint.setColor(floating())
                        if (decision == Home.Swipe.DENY) confirmDeny(item)
                    }
                    true
                }
                else -> false
            }
        }
    }

    private fun blend(a: Int, b: Int, t: Float): Int = Color.rgb(
        (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
        (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(),
        (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt())

    private fun confirmDeny(item: Item) {
        AlertDialog.Builder(this).setTitle("Deny this?").setMessage(item.label)
            .setPositiveButton("Deny") { _, _ -> inbox.deny(item.id) }
            .setNegativeButton("Keep it", null).show()
    }

    private fun edit(item: Item) {
        val input = EditText(this).apply { filters = arrayOf(android.text.InputFilter.LengthFilter(Inbox.MAX_PREVIEW)); setText(item.preview.removePrefix("Agent says: ")) }
        AlertDialog.Builder(this).setTitle("Edit").setView(input)
            .setPositiveButton(if (item.action != null) "Send" else "Save") { _, _ -> inbox.edit(item.id, input.text.toString()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun buildDrawer(): LinearLayout {
        val search = EditText(this).apply { hint = "Search apps"; setSingleLine(true); minHeight = dp(48) }
        appList = ListView(this).apply {
            setOnItemClickListener { _, _, i, _ -> shown.getOrNull(i)?.let(::launch) }
        }
        search.addTextChangedListener(object : android.text.TextWatcher {
            override fun afterTextChanged(s: android.text.Editable?) = showApps(s?.toString().orEmpty())
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
        })
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; visibility = View.GONE; isClickable = true
            setBackgroundColor(floating()); setPadding(dp(16), dp(48), dp(16), 0)
            addView(search); addView(appList)
            tag = search
        }
    }

    private fun showApps(query: String) {
        shown = Home.filterApps(apps, query)
        appList.adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, shown.map { it.label })
    }

    private fun openDrawer() {
        if (drawer.visibility == View.VISIBLE) return
        val launcher = getSystemService(LauncherApps::class.java)
        apps = launcher.getActivityList(null, Process.myUserHandle()).filter { it.componentName.packageName != packageName }
            .map { AppEntry(it.label.toString(), it.componentName.packageName, it.componentName.className) }
        (drawer.tag as EditText).setText("")
        showApps("")
        drawer.visibility = View.VISIBLE
        drawer.translationY = resources.displayMetrics.heightPixels.toFloat()
        drawer.animate().translationY(0f).setDuration(300).setInterpolator(android.view.animation.PathInterpolator(0.2f, 0f, 0f, 1f)).start()
    }

    private fun closeDrawer() {
        if (drawer.visibility != View.VISIBLE) return
        (getSystemService(Context.INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager).hideSoftInputFromWindow(drawer.windowToken, 0)
        drawer.animate().cancel()
        drawer.visibility = View.GONE
    }

    private fun launch(app: AppEntry) {
        closeDrawer()
        getSystemService(LauncherApps::class.java).startMainActivity(android.content.ComponentName(app.pkg, app.cls), Process.myUserHandle(), null, null)
    }
}
