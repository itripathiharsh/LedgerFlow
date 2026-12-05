package com.ledgerflow.app.util

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import android.graphics.Typeface
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.core.content.FileProvider
import com.ledgerflow.app.domain.MoneyFormatter
import com.ledgerflow.app.domain.Story
import com.ledgerflow.app.domain.StoryKind
import com.ledgerflow.app.i18n.tr
import com.ledgerflow.app.ui.components.storyColors
import java.io.File

/** A forecast story drawn as a picture to share. Amounts and names stay out unless asked for. */
object StoryImage {
    private const val WIDTH = 1080
    private const val HEIGHT = 1920
    private const val MARGIN = 90f

    fun draw(story: Story, currency: String, showAmounts: Boolean): Bitmap {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val (from, to) = storyColors(story.tone)
        canvas.drawRect(
            0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(),
            Paint().apply {
                shader = LinearGradient(0f, 0f, 0f, HEIGHT.toFloat(), from.toInt(), to.toInt(), Shader.TileMode.CLAMP)
            },
        )
        val width = (WIDTH - 2 * MARGIN).toInt()
        class Block(val layout: StaticLayout, val gap: Float)
        fun block(text: String, size: Float, bold: Boolean = false, alpha: Int = 255, gap: Float = 48f, maxLines: Int = 6): Block {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                this.alpha = alpha
                textSize = size
                typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                // A very long headline or explanation is cut with "…" rather than running into the footer.
                .setMaxLines(maxLines)
                .setEllipsize(TextUtils.TruncateAt.END)
                .build()
            return Block(layout, gap)
        }
        val blocks = mutableListOf(
            block(story.emoji, 180f, gap = 70f, maxLines = 1),
            block(story.headline, 84f, bold = true, gap = 70f, maxLines = 4),
        )
        story.figureMinor?.let {
            blocks += block(MoneyFormatter.formatMinor(it, currency, masked = !showAmounts), 112f, bold = true, maxLines = 1)
        }
        // A budget or goal name is the user's own words, so it is shared only along with the figures.
        if (showAmounts && (story.kind == StoryKind.BUDGET || story.kind == StoryKind.GOAL)) {
            blocks += block(story.name, 56f, alpha = 220, maxLines = 2)
        }
        blocks += block(story.explanation, 46f, alpha = 210, maxLines = 5)
        var top = contentTop(blocks.map { it.layout.height + it.gap }.sum())
        blocks.forEach {
            canvas.save()
            canvas.translate(MARGIN, top)
            it.layout.draw(canvas)
            canvas.restore()
            top += it.layout.height + it.gap
        }
        val footer = listOf(
            block("LedgerFlow", 56f, bold = true, gap = 12f, maxLines = 1),
            block(tr("What will your money do next?"), 40f, alpha = 200, maxLines = 2),
        )
        top = FOOTER_TOP
        footer.forEach {
            canvas.save()
            canvas.translate(MARGIN, top)
            it.layout.draw(canvas)
            canvas.restore()
            top += it.layout.height + it.gap
        }
        return bitmap
    }

    private const val PREFERRED_TOP = 420f
    private const val FOOTER_TOP = HEIGHT - 250f
    private const val MIN_TOP = 120f
    private const val BREATHING_ROOM = 40f

    /**
     * Where the card text starts: the usual spot, or higher when [contentHeight] would otherwise
     * run down into the footer.
     */
    internal fun contentTop(contentHeight: Float): Float =
        (FOOTER_TOP - BREATHING_ROOM - contentHeight).coerceIn(MIN_TOP, PREFERRED_TOP)

    /** Draws and saves the picture off the main thread, then opens the share sheet. */
    suspend fun share(context: Context, story: Story, currency: String, showAmounts: Boolean): Boolean = try {
        val file = withContext(Dispatchers.IO) {
            ExportCache.purge(context)
            val target = File(ExportCache.directory(context), "ledgerflow-forecast.png")
            val bitmap = draw(story, currency, showAmounts)
            try {
                target.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            } finally {
                bitmap.recycle()
            }
            target
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newRawUri("forecast", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(
            Intent.createChooser(send, tr("Share forecast")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        true
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        false
    }
}
