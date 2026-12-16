package dev.kern.editors.csv

import com.opencsv.CSVReader
import com.opencsv.CSVWriter
import dev.kern.shared.SheetCells
import java.io.Reader
import java.io.StringReader
import java.io.StringWriter

/**
 * Pure parsing/serialization for CSV, backed by OpenCSV. No Android or Compose
 * dependencies, so it stays unit-testable on its own.
 */
object CsvDocument {

    /**
     * Reads CSV one record at a time into a grid as wide as its widest row, with a minimum
     * of one cell, so the editor can render a uniform table. Shorter rows read as "" past
     * their end without being copied out to the full width.
     */
    fun read(reader: Reader): SheetCells {
        val cells = SheetCells.Builder()
        CSVReader(reader).use { csv ->
            var index = 0
            while (true) {
                val record = csv.readNext() ?: break
                cells.row(index, record)
                cells.reach(index, 0)
                index++
            }
        }
        return cells.build()
    }

    /** [read] for text already in memory. */
    fun parse(text: String): SheetCells = read(StringReader(text))

    /**
     * Serializes the grid back to CSV. Quotes are applied only where needed
     * (commas, quotes, newlines) rather than around every field.
     */
    fun toCsv(rows: List<List<String>>): String {
        val writer = StringWriter()
        CSVWriter(writer, CSVWriter.DEFAULT_SEPARATOR, CSVWriter.DEFAULT_QUOTE_CHARACTER, CSVWriter.DEFAULT_ESCAPE_CHARACTER, "\n").use { csv ->
            rows.forEach { row -> csv.writeNext(row.toTypedArray(), false) }
        }
        return writer.toString()
    }

    /** Spreadsheet-style column label for a zero-based index: 0 -> A, 25 -> Z, 26 -> AA. */
    fun columnLabel(index: Int): String {
        var i = index
        val sb = StringBuilder()
        while (i >= 0) {
            sb.insert(0, ('A' + (i % 26)))
            i = i / 26 - 1
        }
        return sb.toString()
    }
}
