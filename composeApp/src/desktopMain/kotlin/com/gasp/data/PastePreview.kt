package com.gasp.data

/** Immutable plan tied to the row IDs and revisions visible when paste was requested. */
data class PasteCell(val coordinate: String, val rowName: String, val fieldLabel: String, val oldValue: String, val newValue: String, val error: String?)
data class PasteRow(val id: String, val rowNumber: Int, val revision: Int, val draft: RazorDraft)
data class PastePreview(val cells: List<PasteCell>, val rows: List<PasteRow>) {
    val errors: List<PasteCell> get() = cells.filter { it.error != null }
}

internal fun preparePaste(
    rows: List<RazorEntity>, columns: List<CatalogField>, anchor: CellAddress, text: String,
    materials: List<MaterialEntity>, labels: Map<String, String>,
): PastePreview {
    require(text.length <= 500_000) { "Слишком большой фрагмент для вставки" }
    val startRow = rows.indexOfFirst { it.id == anchor.razorId }
    val startColumn = columns.indexOf(anchor.field)
    require(startRow >= 0 && startColumn >= 0) { "Выбранная ячейка больше не видна" }
    val matrix = parseTsv(text)
    val materialsById = materials.associate { it.id to it.label }
    val drafts = linkedMapOf<String, PasteRow>()
    val cells = mutableListOf<PasteCell>()
    matrix.forEachIndexed { r, line -> line.forEachIndexed { c, input ->
        val rowIndex = startRow + r
        val colIndex = startColumn + c
        val coordinate = tableColumnLabel(colIndex) + (rowIndex + 1)
        val row = rows.getOrNull(rowIndex)
        val field = columns.getOrNull(colIndex)
        var error: String? = null
        var value = input
        if (row == null || field == null) error = "Выходит за границы таблицы"
        else if (!field.editable) error = "Поле доступно только для чтения"
        else {
            try {
                require(field.type == FieldType.Multiline || ('\n' !in input && '\r' !in input && '\t' !in input)) { "Переносы строк и табуляция недопустимы в этом поле" }
                when (field) {
                    CatalogField.NAME -> require(input.isNotBlank()) { "Введите название карточки" }
                    CatalogField.SPINE -> parseMeasurement(input, "Обух")
                    CatalogField.BLADE_WIDTH -> parseMeasurement(input, "Ширина полотна")
                    CatalogField.ACQUIRED_ON -> parseDate(input)
                    CatalogField.MATERIAL -> {
                        val label = input.trim()
                        if (label.isEmpty()) value = "" else {
                            val matches = materials.filter { it.label.equals(label, ignoreCase = true) }
                            require(matches.size == 1) { "Материал не найден или название неоднозначно" }
                            value = matches.single().id
                        }
                    }
                    else -> Unit
                }
                val prior = drafts[row.id] ?: PasteRow(row.id, rowIndex + 1, row.revision, row.toDraft())
                drafts[row.id] = prior.copy(draft = prior.draft.withValue(field, value))
            } catch (e: IllegalArgumentException) { error = e.message ?: "Неверное значение" }
        }
        val old = if (row == null || field == null) "" else row.displayValue(field, materialsById)
        cells += PasteCell(coordinate, row?.name.orEmpty(), field?.let { labels[it.id] ?: it.label }.orEmpty(), old, input, error)
    } }
    return PastePreview(cells, drafts.values.toList())
}

/** Parses clipboard TSV, including quoted multiline fields and doubled quotes. */
private fun parseTsv(text: String): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    var row = mutableListOf<String>()
    val cell = StringBuilder()
    var quoted = false
    var closedQuote = false
    var startOfCell = true
    var endedWithNewline = false
    var count = 0
    fun finishCell() {
        count++
        require(count <= 1000) { "Вставка ограничена 1000 ячейками" }
        row.add(cell.toString())
        cell.clear()
        startOfCell = true
        closedQuote = false
    }
    var i = 0
    while (i < text.length) {
        val ch = text[i]
        if (quoted) {
            if (ch == '"') {
                if (i + 1 < text.length && text[i + 1] == '"') { cell.append('"'); i++ }
                else { quoted = false; closedQuote = true }
            } else cell.append(ch)
            endedWithNewline = false
        } else {
            when {
                ch == '\t' -> { finishCell(); endedWithNewline = false }
                ch == '\n' || ch == '\r' -> {
                    finishCell(); rows.add(row); row = mutableListOf(); endedWithNewline = true
                    if (ch == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                }
                ch == '"' && startOfCell -> { quoted = true; startOfCell = false; endedWithNewline = false }
                closedQuote -> throw IllegalArgumentException("Некорректные кавычки в скопированном диапазоне")
                else -> { cell.append(ch); startOfCell = false; endedWithNewline = false }
            }
        }
        i++
    }
    require(!quoted) { "Незакрытые кавычки в скопированном диапазоне" }
    if (!endedWithNewline) { finishCell(); rows.add(row) }
    require(count > 0) { "Нет данных для вставки" }
    return rows
}
