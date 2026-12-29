package cl.cuadracasa.app.data.local

import cl.cuadracasa.app.domain.model.BillSplitExpensePrefill
import cl.cuadracasa.app.domain.model.Movimiento
import cl.cuadracasa.app.ui.balances.MovimientoFilter
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DatosFilterRequest(
    val searchQuery: String,
    val month: String?,
    val filter: MovimientoFilter = MovimientoFilter.GASTOS,
    val payerEmail: String? = null
)

enum class AppShortcutAction(val targetExtraValue: String) {
    REGISTRAR("registrar"),
    PEGAR_COMPRA("pegar_compra"),
    SALDOS("saldos"),
    ESCANEAR_BOLETA("escanear_boleta");

    companion object {
        fun fromExtra(value: String?): AppShortcutAction? =
            entries.firstOrNull { it.targetExtraValue.equals(value?.trim(), ignoreCase = true) }
    }
}

/**
 * Canal ligero en memoria para solicitudes entre pestañas (drill-down a Datos por categoría,
 * selección de integrante en Balance personal, duplicación rápida hacia Registrar y atajos).
 */
@Singleton
class CrossTabNavigationRepository @Inject constructor() {

    private val _datosFilterRequest = MutableStateFlow<DatosFilterRequest?>(null)
    val datosFilterRequest: StateFlow<DatosFilterRequest?> = _datosFilterRequest.asStateFlow()

    private val _personalBalanceMemberRequest = MutableStateFlow<String?>(null)
    val personalBalanceMemberRequest: StateFlow<String?> =
        _personalBalanceMemberRequest.asStateFlow()

    private val _duplicateMovimientoRequest = MutableStateFlow<Movimiento?>(null)
    val duplicateMovimientoRequest: StateFlow<Movimiento?> =
        _duplicateMovimientoRequest.asStateFlow()

    private val _billSplitPrefillRequest = MutableStateFlow<BillSplitExpensePrefill?>(null)
    val billSplitPrefillRequest: StateFlow<BillSplitExpensePrefill?> =
        _billSplitPrefillRequest.asStateFlow()

    private val _shortcutAction = MutableStateFlow<AppShortcutAction?>(null)
    val shortcutAction: StateFlow<AppShortcutAction?> = _shortcutAction.asStateFlow()

    private val _autoPasteRequest = MutableStateFlow(false)
    val autoPasteRequest: StateFlow<Boolean> = _autoPasteRequest.asStateFlow()

    private val _openReceiptScannerRequest = MutableStateFlow(false)
    val openReceiptScannerRequest: StateFlow<Boolean> = _openReceiptScannerRequest.asStateFlow()

    fun requestDatosFilter(
        searchQuery: String,
        month: String?,
        filter: MovimientoFilter = MovimientoFilter.GASTOS,
        payerEmail: String? = null
    ) {
        _datosFilterRequest.value = DatosFilterRequest(
            searchQuery = searchQuery,
            month = month,
            filter = filter,
            payerEmail = payerEmail
        )
    }

    fun consumeDatosFilter(): DatosFilterRequest? {
        val current = _datosFilterRequest.value
        if (current != null) {
            _datosFilterRequest.value = null
        }
        return current
    }

    fun requestPersonalBalanceMember(memberEmail: String) {
        val cleaned = memberEmail.trim()
        if (cleaned.isNotBlank()) {
            _personalBalanceMemberRequest.value = cleaned
        }
    }

    fun consumePersonalBalanceMember(): String? {
        val current = _personalBalanceMemberRequest.value
        if (current != null) {
            _personalBalanceMemberRequest.value = null
        }
        return current
    }

    fun requestDuplicateMovimiento(movimiento: Movimiento) {
        _duplicateMovimientoRequest.value = movimiento
    }

    fun consumeDuplicateMovimiento(): Movimiento? {
        val current = _duplicateMovimientoRequest.value
        if (current != null) {
            _duplicateMovimientoRequest.value = null
        }
        return current
    }

    fun requestBillSplitPrefill(prefill: BillSplitExpensePrefill) {
        _billSplitPrefillRequest.value = prefill
    }

    fun consumeBillSplitPrefill(): BillSplitExpensePrefill? {
        val current = _billSplitPrefillRequest.value
        if (current != null) {
            _billSplitPrefillRequest.value = null
        }
        return current
    }

    fun requestShortcutAction(action: AppShortcutAction) {
        _shortcutAction.value = action
    }

    fun consumeShortcutAction(): AppShortcutAction? {
        val current = _shortcutAction.value
        if (current != null) {
            _shortcutAction.value = null
        }
        return current
    }

    fun requestAutoPasteFromClipboard() {
        _autoPasteRequest.value = true
    }

    fun consumeAutoPasteFromClipboard(): Boolean {
        val current = _autoPasteRequest.value
        if (current) {
            _autoPasteRequest.value = false
        }
        return current
    }

    fun requestOpenReceiptScanner() {
        _openReceiptScannerRequest.value = true
    }

    fun consumeOpenReceiptScanner(): Boolean {
        val current = _openReceiptScannerRequest.value
        if (current) {
            _openReceiptScannerRequest.value = false
        }
        return current
    }

    fun clear() {
        _datosFilterRequest.value = null
        _personalBalanceMemberRequest.value = null
        _duplicateMovimientoRequest.value = null
        _billSplitPrefillRequest.value = null
        _shortcutAction.value = null
        _autoPasteRequest.value = false
        _openReceiptScannerRequest.value = false
    }
}
