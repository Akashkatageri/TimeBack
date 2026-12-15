package com.example.timeback.share

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import com.example.timeback.domain.RecapStoryPayload
import com.example.timeback.domain.TimeFormatting
import java.io.File
import java.io.FileOutputStream

object RecapShareImageGenerator {

    private const val WIDTH = 1080
    private const val HEIGHT = 1920

    fun renderBitmap(
        payload: RecapStoryPayload,
        hideAppNames: Boolean,
    ): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        // Background gradient
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f,
                0f,
                WIDTH.toFloat(),
                HEIGHT.toFloat(),
                intArrayOf(
                    Color.rgb(12, 24, 32),
                    Color.rgb(15, 53, 64),
                    Color.rgb(20, 42, 54),
                ),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), bgPaint)

        // Subtle decorative circles
        val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(32, 95, 211, 214)
        }
        canvas.drawCircle(WIDTH * 0.88f, HEIGHT * 0.12f, 260f, glowPaint)
        glowPaint.color = Color.argb(24, 244, 162, 97)
        canvas.drawCircle(WIDTH * 0.14f, HEIGHT * 0.82f, 300f, glowPaint)

        val pad = 84f
        var y = 104f

        val eyebrowPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(128, 222, 234)
            textSize = 32f
            letterSpacing = 0.14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("TIMEBACK RECAP", pad, y, eyebrowPaint)
        y += 56f

        val periodPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 54f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        y += drawWrappedText(canvas, payload.periodLabel, periodPaint, pad, y, WIDTH - 2 * pad) + 18f

        val badgeText = payload.coverageLabel
        val badgePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(198, 224, 232)
            textSize = 30f
            typeface = Typeface.DEFAULT
        }
        y += drawWrappedText(canvas, badgeText, badgePaint, pad, y, WIDTH - 2 * pad) + 36f

        // Card 1: Total Time box
        val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(34, 255, 255, 255)
        }
        val box1Rect = RectF(pad, y, WIDTH - pad, y + 300f)
        canvas.drawRoundRect(box1Rect, 36f, 36f, cardPaint)

        val bigNumberPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 84f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val subTextPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(212, 232, 238)
            textSize = 34f
        }
        canvas.drawText(TimeFormatting.formatHoursDecimalOrWhole(payload.totalMs), pad + 44f, y + 115f, bigNumberPaint)
        canvas.drawText(
            "Equivalent to ${payload.equivalentFullDaysText} · ${payload.trackedDaysCount} days tracked",
            pad + 44f,
            y + 190f,
            subTextPaint,
        )
        if (payload.hasClassifications) {
            val distSummary = "${TimeFormatting.formatHoursDecimalOrWhole(payload.distractionMs)} in distractions (${payload.distractionSharePercent}%)"
            val coralPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(255, 179, 138)
                textSize = 34f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText(distSummary, pad + 44f, y + 252f, coralPaint)
        } else {
            canvas.drawText("Total foreground phone time", pad + 44f, y + 252f, subTextPaint)
        }
        y += 342f

        // Top 3 Apps block
        if (payload.topThreeApps.isNotEmpty()) {
            val sectionHeaderPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(163, 212, 224)
                textSize = 32f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            val sectionLabel = if (payload.hasClassifications) {
                if (hideAppNames) "TOP DISTRACTIONS (NAMES HIDDEN)" else "TOP DISTRACTIONS"
            } else {
                if (hideAppNames) "TOP APPS (NAMES HIDDEN)" else "TOP APPS"
            }
            canvas.drawText(sectionLabel, pad, y + 28f, sectionHeaderPaint)
            y += 60f

            payload.topThreeApps.forEachIndexed { idx, app ->
                val rowRect = RectF(pad, y, WIDTH - pad, y + 124f)
                canvas.drawRoundRect(rowRect, 26f, 26f, cardPaint)
                val titleText = if (hideAppNames) "App #${idx + 1}" else app.displayName
                val rowTitlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = 38f
                    typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                }
                val rowValuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.rgb(203, 232, 238)
                    textSize = 34f
                    textAlign = Paint.Align.RIGHT
                }
                canvas.drawText("${idx + 1}. $titleText", pad + 36f, y + 76f, rowTitlePaint)
                val durText = "${TimeFormatting.formatDurationFromMs(app.durationMs)} (${app.sharePercent}%)"
                canvas.drawText(durText, WIDTH - pad - 36f, y + 76f, rowValuePaint)
                y += 146f
            }
            y += 26f
        }

        // Busiest Hour + Comparison pills
        if (payload.busiestHourLabel.isNotBlank()) {
            val boxRect = RectF(pad, y, WIDTH - pad, y + 150f)
            canvas.drawRoundRect(boxRect, 28f, 28f, cardPaint)
            val labelPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(163, 212, 224)
                textSize = 28f
            }
            val valuePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = 40f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            canvas.drawText("Busiest hour", pad + 36f, y + 54f, labelPaint)
            canvas.drawText(payload.busiestHourLabel, pad + 36f, y + 110f, valuePaint)
            y += 180f
        }

        payload.comparisonHeadline?.let { comp ->
            val compPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(198, 246, 220)
                textSize = 36f
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            }
            y += drawWrappedText(canvas, comp, compPaint, pad, y + 20f, WIDTH - 2 * pad) + 32f
        }

        // Footer
        val footerPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(180, 210, 230, 235)
            textSize = 28f
        }
        canvas.drawText("Timeback · Tracked privately on this phone", pad, HEIGHT - 84f, footerPaint)

        return bitmap
    }

    fun saveShareImageUri(
        context: Context,
        payload: RecapStoryPayload,
        hideAppNames: Boolean,
    ): Uri {
        val sharesDir = File(context.cacheDir, "shares").apply { mkdirs() }
        val privacyTag = if (hideAppNames) "private" else "named"
        val file = File(sharesDir, "${payload.editionKey}_$privacyTag.png")
        val bitmap = renderBitmap(payload, hideAppNames)
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bitmap.recycle()
        return FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
    }

    fun buildShareChooserIntent(context: Context, imageUri: Uri, title: String): Intent {
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, imageUri)
            putExtra(Intent.EXTRA_SUBJECT, title)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        return Intent.createChooser(sendIntent, "Share $title")
    }

    private fun drawWrappedText(
        canvas: Canvas,
        text: String,
        paint: TextPaint,
        x: Float,
        y: Float,
        width: Float,
    ): Float {
        val layout = StaticLayout.Builder
            .obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(6f, 1f)
            .build()
        canvas.save()
        canvas.translate(x, y)
        layout.draw(canvas)
        canvas.restore()
        return layout.height.toFloat()
    }
}
