package com.gasp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.gasp.data.*
import java.nio.file.Path
import java.util.prefs.Preferences
import javax.swing.JFileChooser
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import kotlinx.serialization.json.Json

private fun parseColumnWidths(value: String): Map<String, Int> = value.split(';').mapNotNull { entry ->
    val pair = entry.split('=', limit = 2)
    val field = CatalogField.entries.firstOrNull { it.id == pair.firstOrNull() } ?: return@mapNotNull null
    val width = pair.getOrNull(1)?.toIntOrNull()?.takeIf { it in 100..400 } ?: return@mapNotNull null
    field.id to width
}.toMap()

private fun parseColumnOrder(value: String): List<String> {
    val allowed = CatalogField.entries.map { it.id }
    val stored = value.split(',').filter { it in allowed && it != CatalogField.NAME.id }.distinct()
    return listOf(CatalogField.NAME.id) + stored + allowed.filter { it != CatalogField.NAME.id && it !in stored }
}

private fun defaultHidden(visible: Set<CatalogField>): Set<String> = CatalogField.entries.filterNot { it in visible }.map { it.id }.toSet()
private val defaultInspectorHidden = defaultHidden(setOf(CatalogField.NAME, CatalogField.MANUFACTURER, CatalogField.MATERIAL, CatalogField.STATUS, CatalogField.CURRENT_RECORD))
private val defaultCatalogHidden = defaultHidden(setOf(CatalogField.NAME, CatalogField.MANUFACTURER, CatalogField.MATERIAL))
private fun readHidden(prefs: Preferences?, key: String, fallback: Set<String>): Set<String> =
    prefs?.get(key, null)?.split(',')?.filter(String::isNotBlank)?.toSet() ?: fallback

data class TableEdit(val razorId: String, val field: CatalogField, val revision: Int, val value: String)

data class CollectionState(val tableEdit: TableEdit? = null, val pastePreview: PastePreview? = null, val technicalDirty: Boolean = false, val selectedField: CatalogField? = null, val hiddenColumns: Set<String> = emptySet(), val hiddenOverview: Set<String> = emptySet(), val hiddenInspector: Set<String> = defaultInspectorHidden, val hiddenCatalog: Set<String> = defaultCatalogHidden, val columnWidths: Map<String, Int> = emptyMap(), val columnOrder: List<String> = parseColumnOrder(""), val fieldLabels: Map<String, String> = emptyMap(), val themeName: String = "Graphite", val vaultId: String? = null, val items: List<RazorEntity> = emptyList(), val deleted: List<RazorEntity> = emptyList(), val archived: List<RazorEntity> = emptyList(), val materials: List<MaterialEntity> = emptyList(), val selectedId: String? = null, val editRevision: Int? = null, val loading: Boolean = false, val ready: Boolean = false, val saving: Boolean = false, val error: String? = null, val editing: Boolean = false, val name: String = "", val manufacturer: String = "", val model: String = "", val country: String = "", val productionYear: String = "", val currentRecord: String = "", val spineMeasurement: String = "", val bladeWidthRecord: String = "", val acquiredOn: String = "", val tags: String = "", val materialId: String? = null, val newMaterial: String = "", val description: String = "", val search: String = "", val confirmDelete: Boolean = false)

internal fun CollectionState.fieldVisible(field: CatalogField, area: DisplayArea): Boolean {
    if (field == CatalogField.NAME) return true
    return field.id !in when (area) {
        DisplayArea.Overview -> hiddenOverview
        DisplayArea.Inspector -> hiddenInspector
        DisplayArea.Catalog -> hiddenCatalog
        DisplayArea.Table -> hiddenColumns
    }
}

internal fun CollectionState.fieldLabel(field: CatalogField): String = fieldLabels[field.id] ?: field.label
internal fun CollectionState.displayLabel(field: CatalogField): String = fieldLabels[field.id] ?: field.displayLabel()

class CollectionModel(
    persistSettings: Boolean = true,
    private val prefs: Preferences? = if (persistSettings) Preferences.userRoot().node("com/gasp/catalog") else null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var db: CatalogDatabase? = null
    private var repo: CatalogRepository? = null
    private var observer: Job? = null
    private val mutable = MutableStateFlow(CollectionState(themeName = prefs?.get("theme", "Graphite") ?: "Graphite", hiddenColumns = prefs?.get("hiddenColumns", "")?.split(',')?.filter { it.isNotBlank() }?.toSet() ?: emptySet(), columnWidths = parseColumnWidths(prefs?.get("columnWidths", "").orEmpty()), columnOrder = parseColumnOrder(prefs?.get("columnOrder", "").orEmpty()),
        hiddenOverview = readHidden(prefs, "hiddenOverview", emptySet()),
        hiddenInspector = readHidden(prefs, "hiddenInspector", defaultInspectorHidden),
        hiddenCatalog = readHidden(prefs, "hiddenCatalog", defaultCatalogHidden)))
    val state: StateFlow<CollectionState> = mutable.asStateFlow()
    init { prefs?.get("vault", null)?.let { openVault(Path.of(it)) } }
    fun chooseVault() {
        val chooser = JFileChooser().apply { fileSelectionMode = JFileChooser.DIRECTORIES_ONLY; dialogTitle = "Выберите папку хранилища Gasp" }
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) openVault(chooser.selectedFile.toPath())
    }
    internal fun openVault(path: Path) {
        while (true) {
            val current = mutable.value
            if (current.loading || current.saving || current.editing || current.tableEdit != null || current.technicalDirty || current.pastePreview != null) return
            if (mutable.compareAndSet(current, current.copy(loading = true, error = null))) break
        }
        scope.launch {
            try {
                val opened = withContext(Dispatchers.IO) {
                    val root = initializeVault(path)
                    val candidate = openCatalog(root.resolve("gasp.db"))
                    try { candidate.catalogDao().observeAll().first(); candidate to root } catch (e: Exception) { candidate.close(); throw e }
                }
                try { prefs?.put("vault", opened.second.toString()) }
                catch (e: Exception) { opened.first.close(); throw e }
                observer?.cancelAndJoin(); db?.close(); db = opened.first; repo = CatalogRepository(opened.first)
                mutable.value = CollectionState(ready = true, vaultId = opened.second.toString(), themeName = mutable.value.themeName, hiddenColumns = mutable.value.hiddenColumns, columnWidths = mutable.value.columnWidths, columnOrder = mutable.value.columnOrder,
                    hiddenOverview = mutable.value.hiddenOverview, hiddenInspector = mutable.value.hiddenInspector, hiddenCatalog = mutable.value.hiddenCatalog)
                observer = scope.launch { try { combine(repo!!.razors, repo!!.deleted, repo!!.materials, repo!!.archived, repo!!.attributeSettings) { items, deleted, materials, archived, settings -> Triple(items, deleted, materials) to (archived to settings) }.collect { (entries, extras) -> mutable.update { it.copy(items = entries.first, deleted = entries.second, materials = entries.third, archived = extras.first, fieldLabels = extras.second.associate { setting -> setting.fieldId to setting.label }) } } } catch (e: CancellationException) { throw e } catch (e: Exception) { mutable.update { it.copy(error = "Не удалось загрузить коллекцию: ${e.message}") } } }
            } catch (e: Exception) { mutable.update { it.copy(loading = false, error = "Не удалось открыть хранилище: ${e.message}") } }
        }
    }
    fun chooseTheme(name: String) {
        if (Theme.entries.none { it.label == name }) return
        try {
            prefs?.put("theme", name)
            mutable.update { it.copy(themeName = name) }
        } catch (e: Exception) { mutable.update { it.copy(error = "Не удалось сохранить тему: ${e.message}") } }
    }
    fun setTechnicalDirty(value: Boolean) { mutable.update { it.copy(technicalDirty = value) } }
    fun toggleColumn(field: CatalogField) {
        if (field == CatalogField.NAME) return
        val next = state.value.hiddenColumns.toMutableSet().apply { if (!add(field.id)) remove(field.id) }.toSet()
        try { prefs?.put("hiddenColumns", next.sorted().joinToString(",")); mutable.update { it.copy(hiddenColumns = next, selectedField = if (it.selectedField == field && field.id in next) null else it.selectedField) } }
        catch (e: Exception) { mutable.update { it.copy(error = "Не удалось сохранить настройки столбцов: ${e.message}") } }
    }
    fun toggleFieldVisibility(area: DisplayArea, field: CatalogField) {
        if (field == CatalogField.NAME) return
        if (area == DisplayArea.Table) { toggleColumn(field); return }
        val current = when (area) {
            DisplayArea.Overview -> state.value.hiddenOverview
            DisplayArea.Inspector -> state.value.hiddenInspector
            DisplayArea.Catalog -> state.value.hiddenCatalog
            DisplayArea.Table -> return
        }
        val next = current.toMutableSet().apply { if (!add(field.id)) remove(field.id) }.toSet()
        val key = when (area) {
            DisplayArea.Overview -> "hiddenOverview"
            DisplayArea.Inspector -> "hiddenInspector"
            DisplayArea.Catalog -> "hiddenCatalog"
            DisplayArea.Table -> return
        }
        try {
            prefs?.put(key, next.sorted().joinToString(","))
            mutable.update { state -> when (area) {
                DisplayArea.Overview -> state.copy(hiddenOverview = next)
                DisplayArea.Inspector -> state.copy(hiddenInspector = next)
                DisplayArea.Catalog -> state.copy(hiddenCatalog = next)
                DisplayArea.Table -> state
            } }
        } catch (e: Exception) { mutable.update { it.copy(error = "Не удалось сохранить видимость поля: ${e.message}") } }
    }
    fun moveColumn(field: CatalogField, delta: Int) {
        if (field == CatalogField.NAME || delta !in listOf(-1, 1)) return
        val next = parseColumnOrder(state.value.columnOrder.joinToString(",")).toMutableList()
        val index = next.indexOf(field.id)
        val target = index + delta
        if (index < 1 || target < 1 || target >= next.size) return
        next[index] = next[target]
        next[target] = field.id
        try {
            prefs?.put("columnOrder", next.joinToString(","))
            mutable.update { it.copy(columnOrder = next.toList()) }
        } catch (e: Exception) { mutable.update { it.copy(error = "Не удалось сохранить порядок столбцов: ${e.message}") } }
    }
    fun adjustColumnWidth(field: CatalogField, delta: Int) {
        val next = state.value.columnWidths.toMutableMap()
        next[field.id] = ((next[field.id] ?: 180) + delta).coerceIn(100, 400)
        try {
            prefs?.put("columnWidths", next.toSortedMap().entries.joinToString(";") { "${it.key}=${it.value}" })
            mutable.update { it.copy(columnWidths = next.toMap()) }
        } catch (e: Exception) { mutable.update { it.copy(error = "Не удалось сохранить ширину столбца: ${e.message}") } }
    }
    fun openTableCell(id: String, field: CatalogField) {
        if (!field.editable) return
        mutable.update { current ->
            val item = current.items.find { it.id == id }
            if (current.saving || current.tableEdit != null || current.pastePreview != null || item == null) current
            else current.copy(selectedId = id, selectedField = field, tableEdit = TableEdit(id, field, item.revision, item.fieldValue(field)), error = null)
        }
    }
    fun selectTableCell(id: String, field: CatalogField) {
        if (state.value.saving || state.value.tableEdit != null || state.value.pastePreview != null) return
        mutable.update { it.copy(selectedId = id, selectedField = field, error = null) }
    }
    fun pasteTableCell(id: String, field: CatalogField, text: String, visibleRows: List<RazorEntity>? = null, visibleColumns: List<CatalogField>? = null) {
        if (!field.editable || state.value.saving || state.value.tableEdit != null || state.value.pastePreview != null) return
        if ('\n' in text || '\r' in text || '\t' in text) {
            if (visibleRows == null || visibleColumns == null) {
                mutable.update { it.copy(error = "Не удалось определить видимый диапазон таблицы") }
                return
            }
            try {
                val current = state.value
                val preview = preparePaste(visibleRows, visibleColumns, CellAddress(id, field), text, current.materials, current.fieldLabels)
                mutable.update { if (it.saving || it.tableEdit != null || it.pastePreview != null) it else it.copy(selectedId = id, selectedField = field, pastePreview = preview, error = null) }
            } catch (e: IllegalArgumentException) { mutable.update { it.copy(error = e.message ?: "Не удалось подготовить вставку") } }
            return
        }
        val value = if (field.type == FieldType.Material) {
            val label = text.trim()
            if (label.isEmpty()) "" else {
                val matches = state.value.materials.filter { it.label.equals(label, ignoreCase = true) }
                if (matches.size != 1) {
                    mutable.update { it.copy(error = "Материал не найден или название неоднозначно") }
                    return
                }
                matches.single().id
            }
        } else text
        mutable.update { current ->
            val item = current.items.find { it.id == id }
            if (current.saving || current.tableEdit != null || current.pastePreview != null || item == null) current
            else current.copy(selectedId = id, selectedField = field, tableEdit = TableEdit(id, field, item.revision, value), error = null)
        }
    }
    fun cancelPaste() { if (!state.value.saving) mutable.update { it.copy(pastePreview = null, error = null) } }
    fun confirmPaste() {
        val s = beginWrite { it.pastePreview != null && it.pastePreview.errors.isEmpty() && it.pastePreview.rows.isNotEmpty() } ?: return
        val preview = s.pastePreview ?: return
        scope.launch { try {
            requireNotNull(repo).applyRange(preview)
            mutable.update { it.copy(saving = false, pastePreview = null, error = null) }
        } catch (e: Exception) { mutable.update { it.copy(saving = false, error = e.message ?: "Ошибка вставки диапазона") } } }
    }
    fun tableValue(value: String) { mutable.update { current -> current.copy(tableEdit = current.tableEdit?.copy(value = value), error = null) } }
    fun cancelTableEdit() { if (!state.value.saving) mutable.update { it.copy(tableEdit = null, error = null) } }
    fun saveTableCell(next: CellAddress? = null) {
        val s = beginWrite { it.tableEdit != null } ?: return
        val edit = s.tableEdit ?: return
        scope.launch {
            val repository = requireNotNull(repo)
            try {
                repository.updateField(edit.razorId, edit.field, edit.value, edit.revision)
            } catch (e: Exception) {
                mutable.update { it.copy(saving = false, error = e.message ?: "Ошибка сохранения ячейки") }
                return@launch
            }
            // The write has committed; a later read failure must not be reported as a failed save.
            val nextResult = try { Result.success(next?.let { repository.findActive(it.razorId) }) }
                catch (e: Exception) { Result.failure(e) }
            val nextItem = nextResult.getOrNull()
            mutable.update { current ->
                val nextEdit = if (next != null && nextItem != null && next.field.editable) TableEdit(nextItem.id, next.field, nextItem.revision, nextItem.fieldValue(next.field)) else null
                current.copy(saving = false, tableEdit = nextEdit,
                    selectedId = nextEdit?.razorId ?: edit.razorId,
                    selectedField = nextEdit?.field ?: edit.field,
                    error = when {
                        nextResult.isFailure -> "Изменение сохранено, но не удалось открыть следующую карточку"
                        next != null && nextItem == null -> "Изменение сохранено, но следующая карточка больше недоступна"
                        else -> null
                    })
            }
        }
    }
    fun renameField(field: CatalogField, label: String, onSuccess: () -> Unit) {
        beginWrite() ?: return
        scope.launch { try {
            requireNotNull(repo).renameField(field, label)
            mutable.update { it.copy(saving = false) }
            onSuccess()
        } catch (e: Exception) { mutable.update { it.copy(saving = false, error = e.message ?: "Ошибка изменения атрибута") } } }
    }
    fun createMaterial(label: String, description: String, onSuccess: () -> Unit) {
        beginWrite() ?: return
        scope.launch { try {
            requireNotNull(repo).addMaterial(label, description)
            mutable.update { it.copy(saving = false) }
            onSuccess()
        } catch (e: Exception) { mutable.update { it.copy(saving = false, error = e.message ?: "Ошибка создания материала") } } }
    }
    fun renameMaterial(id: String, label: String, description: String, onSuccess: () -> Unit) {
        beginWrite() ?: return
        scope.launch { try {
            requireNotNull(repo).renameMaterial(id, label, description)
            mutable.update { it.copy(saving = false) }
            onSuccess()
        } catch (e: Exception) { mutable.update { it.copy(saving = false, error = e.message ?: "Ошибка изменения материала") } } }
    }
    fun select(id: String?) { mutable.update { it.copy(selectedId = id, selectedField = null, editing = false, confirmDelete = false, error = null) } }
    fun create() { mutable.update { it.copy(selectedId = null, editRevision = null, confirmDelete = false, editing = true, name = "", manufacturer = "", model = "", country = "", productionYear = "", currentRecord = "", spineMeasurement = "", bladeWidthRecord = "", acquiredOn = "", tags = "", materialId = null, newMaterial = "", description = "", error = null) } }
    fun edit() { val item = state.value.items.find { it.id == state.value.selectedId } ?: return; mutable.update { it.copy(editing = true, confirmDelete = false, editRevision = item.revision, name = item.name, manufacturer = item.manufacturer.orEmpty(), model = item.model.orEmpty(), country = item.country.orEmpty(), productionYear = item.productionYear.orEmpty(), currentRecord = item.currentRecord.orEmpty(), spineMeasurement = item.spineMeasurement.orEmpty(), bladeWidthRecord = item.bladeWidthRecord.orEmpty(), acquiredOn = item.acquiredOn.orEmpty(), tags = Json.decodeFromString<List<String>>(item.tagsJson).joinToString(", "), materialId = item.materialId, newMaterial = "", description = item.description.orEmpty(), error = null) } }
    fun field(name: String? = null, manufacturer: String? = null, model: String? = null, country: String? = null, productionYear: String? = null, currentRecord: String? = null, spineMeasurement: String? = null, bladeWidthRecord: String? = null, acquiredOn: String? = null, tags: String? = null, newMaterial: String? = null, description: String? = null, search: String? = null) { mutable.update { it.copy(name = name ?: it.name, manufacturer = manufacturer ?: it.manufacturer, model = model ?: it.model, country = country ?: it.country, productionYear = productionYear ?: it.productionYear, currentRecord = currentRecord ?: it.currentRecord, spineMeasurement = spineMeasurement ?: it.spineMeasurement, bladeWidthRecord = bladeWidthRecord ?: it.bladeWidthRecord, acquiredOn = acquiredOn ?: it.acquiredOn, tags = tags ?: it.tags, newMaterial = newMaterial ?: it.newMaterial, description = description ?: it.description, search = search ?: it.search, error = null) } }
    fun selectMaterial(id: String?) { mutable.update { it.copy(materialId = id) } }
    private fun beginWrite(guard: (CollectionState) -> Boolean = { true }): CollectionState? {
        while (true) {
            val current = mutable.value
            if (!current.ready || current.saving || current.loading || !guard(current)) return null
            if (mutable.compareAndSet(current, current.copy(saving = true, error = null))) return current
        }
    }
    fun addMaterial() {
        val current = beginWrite { it.editing } ?: return
        scope.launch { try {
            val id = requireNotNull(repo).addMaterial(current.newMaterial)
            mutable.update { it.copy(saving = false, materialId = id, newMaterial = "") }
        } catch (e: Exception) { mutable.update { it.copy(saving = false, error = e.message ?: "Ошибка создания материала") } } }
    }
    fun cancel() { if (!state.value.saving) mutable.update { it.copy(editing = false, error = null) } }
    fun save() {
        val s = beginWrite { it.editing } ?: return
        scope.launch { try {
            val draft = RazorDraft(s.name, s.manufacturer, s.model, s.country, s.productionYear, s.materialId, s.spineMeasurement, s.bladeWidthRecord, s.acquiredOn, s.currentRecord, s.description, s.tags)
            val id = requireNotNull(repo).saveDraft(s.selectedId, draft, s.editRevision)
            mutable.update { it.copy(saving = false, editing = false, selectedId = id) }
        } catch (e: Exception) { mutable.update { it.copy(saving = false, error = e.message ?: "Ошибка сохранения") } } }
    }
    fun confirmDelete(value: Boolean) { mutable.update { it.copy(confirmDelete = value) } }
    fun delete() {
        val current = beginWrite() ?: return
        val id = current.selectedId
        if (id == null) { mutable.update { it.copy(saving = false) }; return }
        mutable.update { it.copy(confirmDelete = false) }
        scope.launch { try {
            requireNotNull(repo).delete(id)
            mutable.update { it.copy(saving = false, selectedId = null) }
        } catch (e: Exception) { mutable.update { it.copy(saving = false, error = e.message ?: "Ошибка удаления") } } }
    }
    fun setArchived(id: String, archive: Boolean) {
        beginWrite() ?: return
        scope.launch { try {
            requireNotNull(repo).setArchived(id, archive)
            mutable.update { it.copy(saving = false, selectedId = if (archive) null else it.selectedId) }
        } catch (e: Exception) { mutable.update { it.copy(saving = false, error = e.message ?: "Ошибка изменения архива") } } }
    }
    fun restore(id: String) {
        beginWrite() ?: return
        scope.launch { try {
            requireNotNull(repo).restore(id)
            mutable.update { it.copy(saving = false) }
        } catch (e: Exception) { mutable.update { it.copy(saving = false, error = e.message ?: "Ошибка восстановления") } } }
    }
    fun close() { observer?.cancel(); scope.cancel(); db?.close() }
}

@Composable
fun CollectionApp(model: CollectionModel) {
    val s by model.state.collectAsState()
    val theme = Theme.entries.firstOrNull { it.label == s.themeName } ?: Theme.Graphite
    var gallery by remember { mutableStateOf(true) }
    var technical by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var inspectorOpen by remember { mutableStateOf(true) }
    var inspectorToggleFocused by remember { mutableStateOf(false) }
    var materialFilter by remember { mutableStateOf<MaterialFilter>(MaterialFilter.All) }
    var sort by remember { mutableStateOf(CatalogSort.NameAscending) }
    var filterExpanded by remember { mutableStateOf(false) }
    var sortExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(s.vaultId) {
        materialFilter = MaterialFilter.All
        filterExpanded = false
        sortExpanded = false
    }
    val p = theme.palette
    val current = s.items.find { it.id == s.selectedId }
    val materialNames = s.materials.associate { it.id to it.label }
    fun materialLabel(id: String?) = materialNames[id] ?: "—"
    BoxWithConstraints(Modifier.fillMaxSize().onPreviewKeyEvent { event ->
        if (event.type != KeyEventType.KeyDown) false else when {
            (event.isCtrlPressed || event.isMetaPressed) && event.key == Key.N && !technical && s.ready && !s.editing && !s.saving && s.selectedId == null -> { model.create(); true }
            (event.isCtrlPressed || event.isMetaPressed) && event.key == Key.S && s.editing && !s.saving -> { model.save(); true }
            event.key == Key.Escape && (s.tableEdit != null || s.pastePreview != null) -> false
            event.key == Key.Escape && s.confirmDelete -> { model.confirmDelete(false); true }
            event.key == Key.Escape && s.editing && !s.saving -> { model.cancel(); true }
            event.key == Key.F2 && !technical && s.ready && !s.editing && !s.saving && current != null -> { model.edit(); true }
            event.key == Key.Delete && !technical && s.ready && !s.editing && !s.saving && current != null -> { model.confirmDelete(true); true }
            else -> false
        }
    }.background(p.workspace)) {
        val inspectorAvailable = maxWidth >= 1000.dp
        val sidebar = maxWidth >= 700.dp
        Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(54.dp).background(p.sidebar).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.width(if (sidebar) 224.dp else 110.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GaspIcon(GaspIconKind.Collection, p.accent, 20.dp)
                Txt("Gasp", p, 18)
            }
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                BasicText(if (technical) "Технические данные" else if (current != null) current.name else "Моя коллекция", maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = p.secondary, fontSize = 14.sp))
            }
            if (inspectorAvailable && !technical) {
                val label = if (inspectorOpen) "Скрыть инспектор" else "Показать инспектор"
                Box(Modifier.padding(start = 12.dp).semantics { contentDescription = label }
                    .border(if (inspectorToggleFocused) 2.dp else 1.dp, if (inspectorToggleFocused) p.accent else p.sidebar, RoundedCornerShape(6.dp))
                    .onFocusChanged { inspectorToggleFocused = it.isFocused }
                    .clickable(role = Role.Button) { inspectorOpen = !inspectorOpen }.padding(7.dp)) {
                    GaspIcon(GaspIconKind.Inspector, p.text, 18.dp)
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
        Row(Modifier.weight(1f).fillMaxWidth()) {
            if (sidebar) Column(Modifier.width(240.dp).fillMaxHeight().background(p.sidebar).padding(16.dp)) {
                BasicText("БИБЛИОТЕКА", style = TextStyle(color = p.secondary, fontSize = 12.sp), modifier = Modifier.padding(start = 12.dp, bottom = 8.dp))
                NavigationItem("Коллекция", GaspIconKind.Collection, !technical, p, !s.editing && !s.saving && s.tableEdit == null && s.pastePreview == null && !s.technicalDirty) { technical = false; model.select(null) }
                if (!technical && current != null) {
                    BasicText(current.name, maxLines = 1, style = TextStyle(color = p.secondary, fontSize = 12.sp), modifier = Modifier.padding(start = 12.dp, top = 4.dp, bottom = 8.dp))
                }
                Spacer(Modifier.height(8.dp))
                NavigationItem("Технические данные", GaspIconKind.Table, technical, p, !s.editing && !s.saving && s.tableEdit == null && s.pastePreview == null) { technical = true }
                Spacer(Modifier.height(16.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
                Spacer(Modifier.height(12.dp))
                NavigationItem("Хранилище…", GaspIconKind.Storage, false, p, !s.loading && !s.saving && !s.editing && s.tableEdit == null && s.pastePreview == null && !s.technicalDirty) { model.chooseVault() }
                Spacer(Modifier.weight(1f))
                NavigationItem("Настройки", GaspIconKind.Settings, false, p, true) { settingsOpen = true }
            }
            if (technical) TechnicalData(s, model, p, Modifier.weight(1f), showSettings = !sidebar, openSettings = { settingsOpen = true }) { technical = false }
            else Column(Modifier.weight(1f).fillMaxHeight().padding(24.dp).verticalScroll(rememberScrollState())) {
                if (!sidebar) Row(Modifier.horizontalScroll(rememberScrollState())) { Btn("Коллекция", p, !s.editing && !s.saving) { model.select(null) }; Spacer(Modifier.width(8.dp)); Btn("Техданные", p, !s.editing && !s.saving) { technical = true }; Spacer(Modifier.width(8.dp)); Btn("Хранилище…", p, !s.editing && !s.saving && !s.loading) { model.chooseVault() }; Spacer(Modifier.width(8.dp)); Btn("⚙ Настройки", p) { settingsOpen = true } }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                    Txt(if (s.editing) if (s.selectedId == null) "Новая карточка" else "Изменить карточку" else current?.name ?: "Коллекция", p, 26)
                    if (s.ready && !s.editing && current == null) Btn("+ Новая карточка", p, !s.saving) { model.create() }
                }
                Spacer(Modifier.height(16.dp))
                if (s.loading) Txt("Открываем хранилище…", p)
                s.error?.let { Txt(it, p); Spacer(Modifier.height(12.dp)) }
                if (!s.ready && !s.loading) { Txt("Выберите папку для локального хранилища.", p); Btn("Выбрать папку", p) { model.chooseVault() } }
                else if (s.ready && s.editing) {
                    Field(s.fieldLabel(CatalogField.NAME) + " *", s.name, p, enabled = !s.saving, error = s.error?.takeIf { it == "Введите название карточки" }) { model.field(name = it) }
                    Field(s.fieldLabel(CatalogField.MANUFACTURER), s.manufacturer, p, enabled = !s.saving) { model.field(manufacturer = it) }
                    Field(s.fieldLabel(CatalogField.MODEL), s.model, p, enabled = !s.saving) { model.field(model = it) }
                    Field(s.fieldLabel(CatalogField.COUNTRY), s.country, p, enabled = !s.saving) { model.field(country = it) }
                    Field(s.fieldLabel(CatalogField.PRODUCTION_YEAR), s.productionYear, p, enabled = !s.saving) { model.field(productionYear = it) }
                    Field(s.fieldLabel(CatalogField.SPINE), s.spineMeasurement, p, enabled = !s.saving, error = s.error?.takeIf { it.startsWith("Обух:") }) { model.field(spineMeasurement = it) }
                    Field(s.fieldLabel(CatalogField.BLADE_WIDTH), s.bladeWidthRecord, p, enabled = !s.saving, error = s.error?.takeIf { it.startsWith("Ширина полотна:") }) { model.field(bladeWidthRecord = it) }
                    Field(s.fieldLabel(CatalogField.ACQUIRED_ON), s.acquiredOn, p, enabled = !s.saving, error = s.error?.takeIf { it.startsWith("Дата приобретения:") }) { model.field(acquiredOn = it) }
                    Field(s.fieldLabel(CatalogField.TAGS), s.tags, p, enabled = !s.saving) { model.field(tags = it) }
                    Field(s.fieldLabel(CatalogField.CURRENT_RECORD), s.currentRecord, p, multiline = true, enabled = !s.saving) { model.field(currentRecord = it) }
                    Txt("Материал: ${materialLabel(s.materialId)}", p)
                    Btn((if (s.materialId == null) "✓ " else "") + "Неизвестен", p, !s.saving) { model.selectMaterial(null) }
                    s.materials.forEach { material -> Btn((if (s.materialId == material.id) "✓ " else "") + material.label, p, !s.saving) { model.selectMaterial(material.id) } }
                    Field("Новый материал", s.newMaterial, p, enabled = !s.saving) { model.field(newMaterial = it) }
                    Btn("Добавить материал", p, !s.saving) { model.addMaterial() }
                    Spacer(Modifier.height(12.dp))
                    Field(s.fieldLabel(CatalogField.DESCRIPTION), s.description, p, multiline = true, enabled = !s.saving) { model.field(description = it) }
                    Row { Btn(if (s.saving) "Сохранение…" else "Сохранить", p, !s.saving) { model.save() }; Spacer(Modifier.width(8.dp)); Btn("Отмена", p, !s.saving) { model.cancel() } }
                } else if (s.ready && current != null) {
                    Box(Modifier.fillMaxWidth().height(120.dp).background(p.surface, RoundedCornerShape(8.dp)), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            GaspIcon(GaspIconKind.Photo, p.secondary, 24.dp)
                            BasicText("Фотография не добавлена", style = TextStyle(color = p.secondary, fontSize = 14.sp))
                        }
                    }
                    Spacer(Modifier.height(20.dp))
                    Txt("Основные атрибуты", p, 18)
                    Spacer(Modifier.height(8.dp))
                    CatalogField.entries.filter { it != CatalogField.NAME && s.fieldVisible(it, DisplayArea.Overview) }.forEach { field ->
                        Column(Modifier.fillMaxWidth().padding(vertical = 7.dp)) { AttributeText(s.displayLabel(field), current.displayValue(field, materialNames), p) }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
                    }
                    Spacer(Modifier.height(12.dp))
                    Row { Btn("Изменить", p, !s.saving) { model.edit() }; Spacer(Modifier.width(8.dp)); Btn("Удалить", p, !s.saving) { model.confirmDelete(true) } }
                    Btn("Показать в техданных", p, !s.saving) { model.selectTableCell(current.id, CatalogField.NAME); technical = true }
                    Btn("В архив", p, !s.saving) { model.setArchived(current.id, true) }
                    if (s.confirmDelete) { Spacer(Modifier.height(12.dp)); Txt("Удалить карточку из коллекции?", p); Row { Btn("Подтвердить", p) { model.delete() }; Btn("Отмена", p) { model.confirmDelete(false) } } }
                } else if (s.ready) {
                    CatalogSearch(s.search, p) { model.field(search = it) }
                    Spacer(Modifier.height(12.dp))
                    Row {
                        Btn((if (gallery) "✓ " else "") + "Карточки", p) { gallery = true }
                        Spacer(Modifier.width(8.dp))
                        Btn((if (!gallery) "✓ " else "") + "Список", p) { gallery = false }
                    }
                    Spacer(Modifier.height(12.dp))
                    val filterLabel = when (val filter = materialFilter) {
                        MaterialFilter.All -> "Все материалы"
                        MaterialFilter.Unknown -> "Неизвестный материал"
                        is MaterialFilter.Selected -> materialLabel(filter.id)
                    }
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Btn("Материал: $filterLabel ▾", p) { filterExpanded = !filterExpanded }
                        Btn("Сортировка: ${sort.label} ▾", p) { sortExpanded = !sortExpanded }
                    }
                    if (filterExpanded) {
                        Btn("Все материалы", p) { materialFilter = MaterialFilter.All; filterExpanded = false }
                        Btn("Неизвестный материал", p) { materialFilter = MaterialFilter.Unknown; filterExpanded = false }
                        s.materials.forEach { material -> Btn(material.label, p) { materialFilter = MaterialFilter.Selected(material.id); filterExpanded = false } }
                    }
                    if (sortExpanded) CatalogSort.entries.forEach { option -> Btn(option.label, p) { sort = option; sortExpanded = false } }
                    Spacer(Modifier.height(12.dp))
                    val filtered = catalogView(s.items, s.materials, s.search, materialFilter, sort)
                    Txt("Найдено: ${filtered.size}", p)
                    Spacer(Modifier.height(8.dp))
                    if (filtered.isEmpty()) Txt(if (s.items.isEmpty()) "Коллекция пока пуста" else "Ничего не найдено", p)
                    if (gallery) {
                        filtered.chunked(if (sidebar) 2 else 1).forEach { row ->
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                row.forEach { item ->
                                    var focused by remember(item.id) { mutableStateOf(false) }
                                    Column(Modifier.weight(1f).padding(vertical = 6.dp).border(if (focused) 2.dp else 1.dp, if (focused) p.accent else p.border, RoundedCornerShape(6.dp)).background(p.surface, RoundedCornerShape(6.dp)).onFocusChanged { focused = it.isFocused }.clickable(role = Role.Button) { model.select(item.id) }.padding(16.dp)) {
                                        Box(Modifier.fillMaxWidth().height(96.dp).background(p.workspace, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                                            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                GaspIcon(GaspIconKind.Photo, p.secondary, 24.dp)
                                                BasicText("Фото не добавлено", style = TextStyle(color = p.secondary, fontSize = 13.sp))
                                            }
                                        }
                                        Spacer(Modifier.height(12.dp))
                                        BasicText(item.name, maxLines = 2, overflow = TextOverflow.Ellipsis, style = TextStyle(color = p.text, fontSize = 16.sp))
                                        Spacer(Modifier.height(8.dp))
                                        CatalogField.entries.filter { it != CatalogField.NAME && s.fieldVisible(it, DisplayArea.Catalog) }.forEach { field ->
                                            Txt("${s.displayLabel(field)}: ${item.displayValue(field, materialNames)}", p)
                                        }
                                    }
                                }
                                if (sidebar && row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    } else {
                        val columns = CatalogField.entries.filter { s.fieldVisible(it, DisplayArea.Catalog) }
                        Txt(columns.joinToString(" · ") { s.displayLabel(it) }, p)
                        filtered.forEach { item ->
                            Btn(columns.joinToString(" · ") { item.displayValue(it, materialNames) }, p) { model.select(item.id) }
                        }
                    }
                    if (s.archived.isNotEmpty()) { Spacer(Modifier.height(24.dp)); Txt("Архив", p, 16); s.archived.forEach { item -> Btn("Вернуть из архива: ${item.name}", p, !s.saving) { model.setArchived(item.id, false) } } }
                    if (s.deleted.isNotEmpty()) { Spacer(Modifier.height(24.dp)); Txt("Удалённые карточки", p, 16); s.deleted.forEach { item -> Btn("Восстановить: ${item.name}", p, !s.saving) { model.restore(item.id) } } }
                }
            }
            if (inspectorAvailable && inspectorOpen && !technical) Column(Modifier.width(260.dp).fillMaxHeight().background(p.sidebar).padding(16.dp)) {
                Txt("Инспектор", p, 16); Spacer(Modifier.height(16.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(p.border)); Spacer(Modifier.height(16.dp))
                if (current == null) Txt("Нет выбранной карточки", p) else {
                    Txt(current.name, p); Spacer(Modifier.height(8.dp))
                    CatalogField.entries.filter { it != CatalogField.NAME && s.fieldVisible(it, DisplayArea.Inspector) }.forEach { field ->
                        Txt("${s.displayLabel(field)}: ${current.displayValue(field, materialNames)}", p)
                        Spacer(Modifier.height(8.dp))
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
        Row(Modifier.fillMaxWidth().height(32.dp).background(p.workspace).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GaspIcon(GaspIconKind.Storage, p.secondary, 16.dp)
            BasicText(if (s.ready) "Локальная коллекция" else "Хранилище не выбрано", style = TextStyle(color = p.secondary, fontSize = 12.sp))
            Spacer(Modifier.weight(1f))
            BasicText("Gasp", style = TextStyle(color = p.secondary, fontSize = 12.sp))
        }
        }
    }
    if (settingsOpen) {
        Dialog(onDismissRequest = { settingsOpen = false }) {
            Column(Modifier.widthIn(min = 280.dp, max = 420.dp).background(p.workspace, RoundedCornerShape(8.dp)).border(1.dp, p.border, RoundedCornerShape(8.dp)).padding(20.dp)) {
                Txt("Настройки", p, 20)
                Spacer(Modifier.height(16.dp))
                Txt("Оформление", p, 16)
                Spacer(Modifier.height(8.dp))
                Theme.entries.forEach { t -> Btn((if (t == theme) "✓ " else "") + t.label, p) { model.chooseTheme(t.label) } }
                Spacer(Modifier.height(12.dp))
                Btn("Закрыть настройки", p) { settingsOpen = false }
            }
        }
    }
}

@Composable internal fun Txt(value: String, p: Palette, size: Int = 14) { BasicText(value, style = TextStyle(color = p.text, fontSize = size.sp)) }
@Composable private fun CatalogSearch(value: String, p: Palette, onChange: (String) -> Unit) {
    var focused by remember { mutableStateOf(false) }
    BasicTextField(value, onChange, modifier = Modifier.testTag("field:Поиск").semantics { contentDescription = "Поиск по коллекции" }
        .fillMaxWidth().border(if (focused) 2.dp else 1.dp, if (focused) p.accent else p.border, RoundedCornerShape(8.dp))
        .background(p.workspace, RoundedCornerShape(8.dp)).onFocusChanged { focused = it.isFocused }.padding(horizontal = 12.dp, vertical = 10.dp),
        textStyle = TextStyle(color = p.text, fontSize = 14.sp), cursorBrush = SolidColor(p.accent), singleLine = true,
        decorationBox = { inner -> Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            GaspIcon(GaspIconKind.Search, p.secondary, 17.dp)
            Box(Modifier.weight(1f)) { if (value.isEmpty()) BasicText("Поиск по коллекции…", style = TextStyle(color = p.secondary, fontSize = 14.sp)); inner() }
        } })
}
@Composable private fun AttributeText(label: String, value: String, p: Palette) {
    BasicText(buildAnnotatedString {
        withStyle(SpanStyle(color = p.secondary)) { append("$label: ") }
        withStyle(SpanStyle(color = p.text)) { append(value) }
    }, style = TextStyle(fontSize = 14.sp))
}
@Composable private fun NavigationItem(value: String, icon: GaspIconKind, selected: Boolean, p: Palette, enabled: Boolean, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp).semantics { contentDescription = value }
        .background(if (selected) p.selection else p.sidebar, RoundedCornerShape(6.dp))
        .border(if (focused) 2.dp else 1.dp, if (focused) p.accent else if (selected) p.selection else p.sidebar, RoundedCornerShape(6.dp))
        .onFocusChanged { focused = it.isFocused }
        .clickable(enabled = enabled, role = Role.Button, onClick = click)
        .padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val color = if (!enabled) p.secondary else if (selected) p.accent else p.text
        GaspIcon(icon, color, 18.dp)
        BasicText(value, style = TextStyle(color = color, fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
@Composable internal fun Btn(value: String, p: Palette, enabled: Boolean = true, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(Modifier.padding(vertical = 3.dp).border(if (focused) 2.dp else 1.dp, if (focused) p.accent else p.border, RoundedCornerShape(6.dp)).background(p.surface, RoundedCornerShape(6.dp)).onFocusChanged { focused = it.isFocused }.clickable(enabled = enabled, onClick = click).padding(horizontal = 12.dp, vertical = 8.dp)) { Txt(value, p) }
}
@Composable internal fun Field(label: String, value: String, p: Palette, multiline: Boolean = false, enabled: Boolean = true, error: String? = null, onChange: (String) -> Unit) { Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) { Txt(label, p); Spacer(Modifier.height(5.dp)); BasicTextField(value, onChange, modifier = Modifier.testTag("field:$label").fillMaxWidth().border(1.dp, p.border, RoundedCornerShape(6.dp)).background(p.surface).padding(10.dp), textStyle = TextStyle(color = p.text, fontSize = 14.sp), cursorBrush = SolidColor(p.accent), enabled = enabled, singleLine = !multiline, minLines = if (multiline) 3 else 1); if (error != null) { Spacer(Modifier.height(4.dp)); Txt(error, p, 12) } } }
