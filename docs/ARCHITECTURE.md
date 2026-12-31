# Архитектура

## Предлагаемая структура (будущая реализация)

```text
Gasp/
├── README.md
├── docs/ design/ samples/
├── gradle/libs.versions.toml
├── settings.gradle.kts
├── build.gradle.kts
├── gradle.properties
└── composeApp/
    └── src/
        ├── commonMain/kotlin/com/gasp/
        │   ├── core/{model,validation,errors,platform}
        │   ├── domain/{model,repository,usecase,metrics}
        │   ├── data/{database,dao,entity,mapper,repository,storage}
        │   ├── features/
        │   │   ├── collection/{catalog,createRazor,razorProfile}
        │   │   │   └── razorProfile/{overview,inspector,history,notes,gallery,attachments}
        │   │   ├── technicalData/{workspace,spreadsheet,metrics,constants,materials,attributes}
        │   │   └── {search,templates,importExport,backup,settings}
        │   └── ui/{designSystem,workspace,navigation,dialogs,adaptive}
        ├── commonMain/composeResources/{drawable,font,values}
        ├── desktopMain/kotlin/com/gasp/{platform,filesystem,excelImport,window}
        ├── androidMain/kotlin/com/gasp/{platform,filesystem}
        ├── commonTest/
        └── desktopTest/
```

Папки в фигурных скобках — предложение группировки, не литеральные имена. Сначала один Gradle-модуль; выделять дополнительные только по необходимости. Android source set — когда появляется совместимая конфигурация, без обязательной Android SDK на первой итерации desktop.

## Слои

| Слой | Ответственность |
| --- | --- |
| UI | Рендер UiState, обработка событий |
| ViewModel | Запросы, состояние ввода, ошибки, навигация |
| Domain / use cases | Валидация, создание, редактирование, история, показатели |
| Repository | Один интерфейс наблюдения и записи |
| Data | Room DAO, транзакции, маппинг, файловые адаптеры |
| Platform | Системные диалоги, доступ к файловой системе, упаковка |

Пример потока: обзор отправляет UpdateAttribute(razorId, attributeId, value, expectedRevision); use case валидирует тип, пишет значение и HistoryEntry в одной транзакции; Flow мира данных обновляет обзор, глобальную таблицу, инспектор. Ошибка не публикует ложный успех. При устаревшей ревизии предложить перечитать/разрешить конфликт.

## Стек (кандидаты)

Compose Multiplatform + Foundation, Room KMP, Kotlin Coroutines, kotlinx.serialization, kotlinx.datetime, Okio (по необходимости), Lucide SVG, Inter, JetBrains Mono. Apache POI — только desktop, для чтения поддерживаемых каталожных полей. Coil — кандидат для фото; DI можно начать с ручного конструирования, Koin вводить только при необходимости.

Официальные ресурсы для проверки:
- https://kotlinlang.org/multiplatform/
- https://www.jetbrains.com/compose-multiplatform/
- https://developer.android.com/kotlin/multiplatform/room
- https://poi.apache.org/
- https://square.github.io/okio/
- https://lucide.dev/
- https://rsms.me/inter/

Не фиксировать версии наугад. Выбрать совместимые Kotlin/Compose/Gradle/AGP (позже)/KSP/Room/JDK; зафиксировать версии и результат фактической сборки в DECISIONS.md. Compose рисует свой интерфейс, не использует системные контролы Windows повсеместно. Системные диалоги и интеграции остаются платформенными.

## Платформенная граница

Интерфейсы VaultFileSystem, FilePicker, ExternalFileOpener, BackupLocationProvider. Не импортировать java.io, java.nio или Apache POI из commonMain. Desktop — JVM; Android — отдельный адаптер. Для экспорта и импорта использовать переносимые относительные пути и явное разрешение пользователя.
