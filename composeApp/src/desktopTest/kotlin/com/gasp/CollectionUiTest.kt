package com.gasp

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.runComposeUiTest
import java.nio.file.Files
import kotlin.test.Test

@OptIn(ExperimentalTestApi::class)
class CollectionUiTest {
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
            onNodeWithText("Обзор: ✓ Производитель").performScrollTo().performClick()
            onNodeWithText("✓ Производитель").performClick()
            onNodeWithText("+ ширина: Производитель").performScrollTo().performClick()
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
            onNodeWithText("Material B").performClick()
            onNodeWithText("Сохранить ячейку").performClick()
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
            onNodeWithText("В архив").performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.archived.size == 1 && model.state.value.items.isEmpty() }
            onNodeWithText("Вернуть из архива: Sample").performScrollTo().performClick()
            waitUntil(timeoutMillis = 10_000) { model.state.value.items.size == 1 && model.state.value.archived.isEmpty() }
            onNodeWithText("Sample").performScrollTo().performClick()
            onNodeWithText("Теги: Редкая, История").assertExists()
            onNodeWithText("Удалить").performClick()
            onNodeWithText("Подтвердить").performClick()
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
