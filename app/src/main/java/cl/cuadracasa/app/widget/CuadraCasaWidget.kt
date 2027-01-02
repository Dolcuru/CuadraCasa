package cl.cuadracasa.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.material3.ColorProviders
import androidx.glance.state.PreferencesGlanceStateDefinition
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import cl.cuadracasa.app.MainActivity
import cl.cuadracasa.app.R
import cl.cuadracasa.app.data.local.AppShortcutAction
import cl.cuadracasa.app.ui.theme.DarkColorScheme
import cl.cuadracasa.app.ui.theme.DarkNegativeRed
import cl.cuadracasa.app.ui.theme.DarkPositiveGreen
import cl.cuadracasa.app.ui.theme.LightColorScheme
import cl.cuadracasa.app.ui.theme.NegativeRed
import cl.cuadracasa.app.ui.theme.PositiveGreen
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val FallbackWidgetColors = ColorProviders(
    light = LightColorScheme,
    dark = DarkColorScheme
)
private val WidgetPositive = ColorProvider(day = PositiveGreen, night = DarkPositiveGreen)
private val WidgetNegative = ColorProvider(day = NegativeRed, night = DarkNegativeRed)

class CuadraCasaWidget @JvmOverloads constructor(
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            DpSize(180.dp, 70.dp),
            DpSize(250.dp, 70.dp),
            DpSize(250.dp, 120.dp)
        )
    )

    override val stateDefinition = PreferencesGlanceStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val cachedFallback = withContext(ioDispatcher) {
            CuadraCasaWidgetCache.read(context)
        }
        provideContent {
            val prefs = currentState<Preferences>()
            val snapshot = prefs.toWidgetSnapshotOrNull() ?: cachedFallback
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                GlanceTheme {
                    CuadraCasaWidgetContent(snapshot = snapshot)
                }
            } else {
                GlanceTheme(colors = FallbackWidgetColors) {
                    CuadraCasaWidgetContent(snapshot = snapshot)
                }
            }
        }
    }

    override fun onCompositionError(
        context: Context,
        glanceId: GlanceId,
        appWidgetId: Int,
        throwable: Throwable
    ) {
        val rv = RemoteViews(context.packageName, R.layout.widget_error_fallback)
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            appWidgetId,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        rv.setOnClickPendingIntent(R.id.widget_fallback_root, pendingIntent)
        AppWidgetManager.getInstance(context).updateAppWidget(appWidgetId, rv)
    }
}

@Composable
private fun CuadraCasaWidgetContent(snapshot: CuadraCasaWidgetSnapshot) {
    val context = LocalContext.current
    val size = LocalSize.current
    val isCompactHeight = size.height < 110.dp
    val isNarrowCompact = size.width < 240.dp

    val openAppIntent = buildShortcutIntent(context, AppShortcutAction.SALDOS)
    val registerIntent = buildShortcutIntent(context, AppShortcutAction.REGISTRAR)
    val receiptIntent = buildShortcutIntent(context, AppShortcutAction.ESCANEAR_BOLETA)

    val colors = GlanceTheme.colors
    val balanceColor = when {
        snapshot.userBalanceClp == null || snapshot.userBalanceClp == 0L -> colors.onSurface
        snapshot.userBalanceClp > 0L -> WidgetPositive
        else -> WidgetNegative
    }
    val balanceValue = formatWidgetBalance(snapshot.userBalanceClp)
    val balanceCaption = formatWidgetBalanceCaption(snapshot.userBalanceClp)

    if (isCompactHeight) {
        Row(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(colors.widgetBackground)
                .cornerRadius(20.dp)
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(
                modifier = GlanceModifier
                    .defaultWeight()
                    .clickable(actionStartActivity(openAppIntent))
            ) {
                Text(
                    text = balanceCaption,
                    style = TextStyle(
                        color = colors.onSurfaceVariant,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1
                )
                Text(
                    text = balanceValue,
                    style = TextStyle(
                        color = balanceColor,
                        fontSize = if (isNarrowCompact) 16.sp else 18.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1
                )
            }
            Spacer(modifier = GlanceModifier.width(6.dp))
            WidgetActionPill(
                label = if (isNarrowCompact) {
                    null
                } else {
                    context.getString(R.string.widget_action_expense_short)
                },
                contentDescription = context.getString(R.string.widget_action_register_a11y),
                iconRes = R.drawable.ic_shortcut_registrar,
                isPrimary = true,
                onClick = actionStartActivity(registerIntent)
            )
            Spacer(modifier = GlanceModifier.width(6.dp))
            WidgetActionPill(
                label = if (isNarrowCompact) {
                    null
                } else {
                    context.getString(R.string.widget_action_receipt_short)
                },
                contentDescription = context.getString(R.string.widget_action_receipt_a11y),
                iconRes = R.drawable.ic_shortcut_boleta,
                isPrimary = false,
                onClick = actionStartActivity(receiptIntent)
            )
        }
    } else {
        val headerTitle = snapshot.householdName.ifBlank { context.getString(R.string.app_name) }
        val expenseLabel = if (snapshot.monthLabel.isNotBlank()) {
            context.getString(R.string.widget_expense_month_label, snapshot.monthLabel)
        } else {
            context.getString(R.string.widget_expense_month_fallback)
        }

        Column(
            modifier = GlanceModifier
                .fillMaxSize()
                .background(colors.widgetBackground)
                .cornerRadius(22.dp)
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .clickable(actionStartActivity(openAppIntent)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = headerTitle,
                    modifier = GlanceModifier.defaultWeight(),
                    style = TextStyle(
                        color = colors.onSurfaceVariant,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    ),
                    maxLines = 1
                )
                if (snapshot.monthLabel.isNotBlank()) {
                    Text(
                        text = snapshot.monthLabel,
                        style = TextStyle(
                            color = colors.onSurfaceVariant,
                            fontSize = 11.sp
                        ),
                        maxLines = 1
                    )
                }
            }

            Spacer(modifier = GlanceModifier.height(4.dp))

            Row(
                modifier = GlanceModifier
                    .fillMaxWidth()
                    .clickable(actionStartActivity(openAppIntent)),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = GlanceModifier.defaultWeight()) {
                    Text(
                        text = balanceCaption,
                        style = TextStyle(
                            color = colors.onSurfaceVariant,
                            fontSize = 11.sp
                        ),
                        maxLines = 1
                    )
                    Text(
                        text = balanceValue,
                        style = TextStyle(
                            color = balanceColor,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }
                Spacer(modifier = GlanceModifier.width(8.dp))
                Column(
                    modifier = GlanceModifier.defaultWeight(),
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = expenseLabel,
                        style = TextStyle(
                            color = colors.onSurfaceVariant,
                            fontSize = 11.sp
                        ),
                        maxLines = 1
                    )
                    Text(
                        text = formatWidgetExpense(snapshot.monthlyExpenseClp),
                        style = TextStyle(
                            color = colors.onSurface,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold
                        ),
                        maxLines = 1
                    )
                }
            }

            Spacer(modifier = GlanceModifier.height(8.dp))

            Row(
                modifier = GlanceModifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                WidgetActionPill(
                    label = context.getString(R.string.widget_action_register),
                    contentDescription = context.getString(R.string.widget_action_register_a11y),
                    iconRes = R.drawable.ic_shortcut_registrar,
                    isPrimary = true,
                    modifier = GlanceModifier.defaultWeight(),
                    onClick = actionStartActivity(registerIntent)
                )
                Spacer(modifier = GlanceModifier.width(8.dp))
                WidgetActionPill(
                    label = context.getString(R.string.widget_action_receipt_short),
                    contentDescription = context.getString(R.string.widget_action_receipt_a11y),
                    iconRes = R.drawable.ic_shortcut_boleta,
                    isPrimary = false,
                    modifier = GlanceModifier.defaultWeight(),
                    onClick = actionStartActivity(receiptIntent)
                )
            }
        }
    }
}

@Composable
private fun WidgetActionPill(
    label: String?,
    contentDescription: String,
    iconRes: Int,
    isPrimary: Boolean,
    onClick: androidx.glance.action.Action,
    modifier: GlanceModifier = GlanceModifier
) {
    val colors = GlanceTheme.colors
    val bgColor = if (isPrimary) colors.primary else colors.secondaryContainer
    val fgColor = if (isPrimary) colors.onPrimary else colors.onSecondaryContainer
    Row(
        modifier = modifier
            .height(34.dp)
            .background(bgColor)
            .cornerRadius(12.dp)
            .clickable(onClick)
            .padding(horizontal = if (label == null) 9.dp else 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(
            provider = ImageProvider(iconRes),
            contentDescription = if (label == null) contentDescription else null,
            modifier = GlanceModifier.size(16.dp),
            colorFilter = ColorFilter.tint(fgColor)
        )
        if (label != null) {
            Spacer(modifier = GlanceModifier.width(5.dp))
            Text(
                text = label,
                style = TextStyle(
                    color = fgColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                ),
                maxLines = 1
            )
        }
    }
}

private fun buildShortcutIntent(context: Context, action: AppShortcutAction): Intent =
    Intent(context, MainActivity::class.java).apply {
        this.action = MainActivity.ACTION_SHORTCUT
        putExtra(MainActivity.EXTRA_SHORTCUT_TARGET, action.targetExtraValue)
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
