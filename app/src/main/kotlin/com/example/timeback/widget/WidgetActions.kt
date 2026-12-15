package com.example.timeback.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.ui.graphics.Color
import androidx.glance.GlanceId
import androidx.glance.action.ActionParameters
import androidx.glance.appwidget.action.ActionCallback
import com.example.timeback.MainActivity
import com.example.timeback.data.AndroidUsageSource
import com.example.timeback.data.TimebackRepository
import com.example.timeback.notifications.TimebackNotifications
import java.text.DateFormat
import java.util.Date

class RefreshWidgetsAction : ActionCallback {
    override suspend fun onAction(
        context: Context,
        glanceId: GlanceId,
        parameters: ActionParameters,
    ) {
        TimebackRepository.getInstance(context).syncNow(manual = true)
    }
}

internal object WidgetRenderHelper {

    fun openTodayIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(TimebackNotifications.EXTRA_NAV_TARGET, TimebackNotifications.TARGET_TODAY)
        }

    fun openAppDetailIntent(context: Context, packageName: String): Intent =
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(TimebackNotifications.EXTRA_NAV_TARGET, TimebackNotifications.TARGET_APP_DETAIL)
            putExtra(TimebackNotifications.EXTRA_PACKAGE_NAME, packageName)
        }

    fun openReconnectIntent(context: Context): Intent =
        AndroidUsageSource(context).openUsageAccessSettingsIntent()

    fun formatLastSync(lastSyncMs: Long?): String {
        if (lastSyncMs == null) return "Not synced"
        val timeText = DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(lastSyncMs))
        return "Synced $timeText"
    }

    fun formatCompactTime(lastSyncMs: Long?): String {
        if (lastSyncMs == null) return "Not synced"
        return DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(lastSyncMs))
    }

    fun buildProgressRingBitmap(
        progressFraction: Float,
        isOverBudget: Boolean,
        sizePx: Int = 160,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val stroke = sizePx * 0.12f
        val inset = stroke / 2f + 4f
        val rect = RectF(inset, inset, sizePx - inset, sizePx - inset)

        val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = stroke
            color = android.graphics.Color.argb(50, 120, 140, 150)
        }
        canvas.drawArc(rect, 0f, 360f, false, trackPaint)

        val arcColor = if (isOverBudget) {
            android.graphics.Color.rgb(211, 66, 56) // coral-red over budget
        } else {
            android.graphics.Color.rgb(16, 122, 134) // calm deep teal
        }
        val sweep = (progressFraction.coerceIn(0f, 1f)) * 360f
        if (sweep > 0f) {
            val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = stroke
                strokeCap = Paint.Cap.ROUND
                color = arcColor
            }
            canvas.drawArc(rect, -90f, sweep, false, arcPaint)
        }
        return bitmap
    }

    val CardBgLight = Color(0xFFF6F9FB)
    val CardBgDark = Color(0xFF171D20)
    val AccentTeal = Color(0xFF0E7480)
    val AccentCoral = Color(0xFFC93B32)
}
