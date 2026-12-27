package com.echomind.feature.report

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileOutputStream

/**
 * Generates a clean PNG progress summary card strictly on-device (percentages & deltas, no level jargon)
 * and opens the native Android share sheet via FileProvider.
 */
object ReportExporter {
    fun shareSummaryCard(
        context: Context,
        sessionsCount: Int,
        totalMinutes: Int,
        streakDays: Int,
        insightText: String,
        domainRows: List<DomainProgressRow>
    ) {
        val width = 1080
        val height = 1350
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)

        canvas.drawColor(Color.parseColor("#F7F8FA"))

        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#111827")
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val muted = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#6B7280") }
        val accent = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#0D9488") }
        val cardBg = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val barTrack = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.parseColor("#EEF1F4") }

        ink.textSize = 54f
        canvas.drawText("EchoMind", 72f, 120f, ink)
        muted.textSize = 30f
        canvas.drawText("Personal Memory & Focus Progress", 72f, 168f, muted)

        val kpis = listOf(
            "Sessions" to "$sessionsCount",
            "Minutes" to "$totalMinutes",
            "Streak" to "${streakDays}d"
        )
        val kpiW = 296f
        kpis.forEachIndexed { idx, (label, value) ->
            val left = 72f + idx * (kpiW + 24f)
            canvas.drawRoundRect(RectF(left, 224f, left + kpiW, 384f), 28f, 28f, cardBg)
            ink.textSize = 56f
            canvas.drawText(value, left + 36f, 308f, ink)
            muted.textSize = 26f
            canvas.drawText(label, left + 36f, 352f, muted)
        }

        canvas.drawRoundRect(RectF(72f, 430f, width - 72f, 1020f), 32f, 32f, cardBg)
        ink.textSize = 36f
        canvas.drawText("Skill Areas", 116f, 502f, ink)

        domainRows.take(6).forEachIndexed { idx, row ->
            val y = 568f + idx * 72f
            ink.textSize = 28f
            ink.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
            canvas.drawText(row.domain.displayName, 116f, y, ink)
            muted.textSize = 26f
            val acc = row.currentAccuracy
            if (acc == null) {
                canvas.drawText("—", width - 170f, y, muted)
            } else {
                val pct = (acc * 100).toInt().coerceIn(0, 100)
                val deltaSuffix = row.deltaPct?.takeIf { it != 0 }?.let { if (it > 0) " (+$it%)" else " ($it%)" }.orEmpty()
                canvas.drawText("$pct%$deltaSuffix", width - 270f, y, muted)
            }

            val trackLeft = 116f
            val trackRight = width - 116f
            val barTop = y + 18f
            canvas.drawRoundRect(RectF(trackLeft, barTop, trackRight, barTop + 14f), 7f, 7f, barTrack)
            if (acc != null && acc > 0f) {
                val frac = acc.coerceIn(0.03f, 1f)
                val fillRight = trackLeft + (trackRight - trackLeft) * frac
                canvas.drawRoundRect(RectF(trackLeft, barTop, fillRight, barTop + 14f), 7f, 7f, accent)
            }
        }

        canvas.drawRoundRect(RectF(72f, 1066f, width - 72f, 1250f), 32f, 32f, cardBg)
        accent.textSize = 24f
        accent.typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        canvas.drawText("LATEST INSIGHT", 116f, 1120f, accent)

        ink.textSize = 28f
        ink.typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
        val clipped = if (insightText.length > 86) insightText.take(83) + "…" else insightText
        val line1 = clipped.take(46)
        val line2 = clipped.drop(46).trim()
        canvas.drawText(line1, 116f, 1168f, ink)
        if (line2.isNotEmpty()) canvas.drawText(line2, 116f, 1208f, ink)

        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
        val file = File(dir, "echomind_progress.png")
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, out)
        }
        bitmap.recycle()

        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, "My EchoMind progress report")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(Intent.createChooser(shareIntent, "Share Progress Report"))
        }
    }
}
