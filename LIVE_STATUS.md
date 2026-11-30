# LIVE STATUS · Lesson · 30 Nov 2026

- Последний опубликованный prerelease: [v8.15](https://github.com/bunster1488-dev/Lesson/releases/tag/v8.15); APK 8.16 собран локально и не опубликован.
- Today: размеры виджетов Compact/Standard/Expanded сохраняются; после последнего урока показаны ближайшее задание и первый урок завтра с учётом расписания/замен.
- Первичная проверка разрешений показывается один раз; Review setup открывает настройки. Повторная крупная подсказка не появляется.
- Кнопки/иконки получили тёмно-серую поверхность, тонкую серую обводку и spring press; dock без верхнего блика, с чётким контуром; переходы экранов учитывают reduced motion.
- Заметки: камера/галерея, короткий текст и миниатюра; Room v10 добавляет imageUri. Фото-URI переживает закрытие/повторное открытие БД и round-trip ссылки в JSON; сами байты фото в backup пока не включены.
- Проверки API 35: Today after-school, widget size, note photo editor, note Room persistence, home editor/navigation and dock drag passed; backup JVM passed; Kotlin compile и APK install/launch прошли без fatal exception.
- Текущая сборка: debug APK 8.16 arm64/x86_64 в `outputs/`; последняя установка на API 35 AVD. Android 16/OEM и реальная камера не проверены.
- Далее: LessCards visual/interaction redesign, официальный OpenRouter model/vision validation and scan wiring; после этого release, then Wear. Свободно около 2.1 GB root и 37 GB `/mnt/data`.
