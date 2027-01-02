package cl.cuadracasa.app.widget

import android.content.Context
import androidx.core.content.edit
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.state.PreferencesGlanceStateDefinition
import cl.cuadracasa.app.core.ValidationUtils
import cl.cuadracasa.app.core.runCatchingNonFatal
import cl.cuadracasa.app.di.IoDispatcher
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class CuadraCasaWidgetSnapshot(
    val userBalanceClp: Long? = null,
    val monthlyExpenseClp: Long? = null,
    val monthLabel: String = "",
    val householdName: String = ""
)

internal object CuadraCasaWidgetPrefsKeys {
    val HAS_DATA = booleanPreferencesKey("widget_has_data")
    val HAS_BALANCE = booleanPreferencesKey("widget_has_balance")
    val USER_BALANCE_CLP = longPreferencesKey("widget_user_balance_clp")
    val HAS_MONTHLY_EXPENSE = booleanPreferencesKey("widget_has_monthly_expense")
    val MONTHLY_EXPENSE_CLP = longPreferencesKey("widget_monthly_expense_clp")
    val MONTH_LABEL = stringPreferencesKey("widget_month_label")
    val HOUSEHOLD_NAME = stringPreferencesKey("widget_household_name")
}

internal fun Preferences.toWidgetSnapshotOrNull(): CuadraCasaWidgetSnapshot? {
    val hasData = this[CuadraCasaWidgetPrefsKeys.HAS_DATA] ?: return null
    if (!hasData) return CuadraCasaWidgetSnapshot()
    val balance = if (this[CuadraCasaWidgetPrefsKeys.HAS_BALANCE] == true) {
        this[CuadraCasaWidgetPrefsKeys.USER_BALANCE_CLP]
    } else {
        null
    }
    val expense = if (this[CuadraCasaWidgetPrefsKeys.HAS_MONTHLY_EXPENSE] == true) {
        this[CuadraCasaWidgetPrefsKeys.MONTHLY_EXPENSE_CLP]
    } else {
        null
    }
    return CuadraCasaWidgetSnapshot(
        userBalanceClp = balance,
        monthlyExpenseClp = expense,
        monthLabel = this[CuadraCasaWidgetPrefsKeys.MONTH_LABEL].orEmpty(),
        householdName = this[CuadraCasaWidgetPrefsKeys.HOUSEHOLD_NAME].orEmpty()
    )
}

internal fun formatWidgetBalance(balanceClp: Long?): String = when {
    balanceClp == null -> "—"
    balanceClp == 0L -> "Al día"
    balanceClp > 0L -> "+${ValidationUtils.formatClp(balanceClp)}"
    else -> "-${ValidationUtils.formatClp(abs(balanceClp))}"
}

internal fun formatWidgetBalanceCaption(balanceClp: Long?): String = when {
    balanceClp == null -> "Tu saldo"
    balanceClp == 0L -> "Sin deudas"
    balanceClp > 0L -> "A favor"
    else -> "Por pagar"
}

internal fun formatWidgetExpense(monthlyExpenseClp: Long?): String =
    monthlyExpenseClp?.let { ValidationUtils.formatClp(it) } ?: "—"

internal object CuadraCasaWidgetCache {
    private const val PREFS_NAME = "cuadracasa_widget_cache"
    private const val KEY_HAS_DATA = "has_data"
    private const val KEY_HAS_BALANCE = "has_balance"
    private const val KEY_BALANCE = "balance"
    private const val KEY_HAS_EXPENSE = "has_expense"
    private const val KEY_EXPENSE = "expense"
    private const val KEY_MONTH_LABEL = "month_label"
    private const val KEY_HOUSEHOLD = "household_name"

    fun save(context: Context, snapshot: CuadraCasaWidgetSnapshot) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            putBoolean(KEY_HAS_DATA, true)
            putBoolean(KEY_HAS_BALANCE, snapshot.userBalanceClp != null)
            putLong(KEY_BALANCE, snapshot.userBalanceClp ?: 0L)
            putBoolean(KEY_HAS_EXPENSE, snapshot.monthlyExpenseClp != null)
            putLong(KEY_EXPENSE, snapshot.monthlyExpenseClp ?: 0L)
            putString(KEY_MONTH_LABEL, snapshot.monthLabel)
            putString(KEY_HOUSEHOLD, snapshot.householdName)
        }
    }

    fun read(context: Context): CuadraCasaWidgetSnapshot {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        if (!prefs.getBoolean(KEY_HAS_DATA, false)) return CuadraCasaWidgetSnapshot()
        val balance = if (prefs.getBoolean(KEY_HAS_BALANCE, false)) {
            prefs.getLong(KEY_BALANCE, 0L)
        } else {
            null
        }
        val expense = if (prefs.getBoolean(KEY_HAS_EXPENSE, false)) {
            prefs.getLong(KEY_EXPENSE, 0L)
        } else {
            null
        }
        return CuadraCasaWidgetSnapshot(
            userBalanceClp = balance,
            monthlyExpenseClp = expense,
            monthLabel = prefs.getString(KEY_MONTH_LABEL, "").orEmpty(),
            householdName = prefs.getString(KEY_HOUSEHOLD, "").orEmpty()
        )
    }

    fun clear(context: Context) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit {
            clear()
        }
    }
}

internal class WidgetSnapshotDispatcher {
    @Volatile
    private var lastSucceededSnapshot: CuadraCasaWidgetSnapshot? = null

    @Volatile
    private var lastSucceededTargets: Set<Any>? = null

    fun reset() {
        lastSucceededSnapshot = null
        lastSucceededTargets = null
    }

    suspend fun dispatchIfChanged(
        snapshot: CuadraCasaWidgetSnapshot,
        targetKeys: Set<Any> = emptySet(),
        executeUpdate: suspend (CuadraCasaWidgetSnapshot) -> Unit
    ): Boolean {
        if (snapshot == lastSucceededSnapshot && targetKeys == lastSucceededTargets) return false
        val succeeded = runCatchingNonFatal {
            executeUpdate(snapshot)
            true
        } ?: false
        if (succeeded) {
            lastSucceededSnapshot = snapshot
            lastSucceededTargets = targetKeys
        }
        return succeeded
    }
}

@Singleton
class CuadraCasaWidgetUpdater private constructor(
    private val context: Context?,
    private val ioDispatcher: CoroutineDispatcher,
    private val onUpdateTest: ((CuadraCasaWidgetSnapshot) -> Unit)?,
    private val onClearTest: (() -> Unit)?
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        @IoDispatcher ioDispatcher: CoroutineDispatcher
    ) : this(
        context = context,
        ioDispatcher = ioDispatcher,
        onUpdateTest = null,
        onClearTest = null
    )

    internal constructor(
        ioDispatcher: CoroutineDispatcher,
        onUpdate: (CuadraCasaWidgetSnapshot) -> Unit = {},
        onClear: () -> Unit = {}
    ) : this(
        context = null,
        ioDispatcher = ioDispatcher,
        onUpdateTest = onUpdate,
        onClearTest = onClear
    )

    private val dispatcher = WidgetSnapshotDispatcher()
    private val updateMutex = Mutex()
    private var lastCachedSnapshot: CuadraCasaWidgetSnapshot? = null

    suspend fun updateSnapshot(snapshot: CuadraCasaWidgetSnapshot) = updateMutex.withLock {
        onUpdateTest?.let {
            it(snapshot)
            return@withLock
        }
        val appContext = context ?: return@withLock
        withContext(ioDispatcher) {
            if (snapshot != lastCachedSnapshot) {
                runCatchingNonFatal {
                    CuadraCasaWidgetCache.save(appContext, snapshot)
                    lastCachedSnapshot = snapshot
                }
            }
            val manager = GlanceAppWidgetManager(appContext)
            val glanceIds = runCatchingNonFatal {
                manager.getGlanceIds(CuadraCasaWidget::class.java)
            }.orEmpty()
            if (glanceIds.isEmpty()) {
                dispatcher.reset()
                return@withContext
            }
            dispatcher.dispatchIfChanged(
                snapshot = snapshot,
                targetKeys = glanceIds.toSet()
            ) { target ->
                val widget = CuadraCasaWidget()
                glanceIds.forEach { glanceId ->
                    updateAppWidgetState(
                        context = appContext,
                        definition = PreferencesGlanceStateDefinition,
                        glanceId = glanceId
                    ) { prefs ->
                        prefs.toMutablePreferences().apply {
                            this[CuadraCasaWidgetPrefsKeys.HAS_DATA] = true
                            this[CuadraCasaWidgetPrefsKeys.HAS_BALANCE] =
                                target.userBalanceClp != null
                            this[CuadraCasaWidgetPrefsKeys.USER_BALANCE_CLP] =
                                target.userBalanceClp ?: 0L
                            this[CuadraCasaWidgetPrefsKeys.HAS_MONTHLY_EXPENSE] =
                                target.monthlyExpenseClp != null
                            this[CuadraCasaWidgetPrefsKeys.MONTHLY_EXPENSE_CLP] =
                                target.monthlyExpenseClp ?: 0L
                            this[CuadraCasaWidgetPrefsKeys.MONTH_LABEL] = target.monthLabel
                            this[CuadraCasaWidgetPrefsKeys.HOUSEHOLD_NAME] = target.householdName
                        }
                    }
                    widget.update(appContext, glanceId)
                }
            }
        }
    }

    suspend fun clearSnapshot() = updateMutex.withLock {
        dispatcher.reset()
        lastCachedSnapshot = null
        onClearTest?.let {
            it()
            return@withLock
        }
        val appContext = context ?: return@withLock
        runCatchingNonFatal {
            withContext(ioDispatcher) {
                CuadraCasaWidgetCache.clear(appContext)
                val manager = GlanceAppWidgetManager(appContext)
                val glanceIds = manager.getGlanceIds(CuadraCasaWidget::class.java)
                if (glanceIds.isEmpty()) return@withContext
                val widget = CuadraCasaWidget()
                glanceIds.forEach { glanceId ->
                    updateAppWidgetState(
                        context = appContext,
                        definition = PreferencesGlanceStateDefinition,
                        glanceId = glanceId
                    ) { prefs ->
                        prefs.toMutablePreferences().apply {
                            clear()
                            // Marca borrado explícito para no caer en cachedFallback durante sesión activa
                            this[CuadraCasaWidgetPrefsKeys.HAS_DATA] = false
                        }
                    }
                    widget.update(appContext, glanceId)
                }
            }
        }
    }
}
