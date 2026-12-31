package com.gasp

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gasp.data.*
import java.nio.file.Files
import java.nio.file.Path
import java.util.prefs.Preferences
import javax.swing.JFileChooser
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

data class CollectionState(val themeName: String = "Graphite", val items: List<RazorEntity> = emptyList(), val deleted: List<RazorEntity> = emptyList(), val materials: List<MaterialEntity> = emptyList(), val selectedId: String? = null, val editRevision: Int? = null, val loading: Boolean = false, val ready: Boolean = false, val saving: Boolean = false, val error: String? = null, val editing: Boolean = false, val name: String = "", val manufacturer: String = "", val model: String = "", val country: String = "", val productionYear: String = "", val currentRecord: String = "", val spineMeasurement: String = "", val bladeWidthRecord: String = "", val acquiredOn: String = "", val materialId: String? = null, val newMaterial: String = "", val description: String = "", val search: String = "", val confirmDelete: Boolean = false)

class CollectionModel(
    persistSettings: Boolean = true,
    private val prefs: Preferences? = if (persistSettings) Preferences.userRoot().node("com/gasp/catalog") else null,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var db: CatalogDatabase? = null
    private var repo: CatalogRepository? = null
    private var observer: Job? = null
    private val mutable = MutableStateFlow(CollectionState(themeName = prefs?.get("theme", "Graphite") ?: "Graphite"))
    val state: StateFlow<CollectionState> = mutable.asStateFlow()
    init { prefs?.get("vault", null)?.let { openVault(Path.of(it)) } }
    fun chooseVault() {
        val chooser = JFileChooser().apply { fileSelectionMode = JFileChooser.DIRECTORIES_ONLY; dialogTitle = "Выберите папку хранилища Gasp" }
        if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) openVault(chooser.selectedFile.toPath())
    }
    internal fun openVault(path: Path) {
        if (mutable.value.loading || mutable.value.saving) return
        scope.launch {
            mutable.update { it.copy(loading = true, error = null) }
            try {
                val opened = withContext(Dispatchers.IO) {
                    require(Files.isDirectory(path)) { "Папка хранилища недоступна" }
                    val candidate = openCatalog(path.resolve("gasp.db"))
                    try { candidate.catalogDao().observeAll().first(); candidate } catch (e: Exception) { candidate.close(); throw e }
                }
                observer?.cancelAndJoin(); db?.close(); db = opened; repo = CatalogRepository(opened)
                prefs?.put("vault", path.toAbsolutePath().toString())
                mutable.value = CollectionState(ready = true, themeName = mutable.value.themeName)
                observer = scope.launch { try { combine(repo!!.razors, repo!!.deleted, repo!!.materials) { items, deleted, materials -> Triple(items, deleted, materials) }.collect { (items, deleted, materials) -> mutable.update { it.copy(items = items, deleted = deleted, materials = materials) } } } catch (e: Exception) { mutable.update { it.copy(error = "Не удалось загрузить коллекцию: ${e.message}") } } }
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
    fun select(id: String?) { mutable.update { it.copy(selectedId = id, editing = false, confirmDelete = false, error = null) } }
    fun create() { mutable.update { it.copy(selectedId = null, editRevision = null, confirmDelete = false, editing = true, name = "", manufacturer = "", model = "", country = "", productionYear = "", currentRecord = "", spineMeasurement = "", bladeWidthRecord = "", acquiredOn = "", materialId = null, newMaterial = "", description = "", error = null) } }
    fun edit() { val item = state.value.items.find { it.id == state.value.selectedId } ?: return; mutable.update { it.copy(editing = true, confirmDelete = false, editRevision = item.revision, name = item.name, manufacturer = item.manufacturer.orEmpty(), model = item.model.orEmpty(), country = item.country.orEmpty(), productionYear = item.productionYear.orEmpty(), currentRecord = item.currentRecord.orEmpty(), spineMeasurement = item.spineMeasurement.orEmpty(), bladeWidthRecord = item.bladeWidthRecord.orEmpty(), acquiredOn = item.acquiredOn.orEmpty(), materialId = item.materialId, newMaterial = "", description = item.description.orEmpty(), error = null) } }
    fun field(name: String? = null, manufacturer: String? = null, model: String? = null, country: String? = null, productionYear: String? = null, currentRecord: String? = null, spineMeasurement: String? = null, bladeWidthRecord: String? = null, acquiredOn: String? = null, newMaterial: String? = null, description: String? = null, search: String? = null) { mutable.update { it.copy(name = name ?: it.name, manufacturer = manufacturer ?: it.manufacturer, model = model ?: it.model, country = country ?: it.country, productionYear = productionYear ?: it.productionYear, currentRecord = currentRecord ?: it.currentRecord, spineMeasurement = spineMeasurement ?: it.spineMeasurement, bladeWidthRecord = bladeWidthRecord ?: it.bladeWidthRecord, acquiredOn = acquiredOn ?: it.acquiredOn, newMaterial = newMaterial ?: it.newMaterial, description = description ?: it.description, search = search ?: it.search, error = null) } }
    fun selectMaterial(id: String?) { mutable.update { it.copy(materialId = id) } }
    fun addMaterial() {
        val label = state.value.newMaterial
        if (state.value.saving) return
        scope.launch { mutable.update { it.copy(saving = true, error = null) }; try {
            val id = requireNotNull(repo).addMaterial(label)
            mutable.update { it.copy(saving = false, materialId = id, newMaterial = "") }
        } catch (e: Exception) { mutable.update { it.copy(saving = false, error = e.message ?: "Ошибка создания материала") } } }
    }
    fun cancel() { mutable.update { it.copy(editing = false, error = null) } }
    fun save() {
        val s = state.value; if (s.saving) return
        scope.launch { mutable.update { it.copy(saving = true, error = null) }; try {
            val id = requireNotNull(repo).save(s.selectedId, s.name, s.manufacturer, s.materialId, s.description, s.editRevision, s.model, s.country, s.productionYear, s.currentRecord, s.spineMeasurement, s.bladeWidthRecord, s.acquiredOn)
            mutable.update { it.copy(saving = false, editing = false, selectedId = id) }
        } catch (e: Exception) { mutable.update { it.copy(saving = false, error = e.message ?: "Ошибка сохранения") } } }
    }
    fun confirmDelete(value: Boolean) { mutable.update { it.copy(confirmDelete = value) } }
    fun delete() { val id = state.value.selectedId ?: return; scope.launch { mutable.update { it.copy(saving = true, confirmDelete = false) }; try { requireNotNull(repo).delete(id); mutable.update { it.copy(saving = false, selectedId = null) } } catch (e: Exception) { mutable.update { it.copy(saving = false, error = e.message ?: "Ошибка удаления") } } } }
    fun restore(id: String) { scope.launch { try { requireNotNull(repo).restore(id) } catch (e: Exception) { mutable.update { it.copy(error = e.message ?: "Ошибка восстановления") } } } }
    fun close() { observer?.cancel(); scope.cancel(); db?.close() }
}

@Composable
fun CollectionApp(model: CollectionModel) {
    val s by model.state.collectAsState()
    val theme = Theme.entries.firstOrNull { it.label == s.themeName } ?: Theme.Graphite
    var gallery by remember { mutableStateOf(true) }
    var materialFilter by remember { mutableStateOf<MaterialFilter>(MaterialFilter.All) }
    var sort by remember { mutableStateOf(CatalogSort.NameAscending) }
    var filterExpanded by remember { mutableStateOf(false) }
    var sortExpanded by remember { mutableStateOf(false) }
    LaunchedEffect(s.loading) {
        if (s.loading) {
            materialFilter = MaterialFilter.All
            filterExpanded = false
            sortExpanded = false
        }
    }
    val p = theme.palette
    val current = s.items.find { it.id == s.selectedId }
    fun materialLabel(id: String?) = s.materials.find { it.id == id }?.label ?: "—"
    BoxWithConstraints(Modifier.fillMaxSize().background(p.workspace)) {
        val inspector = maxWidth >= 1000.dp
        val sidebar = maxWidth >= 700.dp
        Row(Modifier.fillMaxSize()) {
            if (sidebar) Column(Modifier.width(200.dp).fillMaxHeight().background(p.sidebar).padding(16.dp)) {
                Txt("GASP", p, 20); Spacer(Modifier.height(28.dp))
                Btn("Коллекция", p, !s.editing && !s.saving) { model.select(null) }
                Spacer(Modifier.height(16.dp)); Btn("Хранилище…", p, !s.loading && !s.saving && !s.editing) { model.chooseVault() }
                Spacer(Modifier.height(24.dp)); Txt("Тема", p)
                Theme.entries.forEach { t -> Btn((if (t == theme) "✓ " else "") + t.label, p) { model.chooseTheme(t.label) } }
            }
            Column(Modifier.weight(1f).fillMaxHeight().padding(24.dp).verticalScroll(rememberScrollState())) {
                if (!sidebar) Row { Btn("Коллекция", p, !s.editing && !s.saving) { model.select(null) }; Spacer(Modifier.width(8.dp)); Btn("Хранилище…", p, !s.editing && !s.saving && !s.loading) { model.chooseVault() } }
                Txt(if (s.editing) if (s.selectedId == null) "Новая карточка" else "Изменить карточку" else current?.name ?: "Коллекция", p, 26)
                Spacer(Modifier.height(16.dp))
                if (s.loading) Txt("Открываем хранилище…", p)
                s.error?.let { Txt(it, p); Spacer(Modifier.height(12.dp)) }
                if (!s.ready && !s.loading) { Txt("Выберите папку для локального хранилища.", p); Btn("Выбрать папку", p) { model.chooseVault() } }
                else if (s.ready && s.editing) {
                    Field("Название *", s.name, p, enabled = !s.saving, error = s.error?.takeIf { it == "Введите название карточки" }) { model.field(name = it) }
                    Field("Производитель", s.manufacturer, p, enabled = !s.saving) { model.field(manufacturer = it) }
                    Field("Модель", s.model, p, enabled = !s.saving) { model.field(model = it) }
                    Field("Страна", s.country, p, enabled = !s.saving) { model.field(country = it) }
                    Field("Год или период производства", s.productionYear, p, enabled = !s.saving) { model.field(productionYear = it) }
                    Field("Обух, архивное измерение (мм)", s.spineMeasurement, p, enabled = !s.saving, error = s.error?.takeIf { it.startsWith("Обух:") }) { model.field(spineMeasurement = it) }
                    Field("Ширина полотна, архивное измерение (мм)", s.bladeWidthRecord, p, enabled = !s.saving, error = s.error?.takeIf { it.startsWith("Ширина полотна:") }) { model.field(bladeWidthRecord = it) }
                    Field("Дата приобретения (ГГГГ-ММ-ДД)", s.acquiredOn, p, enabled = !s.saving, error = s.error?.takeIf { it.startsWith("Дата приобретения:") }) { model.field(acquiredOn = it) }
                    Field("Текущее состояние", s.currentRecord, p, multiline = true, enabled = !s.saving) { model.field(currentRecord = it) }
                    Txt("Материал: ${materialLabel(s.materialId)}", p)
                    Btn((if (s.materialId == null) "✓ " else "") + "Неизвестен", p, !s.saving) { model.selectMaterial(null) }
                    s.materials.forEach { material -> Btn((if (s.materialId == material.id) "✓ " else "") + material.label, p, !s.saving) { model.selectMaterial(material.id) } }
                    Field("Новый материал", s.newMaterial, p, enabled = !s.saving) { model.field(newMaterial = it) }
                    Btn("Добавить материал", p, !s.saving) { model.addMaterial() }
                    Spacer(Modifier.height(12.dp))
                    Field("Описание", s.description, p, multiline = true, enabled = !s.saving) { model.field(description = it) }
                    Row { Btn(if (s.saving) "Сохранение…" else "Сохранить", p, !s.saving) { model.save() }; Spacer(Modifier.width(8.dp)); Btn("Отмена", p, !s.saving) { model.cancel() } }
                } else if (s.ready && current != null) {
                    Txt("Производитель: ${current.manufacturer ?: "—"}", p); Spacer(Modifier.height(8.dp))
                    Txt("Модель: ${current.model ?: "—"}", p); Spacer(Modifier.height(8.dp))
                    Txt("Страна: ${current.country ?: "—"}", p); Spacer(Modifier.height(8.dp))
                    Txt("Год или период: ${current.productionYear ?: "—"}", p); Spacer(Modifier.height(8.dp))
                    Txt("Обух (архивное измерение): ${current.spineMeasurement?.let { "$it мм" } ?: "—"}", p); Spacer(Modifier.height(8.dp))
                    Txt("Ширина полотна (архивное измерение): ${current.bladeWidthRecord?.let { "$it мм" } ?: "—"}", p); Spacer(Modifier.height(8.dp))
                    Txt("Дата приобретения: ${current.acquiredOn ?: "—"}", p); Spacer(Modifier.height(8.dp))
                    Txt("Текущее состояние: ${current.currentRecord ?: "—"}", p); Spacer(Modifier.height(8.dp))
                    Txt("Материал: ${materialLabel(current.materialId)}", p); Spacer(Modifier.height(8.dp))
                    Txt("Описание: ${current.description ?: "—"}", p); Spacer(Modifier.height(16.dp))
                    Row { Btn("Изменить", p, !s.saving) { model.edit() }; Spacer(Modifier.width(8.dp)); Btn("Удалить", p, !s.saving) { model.confirmDelete(true) } }
                    if (s.confirmDelete) { Spacer(Modifier.height(12.dp)); Txt("Удалить карточку из коллекции?", p); Row { Btn("Подтвердить", p) { model.delete() }; Btn("Отмена", p) { model.confirmDelete(false) } } }
                } else if (s.ready) {
                    Btn("+ Новая карточка", p) { model.create() }; Spacer(Modifier.height(16.dp))
                    Field("Поиск", s.search, p) { model.field(search = it) }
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
                    Btn("Материал: $filterLabel ▾", p) { filterExpanded = !filterExpanded }
                    if (filterExpanded) {
                        Btn("Все материалы", p) { materialFilter = MaterialFilter.All; filterExpanded = false }
                        Btn("Неизвестный материал", p) { materialFilter = MaterialFilter.Unknown; filterExpanded = false }
                        s.materials.forEach { material -> Btn(material.label, p) { materialFilter = MaterialFilter.Selected(material.id); filterExpanded = false } }
                    }
                    Btn("Сортировка: ${sort.label} ▾", p) { sortExpanded = !sortExpanded }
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
                                        Txt(item.name, p, 16)
                                        Spacer(Modifier.height(8.dp))
                                        Txt(item.manufacturer ?: "Производитель неизвестен", p)
                                        Txt("Материал: ${materialLabel(item.materialId)}", p)
                                    }
                                }
                                if (sidebar && row.size == 1) Spacer(Modifier.weight(1f))
                            }
                        }
                    } else {
                        Txt("Название · Производитель · Материал", p)
                        filtered.forEach { item -> Btn("${item.name} · ${item.manufacturer ?: "—"} · ${materialLabel(item.materialId)}", p) { model.select(item.id) } }
                    }
                    if (s.deleted.isNotEmpty()) { Spacer(Modifier.height(24.dp)); Txt("Удалённые карточки", p, 16); s.deleted.forEach { item -> Btn("Восстановить: ${item.name}", p) { model.restore(item.id) } } }
                }
            }
            if (inspector) Column(Modifier.width(260.dp).fillMaxHeight().background(p.surface).padding(16.dp)) {
                Txt("Инспектор", p, 16); Spacer(Modifier.height(16.dp))
                if (current == null) Txt("Нет выбранной карточки", p) else { Txt(current.name, p); Spacer(Modifier.height(8.dp)); Txt("Производитель: ${current.manufacturer ?: "—"}", p); Txt("Материал: ${materialLabel(current.materialId)}", p); Txt("Статус: в коллекции", p); Txt("Состояние: ${current.currentRecord ?: "—"}", p) }
            }
        }
    }
}

@Composable private fun Txt(value: String, p: Palette, size: Int = 14) { BasicText(value, style = TextStyle(color = p.text, fontSize = size.sp)) }
@Composable private fun Btn(value: String, p: Palette, enabled: Boolean = true, click: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(Modifier.padding(vertical = 3.dp).border(if (focused) 2.dp else 1.dp, if (focused) p.accent else p.border, RoundedCornerShape(6.dp)).background(p.surface, RoundedCornerShape(6.dp)).onFocusChanged { focused = it.isFocused }.clickable(enabled = enabled, onClick = click).padding(horizontal = 12.dp, vertical = 8.dp)) { Txt(value, p) }
}
@Composable private fun Field(label: String, value: String, p: Palette, multiline: Boolean = false, enabled: Boolean = true, error: String? = null, onChange: (String) -> Unit) { Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) { Txt(label, p); Spacer(Modifier.height(5.dp)); BasicTextField(value, onChange, modifier = Modifier.fillMaxWidth().border(1.dp, p.border, RoundedCornerShape(6.dp)).background(p.surface).padding(10.dp), textStyle = TextStyle(color = p.text, fontSize = 14.sp), cursorBrush = SolidColor(p.accent), enabled = enabled, singleLine = !multiline, minLines = if (multiline) 3 else 1); if (error != null) { Spacer(Modifier.height(4.dp)); Txt(error, p, 12) } } }
