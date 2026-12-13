package com.example.finpa.data.pdf

import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlin.math.abs
import kotlin.math.max

data class PdfTextCell(
    val text: String,
    val xStart: Float,
    val xEnd: Float,
    val y: Float,
    val fontSize: Float = 10f
) {
    val xCenter: Float get() = (xStart + xEnd) / 2f
}

data class PdfVisualRow(
    val pageNumber: Int,
    val y: Float,
    val cells: List<PdfTextCell>
) {
    fun joinedText(separator: String = "   "): String =
        cells.joinToString(separator) { it.text }.trim()
}

data class PdfExtractedLayout(
    val pageCount: Int,
    val page1Rows: List<PdfVisualRow>,
    val allPageRows: List<List<PdfVisualRow>>
)

/**
 * Coordinate-aware PDFBox extractor that reconstructs visual rows and column cells
 * from glyph bounding boxes (TextPosition), preventing multi-column bleed between
 * side-by-side summary cards (e.g. Total Amount Due vs Credit Limit).
 */
object PdfLayoutExtractor {

    private data class Glyph(
        val text: String,
        val x: Float,
        val endX: Float,
        val y: Float,
        val spaceWidth: Float,
        val fontSize: Float
    )

    fun extractLayout(document: PDDocument): PdfExtractedLayout {
        val pageCount = document.numberOfPages.coerceAtLeast(0)
        val allPages = mutableListOf<List<PdfVisualRow>>()

        for (page in 1..pageCount) {
            val rows = runCatching { extractSinglePage(document, page) }.getOrDefault(emptyList())
            allPages.add(rows)
        }

        return PdfExtractedLayout(
            pageCount = pageCount,
            page1Rows = allPages.firstOrNull().orEmpty(),
            allPageRows = allPages
        )
    }

    private fun extractSinglePage(document: PDDocument, pageNumber: Int): List<PdfVisualRow> {
        val glyphs = mutableListOf<Glyph>()
        val collector = object : PDFTextStripper() {
            override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
                if (textPositions == null) return
                for (tp in textPositions) {
                    val ch = tp.unicode ?: continue
                    if (ch.isEmpty()) continue
                    val x = tp.xDirAdj
                    val w = tp.widthDirAdj.coerceAtLeast(0f)
                    val y = tp.yDirAdj
                    val fs = tp.fontSizeInPt.takeIf { it > 0f } ?: 10f
                    val sp = tp.widthOfSpace.takeIf { it > 0.5f } ?: (fs * 0.28f)
                    glyphs.add(
                        Glyph(
                            text = ch,
                            x = x,
                            endX = x + w,
                            y = y,
                            spaceWidth = sp,
                            fontSize = fs
                        )
                    )
                }
            }
        }
        collector.sortByPosition = true
        collector.startPage = pageNumber
        collector.endPage = pageNumber
        collector.getText(document)

        if (glyphs.isEmpty()) return emptyList()

        // Cluster glyphs into visual rows by Y coordinate
        val sortedByY = glyphs.sortedWith(compareBy<Glyph> { it.y }.thenBy { it.x })
        val rowBuckets = mutableListOf<MutableList<Glyph>>()
        val rowYAnchors = mutableListOf<Float>()

        for (g in sortedByY) {
            val yTol = max(3.2f, g.fontSize * 0.42f)
            var matchedIdx = -1
            for (idx in rowYAnchors.indices.reversed()) {
                if (abs(g.y - rowYAnchors[idx]) <= yTol) {
                    matchedIdx = idx
                    break
                }
                if (g.y - rowYAnchors[idx] > 18f) break
            }
            if (matchedIdx >= 0) {
                rowBuckets[matchedIdx].add(g)
            } else {
                rowBuckets.add(mutableListOf(g))
                rowYAnchors.add(g.y)
            }
        }

        // Split each visual row into column cells based on horizontal gaps
        val visualRows = mutableListOf<PdfVisualRow>()
        for (idx in rowBuckets.indices) {
            val rowGlyphs = rowBuckets[idx].sortedBy { it.x }
            val cells = buildCellsForRow(rowGlyphs)
            if (cells.isNotEmpty()) {
                visualRows.add(
                    PdfVisualRow(
                        pageNumber = pageNumber,
                        y = rowYAnchors[idx],
                        cells = cells
                    )
                )
            }
        }
        return visualRows.sortedBy { it.y }
    }

    private fun buildCellsForRow(rowGlyphs: List<Glyph>): List<PdfTextCell> {
        val cells = mutableListOf<PdfTextCell>()
        val sb = StringBuilder()
        var cellStart = 0f
        var cellEnd = 0f
        var cellY = 0f
        var maxFont = 10f
        var lastGlyph: Glyph? = null

        fun flushCell() {
            val cleaned = sb.toString().replace(Regex("\\s{2,}"), " ").trim()
            if (cleaned.isNotEmpty()) {
                cells.add(
                    PdfTextCell(
                        text = cleaned,
                        xStart = cellStart,
                        xEnd = cellEnd,
                        y = cellY,
                        fontSize = maxFont
                    )
                )
            }
            sb.clear()
        }

        for (g in rowGlyphs) {
            val prev = lastGlyph
            if (prev == null) {
                if (!g.text.isBlank()) {
                    sb.append(g.text)
                    cellStart = g.x
                    cellEnd = g.endX
                    cellY = g.y
                    maxFont = g.fontSize
                    lastGlyph = g
                }
                continue
            }

            val gap = g.x - prev.endX
            val columnGapThreshold = max(12f, max(prev.spaceWidth, g.spaceWidth) * 2.6f)
            val wordGapThreshold = max(1.4f, minOf(prev.spaceWidth, g.spaceWidth) * 0.48f)

            if (gap > columnGapThreshold) {
                flushCell()
                if (!g.text.isBlank()) {
                    sb.append(g.text)
                    cellStart = g.x
                    cellEnd = g.endX
                    cellY = g.y
                    maxFont = g.fontSize
                    lastGlyph = g
                } else {
                    lastGlyph = null
                }
            } else {
                if (gap > wordGapThreshold && sb.isNotEmpty() && !sb.endsWith(' ') && !g.text.startsWith(' ')) {
                    sb.append(' ')
                }
                sb.append(g.text)
                cellEnd = max(cellEnd, g.endX)
                maxFont = max(maxFont, g.fontSize)
                lastGlyph = g
            }
        }
        flushCell()
        return cells
    }
}
