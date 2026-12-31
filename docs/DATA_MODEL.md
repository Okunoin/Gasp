# Модель данных

Предложение логической схемы Room; реальные миграции и индексы утверждаются при реализации. Все UUID — стабильные строки, даты — ISO-8601 / UTC для событий, календарная дата отдельно для приобретения.

| Сущность | Основные поля |
| --- | --- |
| Razor | id PK, name, createdAt, updatedAt, revision, archivedAt?, deletedAt? |
| AttributeDefinition | id PK, key UNIQUE, label, valueType, category, optional, displayOrder, unit?, editable, active |
| AttributeValue | razorId FK, definitionId FK, typedValue?, revision; PK (razorId, definitionId) |
| AttributeVisibility | definitionId PK, overview, inspector, catalog, technicalTable |
| Material | id PK, label, description?, archivedAt? |
| Constant | id PK, key UNIQUE, label, value, unit?, kind, revision |
| MetricDefinition | id PK, key UNIQUE, label, allowedMetricKind, enabled, outputDefinitionId, revision |
| MetricValue | razorId + metricId (PK), value?, computedAt, inputRevision, status; допустим кэш |
| Folder | id PK, razorId FK, parentId?, name, relativePath, deletedAt? |
| Document | id PK, razorId FK, folderId FK, title, relativePath UNIQUE, updatedAt, revision, deletedAt? |
| Attachment | id PK, razorId FK, kind, relativePath UNIQUE, originalName, sizeBytes, contentHash?, deletedAt? |
| HistoryEntry | id PK, razorId FK, event, beforeJson?, afterJson?, createdAt |
| SpreadsheetView | id PK, name, columnOrderJson, widthsJson, hiddenJson, filtersJson, sortJson |
| ImportSession | id PK, sourceName, sourceHash?, importedAt, summaryJson |
| WorkspaceState | id, openTabsJson, activeTab, panelWidths, theme |
| AppSettings | typed settings / key value |

## Фиксированные поля

| Ключ | Название | Тип | Начальное значение |
| --- | --- | --- | --- |
| name | Название | text | обязательно, Razor.name — единственный источник |
| manufacturer | Производитель | text | null |
| model | Модель | text | null |
| country | Страна | text | null |
| productionYear | Год/период | text | null |
| materialId | Материал | material reference | null |
| spineMeasurement | Обух (архивное измерение) | decimal, мм | null |
| bladeWidthRecord | Ширина полотна (архивное измерение) | decimal, мм | null |
| currentRecord | Текущее состояние (текстовая запись) | text | null |
| acquiredOn | Дата приобретения | date | null |
| status | Статус | enum | in_collection |
| description | Описание | text | null |
| tags | Теги | list of text | [] |
| noteCount | Количество заметок | derived integer | 0 |
| attachmentCount | Количество вложений | derived integer | 0 |

Физические размеры здесь служат описанию коллекционных объектов, не входам для расчётов обработки. Нет специализированных полей для вычисления заточных углов, параметров обмотки или подбора материалов для заточки. Материал означает материал изделия; значение выбирается из общего справочника, при неизвестности остаётся null.

## Инварианты

- Razor.name не дублируется в AttributeValue. В таблице имя — проекция Razor.
- TypedValue — дискриминированный тип, хранение сериализованным значением или отдельными колонками с валидацией. Материалы хранят ссылку на UUID. Числовой ввод нормализует десятичную запятую, оригинальная единица подписана.
- Неизвестное поле = null; пустые строки по согласованию нормализуются; отсутствие не превращается в 0.
- Изменение исходного поля + событие истории — одна транзакция. Метрики каталога вычисляются из репозитория; кэш с исходной ревизией, при несоответствии не показывать старое как текущее.
- Вложенная папка не может быть собственным предком; родитель в том же объекте.
- Удаление мягкое, с подтверждением. Уникальные пути и FK; индексы по razorId, definitionId, folderId, materialId (по выбранной схеме), createdAt. История сохраняет значения, а не ссылки на изменяемые объекты.
- Системные ключи/типы фиксированы, label и видимость меняются без удаления данных. Удалённый пользовательский атрибут архивировать.
