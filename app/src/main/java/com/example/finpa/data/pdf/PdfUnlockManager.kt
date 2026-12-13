package com.example.finpa.data.pdf

import android.content.Context
import com.example.finpa.domain.model.FinanceFormatter
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

sealed interface PdfUnlockResult {
    data class Unlocked(
        val extractedText: String,
        val usedPassword: String?,
        val page1RawOrderText: String = "",
        val page1SortedText: String = "",
        val page1Rows: List<PdfVisualRow> = emptyList(),
        val allPageRows: List<List<PdfVisualRow>> = emptyList(),
        val pageCount: Int = 1,
        val pdfContentHash: String = ""
    ) : PdfUnlockResult

    data class NeedsPassword(
        val hintSnippet: String,
        val pdfContentHash: String = ""
    ) : PdfUnlockResult

    data class Error(
        val message: String
    ) : PdfUnlockResult
}

class PdfUnlockManager(private val context: Context) {

    private val initialized = AtomicBoolean(false)

    private fun ensureInitialized() {
        if (initialized.compareAndSet(false, true)) {
            PDFBoxResourceLoader.init(context.applicationContext)
        }
    }

    suspend fun unlockAndExtractText(
        pdfFile: File,
        candidatePasswords: List<String>,
        hintSnippet: String = ""
    ): PdfUnlockResult = withContext(Dispatchers.IO) {
        if (!pdfFile.exists() || pdfFile.length() == 0L) {
            return@withContext PdfUnlockResult.Error("PDF file not found or empty")
        }
        val bytes = runCatching { pdfFile.readBytes() }.getOrElse {
            return@withContext PdfUnlockResult.Error("Unable to read PDF: ${it.message}")
        }
        unlockAndExtractText(bytes, candidatePasswords, hintSnippet)
    }

    suspend fun unlockAndExtractText(
        pdfBytes: ByteArray,
        candidatePasswords: List<String>,
        hintSnippet: String = ""
    ): PdfUnlockResult = withContext(Dispatchers.IO) {
        ensureInitialized()
        val contentHash = FinanceFormatter.sha256Hex(pdfBytes)

        // First try without password, then iterate through candidates
        val attempts = buildList {
            add("")
            addAll(candidatePasswords.filter { it.isNotEmpty() }.distinct())
        }

        var sawPasswordFailure = false
        var lastError: String? = null

        for (pwd in attempts) {
            try {
                PDDocument.load(ByteArrayInputStream(pdfBytes), pwd).use { document ->
                    val pageCount = document.numberOfPages.coerceAtLeast(1)

                    val sortedStripper = PDFTextStripper().apply {
                        sortByPosition = true
                    }
                    val text = sortedStripper.getText(document).orEmpty()

                    // Page 1 sorted text (strictly isolated from Terms & Conditions on later pages!)
                    val page1Sorted = runCatching {
                        PDFTextStripper().apply {
                            sortByPosition = true
                            startPage = 1
                            endPage = 1
                        }.getText(document).orEmpty()
                    }.getOrDefault("")

                    // Page 1 in PDF content-stream order (sortByPosition = false)
                    val page1Raw = runCatching {
                        PDFTextStripper().apply {
                            sortByPosition = false
                            startPage = 1
                            endPage = 1
                        }.getText(document).orEmpty()
                    }.getOrDefault("")

                    // Coordinate-aware layout rows & cells for all pages
                    val layout = runCatching {
                        PdfLayoutExtractor.extractLayout(document)
                    }.getOrNull()

                    return@withContext PdfUnlockResult.Unlocked(
                        extractedText = text,
                        usedPassword = pwd.takeIf { it.isNotEmpty() },
                        page1RawOrderText = page1Raw,
                        page1SortedText = page1Sorted,
                        page1Rows = layout?.page1Rows.orEmpty(),
                        allPageRows = layout?.allPageRows.orEmpty(),
                        pageCount = layout?.pageCount ?: pageCount,
                        pdfContentHash = contentHash
                    )
                }
            } catch (_: InvalidPasswordException) {
                sawPasswordFailure = true
            } catch (e: Exception) {
                lastError = e.message ?: "Failed to parse PDF"
                break
            }
        }

        if (sawPasswordFailure) {
            PdfUnlockResult.NeedsPassword(hintSnippet = hintSnippet, pdfContentHash = contentHash)
        } else {
            PdfUnlockResult.Error(lastError ?: "Unknown PDF error")
        }
    }
}
