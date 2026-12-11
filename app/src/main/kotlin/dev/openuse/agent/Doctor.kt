package dev.openuse.agent

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import rikka.shizuku.Shizuku

data class Check(val name: String, val ok: Boolean)

/** The same grants `setup.sh doctor` reads from the Mac, read from inside the app. */
object Doctor {
    const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
    private const val SHIZUKU_PERMISSION = "moe.shizuku.manager.permission.API_V23"

    fun run(context: Context): List<Check> {
        val resolver = context.contentResolver
        val accessibility = Settings.Secure.getString(resolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        val listeners = Settings.Secure.getString(resolver, "enabled_notification_listeners")
        val shizukuInstalled = try {
            context.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        }
        val assistant = Settings.Secure.getString(resolver, "voice_interaction_service")
        return listOf(
            Check("Accessibility service enabled", listsComponent(accessibility, context, AgentAccessibilityService::class.java)),
            Check("Notification access granted", listsComponent(listeners, context, AgentNotificationListener::class.java)),
            Check("Notifications allowed", context.getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled()),
            Check("OpenUse is the phone's assistant", listsComponent(assistant, context, OpenUseInteractionService::class.java)),
            Check("OpenUse is the home app", context.getSystemService(android.app.role.RoleManager::class.java).isRoleHeld(android.app.role.RoleManager.ROLE_HOME)),
            Check("Shizuku installed", shizukuInstalled),
            Check("Shizuku bridge running", Shizuku.pingBinder()),
            Check("Contacts access granted", context.checkSelfPermission(android.Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED),
            Check("Calendar access granted", listOf(android.Manifest.permission.READ_CALENDAR, android.Manifest.permission.WRITE_CALENDAR).all { context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }),
            Check(
                "Shizuku permission granted to OpenUse",
                context.checkSelfPermission(SHIZUKU_PERMISSION) == PackageManager.PERMISSION_GRANTED,
            ),
        )
    }

    // Settings store the component in its short form (pkg/.Class) or its full form, depending on who wrote it.
    private fun listsComponent(setting: String?, context: Context, cls: Class<*>): Boolean {
        val component = ComponentName(context, cls)
        return setting.orEmpty().split(':').any {
            it == component.flattenToString() || it == component.flattenToShortString()
        }
    }
}
