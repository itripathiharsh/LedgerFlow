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
        var top = 420f
        fun write(text: String, size: Float, bold: Boolean = false, alpha: Int = 255, gap: Float = 48f) {
            val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                this.alpha = alpha
                textSize = size
                typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
            }
            val width = (WIDTH - 2 * MARGIN).toInt()
            val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .build()
            canvas.save()
            canvas.translate(MARGIN, top)
            layout.draw(canvas)
            canvas.restore()
            top += layout.height + gap
        }
        write(story.emoji, 180f, gap = 70f)
        write(story.headline, 84f, bold = true, gap = 70f)
        story.figureMinor?.let {
            write(MoneyFormatter.formatMinor(it, currency, masked = !showAmounts), 112f, bold = true)
        }
        // A budget or goal name is the user's own words, so it is shared only along with the figures.
        if (showAmounts && (story.kind == StoryKind.BUDGET || story.kind == StoryKind.GOAL)) {
            write(story.name, 56f, alpha = 220)
        }
        write(story.explanation, 46f, alpha = 210)
        top = HEIGHT - 250f
        write("LedgerFlow", 56f, bold = true, gap = 12f)
        write(tr("What will your money do next?"), 40f, alpha = 200)
        return bitmap
    }

    fun share(context: Context, story: Story, currency: String, showAmounts: Boolean): Boolean = runCatching {
        ExportCache.purge(context)
        val file = File(ExportCache.directory(context), "ledgerflow-forecast.png")
        val bitmap = draw(story, currency, showAmounts)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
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
    }.getOrDefault(false)
}
