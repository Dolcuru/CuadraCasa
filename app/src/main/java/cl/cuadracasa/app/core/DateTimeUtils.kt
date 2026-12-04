package cl.cuadracasa.app.core

import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

object DateTimeUtils {
    private val dateFormatter = DateTimeFormatter.ISO_LOCAL_DATE // YYYY-MM-DD
    private val monthFormatter = DateTimeFormatter.ofPattern("yyyy-MM")

    fun todaySantiago(): LocalDate = LocalDate.now(Constants.TIMEZONE_SANTIAGO)

    fun todayIsoSantiago(): String = todaySantiago().format(dateFormatter)

    fun currentMonthSantiago(): String =
        YearMonth.now(Constants.TIMEZONE_SANTIAGO).format(monthFormatter)

    fun previousMonthSantiago(currentMonth: String = currentMonthSantiago()): String =
        YearMonth.parse(currentMonth, monthFormatter).minusMonths(1).format(monthFormatter)

    /**
     * Deriva Mes_Anio (YYYY-MM) directamente desde la fecha seleccionada (YYYY-MM-DD)
     * usando America/Santiago como única fuente de verdad.
     */
    fun deriveMesAnio(fechaIso: String): String {
        val date = LocalDate.parse(fechaIso.trim(), dateFormatter)
        return YearMonth.from(date).format(monthFormatter)
    }

    fun formatLocalDate(date: LocalDate): String = date.format(dateFormatter)

    fun localDateFromUtcMillis(utcMillis: Long): LocalDate {
        // Material3 DatePicker devuelve el inicio del día seleccionado en UTC.
        return Instant.ofEpochMilli(utcMillis).atZone(java.time.ZoneOffset.UTC).toLocalDate()
    }

    fun utcMillisFromLocalDate(date: LocalDate): Long =
        date.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()

    fun nowUtcIso(): String = Instant.now().toString()

    /**
     * Devuelve true si remoteIso es estrictamente posterior a localIso.
     */
    fun isRemoteNewer(remoteIso: String?, localIso: String?): Boolean {
        val remote = remoteIso?.trim().orEmpty()
        val local = localIso?.trim().orEmpty()
        if (remote.isBlank()) return false
        if (local.isBlank()) return true
        return try {
            Instant.parse(remote).isAfter(Instant.parse(local))
        } catch (_: Exception) {
            remote > local
        }
    }
}
