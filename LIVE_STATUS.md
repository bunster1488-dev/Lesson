# LIVE STATUS · Lesson · 30 Nov 2026

- Последний GitHub prerelease — [v8.15](https://github.com/bunster1488-dev/Lesson/releases/tag/v8.15); APK 8.16 локально пересобраны, подписаны debug-ключом, `apksigner` подтверждает обе подписи. Публикация 8.16 впереди.
- Аудит API 35: Today, Planner, Progress, Menu, LessCards и AI открывались; выявлен и исправлен повторный SaveableState key, контраст заголовка LessCards и одновременный показ системного разрешения/подсказки.
- Дизайн 8.16: Android 12+ использует системный wallpaper accent (ручные акценты сохранены); основные действия и выбранная вкладка окрашиваются умеренно. Кнопки получают 240 ms акцентное свечение после отпускания; Reduce motion выключает эффект. AMOLED чёрный, панели графитовые, стекло не добавлялось.
- UI-проверка API 35: `LessCardsNavigationTest` — 2 теста / 0 ошибок (включая переход Today→Planner→Progress→Today и открытие LessCards); Kotlin compile и `assembleDebug` успешны.
- APK: `outputs/Lesson-8.16-arm64-debug.apk` SHA256 `8b1f229937178cc0603821d5cf428de75187bed114b239f7f1f041c092d481cc`; x86_64 `b9d96e1fe309698cc6141fe228af34ae3aaf1e350433444090b556d1aee90ea7`.
- Остаток аудита: заполненные состояния Planner/Progress/AI, широкая раскладка и реальное inference требуют отдельной визуальной/функциональной приёмки; API 36 и Redmi/OEM не проверены. Полный продукт ещё не готов.
- Состояние машины: RAM доступно около 9 GB; свободно около 2.6 GB на `/` и 31 GB на `/mnt/data`. APK не объявляю стабильными; дальше — Git push, GitHub prerelease и проверка опубликованных файлов.
