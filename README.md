![Runner IDE — Автономная AI-IDE для Android](docs/media/banner.webp)

# Runner IDE

[![Latest Release](https://img.shields.io/github/v/release/ArddMobX/RunnerIDE?display_name=tag&style=flat-square)](https://github.com/ArddMobX/RunnerIDE/releases)
[![Build Android APK](https://img.shields.io/github/actions/workflow/status/ArddMobX/RunnerIDE/build.yml?branch=main&label=CI&style=flat-square)](https://github.com/ArddMobX/RunnerIDE/actions/workflows/build.yml)
[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B%20(API%2026–35)-3DDC84?style=flat-square&logo=android&logoColor=white)](app/build.gradle.kts)
[![License: MIT](https://img.shields.io/badge/License-MIT-blue?style=flat-square)](LICENSE)

Мобильная AI-IDE для Android с tool calling, встроенным редактором кода Sora Editor, проводником, Git и терминалом. Работает **без бэкенда**: приложение обращается к любому OpenAI-совместимому провайдеру напрямую с устройства.

> **Экосистема Runner:** Runner IDE — самостоятельное IDE-ответвление на базе оригинального [Runner](https://github.com/ArddMobX/Runner) от [ArddMobX](https://github.com/ArddMobX). Пакет приложения: `com.runner.ide`.

## Быстрый старт за 3 шага

1. **Установите APK** из раздела [Releases](https://github.com/ArddMobX/RunnerIDE/releases) (рядом с каждым релизом лежит файл `.sha256` для проверки целостности).
2. **Выберите пресет провайдера и вставьте API-ключ** в мастере первого запуска (Groq, Gemini, OpenRouter, DeepSeek, OpenAI или свой OpenAI-совместимый URL) — ключ мгновенно проверяется через `ConnectionTestResult`, а рекомендуемая модель подбирается автоматически.
3. **Запустите первую задачу** в Чате или откройте папку проекта во вкладке **Код** — агент прочитает файлы, внесёт правки с диффом и покажет результат в `WebPreview`.

## Демо в действии

![Демо цикла разработки в Runner IDE: запрос, правка кода, Diff и WebPreview](docs/media/demo.gif)

## Галерея интерфейса

| Чат \| Код на телефоне | Редактор Sora и Diff | Карточка изменений и откат |
| :---: | :---: | :---: |
| ![Чат и Код](docs/media/chat-code.webp) | ![Sora Editor и Diff](docs/media/sora-editor-diff.webp) | ![Карточка изменений с откатом](docs/media/agent-changes-rollback.webp) |

| Живой WebPreview | Встроенный терминал (sh / Termux) |
| :---: | :---: |
| ![Живой WebPreview](docs/media/live-webpreview.webp) | ![Терминал sh и Termux](docs/media/terminal-sh-termux.webp) |

**Split-view на планшетах и в альбомной ориентации:**

![Split-view на планшете](docs/media/split-view-tablet.webp)

## Что умеет

- **Интерфейс Чат | Код и Split-view:** на телефонах в портретной ориентации — верхний переключатель **Чат | Код** со стартом в Чате и переходом к файлу во вкладке редактора прямо по тапу в карточке изменений AI; в альбомной ориентации и на планшетах — Split-view (полноценный чат слева, редактор кода и терминал справа).
- **Встроенная IDE:** проводник файлов с Git-веткой и CRUD-операциями, многовкладочный редактор кода Sora с подсветкой синтаксиса, нумерацией строк, Undo/Redo, поиском/заменой и панелью символов кода, глобальный поиск по проекту, Diff несохранённых правок, встроенный терминал (Android `sh` + Termux), запуск скриптов и живой предпросмотр HTML/SVG.
- **Ход задачи, откат в 1 клик и восстановление:** реплики модели, план и шаги инструментов в одной ленте; изменения файлов (`+/−`) с проверкой ручных правок и откатом всей задачи одной кнопкой через `.runner-trash`; чекпоинты в Room для продолжения прерванной задачи и двухступенчатое сжатие длинного контекста.
- **Провайдеры и модели:** несколько провайдеров с отдельными ключами и списками моделей (`GET /models`), стриминг ответов, Markdown, LaTeX через KaTeX, подсветка кода, режимы «Поиск» и «Думать».
- **Команды через `/` и свои шаблоны:** `/help`, `/new`, `/plan`, `/search`, `/model`, `/readonly`, `/dryrun`, `/think`, `/rename`, `/sessions`, `/stop`, `/status`, `/tools`, `/ide`, а также пользовательские команды с `{{args}}` в Room.
- **История, контекст и перенос настроек:** история чатов в Room с поиском, закреплением, ветками, экспортом в Markdown, файлом `RUNNER.md` и зашифрованным экспортом/импортом конфигурации `.runnerbackup` (PBKDF2-HMAC-SHA256 + AES-256-GCM) для быстрого переезда на новое устройство при `allowBackup=false`.
- **Vision и голосовой ввод:** до 10 изображений, диктовка микрофоном (STT) и озвучка (TTS) через системные службы Android.
- **Интернет:** `web_search` (DuckDuckGo / Bing RSS / Tavily) и `web_fetch` со шторкой источников.

## Безопасность

- API-ключи шифруются через Android Keystore (AES-256-GCM) с `allowBackup=false`.
- Перенос конфигурации между устройствами защищён пользовательским мастер-паролем (`.runnerbackup`, PBKDF2-HMAC-SHA256 + AES-256-GCM).
- Опасные действия требуют подтверждения; текст из внешних и файловых инструментов помечается как недоверенный.
- Удаление, перемещение и перезапись откатываются через журнал `.runner-trash`.
- Shell заперт в `/storage/emulated/0`; `su` и катастрофические команды (`pm clear`, `uninstall`, `wipe`, `mkfs`, `dd` на устройство) запрещены по умолчанию.

## Инструменты

- **Файлы:** `list_dir`, `read_file`, `write_file`, `delete_file`, `create_dir`, `move_file`, `copy_file`.
- **Поиск и архивы:** `search_files`, `create_archive`, `extract_archive`, `get_folder_summary`, `organize_downloads`.
- **Память:** `get_storage_summary`, `find_largest_files`, `find_junk_files`.
- **Система и сеть:** `clipboard_read`, `clipboard_write`, `run_shell_command`, `open_url`, `web_search`, `web_fetch`.

## Провайдеры

Настройки → Провайдеры (или мастер первого запуска). Для каждого провайдера нужны Base URL, ключ и модель.

| Провайдер | Base URL | Ключ |
|---|---|---|
| OpenRouter | `https://openrouter.ai/api/v1` | openrouter.ai/keys |
| Gemini | `https://generativelanguage.googleapis.com/v1beta/openai` | aistudio.google.com/app/apikey |
| Groq | `https://api.groq.com/openai/v1` | console.groq.com/keys |
| DeepSeek | `https://api.deepseek.com` | platform.deepseek.com/api_keys |
| OpenAI | `https://api.openai.com/v1` | platform.openai.com/api-keys |

## Сборка и релизы

- Android 8.0+ (`minSdk 26`), `targetSdk 35`, JDK 17.
- Debug: `./gradlew assembleDebug`. Артефакты `RunnerIDE-*.apk` и `.sha256` появятся в `app/build/outputs/apk/debug`.
- Release: `./gradlew assembleRelease` (требуются `RUNNER_KEYSTORE_PATH`, `RUNNER_KEYSTORE_PASSWORD`, `RUNNER_KEY_ALIAS`, `RUNNER_KEY_PASSWORD` в `~/.gradle/gradle.properties`).
- GitHub Actions собирает debug всегда, а release — при настроенной среде `release-signing`. Если для тега существует файл `docs/releases/v<version>.md` (шаблон — [`docs/releases/TEMPLATE.md`](docs/releases/TEMPLATE.md)), CI автоматически публикует его как описание GitHub Release.
