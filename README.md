<p align="center">
  <img src="docs/media/banner.webp" width="100%" alt="Runner IDE — Автономная AI-IDE для Android без бэкенда">
</p>

<h1 align="center">Runner IDE</h1>

<p align="center">
  <strong>Автономная AI-IDE для Android</strong> с редактором Sora Editor, Git, терминалом и tool calling.<br>
  Работает напрямую с любым OpenAI-совместимым провайдером — <strong>без бэкенда, без root и без прослоек</strong>.
</p>

<p align="center">
  <a href="https://github.com/dyiiia354-byte/RunnerIDE/releases/latest"><img src="https://img.shields.io/github/v/release/dyiiia354-byte/RunnerIDE?display_name=tag&style=flat-square&label=release&labelColor=0d1117&color=4a7dfb" alt="Latest Release"></a>
  <a href="https://github.com/dyiiia354-byte/RunnerIDE/releases"><img src="https://img.shields.io/github/downloads/dyiiia354-byte/RunnerIDE/total?style=flat-square&label=downloads&labelColor=0d1117&color=3fb98b" alt="Downloads"></a>
  <a href="https://github.com/dyiiia354-byte/RunnerIDE/actions/workflows/build.yml"><img src="https://img.shields.io/github/actions/workflow/status/dyiiia354-byte/RunnerIDE/build.yml?branch=main&style=flat-square&label=CI&labelColor=0d1117" alt="CI Status"></a>
  <img src="https://img.shields.io/badge/Android-8.0%2B%20(API%2026–35)-3DDC84?style=flat-square&labelColor=0d1117&logo=android&logoColor=white" alt="Android 8.0+">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-MIT-e6edf3?style=flat-square&labelColor=0d1117" alt="MIT License"></a>
</p>

<p align="center">
  <a href="https://github.com/dyiiia354-byte/RunnerIDE/releases/latest"><b>Скачать APK</b></a>
  &nbsp;&nbsp;·&nbsp;&nbsp;
  <a href="https://github.com/dyiiia354-byte/RunnerIDE/issues/new"><b>Сообщить о баге</b></a>
  &nbsp;&nbsp;·&nbsp;&nbsp;
  <a href="https://github.com/ArddMobX/Runner"><b>Оригинальный Runner</b></a>
  &nbsp;&nbsp;·&nbsp;&nbsp;
  <a href="docs/releases/TEMPLATE.md"><b>Релиз-ноты</b></a>
</p>

<br>

## Интерфейс

<table>
  <tr>
    <td align="center" valign="top" width="33%">
      <img src="docs/media/chat-agent.jpg" width="100%" alt="Чат с агентом, ход задачи и откат изменений"><br>
      <sub>Ход задачи с откатом изменений в 1 клик</sub>
    </td>
    <td align="center" valign="top" width="33%">
      <img src="docs/media/editor-terminal.jpg" width="100%" alt="Редактор Sora Editor, терминал и кнопка Починить в AI"><br>
      <sub>Редактор Sora с терминалом и «Починить в AI»</sub>
    </td>
    <td align="center" valign="top" width="33%">
      <img src="docs/media/webpreview-svg.png" width="100%" alt="Живой предпросмотр SVG и HTML в WebPreview"><br>
      <sub>Живой WebPreview с консолью</sub>
    </td>
  </tr>
</table>


## Быстрый старт за 3 шага

1. **Установите APK** из [Releases](https://github.com/dyiiia354-byte/RunnerIDE/releases/latest) — рядом с каждой сборкой лежит `.sha256` для проверки целостности.
2. **Подключите провайдера** в мастере первого запуска — выберите пресет (OpenRouter, Gemini, Groq, DeepSeek, OpenAI или свой URL) и вставьте API-ключ. Ключ проверяется сразу при вводе, а подходящая модель подбирается автоматически.
3. **Начните работу** в Чате или откройте проект во вкладке **Код** — агент прочитает файлы, внесёт правки с диффом, поможет починить ошибку прямо из терминала и откроет результат в `WebPreview`.

## Возможности

**Чат | Код и Split-view.** На телефонах — быстрый переключатель между чатом и редактором с индикатором заполнения контекста и переходом к файлу по одному тапу из карточки изменений. В альбомной ориентации и на планшетах — полноценный Split-view: чат слева, редактор и терминал справа.

**Полноценная мобильная IDE.** Многовкладочный редактор кода на базе **Sora Editor** (подсветка синтаксиса, сворачивание блоков, нумерация строк, Undo/Redo, поиск и замена, панель быстрых символов при открытой клавиатуре), компактный адаптивный 2-рядный тулбар, проводник с Git-веткой и CRUD-операциями, глобальный поиск по проекту, Diff несохранённых правок, встроенный Git-клиент с **GitHub Device Login**, клонированием и созданием Pull Requests, вкладка **Артефакты**, встроенный терминал (`Авто` / `sh` / `Termux`) с кнопкой **«Починить в AI»** и живой `WebPreview` для HTML/SVG/localhost с консолью.

**Контроль над агентом и откат в 1 клик.** План, реплики модели и шаги инструментов идут в единой ленте. Каждое изменение файла показано со строками `+/−` и диффом, а любую перезапись или всю задачу целиком можно откатить одной кнопкой (с проверкой, не правил ли пользователь файл вручную).

**Надёжные длинные сессии.** Чекпоинты активного хода сохраняются в Room — если Android выгрузит процесс в фоне, задачу можно продолжить с места остановки. Длинная история не обрезается вслепую: сначала сжимаются объёмные выводы инструментов, затем формируется компактная сводка контекста.

**Любые модели и мультимодальность.** Несколько провайдеров с отдельными ключами и загрузкой списка моделей (`GET /models`), стриминг ответов, расширенный Markdown (callout-блоки `[!NOTE]`–`[!CAUTION]`, сворачивание длинных блоков кода, экспорт таблиц), формулы LaTeX (KaTeX), тактильный слайдер уровня размышлений, режимы «Поиск» и «Думать», Vision (до 10 изображений с полноэкранным Lightbox и зумом), голосовой ввод (STT) и озвучка (TTS).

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
| **OpenRouter** | `https://openrouter.ai/api/v1` | [openrouter.ai/keys](https://openrouter.ai/keys) |
| **Gemini** | `https://generativelanguage.googleapis.com/v1beta/openai` | [aistudio.google.com/app/apikey](https://aistudio.google.com/app/apikey) |
| **Groq** | `https://api.groq.com/openai/v1` | [console.groq.com/keys](https://console.groq.com/keys) |
| **DeepSeek** | `https://api.deepseek.com` | [platform.deepseek.com/api_keys](https://platform.deepseek.com/api_keys) |
| **OpenAI** | `https://api.openai.com/v1` | [platform.openai.com/api-keys](https://platform.openai.com/api-keys) |

<details>
<summary><b>Список встроенных инструментов агента (21)</b></summary>

<br>

- **Файлы:** `list_dir`, `read_file`, `write_file`, `delete_file`, `create_dir`, `move_file`, `copy_file`
- **Поиск и архивы:** `search_files`, `create_archive`, `extract_archive`, `get_folder_summary`, `organize_downloads`
- **Память устройства:** `get_storage_summary`, `find_largest_files`, `find_junk_files`
- **Система и сеть:** `clipboard_read`, `clipboard_write`, `run_shell_command`, `open_url`, `web_search`, `web_fetch`

</details>

## Как устроен проект

- `data/ai/` — HTTP/SSE-клиент (`OpenAIClient`, `SseStreamReader`), правила провайдеров, проверка подключения и управление бюджетом контекста (`ContextBudgetManager`).
- `ide/` и `ui/ide/panels/` — координация IDE (`IdeViewModel` и контроллеры вкладок, Git, поиска и терминала), редактор Sora и нижние панели.
- `tools/` — файловые, архивные, сетевые и shell-инструменты, интеграция с Termux/Shizuku, MCP-клиент и журнал отката `TrashStore`.
- `ui/components/markdown/` — модульный парсер и рендерер Markdown, подсветки кода, таблиц и LaTeX.
- `data/` — Room (история, команды, чекпоинты задач), DataStore (`SettingsStore`), `SecureStore` и `SettingsBackupManager`.

<details>
<summary><b>Сборка из исходников и CI/CD</b></summary>

<br>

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

</details>

---

<p align="center">
  Пакет приложения: <code>com.runner.ide</code> · Самостоятельное IDE-ответвление на базе <a href="https://github.com/ArddMobX/Runner">Runner</a> от <a href="https://github.com/ArddMobX">ArddMobX</a> · Лицензия <a href="LICENSE">MIT</a>
</p>
