package cl.cuadracasa.app.ui.navigation

import cl.cuadracasa.app.core.DateTimeUtils
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class TopBarMonthOption(val mesAnio: String, val shortLabel: String, val fullLabel: String)

data class TopBarLiveMetrics(
    val currentMonthLabel: String = "",
    val monthlyExpenseClp: Long? = null,
    val userNetBalanceClp: Long? = null,
    val availableMonths: List<TopBarMonthOption> = emptyList(),
    val selectedResumenMonth: String = DateTimeUtils.currentMonthSantiago(),
    val canCopyPreviousBudget: Boolean = false
)

@Singleton
class TopBarStateRepository @Inject constructor() {

    private val _metrics = MutableStateFlow(TopBarLiveMetrics())
    val metrics: StateFlow<TopBarLiveMetrics> = _metrics.asStateFlow()

    fun updateFromResumen(
        currentMonthLabel: String,
        monthlyExpenseClp: Long,
        availableMonths: List<TopBarMonthOption>,
        selectedResumenMonth: String
    ) {
        _metrics.update { state ->
            state.copy(
                currentMonthLabel = currentMonthLabel,
                monthlyExpenseClp = monthlyExpenseClp,
                availableMonths = availableMonths,
                selectedResumenMonth = selectedResumenMonth
            )
        }
    }

    fun selectResumenMonth(mesAnio: String) {
        _metrics.update { state ->
            if (state.selectedResumenMonth ==
                mesAnio
            ) {
                state
            } else {
                state.copy(selectedResumenMonth = mesAnio)
            }
        }
    }

    fun updateUserBalance(balanceClp: Long?) {
        _metrics.update { state ->
            state.copy(userNetBalanceClp = balanceClp)
        }
    }

    fun updateBudgetCopyAvailability(canCopy: Boolean) {
        _metrics.update { state ->
            state.copy(canCopyPreviousBudget = canCopy)
        }
    }

    fun clear() {
        _metrics.value = TopBarLiveMetrics(
            selectedResumenMonth = DateTimeUtils.currentMonthSantiago()
        )
    }
}
