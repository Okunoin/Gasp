package com.gasp

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.ClipboardManager
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.runComposeUiTest
import java.nio.file.Files
import kotlin.test.Test

private class TestClipboard : ClipboardManager {
    var value: AnnotatedString? = null
    override fun setText(annotatedString: AnnotatedString) { value = annotatedString }
    override fun getText(): AnnotatedString? = value
}

@OptIn(ExperimentalTestApi::class)
class CollectionUiTest {
    @Test fun gallerySearchAndCardOpeningKeepInspectorAvailable() = runComposeUiTest {
        val model = CollectionModel(persistSettings = false)
        try {
            model.openVault(Files.createTempDirectory("gasp-gallery-ui-"))
            setContent { CollectionApp(model) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.ready && !model.state.value.loading }
            listOf("Alpha", "Beta").forEachIndexed { index, name ->
                model.create(); model.field(name = name); model.save()
                waitUntil(timeoutMillis = 10_000) { !model.state.value.editing && model.state.value.items.size == index + 1 }
            }
            runOnIdle { model.select(null) }
            onNodeWithText("Инспектор").assertExists()
            onNodeWithContentDescription("Скрыть инспектор").performClick()
            onNodeWithText("Инспектор").assertDoesNotExist()
            onNodeWithContentDescription("Показать инспектор").performClick()
            onNodeWithText("Инспектор").assertExists()
            onAllNodesWithText("Фото не добавлено").assertCountEquals(2)
            onNodeWithTag("field:Поиск").performTextInput("Alpha")
            onNode(hasText("Alpha") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).assertExists()
            onNodeWithText("Beta").assertDoesNotExist()
            onNode(hasText("Alpha") and SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)).performClick()
            onNodeWithText("Основные атрибуты").assertExists()
            onNodeWithText("Инспектор").assertExists()
        } finally { model.close() }
    }
    @Test fun tableShowsAndClearsFilterAndResetsItWhenChangingVault() = runComposeUiTest {
        val model = CollectionModel(persistSettings = false)
        try {
            val first = Files.createTempDirectory("gasp-filter-first-")
            val second = Files.createTempDirectory("gasp-filter-second-")
            model.openVault(first)
            setContent { CollectionApp(model) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.ready && !model.state.value.loading }
            onNodeWithText("Технические данные").performClick()
            onNodeWithText("Фильтр по материалу").performClick()
            onNodeWithText("Неизвестен").performClick()
            onNodeWithText("Материал: Неизвестен").assertExists()
            onNodeWithText("Сбросить фильтр").performClick()
            onNodeWithText("Материал: Неизвестен").assertDoesNotExist()
            onNodeWithText("Фильтр по материалу").performClick()
            onNodeWithText("Неизвестен").performClick()
            runOnIdle { model.openVault(second) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.vaultId == second.toRealPath().toString() && model.state.value.ready }
            onNodeWithText("Материал: Неизвестен").assertDoesNotExist()
            onNodeWithText("Сбросить фильтр").assertDoesNotExist()
            model.createMaterial("Материал B", "") { }
            waitUntil(timeoutMillis = 10_000) { model.state.value.materials.any { it.label == "Материал B" } }
            model.create(); model.field(name = "Новая запись"); model.selectMaterial(model.state.value.materials.single().id); model.save()
            waitUntil(timeoutMillis = 10_000) { !model.state.value.editing && model.state.value.items.size == 1 }
            onNodeWithText("Новая запись").assertExists()
        } finally { model.close() }
    }
    @Test fun arrowNavigationScrollsToRowsOutsideTheViewport() = runComposeUiTest {
        val model = CollectionModel(persistSettings = false)
        try {
            model.openVault(Files.createTempDirectory("gasp-ui-arrow-rows-"))
            setContent { CollectionApp(model) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.ready && !model.state.value.loading }
            repeat(16) { index ->
                model.create(); model.field(name = "Row ${index.toString().padStart(2, '0')}"); model.save()
                waitUntil(timeoutMillis = 10_000) { !model.state.value.editing && model.state.value.items.size == index + 1 }
            }
            val ids = model.state.value.items.sortedBy { it.name }.map { it.id }
            onNodeWithText("Технические данные").performClick()
            onNodeWithTag("cell:${ids.first()}:name").performClick()
            ids.zipWithNext().forEach { (from, to) ->
                onNodeWithTag("cell:$from:name").performKeyInput { pressKey(Key.DirectionDown) }
                onNodeWithTag("cell:$to:name").assertIsFocused().assertIsDisplayed()
            }
        } finally { model.close() }
    }
    @Test fun arrowsMoveFocusBetweenTableCellsAndKeepEditingOnTheSelectedRecord() = runComposeUiTest {
        val model = CollectionModel(persistSettings = false)
        try {
            model.openVault(Files.createTempDirectory("gasp-ui-arrows-"))
            setContent { CollectionApp(model) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.ready && !model.state.value.loading }
            model.create(); model.field(name = "Alpha"); model.save()
            waitUntil(timeoutMillis = 10_000) { !model.state.value.editing && model.state.value.items.size == 1 }
            model.create(); model.field(name = "Beta"); model.save()
            waitUntil(timeoutMillis = 10_000) { !model.state.value.editing && model.state.value.items.size == 2 }
            val alpha = model.state.value.items.first { it.name == "Alpha" }.id
            val beta = model.state.value.items.first { it.name == "Beta" }.id
            onNodeWithText("Технические данные").performClick()
            onNodeWithTag("cell:$alpha:name").performClick()
            onNodeWithTag("cell:$alpha:name").performKeyInput { pressKey(Key.DirectionRight) }
            onNodeWithTag("cell:$alpha:manufacturer").assertIsFocused()
            val furtherColumns = listOf("model", "country", "productionYear", "materialId", "spineMeasurement", "bladeWidthRecord")
            var previous = "manufacturer"
            furtherColumns.forEach { column ->
                onNodeWithTag("cell:$alpha:$previous").performKeyInput { pressKey(Key.DirectionRight) }
                onNodeWithTag("cell:$alpha:$column").assertIsFocused().assertIsDisplayed()
                previous = column
            }
            furtherColumns.asReversed().drop(1).plus("manufacturer").forEach { column ->
                onNodeWithTag("cell:$alpha:$previous").performKeyInput { pressKey(Key.DirectionLeft) }
                onNodeWithTag("cell:$alpha:$column").assertIsFocused().assertIsDisplayed()
                previous = column
            }
            onNodeWithTag("cell:$alpha:manufacturer").performKeyInput { pressKey(Key.DirectionDown) }
            onNodeWithTag("cell:$beta:manufacturer").assertIsFocused()
            kotlin.test.assertEquals(beta, model.state.value.selectedId)
            onNodeWithTag("cell:$beta:manufacturer").performKeyInput { pressKey(Key.F2) }
            onNodeWithTag("field:Значение").performTextInput("Maker")
            onNodeWithText("Сохранить ячейку").performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.items.first { it.id == beta }.manufacturer == "Maker" }
            kotlin.test.assertNull(model.state.value.items.first { it.id == alpha }.manufacturer)
        } finally { model.close() }
    }
    @Test fun settingsChangesThemeWithoutLeavingCurrentScreen() = runComposeUiTest {
        val model = CollectionModel(persistSettings = false)
        try {
            model.openVault(Files.createTempDirectory("gasp-ui-settings-"))
            setContent { CollectionApp(model) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.ready && !model.state.value.loading }
            onNodeWithContentDescription("Настройки").performClick()
            onNodeWithText("Midnight").performClick()
            kotlin.test.assertEquals("Midnight", model.state.value.themeName)
            onNodeWithText("Закрыть настройки").performClick()
            onNodeWithText("Технические данные").performClick()
            onNodeWithContentDescription("Настройки").performClick()
            onNodeWithText("Light").performClick()
            kotlin.test.assertEquals("Light", model.state.value.themeName)
            onNodeWithText("Закрыть настройки").performClick()
            onNodeWithText("Материалы").assertExists()
        } finally { model.close() }
    }
    @Test fun rangePasteRequiresPreviewAndConfirmation() = runComposeUiTest {
        val model = CollectionModel(persistSettings = false)
        val clipboard = TestClipboard()
        try {
            model.openVault(Files.createTempDirectory("gasp-ui-range-"))
            setContent { CompositionLocalProvider(LocalClipboardManager provides clipboard) { CollectionApp(model) } }
            waitUntil(timeoutMillis = 10_000) { model.state.value.ready && !model.state.value.loading }
            model.create(); model.field(name = "First"); model.save()
            waitUntil(timeoutMillis = 10_000) { !model.state.value.editing && model.state.value.items.size == 1 }
            model.create(); model.field(name = "Second"); model.save()
            waitUntil(timeoutMillis = 10_000) { !model.state.value.editing && model.state.value.items.size == 2 }
            val rows = model.state.value.items
            val first = rows.first { it.name == "First" }
            onNodeWithText("Технические данные").performClick()
            runOnIdle { clipboard.value = AnnotatedString("\tMaker") }
            onNodeWithTag("cell:${first.id}:name").performClick()
            onNodeWithTag("cell:${first.id}:name").performKeyInput { keyDown(Key.CtrlLeft); pressKey(Key.V); keyUp(Key.CtrlLeft) }
            onNodeWithText("Предпросмотр вставки").assertExists()
            onNodeWithText("Применить вставку").assertIsNotEnabled()
            kotlin.test.assertTrue(model.state.value.pastePreview!!.errors.isNotEmpty())
            onNodeWithText("Отменить вставку").performClick()
            runOnIdle { clipboard.value = AnnotatedString("One\tMaker 1\nTwo\tMaker 2") }
            onNodeWithTag("cell:${first.id}:name").performSemanticsAction(SemanticsActions.RequestFocus)
            onNodeWithTag("cell:${first.id}:name").performKeyInput { keyDown(Key.CtrlLeft); pressKey(Key.V); keyUp(Key.CtrlLeft) }
            kotlin.test.assertNotNull(model.state.value.pastePreview)
            onNodeWithText("Предпросмотр вставки").assertExists()
            kotlin.test.assertEquals("First", model.state.value.items.first { it.id == first.id }.name)
            onNodeWithText("Применить вставку").performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.pastePreview == null && model.state.value.items.any { it.name == "One" } && model.state.value.items.any { it.name == "Two" } }
            kotlin.test.assertEquals("Maker 1", model.state.value.items.first { it.id == first.id }.manufacturer)
        } finally { model.close() }
    }

    @Test fun tabSavesAndMovesBetweenEditableCells() = runComposeUiTest {
        val model = CollectionModel(persistSettings = false)
        try {
            model.openVault(Files.createTempDirectory("gasp-ui-tab-"))
            setContent { CollectionApp(model) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.ready && !model.state.value.loading }
            onNodeWithText("+ Новая карточка").performClick()
            onNodeWithTag("field:Название *").performTextInput("Original")
            onNodeWithText("Сохранить").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { !model.state.value.editing && model.state.value.items.size == 1 }
            val id = model.state.value.items.single().id
            onNodeWithText("Технические данные").performClick()
            onNodeWithTag("cell:$id:name").performClick()
            onNodeWithTag("cell:$id:name").performKeyInput { pressKey(Key.F2) }
            onNodeWithTag("field:Значение").performTextClearance()
            onNodeWithTag("field:Значение").performKeyInput { pressKey(Key.Tab) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.error == "Введите название карточки" }
            kotlin.test.assertEquals(com.gasp.data.CatalogField.NAME, model.state.value.tableEdit?.field)
            kotlin.test.assertEquals("Original", model.state.value.items.single().name)
            onNodeWithTag("field:Значение").performTextInput("Renamed")
            onNodeWithTag("field:Значение").performKeyInput { pressKey(Key.Tab) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.tableEdit?.field == com.gasp.data.CatalogField.MANUFACTURER && !model.state.value.saving && model.state.value.items.singleOrNull()?.name == "Renamed" }
            kotlin.test.assertEquals("Renamed", model.state.value.items.single().name)
            onNodeWithTag("field:Значение").performTextInput("Maker")
            onNodeWithTag("field:Значение").performKeyInput { keyDown(Key.ShiftLeft); pressKey(Key.Tab); keyUp(Key.ShiftLeft) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.tableEdit?.field == com.gasp.data.CatalogField.NAME && !model.state.value.saving && model.state.value.items.singleOrNull()?.manufacturer == "Maker" }
            kotlin.test.assertEquals("Maker", model.state.value.items.single().manufacturer)
            kotlin.test.assertEquals("Renamed", model.state.value.tableEdit?.value)
        } finally { model.close() }
    }

    @Test fun renamedAttributeAppearsInTableAndOverview() = runComposeUiTest {
        val model = CollectionModel(persistSettings = false)
        try {
            model.openVault(Files.createTempDirectory("gasp-ui-attribute-"))
            setContent { CollectionApp(model) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.ready && !model.state.value.loading }
            onNodeWithText("+ Новая карточка").performClick()
            onNodeWithTag("field:Название *").performTextInput("Card")
            onNodeWithTag("field:Производитель").performTextInput("Maker")
            onNodeWithText("Сохранить").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { !model.state.value.editing && model.state.value.items.size == 1 }
            val id = model.state.value.items.single().id
            onNodeWithText("Технические данные").performClick()
            onNodeWithText("Атрибуты").performClick()
            onNodeWithText("Переименовать поле: Производитель").performScrollTo().performClick()
            onNodeWithTag("field:Подпись атрибута").performTextClearance()
            onNodeWithTag("field:Подпись атрибута").performTextInput("Мастер")
            onNodeWithText("Сохранить подпись").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.fieldLabels[com.gasp.data.CatalogField.MANUFACTURER.id] == "Мастер" }
            onNodeWithText("Таблица").performClick()
            onNodeWithText("Мастер").assertExists()
            onNodeWithTag("cell:$id:manufacturer").performClick()
            onNodeWithTag("cell:$id:manufacturer").performKeyInput { pressKey(Key.F2) }
            onNodeWithText("Отмена ячейки").performClick()
            onNodeWithText("Открыть выбранную карточку").performClick()
            onAllNodesWithText("Мастер: Maker").assertCountEquals(2)
            onNodeWithText("Изменить").performClick()
            onNodeWithTag("field:Мастер").assertExists()
        } finally { model.close() }
    }

    @Test fun tableSettingsMaterialsAndValidation() = runComposeUiTest {
        val model = CollectionModel(persistSettings = false)
        try {
            model.openVault(Files.createTempDirectory("gasp-ui-table-settings-"))
            setContent { CollectionApp(model) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.ready && !model.state.value.loading }
            onNodeWithText("+ Новая карточка").performClick()
            onNodeWithTag("field:Название *").performTextInput("Card")
            onNodeWithText("Сохранить").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { !model.state.value.editing && model.state.value.items.size == 1 }
            val id = model.state.value.items.single().id
            onNodeWithText("Технические данные").performClick()
            onNodeWithText("Атрибуты").performClick()
            onNodeWithText("Текст · обязательное · редактируется").assertExists()
            onAllNodesWithText("Десятичное число · необязательное · редактируется · единица: мм").assertCountEquals(2)
            onNodeWithText("Статус · системное · только чтение").assertExists()
            onNodeWithText("Обзор: ✓ Производитель").performScrollTo().performClick()
            onNodeWithText("✓ Производитель").performScrollTo().performClick()
            onNodeWithText("+ ширина: Производитель").performScrollTo().performClick()
            onNodeWithText("Переименовать поле: Страна").performScrollTo()
            onNodeWithText("← порядок: Модель").performScrollTo().performClick()
            kotlin.test.assertTrue(model.state.value.columnOrder.indexOf(com.gasp.data.CatalogField.MODEL.id) < model.state.value.columnOrder.indexOf(com.gasp.data.CatalogField.MANUFACTURER.id))
            kotlin.test.assertEquals(200, model.state.value.columnWidths[com.gasp.data.CatalogField.MANUFACTURER.id])
            kotlin.test.assertTrue(com.gasp.data.CatalogField.MANUFACTURER.id in model.state.value.hiddenColumns)
            onNodeWithText("Таблица").performClick()
            onNodeWithTag("cell:$id:manufacturer").assertDoesNotExist()
            onNodeWithText("Атрибуты").performClick()
            onNodeWithText("○ Производитель").performClick()
            onNodeWithText("Таблица").performClick()
            onNodeWithTag("cell:$id:manufacturer").assertExists()
            onNodeWithTag("cell:$id:name").performClick()
            onNodeWithTag("cell:$id:name").performKeyInput { pressKey(Key.Enter) }
            onNodeWithTag("field:Значение").performTextClearance()
            onNodeWithText("Сохранить ячейку").performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.error == "Введите название карточки" }
            kotlin.test.assertEquals("Card", model.state.value.items.single().name)
            onNodeWithText("Отмена ячейки").performClick()
            onNodeWithText("Материалы").performClick()
            onNodeWithTag("field:Новый материал в справочнике").performTextInput("Material A")
            onNodeWithTag("field:Описание нового материала").performTextInput("Описание")
            onNodeWithText("Добавить в справочник").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.materials.any { it.label == "Material A" } }
            val materialId = model.state.value.materials.single().id
            onNodeWithText("Переименовать: Material A").performClick()
            onNodeWithTag("field:Название материала").performTextClearance()
            onNodeWithTag("field:Название материала").performTextInput("Material B")
            onNodeWithText("Сохранить материал").performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.materials.any { it.label == "Material B" } }
            kotlin.test.assertEquals(materialId, model.state.value.materials.single().id)
            kotlin.test.assertEquals("Описание", model.state.value.materials.single().description)
            onNodeWithText("Таблица").performClick()
            onNodeWithTag("cell:$id:materialId").performScrollTo().performClick()
            onNodeWithTag("cell:$id:materialId").performKeyInput { pressKey(Key.F2) }
            onNodeWithText("✓ Неизвестен").performClick()
            onNodeWithText("✓ Неизвестен").performKeyInput { pressKey(Key.DirectionDown) }
            onNodeWithText("✓ Material B").assertExists()
            onNodeWithText("Неизвестен").performKeyInput { pressKey(Key.Enter) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.tableEdit == null && model.state.value.items.single().materialId == materialId }
            onNodeWithText("Фильтр по материалу").performClick()
            onNodeWithText("Неизвестен").performClick()
            onNodeWithTag("cell:$id:name").assertDoesNotExist()
            onNodeWithText("Фильтр по материалу").performClick()
            onNodeWithText("Все").performClick()
            onNodeWithTag("cell:$id:name").assertExists()
            onNodeWithText("Сортировка: Название А–Я").performClick()
            onNodeWithText("Недавно добавленные").performClick()
            onNodeWithText("Сортировка: Недавно добавленные").assertExists()
            onNodeWithText("Открыть выбранную карточку").performClick()
            onAllNodesWithText("Материал: Material B").assertCountEquals(2)
            onAllNodesWithText("Производитель: —").assertCountEquals(1)
        } finally { model.close() }
    }

    @Test fun tableAndOverviewEditTheSameRecord() = runComposeUiTest {
        val model = CollectionModel(persistSettings = false)
        try {
            model.openVault(Files.createTempDirectory("gasp-ui-table-"))
            setContent { CollectionApp(model) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.ready && !model.state.value.loading }
            onNodeWithText("+ Новая карточка").performClick()
            onNodeWithTag("field:Название *").performTextInput("Объект")
            onNodeWithText("Сохранить").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { !model.state.value.editing && model.state.value.items.size == 1 }
            val id = model.state.value.items.single().id
            onNodeWithText("Технические данные").performClick()
            onNodeWithTag("cell:$id:manufacturer").performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.selectedField == com.gasp.data.CatalogField.MANUFACTURER }
            onNodeWithText("B1 · Объект · Производитель: — · источник: карточка").assertExists()
            onNodeWithTag("cell:$id:manufacturer").performKeyInput { pressKey(Key.F2) }
            onNodeWithTag("field:Значение").performTextInput("Из таблицы")
            onNodeWithText("Сохранить ячейку").performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.tableEdit == null && model.state.value.items.singleOrNull()?.manufacturer == "Из таблицы" }
            onNodeWithText("Открыть выбранную карточку").performClick()
            onAllNodesWithText("Производитель: Из таблицы").assertCountEquals(2)
            onNodeWithText("Изменить").performClick()
            onNodeWithTag("field:Производитель").performTextClearance()
            onNodeWithTag("field:Производитель").performTextInput("Из обзора")
            onNodeWithText("Сохранить").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { !model.state.value.editing && model.state.value.items.singleOrNull()?.manufacturer == "Из обзора" }
            onNodeWithText("Технические данные").performClick()
            onNodeWithText("Из обзора").assertExists()
        } finally { model.close() }
    }

    @Test fun validationCancelFilterAndRestore() = runComposeUiTest {
        val model = CollectionModel(persistSettings = false)
        try {
            model.openVault(Files.createTempDirectory("gasp-ui-cases-"))
            setContent { CollectionApp(model) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.ready && !model.state.value.loading }
            onNodeWithText("Коллекция пока пуста").assertExists()
            onNodeWithText("+ Новая карточка").performClick()
            onNodeWithText("Сохранить").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.error != null }
            onNodeWithTag("field:Название *").performScrollTo().performTextInput("Sample")
            onNodeWithTag("field:Теги (через запятую)").performScrollTo().performTextInput("Редкая, История")
            onNodeWithTag("field:Новый материал").performScrollTo().performTextInput("Сталь")
            onNodeWithText("Добавить материал").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.materialId != null && !model.state.value.saving }
            onNodeWithText("Сохранить").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { !model.state.value.editing && model.state.value.items.size == 1 }
            onNodeWithText("Изменить").performClick()
            onNodeWithTag("field:Модель").performTextInput("Не сохранено")
            onNodeWithText("Отмена").performScrollTo().performClick()
            onNodeWithText("Модель: —").assertExists()
            onNodeWithText("Коллекция").performClick()
            onNodeWithText("Материал: Все материалы ▾").performClick()
            onNodeWithText("Неизвестный материал").performClick()
            onNodeWithText("Ничего не найдено").assertExists()
            onNodeWithText("Материал: Неизвестный материал ▾").performClick()
            onNodeWithText("Все материалы").performClick()
            onNodeWithText("Sample").performClick()
            onNodeWithText("В архив").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.archived.size == 1 && model.state.value.items.isEmpty() }
            onNodeWithText("Вернуть из архива: Sample").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.items.size == 1 && model.state.value.archived.isEmpty() }
            onNodeWithText("Sample").performScrollTo().performClick()
            onNodeWithText("Теги: Редкая, История").assertExists()
            onNodeWithText("Удалить").performScrollTo().performClick()
            onNodeWithText("Подтвердить").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.deleted.size == 1 && model.state.value.items.isEmpty() }
            onNodeWithText("Восстановить: Sample").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.items.size == 1 && model.state.value.deleted.isEmpty() }
            onNodeWithText("Sample").assertExists()
        } finally { model.close() }
    }

    @Test fun createEditAndFindCard() = runComposeUiTest {
        val model = CollectionModel(persistSettings = false)
        try {
            model.openVault(Files.createTempDirectory("gasp-ui-"))
            setContent { CollectionApp(model) }
            waitUntil(timeoutMillis = 10_000) { model.state.value.ready && !model.state.value.loading }
            onNodeWithText("+ Новая карточка").performClick()
            onNodeWithTag("field:Название *").performTextInput("UI Test")
            onNodeWithTag("field:Название *").performKeyInput { keyDown(Key.CtrlLeft); pressKey(Key.S); keyUp(Key.CtrlLeft) }
            waitUntil(timeoutMillis = 10_000) { !model.state.value.editing && model.state.value.items.size == 1 }
            onNodeWithText("Изменить").performClick()
            onNodeWithTag("field:Модель").performTextInput("Модель A")
            onNodeWithText("Сохранить").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { !model.state.value.editing && model.state.value.items.singleOrNull()?.model == "Модель A" }
            onNodeWithText("Модель: Модель A").assertExists()
            onNodeWithText("Коллекция").performClick()
            onNodeWithTag("field:Поиск").performTextInput("Модель A")
            onNodeWithText("UI Test").assertExists()
        } finally { model.close() }
    }
}
