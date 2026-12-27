package cl.cuadracasa.app.ui.navigation

import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class TopBarLiveMetrics(
    val currentMonthLabel: String = "",
    val monthlyExpenseClp: Long? = null,
    val userNetBalanceClp: Long? = null,
    val canCopyPreviousBudget: Boolean = false
)

@Singleton
class TopBarStateRepository @Inject constructor() {

    private val _metrics = MutableStateFlow(TopBarLiveMetrics())
    val metrics: StateFlow<TopBarLiveMetrics> = _metrics.asStateFlow()

    fun updateFromResumen(currentMonthLabel: String, monthlyExpenseClp: Long) {
        _metrics.update { state ->
            state.copy(
                currentMonthLabel = currentMonthLabel,
                monthlyExpenseClp = monthlyExpenseClp
            )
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
        _metrics.value = TopBarLiveMetrics()
    }
}
