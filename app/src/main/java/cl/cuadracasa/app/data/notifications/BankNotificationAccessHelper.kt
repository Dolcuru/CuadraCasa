package cl.cuadracasa.app.data.notifications

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat

object BankNotificationAccessHelper {
    private const val LISTENER_SERVICE_CLASS =
        "cl.cuadracasa.app.data.notifications.BankNotificationListenerService"

    fun isListenerServiceRegistered(context: Context): Boolean {
        val component = ComponentName(context.packageName, LISTENER_SERVICE_CLASS)
        return runCatching {
            context.packageManager.getServiceInfo(component, 0)
            true
        }.getOrDefault(false)
    }

    fun isNotificationAccessEnabled(context: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)

    fun createNotificationAccessSettingsIntent(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
}
