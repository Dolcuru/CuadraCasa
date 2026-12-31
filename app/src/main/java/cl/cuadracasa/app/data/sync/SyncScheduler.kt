package cl.cuadracasa.app.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import cl.cuadracasa.app.core.Constants
import cl.cuadracasa.app.di.ApplicationScope
import cl.cuadracasa.app.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

@Singleton
class SyncScheduler @Inject constructor(
    @param:ApplicationContext private val context: Context,
    @param:ApplicationScope private val applicationScope: CoroutineScope,
    @param:IoDispatcher private val ioDispatcher: CoroutineDispatcher
) {
    /**
     * Encola sincronización evitando encadenar múltiples ejecuciones idénticas cuando se
     * guardan varios movimientos sin conexión (`KEEP`). Si un worker ya está en curso y
     * llegan nuevos pendientes, este mismo encola la continuación con [enqueueFollowUpSync].
     */
    fun enqueueSync() {
        enqueue(ExistingWorkPolicy.KEEP)
    }

    internal fun enqueueFollowUpSync() {
        enqueue(ExistingWorkPolicy.APPEND_OR_REPLACE)
    }

    private fun enqueue(policy: ExistingWorkPolicy) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<SyncMovimientosWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60L, TimeUnit.SECONDS)
            .build()

        applicationScope.launch(ioDispatcher) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                Constants.SYNC_UNIQUE_WORK_NAME,
                policy,
                request
            )
        }
    }

    fun cancelSync() {
        applicationScope.launch(ioDispatcher) {
            WorkManager.getInstance(context).cancelUniqueWork(Constants.SYNC_UNIQUE_WORK_NAME)
        }
    }
}
