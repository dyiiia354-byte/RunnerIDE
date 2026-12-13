

# Runner IDE

**Автономная AI-IDE для Android** с редактором Sora Editor, Git, терминалом и tool calling.
Работает напрямую с любым OpenAI-совместимым провайдером — **без бэкенда, без root и без прослоек**.

[Latest Release](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fdyiiia354-byte%2FRunnerIDE%2Freleases%2Flatest) [Downloads](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fdyiiia354-byte%2FRunnerIDE%2Freleases) [CI Status](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fdyiiia354-byte%2FRunnerIDE%2Factions%2Fworkflows%2Fbuild.yml)  [MIT License](https://www.google.com/search?q=LICENSE)

[Скачать APK](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fdyiiia354-byte%2FRunnerIDE%2Freleases%2Flatest) · [Сообщить о баге](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fdyiiia354-byte%2FRunnerIDE%2Fissues%2Fnew) · [**Оригинальный Runner**](https://github.com/ArddMobX/Runner) · [Релиз-ноты](https://www.google.com/search?q=docs%2Freleases%2FTEMPLATE.md)

## Интерфейс

| Чат с агентом | Редактор и терминал | Живой WebPreview |
| :---: | :---: | :---: |
|  |  |  |

*Слева направо: ход задачи с откатом изменений в 1 клик · редактор Sora с терминалом и «Починить в AI» · живой WebPreview с консолью*

## Быстрый старт за 3 шага

1. **Установите APK** из [Releases](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fdyiiia354-byte%2FRunnerIDE%2Freleases%2Flatest) — рядом с каждой сборкой лежит `.sha256` для проверки целостности.
2. **Подключите провайдера** в мастере первого запуска — выберите пресет (OpenRouter, Gemini, Groq, DeepSeek, OpenAI или свой URL) и вставьте API-ключ. Ключ проверяется сразу при вводе, а подходящая модель подбирается автоматически.
3. **Начните работу** в Чате или откройте проект во вкладке **Код** — агент прочитает файлы, внесёт правки с диффом, поможет починить ошибку прямо из терминала и откроет результат в `WebPreview`.

## Возможности

**Чат | Код и Split-view.** На телефонах — быстрый переключатель между чатом и редактором с индикатором заполнения контекста и переходом к файлу по одному тапу из карточки изменений. В альбомной ориентации и на планшетах — полноценный Split-view: чат слева, редактор и терминал справа.

**Полноценная мобильная IDE.** Многовкладочный редактор кода на базе **Sora Editor** (подсветка синтаксиса, нумерация строк, панель быстрых символов, Undo/Redo, поиск/замена, панель символов), проводник с Git-веткой и CRUD-операциями, глобальный поиск по проекту, Diff несохранённых правок, встроенный терминал (`Авто` / `sh` / `Termux`) с кнопкой **«Починить в AI»** при ошибках запуска и живой `WebPreview` для HTML/SVG с консолью.

**Контроль над агентом и откат в 1 клик.** План, реплики модели и шаги инструментов идут в единой ленте. Каждое изменение файла показано со строками `+/−` и диффом, а любую перезапись или всю задачу целиком можно откатить одной кнопкой (с проверкой, не правил ли пользователь файл вручную).

**Надёжные длинные сессии.** Чекпоинты активного хода сохраняются в Room — если Android выгрузит процесс в фоне, задачу можно продолжить с места остановки. Длинная история не обрезается вслепую: сначала сжимаются объёмные выводы инструментов, затем формируется компактная сводка контекста.

**Любые модели и мультимодальность.** Несколько провайдеров с отдельными ключами и загрузкой списка моделей (`GET /models`), стриминг ответов, Markdown, формулы LaTeX (KaTeX), режимы «Поиск» и «Думать», Vision (до 10 изображений), голосовой ввод (STT) и озвучка (TTS).

**Slash-команды, скиллы и контекст проекта.** Встроенные команды `/help`, `/new`, `/plan`, `/search`, `/model`, `/readonly`, `/dryrun`, `/think`, `/rename`, `/sessions`, `/stop`, `/status`, `/tools`, `/ide`, свои шаблоны с `{{args}}` в Room, инструкции проекта `RUNNER.md`, поддержка скиллов, MCP и веб-поиска (`web_search` / `web_fetch` со шторкой источников).

## Безопасность и приватность

- **Шифрование ключей:** все API-ключи хранятся в Android Keystore (**AES-256-GCM**), системный облачный бэкап отключён (`allowBackup=false`).
- **Перенос на новое устройство:** экспорт и импорт всей конфигурации и ключей в один файл `.runnerbackup`, зашифрованный вашим мастер-паролем (**PBKDF2-HMAC-SHA256 + AES-256-GCM**).
- **Песочница и подтверждения:** shell ограничен `/storage/emulated/0`, `su` и разрушительные команды (`pm clear`, `uninstall`, `wipe`, `mkfs`, `dd`) заблокированы по умолчанию, опасные операции требуют явного подтверждения.
- **Защита от prompt-инъекций:** текст из внешних источников и файловых инструментов помечается как недоверенный.
- **Обратимость:** удаление, перемещение и перезапись фиксируются в журнале `.runner-trash` с возможностью пошагового или полного отката задачи.

## Поддерживаемые провайдеры

Подключается в **Настройки → Провайдеры** или в мастере первого запуска. Поддерживается любой OpenAI-совместимый API.

| Провайдер | Base URL | Где взять ключ |
|---|---|---|
| **OpenRouter** | `https://openrouter.ai/api/v1` | [openrouter.ai/keys](https://www.google.com/search?q=https%3A%2F%2Fopenrouter.ai%2Fkeys) |
| **Gemini** | `https://generativelanguage.googleapis.com/v1beta/openai` | [aistudio.google.com/app/apikey](https://www.google.com/search?q=https%3A%2F%2Faistudio.google.com%2Fapp%2Fapikey) |
| **Groq** | `https://api.groq.com/openai/v1` | [console.groq.com/keys](https://www.google.com/search?q=https%3A%2F%2Fconsole.groq.com%2Fkeys) |
| **DeepSeek** | `https://api.deepseek.com` | [platform.deepseek.com/api\_keys](https://www.google.com/search?q=https%3A%2F%2Fplatform.deepseek.com%2Fapi_keys) |
| **OpenAI** | `https://api.openai.com/v1` | [platform.openai.com/api-keys](https://www.google.com/search?q=https%3A%2F%2Fplatform.openai.com%2Fapi-keys) |

### Список встроенных инструментов агента (20)

- **Файлы:** `list_dir`, `read_file`, `write_file`, `delete_file`, `create_dir`, `move_file`, `copy_file`
- **Поиск и архивы:** `search_files`, `create_archive`, `extract_archive`, `get_folder_summary`, `organize_downloads`
- **Память устройства:** `get_storage_summary`, `find_largest_files`, `find_junk_files`
- **Система и сеть:** `clipboard_read`, `clipboard_write`, `run_shell_command`, `open_url`, `web_search`, `web_fetch`

## Как устроен проект

- `data/ai/` — HTTP/SSE-клиент (`OpenAIClient`, `SseStreamReader`), правила провайдеров, проверка подключения и управление бюджетом контекста (`ContextBudgetManager`).
- `ide/` и `ui/ide/panels/` — координация IDE (`IdeViewModel` и контроллеры вкладок, Git, поиска и терминала), редактор Sora и нижние панели.
- `tools/` — файловые, архивные, сетевые и shell-инструменты, интеграция с Termux/Shizuku, MCP-клиент и журнал отката `TrashStore`.
- `ui/components/markdown/` — модульный парсер и рендерер Markdown, подсветки кода, таблиц и LaTeX.
- `data/` — Room (история, команды, чекпоинты задач), DataStore (`SettingsStore`), `SecureStore` и `SettingsBackupManager`.

### Сборка из исходников и CI/CD

- **Требования:** Android 8.0+ (`minSdk 26`), `targetSdk 35`, JDK 17.
- **Debug-сборка:**
  ```bash
  ./gradlew assembleDebug
  ```
  Артефакты `RunnerIDE-*.apk` и `.sha256` появятся в `app/build/outputs/apk/debug`.
- **Release-сборка:**
  ```bash
  ./gradlew assembleRelease
  ```
  Требуются свойства `RUNNER_KEYSTORE_PATH`, `RUNNER_KEYSTORE_PASSWORD`, `RUNNER_KEY_ALIAS`, `RUNNER_KEY_PASSWORD` в `~/.gradle/gradle.properties`.
- **Тесты и проверки:**
  ```bash
  python3 tools/i18n_check.py
  ./gradlew testDebugUnitTest lintDebug
  ```
- **GitHub Actions:** на каждый пуш прогоняются проверка переводов, юнит- и Robolectric-тесты (350 `@Test`), `lintDebug` и сборка debug APK. Release собирается при настроенной среде `release-signing`; если для тега существует `docs/releases/v<version>.md`, CI публикует его как описание GitHub Release.

---

Пакет приложения: `com.runner.ide` · Самостоятельное IDE-ответвление на базе [Runner](https://github.com/ArddMobX/Runner) от [ArddMobX](https://github.com/ArddMobX) · Лицензия [MIT](https://www.google.com/search?q=LICENSE)
