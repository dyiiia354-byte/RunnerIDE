# Runner IDE

Мобильная AI-IDE для Android с tool calling, встроенным редактором кода, проводником и терминалом. Работает без бэкенда: приложение обращается к любому OpenAI-совместимому провайдеру напрямую.

> **Экосистема Runner:** Runner IDE — самостоятельное IDE-ответвление на базе оригинального [Runner](https://github.com/ArddMobX/Runner) от [ArddMobX](https://github.com/ArddMobX). Пакет приложения: `com.runner.ide`.

## Что умеет

- **Интерфейс Чат | Код и Split-view:** на телефонах в портретной ориентации — верхний переключатель **Чат | Код** со стартом в Чате и переходом к файлу во вкладке редактора прямо по тапу в карточке изменений AI; в альбомной ориентации и на планшетах — Split-view (полноценный чат слева, редактор кода и терминал справа).
- **Встроенная IDE:** проводник файлов с Git-веткой и CRUD-операциями, многовкладочный редактор кода с подсветкой синтаксиса, нумерацией строк, Undo/Redo, поиском/заменой и панелью символов кода, глобальный поиск по проекту, Diff несохранённых правок, встроенный терминал (Android `sh` + Termux), запуск скриптов и живой предпросмотр HTML/SVG.
- **Инструменты разработчика:** файловые, поисковые и архивные операции, анализ хранилища, `web_search` / `web_fetch`, `open_url`, буфер обмена, `run_shell_command`, интеграция с Termux и Shizuku.
- **Провайдеры и модели:** несколько провайдеров с отдельными ключами и списками моделей (`GET /models`), стриминг ответов, Markdown, LaTeX через KaTeX, подсветка кода, режимы «Поиск» и «Думать».
- **Ход задачи и карточки изменений:** реплики модели, план и шаги инструментов в одной ленте; изменения файлов (создан, изменён, удалён, перемещён) со строками `+/−`, диффом, отменой и быстрым открытием в редакторе.
- **Команды через `/` и свои шаблоны:** `/help`, `/new`, `/plan`, `/search`, `/model`, `/readonly`, `/dryrun`, `/think`, `/rename`, `/sessions`, `/stop`, `/status`, `/tools`, `/ide`, а также пользовательские команды с `{{args}}` в Room.
- **История и контекст:** история чатов в Room с поиском, закреплением, ветками, экспортом в Markdown и файлом `RUNNER.md` с инструкциями проекта.
- **Vision и голосовой ввод:** до 10 изображений, диктовка микрофоном (STT) и озвучка (TTS) через системные службы Android.
- **Интернет:** `web_search` (DuckDuckGo / Bing RSS / Tavily) и `web_fetch` со шторкой источников.

## Безопасность

- API-ключи шифруются через Android Keystore (AES-256-GCM) с `allowBackup=false`.
- Опасные действия требуют подтверждения; текст из внешних и файловых инструментов помечается как недоверенный.
- Удаление, перемещение и перезапись откатываются через журнал `.runner-trash`.
- Shell заперт в `/storage/emulated/0`; `su` и катастрофические команды (`pm clear`, `uninstall`, `wipe`, `mkfs`, `dd` на устройство) запрещены по умолчанию.

## Инструменты

- **Файлы:** `list_dir`, `read_file`, `write_file`, `delete_file`, `create_dir`, `move_file`, `copy_file`.
- **Поиск и архивы:** `search_files`, `create_archive`, `extract_archive`, `get_folder_summary`, `organize_downloads`.
- **Память:** `get_storage_summary`, `find_largest_files`, `find_junk_files`.
- **Система и сеть:** `clipboard_read`, `clipboard_write`, `run_shell_command`, `open_url`, `web_search`, `web_fetch`.

## Провайдеры

Настройки → Провайдеры. Для каждого провайдера нужны Base URL, ключ и модель.

| Провайдер | Base URL | Ключ |
|---|---|---|
| Groq | `https://api.groq.com/openai/v1` | console.groq.com/keys |
| Gemini | `https://generativelanguage.googleapis.com/v1beta/openai` | aistudio.google.com/app/apikey |
| OpenRouter | `https://openrouter.ai/api/v1` | openrouter.ai/keys |
| DeepSeek | `https://api.deepseek.com` | platform.deepseek.com/api_keys |
| OpenAI | `https://api.openai.com/v1` | platform.openai.com/api-keys |

## Сборка

- Android 8.0+ (`minSdk 26`), `targetSdk 35`, JDK 17.
- Debug: `./gradlew assembleDebug`. Артефакты `RunnerIDE-*.apk` и `.sha256` появятся в `app/build/outputs/apk/debug`.
- Release: `./gradlew assembleRelease` (требуются `RUNNER_KEYSTORE_PATH`, `RUNNER_KEYSTORE_PASSWORD`, `RUNNER_KEY_ALIAS`, `RUNNER_KEY_PASSWORD` в `~/.gradle/gradle.properties`).
- GitHub Actions собирает debug всегда, а release — при настроенной среде `release-signing`.
