package com.example.timeback.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.example.timeback.data.AndroidUsageSource
import com.example.timeback.domain.TimeFormatting
import kotlin.math.abs

class SmallBudgetWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            DpSize(110.dp, 44.dp),
            DpSize(180.dp, 58.dp),
            DpSize(220.dp, 80.dp),
        )
    )

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val initialSnapshot = WidgetSnapshotStore.load(context)

        provideContent {
            val liveSnapshot by WidgetSnapshotStore.snapshotFlow(context).collectAsState()
            val base = (liveSnapshot ?: initialSnapshot).let {
                val today = WidgetSnapshotStore.load(context).reportingDate
                it.forCurrentDay(today)
            }
            val hasAccessNow = AndroidUsageSource(context).hasUsageAccess()
            val effectivePermissionLost = base.permissionLost ||
                (base.hasConsent && !base.demoModeActive && !hasAccessNow)

            GlanceTheme {
                SmallBudgetContent(
                    context = context,
                    snapshot = base.copy(permissionLost = effectivePermissionLost),
                )
            }
        }
    }
}

@Composable
private fun SmallBudgetContent(
    context: Context,
    snapshot: WidgetSnapshot,
) {
    val size = LocalSize.current
    val compact = size.width < 215.dp
    val ringSize = if (compact) 32.dp else 38.dp

    val budget = snapshot.budgetMinutes
    val distractionMin = snapshot.distractionMinutes
    val isOver = budget != null && snapshot.hasClassifiedApps && distractionMin > budget
    val progress = when {
        snapshot.permissionLost -> 0f
        budget != null && snapshot.hasClassifiedApps -> (distractionMin.toFloat() / budget.toFloat()).coerceIn(0f, 1f)
        snapshot.totalMinutes > 0L -> 0.45f
        else -> 0f
    }

    val headline = when {
        snapshot.permissionLost -> "Reconnect Usage Access"
        !snapshot.hasConsent -> "Set up Timeback"
        snapshot.trackingPaused -> "Tracking paused"
        !snapshot.hasClassifiedApps && budget == null -> {
            if (snapshot.totalMinutes > 0L) TimeFormatting.formatCompactMinutes(snapshot.totalMinutes)
            else "Choose distractions"
        }
        !snapshot.hasClassifiedApps && budget != null -> "Choose distractions"
        budget != null -> {
            val delta = budget - distractionMin
            if (delta >= 0L) "$delta min left" else "${abs(delta)} min over"
        }
        else -> TimeFormatting.formatCompactMinutes(distractionMin)
    }

    val syncLabel = when {
        snapshot.demoModeActive -> "Demo"
        else -> WidgetRenderHelper.formatCompactTime(snapshot.lastSyncMs)
    }

    val subtitle = when {
        snapshot.permissionLost -> "Tap to grant"
        !snapshot.hasConsent -> "Tap to open"
        snapshot.trackingPaused -> "Paused · $syncLabel"
        !snapshot.hasClassifiedApps -> {
            if (snapshot.totalMinutes > 0L) "Total · $syncLabel"
            else "Tap to classify"
        }
        budget != null -> "${TimeFormatting.formatCompactMinutes(distractionMin)}/${budget}m · $syncLabel"
        else -> "Distraction · $syncLabel"
    }

    val cardClickAction = if (snapshot.permissionLost) {
        actionStartActivity(WidgetRenderHelper.openReconnectIntent(context))
    } else {
        actionStartActivity(WidgetRenderHelper.openTodayIntent(context))
    }

    val ringBitmap = WidgetRenderHelper.buildProgressRingBitmap(
        progressFraction = progress,
        isOverBudget = isOver,
        sizePx = 104,
    )

    Row(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(18.dp)
            .background(GlanceTheme.colors.surface)
            .clickable(cardClickAction)
            .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.Vertical.CenterVertically,
    ) {
        Box(
            modifier = GlanceModifier.size(ringSize),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                provider = ImageProvider(ringBitmap),
                contentDescription = "Budget progress ring",
                modifier = GlanceModifier.fillMaxSize(),
            )
            if (budget != null && snapshot.hasClassifiedApps && !snapshot.permissionLost) {
                val pct = ((distractionMin * 100f) / budget.toFloat()).toInt().coerceAtMost(999)
                Text(
                    text = "$pct%",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurface,
                        fontSize = if (compact) 8.sp else 10.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
            }
        }

        Spacer(modifier = GlanceModifier.width(6.dp))

        Column(modifier = GlanceModifier.defaultWeight()) {
            Text(
                text = headline,
                style = TextStyle(
                    color = if (isOver || snapshot.permissionLost) {
                        GlanceTheme.colors.error
                    } else {
                        GlanceTheme.colors.onSurface
                    },
                    fontSize = if (compact) 12.sp else 13.sp,
                    fontWeight = FontWeight.Bold,
                ),
                maxLines = 2,
            )
            Text(
                text = subtitle,
                style = TextStyle(
                    color = GlanceTheme.colors.onSurfaceVariant,
                    fontSize = if (compact) 9.sp else 10.sp,
                ),
                maxLines = 1,
            )
        }

        Spacer(modifier = GlanceModifier.width(4.dp))

        Box(
            modifier = GlanceModifier
                .size(22.dp)
                .cornerRadius(11.dp)
                .background(GlanceTheme.colors.secondaryContainer)
                .clickable(actionRunCallback<RefreshWidgetsAction>()),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "↻",
                style = TextStyle(
                    color = GlanceTheme.colors.onSecondaryContainer,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                ),
            )
        }
    }
}

class SmallBudgetWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = SmallBudgetWidget()
}
