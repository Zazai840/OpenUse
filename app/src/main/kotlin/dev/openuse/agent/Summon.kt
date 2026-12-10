package dev.openuse.agent

import android.Manifest
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.service.quicksettings.TileService
import android.service.voice.VoiceInteractionService
import android.service.voice.VoiceInteractionSession
import android.service.voice.VoiceInteractionSessionService
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

/** The standing notification: always in the shade, a reply field to state a task, and the latest progress under it. */
object Summon {
    private const val CHANNEL = "summon"
    private const val ID = 2
    const val TASK_KEY = "task"

    fun notify(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        if (!nm.areNotificationsEnabled()) return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Ask OpenUse", NotificationManager.IMPORTANCE_LOW))
        val reply = PendingIntent.getBroadcast(ctx, 0, Intent(ctx, TaskReceiver::class.java), PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val input = RemoteInput.Builder(TASK_KEY).setLabel("Ask OpenUse").build()
        val open = PendingIntent.getActivity(ctx, 1, Intent(ctx, PanelActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val status = TaskRunner.lines.lastOrNull() ?: "Type a request for your phone."
        nm.notify(ID, Notification.Builder(ctx, CHANNEL).setSmallIcon(android.R.drawable.ic_menu_send)
            .setContentTitle(if (TaskRunner.running) "OpenUse is working" else "Ask OpenUse")
            .setContentText(status).setStyle(Notification.BigTextStyle().bigText(status))
            .setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
            .addAction(Notification.Action.Builder(null, "Ask…", reply).addRemoteInput(input).build()).build())
    }
}

class TaskReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val text = RemoteInput.getResultsFromIntent(intent)?.getCharSequence(Summon.TASK_KEY)?.toString().orEmpty()
        if (!TaskRunner.start(context, text)) Summon.notify(context)
    }
}

/** Quick Settings tile: one tap opens the panel. */
class SummonTile : TileService() {
    override fun onClick() {
        val open = Intent(this, PanelActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (android.os.Build.VERSION.SDK_INT >= 34) startActivityAndCollapse(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE))
        else @Suppress("DEPRECATION") startActivityAndCollapse(open)
    }
}

/** The assistant gesture (hold power, or swipe from a corner) once OpenUse holds the assistant role. */
class OpenUseInteractionService : VoiceInteractionService()

/** Android refuses a voice interaction service without one. Speech to text is the panel's Speak button, not this. */
class OpenUseRecognitionService : android.speech.RecognitionService() {
    override fun onStartListening(recognizerIntent: Intent?, listener: Callback?) { listener?.error(SpeechRecognizer.ERROR_CLIENT) }
    override fun onCancel(listener: Callback?) = Unit
    override fun onStopListening(listener: Callback?) = Unit
}

class OpenUseSessionService : VoiceInteractionSessionService() {
    override fun onNewSession(args: Bundle?): VoiceInteractionSession = object : VoiceInteractionSession(this) {
        override fun onShow(args: Bundle?, showFlags: Int) {
            startAssistantActivity(Intent(this@OpenUseSessionService, PanelActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            hide()
        }
    }
}

/** Type or speak a task, and watch it run. Speech never sends by itself: the owner reads the text first. */
class PanelActivity : Activity() {
    private lateinit var field: EditText
    private lateinit var log: TextView
    private lateinit var speaker: Speaker

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        field = EditText(this).apply { hint = "What should your phone do?"; setSingleLine(false) }
        log = TextView(this).apply { textSize = 16f; setPadding(0, 32, 0, 0) }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun choice(label: String, onClick: () -> Unit) = row.addView(Button(this).apply { text = label; isAllCaps = false; setOnClickListener { onClick() } }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        speaker = Speaker(this, { field.setText(it) }, { log.text = it })
        choice("Speak") { speaker.listen() }
        choice("Send") { if (TaskRunner.start(this, field.text.toString())) field.setText("") }
        setContentView(ScrollView(this).apply {
            addView(LinearLayout(this@PanelActivity).apply {
                orientation = LinearLayout.VERTICAL; gravity = Gravity.START; setPadding(32, 120, 32, 48)
                addView(TextView(this@PanelActivity).apply { text = "Ask OpenUse"; textSize = 24f })
                addView(field); addView(row); addView(log)
            })
        })
    }

    override fun onResume() { super.onResume(); TaskRunner.onChange = { runOnUiThread { render() } }; render() }
    override fun onPause() { TaskRunner.onChange = null; super.onPause() }
    override fun onDestroy() { speaker.destroy(); super.onDestroy() }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) = speaker.onPermission(grantResults)

    private fun render() { log.text = TaskRunner.lines.joinToString("\n") }

}
