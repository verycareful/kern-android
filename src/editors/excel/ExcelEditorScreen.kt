package dev.kern.editors.excel

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.kern.shared.DocumentFormat
import dev.kern.shared.theme.KernTheme
import dev.kern.shared.io.DocumentIo
import dev.kern.shared.ui.GridEditorScreen
import dev.kern.R
import androidx.compose.ui.res.stringResource

private const val XLSX_MIME = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"

@Composable
fun ExcelEditorScreen(
    filePath: String?,
    vm: ExcelEditorViewModel = viewModel(),
) {
    LaunchedEffect(filePath) { vm.start(filePath) }

    GridEditorScreen(
        title = vm.fileName.ifBlank { stringResource(R.string.format_excel) },
        file = DocumentIo.fromRouteArgument(filePath),
        dirty = vm.dirty,
        loading = vm.loading,
        error = vm.error,
        hue = KernTheme.formatColor(DocumentFormat.EXCEL),
        rows = vm.rows,
        selectedRow = vm.selectedRow,
        selectedCol = vm.selectedCol,
        selectedValue = vm.selectedValue(),
        onSelect = vm::select,
        onEditSelected = vm::editSelected,
        selectedIsFormula = vm.selectedIsFormula,
        onSave = vm::save,
        exportMimeType = XLSX_MIME,
        exportFileName = vm.fileName.ifBlank { "export.xlsx" },
        onExportToUri = vm::exportTo,
        onAddRow = vm::addRow,
        onAddColumn = vm::addColumn,
        sheetNames = vm.sheetNames,
        currentSheet = vm.currentSheet,
        onSelectSheet = vm::selectSheet,
        mergedRegions = vm.currentMergedRegions,
        colWidths = vm.colWidths,
        rowHeights = vm.rowHeights,
        onResizeColumn = vm::resizeColumn,
        onResizeRow = vm::resizeRow,
        onAutoResizeColumn = vm::autoResizeColumn,
        onAutoResizeRow = vm::autoResizeRow,
        find = vm,
        places = vm.places,
        rightToLeft = vm.rightToLeft,
        cellRightToLeft = vm::cellRightToLeft,
    )
}
