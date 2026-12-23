package cl.cuadracasa.app.data.notifications

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.db.BankSuggestionDao
import cl.cuadracasa.app.data.local.db.BankSuggestionEntity
import cl.cuadracasa.app.domain.logic.BankNotificationParser
import cl.cuadracasa.app.domain.model.SupportedBank
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Escucha localmente notificaciones solo de las aplicaciones bancarias habilitadas por el usuario.
 * Cualquier notificación de otra app se descarta en la primera línea sin leer ni guardar su texto.
 */
@AndroidEntryPoint
class BankNotificationListenerService : NotificationListenerService() {

    @Inject
    lateinit var preferencesRepository: PreferencesRepository

    @Inject
    lateinit var bankSuggestionDao: BankSuggestionDao

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile
    private var enabledBankIds: Set<String> = emptySet()

    @Volatile
    private var preferencesLoaded: Boolean = false

    override fun onCreate() {
        super.onCreate()
        serviceScope.launch {
            preferencesRepository.enabledBankNotificationIdsFlow.collect { ids ->
                enabledBankIds = ids
                preferencesLoaded = true
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val packageName = sbn?.packageName ?: return
        if (!SupportedBank.isKnownBankPackage(packageName)) return
        if (sbn.isOngoing) return
        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        if (preferencesLoaded) {
            val bank = SupportedBank.findEnabledForPackage(packageName, enabledBankIds) ?: return
            processNotification(bank, notification, sbn.postTime)
        } else {
            serviceScope.launch {
                val ids = preferencesRepository.getEnabledBankNotificationIds()
                enabledBankIds = ids
                preferencesLoaded = true
                val bank = SupportedBank.findEnabledForPackage(packageName, ids) ?: return@launch
                processNotification(bank, notification, sbn.postTime)
            }
        }
    }

    private fun processNotification(
        bank: SupportedBank,
        notification: Notification,
        postTimeMillis: Long
    ) {
        val extras = notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val shortText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val text = bigText?.takeIf { it.isNotBlank() } ?: shortText

        val parsed = BankNotificationParser.parse(
            bank = bank,
            title = title,
            text = text,
            postTimeMillis = postTimeMillis.takeIf { it > 0L } ?: System.currentTimeMillis()
        ) ?: return

        val now = System.currentTimeMillis()
        val entity = BankSuggestionEntity(
            bankId = parsed.bankId,
            bankName = parsed.bankName,
            descripcion = parsed.descripcion,
            moneda = parsed.moneda.code,
            montoOriginal = parsed.montoOriginal,
            fechaIso = parsed.fechaIso,
            dedupKey = parsed.dedupKey,
            detectedAt = now
        )
        serviceScope.launch {
            runCatching {
                bankSuggestionDao.insertIgnore(entity)
                bankSuggestionDao.deleteOlderThan(now - RETENTION_MILLIS)
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val RETENTION_MILLIS = 14L * 24L * 60L * 60L * 1000L
    }
}
