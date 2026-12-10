package dev.openuse.agent

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.os.Bundle
import android.text.format.DateUtils
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The inbox leads; the setup report sits under it. */
class MainActivity : Activity() {
    private lateinit var list: LinearLayout
    private lateinit var inbox: Inbox

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        inbox = InboxHolder.get(this)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(32, 120, 32, 48)
        }
        setContentView(ScrollView(this).apply { addView(list) })
    }

    // Re-run on every return so the report is current after the owner changes a setting.
    override fun onResume() {
        super.onResume()
        Batches.ensure(this, Rules.load(filesDir))
        Summon.notify(this)
        inbox.onChange = { list.post { render() } }
        render()
    }

    override fun onPause() {
        inbox.onChange = null
        super.onPause()
    }

    private fun render() {
        list.removeAllViews()
        text("OpenUse inbox", 24f)
        val all = inbox.all()
        val pending = all.filter { it.status == Status.PENDING }
        val done = all.filter { it.status == Status.DONE }
        if (pending.isEmpty() && done.isEmpty()) text("Nothing is waiting for you.", 16f, Color.GRAY)
        for (item in pending) pendingCard(item)
        for (item in done) {
            text("Done: ${item.preview}", 16f)
            button("Undo") { inbox.undo(item.id) }
        }
        val recent = all.filter { it.status !in setOf(Status.PENDING, Status.DONE) }.sortedByDescending { it.resolvedAt ?: it.createdAt }.take(8)
        if (recent.isNotEmpty()) {
            text("Recently handled", 18f, Color.GRAY)
            for (item in recent) text("${item.status.name.lowercase().replace('_', ' ')} · ${item.label.ifEmpty { item.kind }}${if (item.preview.isNotEmpty()) " · " + item.preview.take(60) else ""}", 14f, Color.GRAY, top = 8)
        }
        text("OpenUse doctor", 24f, top = 64)
        for (check in Doctor.run(this)) text((if (check.ok) "✓  " else "✗  ") + check.name, 18f, if (check.ok) Color.rgb(0x1B, 0x8A, 0x3A) else Color.rgb(0xC6, 0x28, 0x28))
    }

    private fun pendingCard(item: Item) {
        val urgent = item.expiresAt?.let { " · urgent, lapses ${DateUtils.getRelativeTimeSpanString(it)}" }.orEmpty()
        text("${item.label} (${item.kind}, ${item.app})$urgent", 18f, top = 40)
        if (item.preview.isNotEmpty()) text(item.preview, 16f, top = 8)
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        // Equal shares of the row: wrapped content cut "Deny" in half on a narrow screen.
        fun choice(label: String, onClick: () -> Unit) = row.addView(Button(this).apply { text = label; isAllCaps = false; textSize = 14f; minWidth = 0; minimumWidth = 0; setPadding(8, 16, 8, 16); setOnClickListener { onClick() } }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        choice("Approve") { inbox.approve(item.id) }
        choice("Edit") { edit(item) }
        choice("Deny") { inbox.deny(item.id) }
        list.addView(row)
    }

    private fun edit(item: Item) {
        val field = EditText(this).apply { setText(item.preview.removePrefix("Agent says: ")) }
        AlertDialog.Builder(this).setTitle("Edit").setView(field)
            .setPositiveButton("Save") { _, _ -> inbox.edit(item.id, field.text.toString()) }
            .setNegativeButton("Cancel", null).show()
    }

    private fun text(s: String, size: Float, color: Int? = null, top: Int = 24) = list.addView(TextView(this).apply {
        text = s; textSize = size; color?.let(::setTextColor); gravity = Gravity.START; setPadding(0, top, 0, 0)
    })

    private fun button(label: String, onClick: () -> Unit) = list.addView(Button(this).apply { text = label; setOnClickListener { onClick() } })
}
