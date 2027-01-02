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
class SyncScheduler private constructor(
    private val context: Context?,
    private val applicationScope: CoroutineScope?,
    private val ioDispatcher: CoroutineDispatcher?,
    private val onEnqueueTest: ((ExistingWorkPolicy) -> Unit)?,
    private val onCancelTest: (() -> Unit)?
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @ApplicationScope applicationScope: CoroutineScope,
        @IoDispatcher ioDispatcher: CoroutineDispatcher
    ) : this(
        context = context,
        applicationScope = applicationScope,
        ioDispatcher = ioDispatcher,
        onEnqueueTest = null,
        onCancelTest = null
    )

    internal constructor(
        onEnqueue: (ExistingWorkPolicy) -> Unit = {},
        onCancel: () -> Unit = {}
    ) : this(
        context = null,
        applicationScope = null,
        ioDispatcher = null,
        onEnqueueTest = onEnqueue,
        onCancelTest = onCancel
    )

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
        onEnqueueTest?.let {
            it(policy)
            return
        }
        val appContext = context ?: return
        val scope = applicationScope ?: return
        val dispatcher = ioDispatcher ?: return

        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<SyncMovimientosWorker>()
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 60L, TimeUnit.SECONDS)
            .build()

        scope.launch(dispatcher) {
            WorkManager.getInstance(appContext).enqueueUniqueWork(
                Constants.SYNC_UNIQUE_WORK_NAME,
                policy,
                request
            )
        }
    }

    fun cancelSync() {
        onCancelTest?.let {
            it()
            return
        }
        val appContext = context ?: return
        val scope = applicationScope ?: return
        val dispatcher = ioDispatcher ?: return
        scope.launch(dispatcher) {
            WorkManager.getInstance(appContext).cancelUniqueWork(Constants.SYNC_UNIQUE_WORK_NAME)
        }
    }
}
