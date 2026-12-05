package com.ledgerflow.app.util

import android.content.Context
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File

sealed interface PdfTextResult {
    data class Text(val text: String) : PdfTextResult

    /** The file is locked; [wrong] when a password was given and did not open it. */
    data class NeedsPassword(val wrong: Boolean) : PdfTextResult
    data class Failed(val reason: Reason) : PdfTextResult

    enum class Reason { TOO_LONG, NO_TEXT, DAMAGED }
}

/** Takes the text out of a PDF on the phone itself; the file is never sent anywhere. */
object PdfText {
    private const val MAX_PAGES = 200
    private const val MAIN_MEMORY_BYTES = 24L * 1024 * 1024
    private const val MAX_READ_MS = 90_000L

    fun isPdf(bytes: ByteArray): Boolean =
        bytes.size >= 4 && bytes[0] == '%'.code.toByte() && bytes[1] == 'P'.code.toByte() &&
            bytes[2] == 'D'.code.toByte() && bytes[3] == 'F'.code.toByte()

    /**
     * [cancelled] is polled between pages, so a statement the user closed or re-opened stops being read
     * (PDFBox cannot be interrupted mid-page), and reading gives up after [MAX_READ_MS].
     */
    fun read(
        context: Context,
        bytes: ByteArray,
        password: String,
        cancelled: () -> Boolean = { false },
        nowMs: () -> Long = System::currentTimeMillis,
    ): PdfTextResult {
        PDFBoxResourceLoader.init(context.applicationContext)
        // Large files spill into the app's private cache rather than filling memory. Every read has a folder
        // of its own, so a read that is being abandoned cannot delete the files of the one that replaced it.
        val scratch = File(File(context.cacheDir, "pdf").apply { mkdirs() }, java.util.UUID.randomUUID().toString())
            .apply { mkdirs() }
        val deadline = nowMs() + MAX_READ_MS
        return try {
            val memory = MemoryUsageSetting.setupMixed(MAIN_MEMORY_BYTES).setTempDir(scratch)
            PDDocument.load(bytes, password, null, null, memory).use { document ->
                if (document.numberOfPages > MAX_PAGES) {
                    return PdfTextResult.Failed(PdfTextResult.Reason.TOO_LONG)
                }
                val stripper = PDFTextStripper().apply { sortByPosition = true }
                val builder = StringBuilder()
                for (page in 1..document.numberOfPages) {
                    if (cancelled() || nowMs() > deadline) return PdfTextResult.Failed(PdfTextResult.Reason.TOO_LONG)
                    stripper.startPage = page
                    stripper.endPage = page
                    builder.append(stripper.getText(document))
                }
                val text = builder.toString()
                if (text.count { it.isLetterOrDigit() } < 40) {
                    PdfTextResult.Failed(PdfTextResult.Reason.NO_TEXT)
                } else {
                    PdfTextResult.Text(text)
                }
            }
        } catch (_: InvalidPasswordException) {
            PdfTextResult.NeedsPassword(wrong = password.isNotEmpty())
        } catch (_: Exception) {
            PdfTextResult.Failed(PdfTextResult.Reason.DAMAGED)
        } catch (_: OutOfMemoryError) {
            PdfTextResult.Failed(PdfTextResult.Reason.TOO_LONG)
        } finally {
            scratch.deleteRecursively()
        }
    }
}
