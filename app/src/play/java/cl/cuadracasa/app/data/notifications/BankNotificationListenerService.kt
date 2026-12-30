package cl.cuadracasa.app.data.notifications

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import cl.cuadracasa.app.core.runCatchingCancellable
import cl.cuadracasa.app.data.local.PreferencesRepository
import cl.cuadracasa.app.data.local.db.BankSuggestionDao
import cl.cuadracasa.app.data.local.db.BankSuggestionEntity
import cl.cuadracasa.app.di.IoDispatcher
import cl.cuadracasa.app.domain.logic.BankNotificationParser
import cl.cuadracasa.app.domain.model.SupportedBank
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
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

    @Inject
    @IoDispatcher
    lateinit var ioDispatcher: CoroutineDispatcher

    private lateinit var serviceScope: CoroutineScope

    @Volatile
    private var enabledBankIds: Set<String> = emptySet()

    @Volatile
    private var preferencesLoaded: Boolean = false

    override fun onCreate() {
        super.onCreate()
        serviceScope = CoroutineScope(SupervisorJob() + ioDispatcher)
        serviceScope.launch {
            preferencesRepository.enabledBankNotificationIdsFlow.collect { ids ->
                enabledBankIds = ids
                preferencesLoaded = true
            }
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (!::serviceScope.isInitialized) return
        val packageName = sbn?.packageName ?: return
        if (!SupportedBank.isKnownBankPackage(packageName)) return
        if (sbn.isOngoing) return
        val notification = sbn.notification ?: return
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return

        if (preferencesLoaded) {
            val bank = SupportedBank.findEnabledForPackage(packageName, enabledBankIds) ?: return
            serviceScope.launch {
                processNotification(bank, notification, sbn.postTime)
            }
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

    private suspend fun processNotification(
        bank: SupportedBank,
        notification: Notification,
        postTimeMillis: Long
    ) {
        val (title, text) = runCatching {
            val extras = notification.extras ?: return
            val extractedTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
            val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            val shortText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            extractedTitle to (bigText?.takeIf { it.isNotBlank() } ?: shortText)
        }.getOrNull() ?: return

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
        runCatchingCancellable {
            bankSuggestionDao.insertIgnore(entity)
            bankSuggestionDao.deleteOlderThan(now - RETENTION_MILLIS)
        }
    }

    override fun onDestroy() {
        if (::serviceScope.isInitialized) {
            serviceScope.cancel()
        }
        super.onDestroy()
    }

    companion object {
        private const val RETENTION_MILLIS = 14L * 24L * 60L * 60L * 1000L
    }
}
