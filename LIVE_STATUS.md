# LIVE STATUS · Lesson · 30 Nov 2026

- Последний GitHub prerelease — [v8.15](https://github.com/bunster1488-dev/Lesson/releases/tag/v8.15); APK 8.16 локально пересобраны, подписаны debug-ключом, `apksigner` подтверждает обе подписи. Публикация 8.16 впереди.
- Аудит API 35: Today, Planner, Progress, Menu, LessCards и AI открывались; выявлен и исправлен повторный SaveableState key, контраст заголовка LessCards и одновременный показ системного разрешения/подсказки.
- Дизайн 8.16: Android 12+ использует системный wallpaper accent (ручные акценты сохранены); основные действия и выбранная вкладка окрашиваются умеренно. Кнопки получают 240 ms акцентное свечение после отпускания; Reduce motion выключает эффект. AMOLED чёрный, панели графитовые, стекло не добавлялось.
- UI-проверка API 35: navigation — 2 теста / 0 ошибок; dock drag — 1 / 0. Kotlin compile, `assembleDebug`, ручной запуск, `apksigner` и RPK ZIP integrity — успешны.
- APK 8.16: arm64 SHA256 `600506fe67b44f3b644e8b0eabfbf7969fcd3707de5325f4ad16fb86c2f1caeb`; x86_64 `3deddd73a62575c0390e829776a81ea8462fee29bb4bc2743c64abff9669483d`. RPK `0.1.0` — прежний Vela prototype без изменений; физическая установка не подтверждена.
- Остаток аудита: заполненные состояния Planner/Progress/AI, широкая раскладка и реальное inference требуют отдельной визуальной/функциональной приёмки; API 36 и Redmi/OEM не проверены. Полный продукт ещё не готов.
- Состояние машины: RAM доступно около 9 GB; свободно около 2.6 GB на `/` и 30 GB на `/mnt/data`. APK не объявляю стабильными; Git push уже прошёл (`dd6499a`), дальше — prerelease и проверка опубликованных файлов.
