package com.gasp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.input.key.*
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.gasp.data.*

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun TechnicalData(state: CollectionState, model: CollectionModel, p: Palette, modifier: Modifier, openCollection: () -> Unit) {
    var sheet by remember { mutableStateOf("Таблица") }
    var query by remember { mutableStateOf("") }
    var filter by remember { mutableStateOf<MaterialFilter>(MaterialFilter.All) }
    var sort by remember { mutableStateOf(CatalogSort.NameAscending) }
    var filtersOpen by remember { mutableStateOf(false) }
    var sortOpen by remember { mutableStateOf(false) }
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
    val visible = CatalogField.entries.filter { it !in listOf(CatalogField.NAME) && it.id !in state.hiddenColumns }
    val materialLabels = state.materials.associate { it.id to it.label }
    val items = remember(state.items, state.materials, query, filter, sort) { catalogView(state.items, state.materials, query, filter, sort) }
    Column(modifier.fillMaxHeight().padding(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Txt("Технические данные", p, 22)
            Btn("К коллекции", p, !state.saving && state.tableEdit == null && !state.technicalDirty) { openCollection() }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Таблица", "Материалы", "Атрибуты").forEach { name -> Btn((if (sheet == name) "✓ " else "") + name, p, !state.saving && state.tableEdit == null) { sheet = name } }
        }
        state.error?.let { Txt(it, p); Spacer(Modifier.height(4.dp)) }
        if (state.technicalDirty) Txt("Сохраните или отмените изменения перед выходом из раздела.", p, 12)
        if (!state.ready) {
            Txt(if (state.loading) "Открываем хранилище…" else "Выберите папку хранилища в разделе коллекции.", p)
        } else when (sheet) {
            "Таблица" -> {
                Field("Поиск по таблице", query, p) { query = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn("Фильтр по материалу", p) { filtersOpen = !filtersOpen }
                    Btn("Сортировка: ${sort.label}", p) { sortOpen = !sortOpen }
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
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Btn("Новая карточка", p, !state.saving && !state.technicalDirty) { model.create(); openCollection() }
                    Btn("Открыть выбранную карточку", p, state.selectedId != null && !state.saving && !state.technicalDirty) { openCollection() }
                }
                val selectedItem = state.items.find { it.id == state.selectedId }
                val selectedField = state.selectedField
                if (selectedItem != null && selectedField != null) {
                    val raw = selectedItem.fieldValue(selectedField)
                    val value = when (selectedField) {
                        CatalogField.MATERIAL -> materialLabels[raw] ?: "—"
                        CatalogField.STATUS -> "В коллекции"
                        else -> raw.ifEmpty { "—" }
                    }
                    Txt("${selectedItem.name} · ${state.displayLabel(selectedField)}: $value", p, 12)
                } else Txt("Строк: ${items.size}. Выделите ячейку; Enter, F2 или двойной щелчок — редактирование.", p, 12)
                Spacer(Modifier.height(8.dp))
                LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
                    stickyHeader {
                        Row(Modifier.fillMaxWidth().height(40.dp).background(p.surface)) {
                            TableLabel(state.fieldLabel(CatalogField.NAME), p, Modifier.width(columnWidth(CatalogField.NAME)).fillMaxHeight())
                            Row(Modifier.weight(1f).horizontalScroll(horizontal)) {
                                visible.forEach { field -> TableLabel(state.fieldLabel(field), p, Modifier.width(columnWidth(field)).fillMaxHeight()) }
                            }
                        }
                    }
                    items(items, key = { it.id }) { item ->
                        Row(Modifier.fillMaxWidth().height(36.dp)) {
                            TableCell(item, CatalogField.NAME, item.name, state.selectedId == item.id && state.selectedField == CatalogField.NAME, p, Modifier.width(columnWidth(CatalogField.NAME)).fillMaxHeight(),
                                select = { model.selectTableCell(item.id, CatalogField.NAME) }, edit = { model.openTableCell(item.id, CatalogField.NAME) },
                                paste = { model.pasteTableCell(item.id, CatalogField.NAME, it) })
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
                                        paste = { model.pasteTableCell(item.id, field, it) })
                                }
                            }
                        }
                    }
                }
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
                    CatalogField.entries.forEach { field ->
                        val visibleField = field == CatalogField.NAME || field.id !in state.hiddenColumns
                        Btn((if (visibleField) "✓ " else "○ ") + state.fieldLabel(field), p, field != CatalogField.NAME) { model.toggleColumn(field) }
                        if (renameFieldId == field) {
                            Field("Подпись атрибута", renameFieldText, p, enabled = !state.saving) { renameFieldText = it }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Btn("Сохранить подпись", p, !state.saving) { model.renameField(field, renameFieldText) { renameFieldId = null } }
                                Btn("Отмена подписи", p, !state.saving) { renameFieldId = null }
                            }
                        } else Btn("Переименовать поле: ${state.fieldLabel(field)}", p, !state.saving) { renameFieldId = field; renameFieldText = state.fieldLabel(field) }
                        Txt("${field.type.label()} · ${if (field.editable) "редактируется" else "только чтение"}", p, 12)
                        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(DisplayArea.Overview, DisplayArea.Inspector, DisplayArea.Catalog).forEach { area ->
                                Btn("${area.label}: ${if (state.fieldVisible(field, area)) "✓" else "○"} ${state.fieldLabel(field)}", p, field != CatalogField.NAME) { model.toggleFieldVisibility(area, field) }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Btn("− ширина: ${state.fieldLabel(field)}", p, columnWidth(field) > 100.dp) { model.adjustColumnWidth(field, -20) }
                            Txt("${columnWidth(field).value.toInt()} dp", p, 12)
                            Btn("+ ширина: ${state.fieldLabel(field)}", p, columnWidth(field) < 400.dp) { model.adjustColumnWidth(field, 20) }
                        }
                    }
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
                    event.key == Key.Enter && edit.field.type != FieldType.Multiline && !state.saving -> { model.saveTableCell(); true }
                    else -> false
                }
            }) {
                Txt("Изменить: ${state.fieldLabel(edit.field)}", p, 18)
                state.error?.let { Txt(it, p) }
                Spacer(Modifier.height(8.dp))
                if (edit.field.type == FieldType.Material) {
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

private fun FieldType.label(): String = when (this) {
    FieldType.Text -> "Текст"
    FieldType.Multiline -> "Многострочный текст"
    FieldType.Decimal -> "Десятичное число"
    FieldType.Date -> "Дата"
    FieldType.Material -> "Материал"
    FieldType.Status -> "Статус"
}

@Composable private fun TableLabel(text: String, p: Palette, modifier: Modifier) {
    Box(modifier.border(0.5.dp, p.border).padding(horizontal = 8.dp, vertical = 8.dp)) { BasicText(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = p.text, fontSize = 12.sp)) }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable private fun TableCell(item: RazorEntity, field: CatalogField, text: String, selected: Boolean, p: Palette, modifier: Modifier, select: () -> Unit, edit: () -> Unit, paste: (String) -> Unit) {
    var focused by remember(item.id, field) { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val copyText = when (field) {
        CatalogField.MATERIAL -> if (item.materialId == null) "" else text
        CatalogField.STATUS -> text
        else -> item.fieldValue(field)
    }
    Box(modifier.testTag("cell:${item.id}:${field.key}").border(if (focused) 2.dp else 0.5.dp, if (focused) p.accent else p.border)
        .background(if (selected) p.selection else p.workspace).onFocusChanged { focused = it.isFocused }
        .onPreviewKeyEvent { event ->
            when {
                event.type != KeyEventType.KeyDown -> false
                (event.isCtrlPressed || event.isMetaPressed) && event.key == Key.C -> { clipboard.setText(AnnotatedString(copyText)); true }
                (event.isCtrlPressed || event.isMetaPressed) && event.key == Key.V && field.editable -> { clipboard.getText()?.text?.let(paste); true }
                field.editable && (event.key == Key.F2 || event.key == Key.Enter) -> { edit(); true }
                else -> false
            }
        }.combinedClickable(role = Role.Button, onClick = select, onDoubleClick = if (field.editable) edit else null).padding(horizontal = 8.dp, vertical = 8.dp)) {
        BasicText(text, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = p.text, fontSize = 14.sp))
    }
}
