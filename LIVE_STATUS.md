# LIVE STATUS · Lesson · 30 Nov 2026

- Последний опубликованный prerelease: [v8.16](https://github.com/bunster1488-dev/Lesson/releases/tag/v8.16). v8.18 собран локально; перед отправкой проверяю доступ к GitHub.
- UI-аудит API 35, 1080×2400: Today, Planner, Progress, menu, Settings, LessCards, AI Engine, Calculator, Library, Diary scan, Substitutions, редактор предмета и редактор виджетов.
- Исправлено: Progress без предметов ведёт к добавлению первого предмета; фильтр дат скрыт без оценок; Snackbar использует графитовую тему и системный акцент. Unbounded, Google Sans Flex, AMOLED black и graphite сохранены; жидкое стекло не добавлялось.
- Широкий экран 1920×1080 проверен на Progress: контент центрируется и ограничивает ширину. Экран первого запуска и пустые состояния осмотрены; заполненные данные, 200% font scale, API 36 и Redmi/OEM остаются открыты.
- API 35 UI tests: ProgressEmptyState 1/1, AiSettings 1/1, LessCardsNavigation 2/2 — 0 ошибок. `assembleDebug` успешен; подписи arm64 и x86_64 проверены.
- APK 8.18 arm64 SHA256 `9bc42a2f695127811c544f4d93ef659668f08294f7c6fc0623edef0cf63fb3e6`; x86_64 `a4143ddf32e48cc66fb4caa925b4705d59a9dea1dea7cea0407333ccad98bb67`. Локальные файлы лежат в `outputs/`.
- Компьютер: RAM доступно около 4 GB; свободно около 2.4 GB на `/` и 30 GB на `/mnt/data`. Полноценный Android-продукт и полный аудит ещё не завершены.
