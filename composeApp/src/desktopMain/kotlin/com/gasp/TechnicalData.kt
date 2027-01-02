package com.gasp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.gasp.data.*
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TechnicalData(state: CollectionState, model: CollectionModel, p: Palette, modifier: Modifier, showSettings: Boolean, openSettings: () -> Unit, openCollection: () -> Unit) {
    var sheet by remember { mutableStateOf("Таблица") }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf<MaterialFilter>(MaterialFilter.All) }
    var sort by remember { mutableStateOf(CatalogSort.NameAscending) }
    var filtersOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
    LaunchedEffect(state.vaultId) {
        filter = MaterialFilter.All
        filtersOpen = false
        sortOpen = false
    }
    fun columnWidth(field: CatalogField) = (state.columnWidths[field.id] ?: 180).dp
    var newMaterial by remember { mutableStateOf("") }
    var newMaterialDescription by remember { mutableStateOf("") }
    var renameDescription by remember { mutableStateOf("") }
    var renameFieldId by remember { mutableStateOf<CatalogField?>(null) }
    var renameFieldText by remember { mutableStateOf("") }
    var renameId by remember { mutableStateOf<String?>(null) }
    var renameText by remember { mutableStateOf("") }
    LaunchedEffect(renameId, renameFieldId, newMaterial, newMaterialDescription) {
        model.setTechnicalDirty(renameId != null || renameFieldId != null || newMaterial.isNotBlank() || newMaterialDescription.isNotBlank())
    }
    val horizontal = rememberScrollState()
    val vertical = rememberLazyListState()
    val focusRequesters = remember { mutableMapOf<CellAddress, FocusRequester>() }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    var navigationJob by remember { mutableStateOf<Job?>(null) }
    val orderedFields = remember(state.columnOrder) {
        val byId = CatalogField.entries.associateBy { it.id }
        val fromSettings = state.columnOrder.mapNotNull { byId[it] }.distinct()
        fromSettings + CatalogField.entries.filter { it !in fromSettings }
    }
    val visible = orderedFields.filter { it != CatalogField.NAME && it.id !in state.hiddenColumns }
    val materialLabels = state.materials.associate { it.id to it.label }
    val items = remember(state.items, state.materials, query, filter, sort) { catalogView(state.items, state.materials, query, filter, sort) }
    fun moveCell(from: CellAddress, rowDelta: Int, columnDelta: Int) {
        val columns = listOf(CatalogField.NAME) + visible
        val row = items.indexOfFirst { it.id == from.razorId }
        val column = columns.indexOf(from.field)
        val nextRow = row + rowDelta
        val nextColumn = column + columnDelta
        if (row < 0 || column < 0 || nextRow !in items.indices || nextColumn !in columns.indices) return
        val target = CellAddress(items[nextRow].id, columns[nextColumn])
        model.selectTableCell(target.razorId, target.field)
        navigationJob?.cancel()
        navigationJob = scope.launch {
            val itemIndex = nextRow + 1 // The sticky header is the first lazy-list item.
            if (vertical.layoutInfo.visibleItemsInfo.none { it.index == itemIndex }) vertical.scrollToItem(itemIndex)
            if (nextColumn > 0) {
                val left = with(density) { visible.take(nextColumn - 1).sumOf { columnWidth(it).value.toDouble() }.dp.roundToPx() }
                val width = with(density) { columnWidth(target.field).roundToPx() }
                when {
                    left < horizontal.value -> horizontal.scrollTo(left)
                    left + width > horizontal.value + horizontal.viewportSize -> horizontal.scrollTo(left + width - horizontal.viewportSize)
                }
            }
            withFrameNanos { }
            if (model.state.value.selectedId == target.razorId && model.state.value.selectedField == target.field) {
                focusRequesters[target]?.let { runCatching { it.requestFocus() } }
            }
        }
    }
    Column(modifier.fillMaxHeight().padding(16.dp)) {
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Txt("Технические данные", p, 22)
            Btn("К коллекции", p, !state.saving && state.tableEdit == null && state.pastePreview == null && !state.technicalDirty) { openCollection() }
            if (showSettings) Btn("⚙ Настройки", p) { openSettings() }
        }
        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
        Spacer(Modifier.height(12.dp))
        state.error?.let { Txt(it, p); Spacer(Modifier.height(4.dp)) }
        if (state.technicalDirty) Txt("Сохраните или отмените изменения перед выходом из раздела.", p, 12)
        if (!state.ready) {
            Txt(if (state.loading) "Открываем хранилище…" else "Выберите папку хранилища в разделе коллекции.", p)
            Spacer(Modifier.weight(1f))
        } else when (sheet) {
            "Таблица" -> {
                Field("Поиск по таблице", query, p) { query = it }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn("Фильтр по материалу", p) { filtersOpen = !filtersOpen }
                    Btn("Сортировка: ${sort.label}", p) { sortOpen = !sortOpen }
                }
                if (filter != MaterialFilter.All) {
                    val filterName = when (val active = filter) {
                        MaterialFilter.All -> "Все материалы"
                        MaterialFilter.Unknown -> "Неизвестен"
                        is MaterialFilter.Selected -> materialLabels[active.id] ?: "Материал недоступен"
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Txt("Материал: $filterName", p, 12)
                        Btn("Сбросить фильтр", p) { filter = MaterialFilter.All; filtersOpen = false }
                    }
                }
                if (filtersOpen) {
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Btn((if (filter == MaterialFilter.All) "✓ " else "") + "Все", p) { filter = MaterialFilter.All; filtersOpen = false }
                        Btn((if (filter == MaterialFilter.Unknown) "✓ " else "") + "Неизвестен", p) { filter = MaterialFilter.Unknown; filtersOpen = false }
                        state.materials.forEach { material -> Btn((if (filter == MaterialFilter.Selected(material.id)) "✓ " else "") + material.label, p) { filter = MaterialFilter.Selected(material.id); filtersOpen = false } }
                    }
                }
                if (sortOpen) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CatalogSort.entries.forEach { option -> Btn((if (sort == option) "✓ " else "") + option.label, p) { sort = option; sortOpen = false } }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn("Новая карточка", p, !state.saving && !state.technicalDirty) { model.create(); openCollection() }
                    Btn("Открыть выбранную карточку", p, state.selectedId != null && !state.saving && !state.technicalDirty) { openCollection() }
                }
                val selectedItem = state.items.find { it.id == state.selectedId }
                val selectedField = state.selectedField
                val rowIndex = items.indexOfFirst { it.id == selectedItem?.id }
                val columnIndex = (listOf(CatalogField.NAME) + visible).indexOf(selectedField)
                val selectionDescription = if (selectedItem != null && selectedField != null && rowIndex >= 0 && columnIndex >= 0) {
                    val raw = selectedItem.fieldValue(selectedField)
                    val value = when (selectedField) {
                        CatalogField.MATERIAL -> materialLabels[raw] ?: "—"
                        CatalogField.STATUS -> "В коллекции"
                        else -> raw.ifEmpty { "—" }
                    }
                    val coordinate = tableColumnLabel(columnIndex) + (rowIndex + 1)
                    "$coordinate · ${selectedItem.name} · ${state.displayLabel(selectedField)}: $value · источник: карточка"
                } else if (selectedItem != null && selectedField != null) {
                    "Выбранная ячейка скрыта фильтром или настройками столбцов."
                } else "Строк: ${items.size}. Выделите ячейку; Enter, F2 или двойной щелчок — редактирование."
                Spacer(Modifier.height(8.dp))
                Box(Modifier.fillMaxWidth().background(p.surface, RoundedCornerShape(6.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
                    Txt(selectionDescription, p, 12)
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = vertical) {
                    stickyHeader {
                        Row(Modifier.fillMaxWidth().height(40.dp).background(p.surface)) {
                            TableLabel("A", state.fieldLabel(CatalogField.NAME), p, Modifier.width(columnWidth(CatalogField.NAME)).fillMaxHeight())
                            Row(Modifier.weight(1f).horizontalScroll(horizontal)) {
                                visible.forEachIndexed { index, field -> TableLabel(tableColumnLabel(index + 1), state.fieldLabel(field), p, Modifier.width(columnWidth(field)).fillMaxHeight()) }
                            }
                        }
                    }
                    itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                        Row(Modifier.fillMaxWidth().height(36.dp)) {
                            TableCell(item, CatalogField.NAME, item.name, state.selectedId == item.id && state.selectedField == CatalogField.NAME, p, Modifier.width(columnWidth(CatalogField.NAME)).fillMaxHeight(), rowNumber = index + 1,
                                select = { model.selectTableCell(item.id, CatalogField.NAME) }, edit = { model.openTableCell(item.id, CatalogField.NAME) },
                                paste = { model.pasteTableCell(item.id, CatalogField.NAME, it, items, listOf(CatalogField.NAME) + visible) },
                                requester = focusRequesters.getOrPut(CellAddress(item.id, CatalogField.NAME)) { FocusRequester() }, move = { dr, dc -> moveCell(CellAddress(item.id, CatalogField.NAME), dr, dc) })
                            Row(Modifier.weight(1f).horizontalScroll(horizontal)) {
                                visible.forEach { field ->
                                    val raw = item.fieldValue(field)
                                    val text = when (field) {
                                        CatalogField.MATERIAL -> materialLabels[raw] ?: "—"
                                        CatalogField.STATUS -> "В коллекции"
                                        else -> raw.ifEmpty { "—" }
                                    }
                                    TableCell(item, field, text, state.selectedId == item.id && state.selectedField == field, p, Modifier.width(columnWidth(field)).fillMaxHeight(),
                                        select = { model.selectTableCell(item.id, field) }, edit = { model.openTableCell(item.id, field) },
                                        paste = { model.pasteTableCell(item.id, field, it, items, listOf(CatalogField.NAME) + visible) },
                                        requester = focusRequesters.getOrPut(CellAddress(item.id, field)) { FocusRequester() }, move = { dr, dc -> moveCell(CellAddress(item.id, field), dr, dc) })
                                }
                            }
                        }
                    }
                }
                HorizontalScrollbar(adapter = rememberScrollbarAdapter(horizontal), modifier = Modifier.fillMaxWidth().height(12.dp),
                    style = LocalScrollbarStyle.current.copy(unhoverColor = p.secondary.copy(alpha = 0.65f), hoverColor = p.accent))
            }
            "Материалы" -> {
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    Field("Новый материал в справочнике", newMaterial, p, enabled = !state.saving) { newMaterial = it }
                    Field("Описание нового материала", newMaterialDescription, p, multiline = true, enabled = !state.saving) { newMaterialDescription = it }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Btn("Добавить в справочник", p, !state.saving) { model.createMaterial(newMaterial, newMaterialDescription) { newMaterial = ""; newMaterialDescription = "" } }
                        Btn("Очистить новый материал", p, !state.saving) { newMaterial = ""; newMaterialDescription = "" }
                    }
                    Spacer(Modifier.height(8.dp))
                    if (state.materials.isEmpty()) Txt("Материалы ещё не добавлены", p)
                    state.materials.forEach { material ->
                        if (renameId == material.id) {
                            Field("Название материала", renameText, p, enabled = !state.saving) { renameText = it }
                            Field("Описание материала", renameDescription, p, multiline = true, enabled = !state.saving) { renameDescription = it }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Btn("Сохранить материал", p, !state.saving) { model.renameMaterial(material.id, renameText, renameDescription) { renameId = null } }
                                Btn("Отменить изменение", p, !state.saving) { renameId = null }
                            }
                        } else {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Column { Txt(material.label, p); material.description?.let { Txt(it, p, 12) } }
                                Btn("Переименовать: ${material.label}", p, !state.saving) { renameId = material.id; renameText = material.label; renameDescription = material.description.orEmpty() }
                            }
                        }
                    }
                }
            }
            "Атрибуты" -> {
                Txt("Видимость полей по представлениям. Название всегда отображается.", p)
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    orderedFields.forEach { field ->
                        val visibleField = field == CatalogField.NAME || field.id !in state.hiddenColumns
                        Btn((if (visibleField) "✓ " else "○ ") + state.fieldLabel(field), p, field != CatalogField.NAME) { model.toggleColumn(field) }
                        if (renameFieldId == field) {
                            Field("Подпись атрибута", renameFieldText, p, enabled = !state.saving) { renameFieldText = it }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Btn("Сохранить подпись", p, !state.saving) { model.renameField(field, renameFieldText) { renameFieldId = null } }
                                Btn("Отмена подписи", p, !state.saving) { renameFieldId = null }
                            }
                        } else Btn("Переименовать поле: ${state.fieldLabel(field)}", p, !state.saving) { renameFieldId = field; renameFieldText = state.fieldLabel(field) }
                        val requirement = when (field) {
                            CatalogField.NAME -> "обязательное"
                            CatalogField.STATUS -> "системное"
                            else -> "необязательное"
                        }
                        val unit = if (field.type == FieldType.Decimal) " · единица: мм" else ""
                        Txt("${field.type.label()} · $requirement · ${if (field.editable) "редактируется" else "только чтение"}$unit", p, 12)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(DisplayArea.Overview, DisplayArea.Inspector, DisplayArea.Catalog).forEach { area ->
                                Btn("${area.label}: ${if (state.fieldVisible(field, area)) "✓" else "○"} ${state.fieldLabel(field)}", p, field != CatalogField.NAME) { model.toggleFieldVisibility(area, field) }
                            }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Btn("← порядок: ${state.fieldLabel(field)}", p, field != CatalogField.NAME && orderedFields.indexOf(field) > 1) { model.moveColumn(field, -1) }
                            Btn("→ порядок: ${state.fieldLabel(field)}", p, field != CatalogField.NAME && orderedFields.indexOf(field) < orderedFields.lastIndex) { model.moveColumn(field, 1) }
                        }
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Btn("− ширина: ${state.fieldLabel(field)}", p, columnWidth(field) > 100.dp) { model.adjustColumnWidth(field, -20) }
                            Txt("${columnWidth(field).value.toInt()} dp", p, 12)
                            Btn("+ ширина: ${state.fieldLabel(field)}", p, columnWidth(field) < 400.dp) { model.adjustColumnWidth(field, 20) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(Modifier.fillMaxWidth().background(p.sidebar, RoundedCornerShape(6.dp)).horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Таблица", "Материалы", "Атрибуты").forEach { name -> SheetTab(name, sheet == name, p, !state.saving && state.tableEdit == null && state.pastePreview == null) { sheet = name } }
        }
    }
    state.pastePreview?.let { preview ->
        Dialog(onDismissRequest = { model.cancelPaste() }) {
            Column(Modifier.width(620.dp).heightIn(max = 560.dp).background(p.workspace, RoundedCornerShape(8.dp)).border(1.dp, p.border, RoundedCornerShape(8.dp)).padding(20.dp)) {
                Txt("Предпросмотр вставки", p, 18)
                Txt("Ячеек: ${preview.cells.size} · Ошибок: ${preview.errors.size}", p, 12)
                state.error?.let { Txt(it, p) }
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth()) {
                    items(preview.cells, key = { it.coordinate }) { cell ->
                        var expanded by remember(cell.coordinate) { mutableStateOf(false) }
                        fun visible(value: String) = if (expanded || value.length <= 160) value else value.take(160) + "…"
                        Txt("${cell.coordinate} · ${cell.rowName} · ${cell.fieldLabel}: ${visible(cell.oldValue)} → ${visible(cell.newValue)}", p, 12)
                        if (cell.oldValue.length > 160 || cell.newValue.length > 160) {
                            Btn(if (expanded) "Свернуть ${cell.coordinate}" else "Показать целиком ${cell.coordinate}", p) { expanded = !expanded }
                        }
                        cell.error?.let { Txt("Ошибка ${cell.coordinate}: $it", p, 12) }
                        Spacer(Modifier.height(6.dp))
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn(if (state.saving) "Сохранение…" else "Применить вставку", p, !state.saving && preview.errors.isEmpty() && preview.rows.isNotEmpty()) { model.confirmPaste() }
                    Btn("Отменить вставку", p, !state.saving) { model.cancelPaste() }
                }
            }
        }
    }
    state.tableEdit?.let { edit ->
        Dialog(onDismissRequest = { model.cancelTableEdit() }) {
            Column(Modifier.width(460.dp).heightIn(max = 560.dp).background(p.workspace, RoundedCornerShape(8.dp)).border(1.dp, p.border, RoundedCornerShape(8.dp)).padding(20.dp).onPreviewKeyEvent { event ->
                when {
                    event.type != KeyEventType.KeyDown -> false
                    event.key == Key.Escape && !state.saving -> { model.cancelTableEdit(); true }
                    edit.field.type == FieldType.Material && !state.saving && (event.key == Key.DirectionDown || event.key == Key.DirectionUp) -> {
                        val choices = listOf("") + state.materials.map { it.id }
                        val index = choices.indexOf(edit.value).coerceAtLeast(0)
                        val next = (index + if (event.key == Key.DirectionDown) 1 else -1).coerceIn(0, choices.lastIndex)
                        model.tableValue(choices[next]); true
                    }
                    event.key == Key.Tab && !state.saving -> {
                        val next = adjacentEditableCell(items.map { it.id }, listOf(CatalogField.NAME) + visible, CellAddress(edit.razorId, edit.field), backwards = event.isShiftPressed)
                        model.saveTableCell(next); true
                    }
                    event.key == Key.Enter && edit.field.type != FieldType.Multiline && !state.saving -> { model.saveTableCell(); true }
                    else -> false
                }
            }) {
                Txt("Изменить: ${state.fieldLabel(edit.field)}", p, 18)
                state.error?.let { Txt(it, p) }
                Spacer(Modifier.height(8.dp))
                if (edit.field.type == FieldType.Material) {
                    Txt("Выбор стрелками вверх/вниз; Tab сохраняет и переходит дальше.", p, 12)
                    Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                        Btn((if (edit.value.isEmpty()) "✓ " else "") + "Неизвестен", p, !state.saving) { model.tableValue("") }
                        state.materials.forEach { material -> Btn((if (edit.value == material.id) "✓ " else "") + material.label, p, !state.saving) { model.tableValue(material.id) } }
                    }
                } else {
                    Field("Значение", edit.value, p, multiline = edit.field.type == FieldType.Multiline, enabled = !state.saving) { model.tableValue(it) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn(if (state.saving) "Сохранение…" else "Сохранить ячейку", p, !state.saving) { model.saveTableCell() }
                    Btn("Отмена ячейки", p, !state.saving) { model.cancelTableEdit() }
                }
            }
        }
    }
}

@Composable private fun SheetTab(name: String, selected: Boolean, p: Palette, enabled: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(Modifier.padding(vertical = 6.dp)
        .background(if (selected) p.selection else p.sidebar, RoundedCornerShape(6.dp))
        .border(if (focused) 2.dp else 1.dp, if (focused) p.accent else if (selected) p.selection else p.sidebar, RoundedCornerShape(6.dp))
        .onFocusChanged { focused = it.isFocused }
        .clickable(enabled = enabled, role = Role.Tab, onClick = onClick)
        .padding(horizontal = 12.dp, vertical = 8.dp)) {
        BasicText((if (selected) "✓ " else "") + name, style = TextStyle(color = if (!enabled) p.secondary else if (selected) p.accent else p.text, fontSize = 14.sp))
    }
}

private fun FieldType.label(): String = when (this) {
    FieldType.Text -> "Текст"
    FieldType.Multiline -> "Многострочный текст"
    FieldType.Decimal -> "Десятичное число"
    FieldType.Date -> "Дата"
    FieldType.Material -> "Материал"
    FieldType.Status -> "Статус"
}

@Composable private fun TableLabel(coordinate: String, text: String, p: Palette, modifier: Modifier) {
    Row(modifier.border(0.5.dp, p.border).padding(horizontal = 8.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BasicText(coordinate, style = TextStyle(color = p.accent, fontSize = 12.sp))
        BasicText(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = p.text, fontSize = 12.sp))
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun TableCell(item: RazorEntity, field: CatalogField, text: String, selected: Boolean, p: Palette, modifier: Modifier, rowNumber: Int? = null, select: () -> Unit, edit: () -> Unit, paste: (String) -> Unit, requester: FocusRequester, move: (Int, Int) -> Unit) {
    var focused by remember(item.id, field) { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val copyText = when (field) {
        CatalogField.MATERIAL -> if (item.materialId == null) "" else text
        CatalogField.STATUS -> text
        else -> item.fieldValue(field)
    }
    Box(modifier.testTag("cell:${item.id}:${field.key}").border(if (focused) 2.dp else 0.5.dp, if (focused) p.accent else p.border)
        .background(if (selected) p.selection else p.workspace).focusRequester(requester).onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent { event ->
            when {
                event.type != KeyEventType.KeyDown -> false
                (event.isCtrlPressed || event.isMetaPressed) && event.key == Key.C -> { clipboard.setText(AnnotatedString(copyText)); true }
                (event.isCtrlPressed || event.isMetaPressed) && event.key == Key.V && field.editable -> { clipboard.getText()?.text?.let(paste); true }
                event.key == Key.DirectionLeft -> { move(0, -1); true }
                event.key == Key.DirectionRight -> { move(0, 1); true }
                event.key == Key.DirectionUp -> { move(-1, 0); true }
                event.key == Key.DirectionDown -> { move(1, 0); true }
                field.editable && (event.key == Key.F2 || event.key == Key.Enter) -> { edit(); true }
                else -> false
            }
        }.combinedClickable(role = Role.Button, onClick = select, onDoubleClick = if (field.editable) edit else null).padding(horizontal = 8.dp, vertical = 8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (rowNumber != null) BasicText(rowNumber.toString(), style = TextStyle(color = p.secondary, fontSize = 12.sp))
            BasicText(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = p.text, fontSize = 14.sp))
        }
    }
}
