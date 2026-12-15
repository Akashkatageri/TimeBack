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
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.example.timeback.data.AndroidUsageSource
import com.example.timeback.domain.TimeFormatting

class WideDistractionsWidget : GlanceAppWidget() {

    override val sizeMode: SizeMode = SizeMode.Responsive(
        setOf(
            DpSize(160.dp, 64.dp),
            DpSize(220.dp, 110.dp),
            DpSize(260.dp, 150.dp),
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
                WideDistractionsContent(
                    context = context,
                    snapshot = base.copy(permissionLost = effectivePermissionLost),
                )
            }
        }
    }
}

@Composable
private fun WideDistractionsContent(
    context: Context,
    snapshot: WidgetSnapshot,
) {
    val size = LocalSize.current
    val short = size.height < 95.dp
    val compact = size.width < 210.dp

    val headerClickAction = if (snapshot.permissionLost) {
        actionStartActivity(WidgetRenderHelper.openReconnectIntent(context))
    } else {
        actionStartActivity(WidgetRenderHelper.openTodayIntent(context))
    }

    val syncText = when {
        snapshot.demoModeActive && snapshot.lastSyncMs == null -> "Demo sample"
        snapshot.demoModeActive -> "Demo · ${WidgetRenderHelper.formatCompactTime(snapshot.lastSyncMs)}"
        else -> WidgetRenderHelper.formatLastSync(snapshot.lastSyncMs)
    }

    Column(
        modifier = GlanceModifier
            .fillMaxSize()
            .cornerRadius(18.dp)
            .background(GlanceTheme.colors.surface)
            .clickable(headerClickAction)
            .padding(horizontal = if (compact) 8.dp else 10.dp, vertical = if (short) 6.dp else 10.dp),
    ) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.Vertical.CenterVertically,
        ) {
            Column(modifier = GlanceModifier.defaultWeight()) {
                Text(
                    text = when {
                        snapshot.permissionLost -> "Reconnect Usage Access"
                        snapshot.demoModeActive -> "Top distractions"
                        else -> "Top distractions"
                    },
                    style = TextStyle(
                        color = if (snapshot.permissionLost) {
                            GlanceTheme.colors.error
                        } else {
                            GlanceTheme.colors.onSurface
                        },
                        fontSize = if (short) 11.sp else 13.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                    maxLines = 1,
                )
                if (!short) {
                    Text(
                        text = syncText,
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurfaceVariant,
                            fontSize = 10.sp,
                        ),
                        maxLines = 1,
                    )
                }
            }
            Box(
                modifier = GlanceModifier
                    .size(if (short) 20.dp else 24.dp)
                    .cornerRadius(12.dp)
                    .background(GlanceTheme.colors.secondaryContainer)
                    .clickable(actionRunCallback<RefreshWidgetsAction>()),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "↻",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSecondaryContainer,
                        fontSize = if (short) 11.sp else 13.sp,
                        fontWeight = FontWeight.Bold,
                    ),
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(if (short) 3.dp else 6.dp))

        when {
            snapshot.permissionLost -> {
                Text(
                    text = "Usage Access lost. Tap to reconnect.",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 11.sp,
                    ),
                    maxLines = 2,
                )
            }
            !snapshot.hasConsent -> {
                Text(
                    text = "Open Timeback to connect Usage Access.",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 11.sp,
                    ),
                    maxLines = 2,
                )
            }
            !snapshot.hasClassifiedApps -> {
                val hint = if (snapshot.totalMinutes > 0L) {
                    "Choose distractions · ${TimeFormatting.formatMinutes(snapshot.totalMinutes)} total"
                } else {
                    "Choose distractions to track wasted minutes."
                }
                Text(
                    text = hint,
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 11.sp,
                    ),
                    maxLines = 2,
                )
            }
            snapshot.privacyHideNames -> {
                val combinedMin = snapshot.topDistractions.sumOf { it.distractionMinutes }
                val count = snapshot.topDistractions.size
                Box(
                    modifier = GlanceModifier
                        .fillMaxWidth()
                        .defaultWeight()
                        .cornerRadius(10.dp)
                        .background(GlanceTheme.colors.surfaceVariant)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    Text(
                        text = if (count == 0) {
                            "App names hidden · 0 min distractions"
                        } else {
                            "App names hidden · Top $count: ${TimeFormatting.formatMinutes(combinedMin)}"
                        },
                        style = TextStyle(
                            color = GlanceTheme.colors.onSurface,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                        ),
                        maxLines = 2,
                    )
                }
            }
            snapshot.topDistractions.isEmpty() -> {
                Text(
                    text = "No distractions recorded today.",
                    style = TextStyle(
                        color = GlanceTheme.colors.onSurfaceVariant,
                        fontSize = 11.sp,
                    ),
                    maxLines = 2,
                )
            }
            else -> {
                Column(
                    modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
                    verticalAlignment = Alignment.Vertical.CenterVertically,
                ) {
                    snapshot.topDistractions.take(3).forEachIndexed { index, row ->
                        Row(
                            modifier = GlanceModifier
                                .fillMaxWidth()
                                .padding(horizontal = 6.dp, vertical = if (short) 1.dp else 4.dp)
                                .cornerRadius(8.dp)
                                .background(
                                    if (short) GlanceTheme.colors.surface
                                    else GlanceTheme.colors.surfaceVariant
                                )
                                .clickable(
                                    actionStartActivity(
                                        WidgetRenderHelper.openAppDetailIntent(context, row.packageName)
                                    )
                                ),
                            verticalAlignment = Alignment.Vertical.CenterVertically,
                        ) {
                            Text(
                                text = "${index + 1}.",
                                style = TextStyle(
                                    color = GlanceTheme.colors.primary,
                                    fontSize = if (short) 10.sp else 12.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                            )
                            Spacer(modifier = GlanceModifier.width(5.dp))
                            Text(
                                text = row.displayName,
                                style = TextStyle(
                                    color = GlanceTheme.colors.onSurface,
                                    fontSize = if (short) 10.sp else 12.sp,
                                    fontWeight = FontWeight.Medium,
                                ),
                                modifier = GlanceModifier.defaultWeight(),
                                maxLines = 1,
                            )
                            Spacer(modifier = GlanceModifier.width(6.dp))
                            Text(
                                text = "${row.distractionMinutes}m",
                                style = TextStyle(
                                    color = GlanceTheme.colors.onSurfaceVariant,
                                    fontSize = if (short) 10.sp else 12.sp,
                                    fontWeight = FontWeight.Bold,
                                ),
                                maxLines = 1,
                            )
                        }
                        if (!short && index < 2) {
                            Spacer(modifier = GlanceModifier.height(4.dp))
                        }
                    }
                }
            }
        }
    }
}

class WideDistractionsWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WideDistractionsWidget()
}
