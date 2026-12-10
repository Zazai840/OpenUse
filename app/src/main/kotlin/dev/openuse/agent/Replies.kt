package dev.openuse.agent

import android.app.Notification
import android.app.Person
import android.app.RemoteInput
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Parcelable
import android.provider.ContactsContract

/** Reads active notifications and answers them through their own reply box, so no app's screen is driven. */
object Replies {
    /** How much of the message being answered is kept and compared; the owner sees the same text on the card. */
    const val SHOWN_MAX = 500
    private const val CONTACT_URI = "content://com.android.contacts/"

    private fun active() = AgentNotificationListener.instance?.activeNotifications.orEmpty()

    private fun replyInput(n: Notification) =
        n.actions.orEmpty().firstNotNullOfOrNull { a -> a.remoteInputs?.firstOrNull { it.allowFreeFormInput }?.let { a to it } }

    // A chat title is whatever the sender chose; only a person the app links to the owner's contacts counts as a saved contact.
    // Exactly one distinct name must resolve, so a mixed notification matches no rule.
    private fun contact(e: Bundle): String? {
        val resolver = AgentNotificationListener.instance?.contentResolver ?: return null
        val people = e.getParcelableArrayList(Notification.EXTRA_PEOPLE_LIST, Person::class.java).orEmpty() +
            Notification.MessagingStyle.Message.getMessagesFromBundleArray(e.getParcelableArray(Notification.EXTRA_MESSAGES, Parcelable::class.java)).mapNotNull { it.senderPerson }
        return people.mapNotNull { it.uri }.filter { it.startsWith(CONTACT_URI) }.mapNotNull { uri ->
            try { resolver.query(Uri.parse(uri), arrayOf(ContactsContract.Contacts.DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null } }
            catch (_: Exception) { null }
        }.distinct().singleOrNull()
    }

    fun notes(): List<Note> = active().sortedByDescending { it.postTime }.map { n ->
        val e = n.notification.extras
        Note(n.key, n.packageName, e.getCharSequence("android.title")?.toString().orEmpty(), e.getCharSequence("android.text")?.toString().orEmpty(),
            replyInput(n.notification) != null, e.getBoolean("android.isGroupConversation"), contact(e))
    }

    /**
     * Fires the reply box of the notification [key]. It must still be the same app, sender and message the owner read:
     * a chat app reuses a key for the next message, so a changed title or text means the draft answers something unseen.
     */
    fun send(key: String, pkg: String, sender: String, shown: String, text: String): String? {
        val listener = AgentNotificationListener.instance ?: return "notification access is off"
        val n = active().firstOrNull { it.key == key } ?: return "that notification is gone"
        val e = n.notification.extras
        if (n.packageName != pkg || e.getCharSequence("android.title")?.toString() != sender) return "that notification changed"
        if (e.getCharSequence("android.text")?.toString().orEmpty().take(SHOWN_MAX) != shown) return "a new message arrived"
        val (action, input) = replyInput(n.notification) ?: return "it no longer has a reply box"
        val results = Intent().also { RemoteInput.addResultsToIntent(arrayOf(input), it, Bundle().apply { putCharSequence(input.resultKey, text) }) }
        return try { action.actionIntent.send(listener, 0, results); null } catch (e: android.app.PendingIntent.CanceledException) { "the app cancelled its reply box" }
    }
}
