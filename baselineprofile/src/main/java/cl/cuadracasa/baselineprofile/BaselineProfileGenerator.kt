package cl.cuadracasa.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    @After
    fun clearAppState() {
        UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            .executeShellCommand("pm clear $PACKAGE_NAME")
    }

    @Test
    fun generateStartupProfile() {
        rule.collect(
            packageName = PACKAGE_NAME,
            maxIterations = 5,
            stableIterations = 2,
            includeInStartupProfile = true
        ) {
            pressHome()
            startActivityAndWait()
        }
    }

    @Test
    fun generateDemoJourneyProfile() {
        rule.collect(
            packageName = PACKAGE_NAME,
            maxIterations = 5,
            stableIterations = 2,
            includeInStartupProfile = false
        ) {
            pressHome()
            startActivityAndWait()

            val demoButton = device.wait(
                Until.findObject(By.textContains(DEMO_CTA_SUBSTRING)),
                WAIT_TIMEOUT_MS
            )
            if (demoButton != null) {
                demoButton.click()
                device.waitForIdle()
            }

            val startX = device.displayWidth / 2
            val startY = (device.displayHeight * 0.72).toInt()
            val endY = (device.displayHeight * 0.35).toInt()

            DEMO_TAB_LABELS.forEach { label ->
                val tab = device.wait(
                    Until.findObject(By.text(label)),
                    WAIT_TIMEOUT_MS
                )
                if (tab != null) {
                    (tab.parent ?: tab).click()
                    device.waitForIdle()
                }
                if (device.hasObject(By.scrollable(true))) {
                    device.swipe(startX, startY, startX, endY, 15)
                    device.waitForIdle()
                }
            }
        }
    }

    @Test
    fun generateMainProfile() {
        rule.collect(
            packageName = PACKAGE_NAME,
            maxIterations = 3,
            stableIterations = 1,
            includeInStartupProfile = false
        ) {
            pressHome()
            startActivityAndWait { intent ->
                intent.putExtra(EXTRA_BENCHMARK_SEED_MAIN, true)
            }

            // Esperar a que cargue la barra de navegación principal (Resumen)
            device.wait(Until.findObject(By.text("Registrar")), WAIT_TIMEOUT_MS)
            scrollIfScrollable()

            MAIN_BAR_TAB_LABELS.forEach { label ->
                val tab = device.wait(Until.findObject(By.text(label)), WAIT_TIMEOUT_MS)
                if (tab != null) {
                    (tab.parent ?: tab).click()
                    device.waitForIdle()
                    scrollIfScrollable()
                }
            }

            DRAWER_TAB_LABELS.forEach { label ->
                val menuButton = device.wait(
                    Until.findObject(By.desc(OPEN_MENU_CONTENT_DESC)),
                    WAIT_TIMEOUT_MS
                )
                if (menuButton != null) {
                    menuButton.click()
                    device.waitForIdle()
                    val drawerItem = device.wait(
                        Until.findObject(By.text(label)),
                        WAIT_TIMEOUT_MS
                    )
                    if (drawerItem != null) {
                        (drawerItem.parent ?: drawerItem).click()
                        device.waitForIdle()
                        scrollIfScrollable()
                    }
                }
            }
        }
    }

    private fun MacrobenchmarkScope.scrollIfScrollable() {
        if (device.hasObject(By.scrollable(true))) {
            val startX = device.displayWidth / 2
            val startY = (device.displayHeight * 0.72).toInt()
            val endY = (device.displayHeight * 0.35).toInt()
            device.swipe(startX, startY, startX, endY, 15)
            device.waitForIdle()
        }
    }

    private companion object {
        const val PACKAGE_NAME = "cl.cuadracasa.app"
        const val DEMO_CTA_SUBSTRING = "Explorar con datos de ejemplo"
        const val EXTRA_BENCHMARK_SEED_MAIN = "cl.cuadracasa.app.extra.BENCHMARK_SEED_MAIN"
        const val OPEN_MENU_CONTENT_DESC = "Abrir menú"
        const val WAIT_TIMEOUT_MS = 5_000L
        val DEMO_TAB_LABELS = listOf("Saldos", "Presupuesto", "Datos", "Resumen")
        val MAIN_BAR_TAB_LABELS = listOf("Registrar", "Saldos", "Presupuesto")
        val DRAWER_TAB_LABELS = listOf("Datos", "Dividir cuenta")
    }
}
