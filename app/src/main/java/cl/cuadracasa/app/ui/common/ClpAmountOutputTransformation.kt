package cl.cuadracasa.app.ui.common

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.insert
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier

private class SyncedTextValueHolder(var value: String)

/**
 * Formatea visualmente montos enteros en CLP con separador de miles chileno (ej. `53000` -> `53.000`)
 * y sumas rápidas inline (`12500+8900` -> `12.500+8.900`) usando [OutputTransformation] sin alterar
 * el texto real ni el cursor.
 */
object ClpAmountOutputTransformation : OutputTransformation {
    private val digitsOrPlusRegex = Regex("""^[\d+]+$""")

    override fun TextFieldBuffer.transformOutput() {
        val raw = asCharSequence().toString()
        applyDotInsertions(raw) { index -> insert(index, ".") }
    }

    internal fun formatExpressionWithDots(raw: String): String {
        val sb = StringBuilder(raw)
        applyDotInsertions(raw) { index -> sb.insert(index, '.') }
        return sb.toString()
    }

    internal fun applyDotInsertions(raw: String, onInsert: (index: Int) -> Unit) {
        if (raw.length <= 3 || !digitsOrPlusRegex.matches(raw)) return
        var segmentStart = 0
        var inserted = 0
        fun formatSegment(end: Int) {
            val len = end - segmentStart
            if (len <= 3) return
            val firstGroup = len % 3
            for (i in 1 until len) {
                if ((i - firstGroup) % 3 == 0) {
                    onInsert(segmentStart + i + inserted)
                    inserted++
                }
            }
        }
        for (i in raw.indices) {
            if (raw[i] == '+') {
                formatSegment(i)
                segmentStart = i + 1
            }
        }
        formatSegment(raw.length)
    }
}

@Composable
internal fun AmountOutlinedTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    formatClp: Boolean,
    keyboardOptions: KeyboardOptions,
    modifier: Modifier = Modifier,
    inputFilter: ((String) -> String)? = null,
    trailingIcon: (@Composable () -> Unit)? = null,
    supportingText: (@Composable () -> Unit)? = null
) {
    val state = rememberTextFieldState(initialText = value)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    val latestInputFilter by rememberUpdatedState(inputFilter)
    val lastSyncedValue = remember { SyncedTextValueHolder(value) }

    val inputTransformation = remember {
        InputTransformation {
            val filter = latestInputFilter ?: return@InputTransformation
            val current = asCharSequence().toString()
            val sanitized = filter(current)
            if (sanitized != current) {
                replace(0, length, sanitized)
            }
        }
    }

    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }
            .collect { current ->
                if (current != lastSyncedValue.value) {
                    lastSyncedValue.value = current
                    latestOnValueChange(current)
                }
            }
    }

    SideEffect(value) {
        if (value != lastSyncedValue.value && value != state.text.toString()) {
            lastSyncedValue.value = value
            state.setTextAndPlaceCursorAtEnd(value)
        }
    }

    OutlinedTextField(
        state = state,
        label = { Text(label) },
        trailingIcon = trailingIcon,
        supportingText = supportingText,
        inputTransformation = inputTransformation,
        outputTransformation = if (formatClp) ClpAmountOutputTransformation else null,
        keyboardOptions = keyboardOptions,
        lineLimits = TextFieldLineLimits.SingleLine,
        modifier = modifier
    )
}
