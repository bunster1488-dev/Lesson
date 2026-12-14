# Lesson 7.0 — матрица функций и приёмки

Источник требований — мастер-спецификация из 82 частей, с дополнениями по ресурсам и агентам. Проверяемая версия — текущая локальная копия существующего Android-проекта `app.lesson`. Более ранняя [матрица](REQUIREMENTS_MATRIX.md) остаётся журналом предыдущих требований.

**Статусы.** «Реализовано и проверено» подтверждается выполненной проверкой. «Реализовано, проверено частично» отражает рабочий путь с неполным покрытием приёмки. «Частично» означает, что перечислены готовые и незавершённые компоненты. «Отсутствует» относится к функции без реализации, «заблокировано» — к конкретной внешней зависимости или обязательному этапу.

## Части 1–36 · Android

| № | Часть | Статус | Подтверждение и остаток |
|---:|---|---|---|
| 1 | Главная задача | Частично | Существующий Android развивается, собирается и запускается. Полный продукт и интеграция с браслетом впереди. |
| 2 | Существующий проект | Реализовано и проверено | Восстановлен проект `app.lesson`, старый Room v1 переходит на v2 с сохранением записей. При обнаружении у репозитория не было коммитов. |
| 3 | Восстановление контекста | Реализовано и проверено | Сопоставлены исходники, журналы и тесты, открыта память проекта. Подключение Graphify вернуло ошибку авторизации, анализ выполнен локально. |
| 4 | Экономия лимитов | Реализовано и проверено | Переиспользованы SDK, Gradle cache и отчёты. Тяжёлые процессы запускались последовательно, высокая температура привела к паузе и снижению параллелизма. |
| 5 | Порядок разработки | Частично | Идут Android B/D, дизайн C частично. Wear E–H ожидает Android-приёмки. |
| 6 | Мультиагентная система | Частично | В [реестре](AGENT_LEDGER.md) записаны реальные проходы, включая отдельную проверку целостности. Полный набор ролей и финальных проходов ещё открыт. |
| 7 | Постоянная память | Реализовано и проверено | Восемь файлов в `.ai-memory/`, `NEXT_SESSION.md`, `LIVE_STATUS.md`. |
| 8 | Идентичность | Частично | Android Lesson и бренд сохранены. LessCards и Lesson Wear отсутствуют в продукте. |
| 9 | Android-архитектура | Частично | Kotlin, Compose Material 3, Room, DataStore, Flow, SDK 36 и Gradle действуют. Не завершены переход на Material 3 Expressive и полный аудит перезапуска. |
| 10 | Визуальная философия | Частично | Активный урок получил строгий чёрный экран с таймером до секунды, предметом, порядковым номером, прогрессом, следующим уроком и переменой; вход анимирован. Остались полная визуальная приёмка заполненных экранов и темы. |
| 11 | Цветовая система | Частично | AMOLED сохраняет чисто чёрный фон; поверхности карточек и редакторов используют графит (#19191C–#303036). Android 12+ получает обои-зависимый цвет системы для пункта «Цвет системы», а ручные акценты остаются доступны; основные действия и выбранный dock используют акцент умеренно. Полная матрица контрастности, светлые состояния и скриншотная приёмка открыты. |
| 12 | Типографика | Частично | Все роли Material глобально переведены на локальные Unbounded Variable (заголовки) и Google Sans Flex Variable (текст/подписи); старые Manrope/Inter ресурсы удалены. Для Google Sans Flex настроены оси веса, ширины и оптического размера; таймер масштабируется по ширине и системному размеру текста. OFL сохранены. Нужны скриншотная RU/RO/EN приёмка, светлая тема и аудит экранов с длинными строками. |
| 13 | Видеореференс | Частично | Есть сохранённые кадры и выводы в `docs/reference/`. Исходный ролик в доступном проекте и приложенных файлах не найден, повторный просмотр зависит от исходника. Новая запись Lesson показывает текущий dock. |
| 14 | Нижняя навигация | Частично | Отдельная круглая кнопка слева и пилюля из трёх вкладок справа проверены; у меню/пилюли теперь постоянная чёткая обводка, блик сверху убран, края не обрезаются системной навигацией. Текущие назначения Today/Planner/Progress отличаются от запрошенных Home/Дневник/Домашка. |
| 15 | Живая физика dock и иконки | Частично | Drag, пружина, скорость, деформация и reduced motion реализованы в `LessonDock.kt` и `Effects.kt`; новая проверка выровняла выбранную капсулу (6 dp отступ, отчётливый контур). `Motion.kt` содержит разные векторные анимации текущих вкладок, меню трансформирует линии. UI drag-тест API 35 проходит; производительность и сценарии целевых вкладок требуют полной проверки. |
| 16 | Стекло и размытие | Частично | Эластичная маска и локальный блик работают поверх непрозрачной поверхности. Есть размытие контента при открытии меню. Реальный backdrop blur под dock, рефракция/AGSL и замеры GPU отсутствуют. |
| 17 | Система анимаций | Частично | Материальные основные, контурные, текстовые и иконные кнопки используют упругий отклик; после отпускания появляется короткое цветное свечение через elevation. `Reduce motion` отключает пружину/свечение. Переходы Today/Planner/Progress/Settings соблюдают настройку. Drag-перетаскивание отдельных кнопок не включено; карточкам и редакторам ещё нужны отдельные переходы и полная визуальная проверка. |
| 18 | Меню трёх полосок | Частично | Библиотека, калькулятор, AI, настройки и добавление доступны. LessCards, решатель, отдельный вход в календарь и Wear отсутствуют. |
| 19 | Главная страница | Частично | Существующие модули можно переставлять и менять по размеру. Убран блок «План Lesson на остаток дня». Добавлен один пользовательский виджет, который создаётся запросом к локальной модели или, после согласия, к выбранному сохранённому API-провайдеру; редактор подсказывает, когда нужно подключить AI. Содержимое хранится в DataStore. Добавление разовых занятий доступно в выбранном дне; предмет помечается «Уже в рюкзаке», если он уже был раньше в текущей неделе или в предыдущем уроке этого дня. Свободная сетка и произвольные размеры пока не реализованы. |
| 20 | Расписание | Частично | Ручные и OCR-предложения для замен/отмен привязаны к дате и классу. Замена предмета, кабинет, диапазон отмены и «домой после урока N» применяются к расписанию, текущему/следующему уроку, числу оставшихся уроков, фоновым сигналам и Live Update. Переменный прогресс обновляется минутным AlarmManager сигналом; постоянного фонового polling нет. Виджет главного экрана теперь строит состояние через ScheduleChangeResolver с классом пользователя: видит замену предмета/кабинета, пропускает отменённые занятия и учитывает «домой после N». Изменения урока/предмета, класса и расписания ставят обновление виджета; фоновый ключ состояния также включает эффективный список уроков. Публичное ongoing-уведомление с таймером и ProgressStyle проверено на API 36 как promotable; на Android 16 с устаревшим rich-ongoing флагом включается совместимый вариант продвижения. Показ на lock screen зависит также от системного переключателя Live Updates и настроек приватности экрана блокировки; Redmi/OEM ещё не проверен. |
| 21 | Дневник | Частично | Сканер поддерживает локальный OCR, Google Vision и выбранный именованный Vision-профиль; повторный ввод ключа не требуется. Анализ OCR передаёт нейросети сохранённое расписание и просит разобрать несколько дат/дней, номера строк и домашние задания. Если предмет строки не читается, Lesson подставляет его по дню и номеру урока. На подтверждении есть отдельные галочки для расписания, домашних заданий и оценок. Рукописный OCR и многодневную страницу нужно проверить на реальных фото пользователя. |
| 22 | Домашние задания | Частично | CRUD, сроки, предмет, завершение, просрочка, поиск и фильтры. Добавлены тип задания «контрольная» и важность обычная/важная/срочная, сохранение в Room и экспорт/импорт резервной копии; проверен UI→Room путь на Android 16. Для незавершённой будущей контрольной добавлена кнопка «Подготовиться с AI»: открывается отдельная сохраняемая сессия с предметом, темой и сроком, плюс подсказки для плана повторения и самопроверки. Проверено на Android 16. Подзадачи, вложения, ежедневные уведомления теперь включают контрольные на ближайшую неделю; точечный Room-тест проверяет срок, статус и исключение обычной домашней работы; APK 8.5 собран (SHA `2ee53b139001113aa8c42574cbe3caff3a18a16d3c0bb1caa84d67e30506a8a6`). Персональные напоминания и сортировка по важности остаются открыты. |
| 23 | Календарь | Частично | Неделя, выбор даты в месяце и дневное расписание работают. Контрольная теперь хранится как тип задания с датой и предметом, есть явный переход в AI-сессию подготовки для будущей контрольной. Отдельная календарная лента экзаменов, каникулы, напоминания и другие события не объединены. |
| 24 | Заметки и материалы | Частично | Локальные заметки, поиск, длинные черновики, импорт PDF/TXT и чтение текстовых файлов. Для заметки можно снять или выбрать фото, добавить короткую запись, увидеть миниатюру в библиотеке; nullable URI мигрирует Room 9→10, а close/reopen UI-тест подтвердил сохранность. Встраивание фото в переносимый JSON backup ещё не сделано. На Android 16 ранее проверены SAF-импорт TXT, индексация и поиск. | Импорт учебника: список предметов растягивается на ширину окна выбора; UI-тест на API 35 пролистал 24 предмета и выбрал 24-й (1/1).
| 25 | PDF | Частично | Нативное чтение страниц и многостраничный экспорт текстовых заметок проверены на кириллице и румынских символах. Android 16 UI-проверка подтвердила извлечение текстового слоя на двух страницах, поиск на странице 2 и открытие результата с правильной страницы. Android SAF и Share реализованы. Сканированные страницы теперь могут быть обработаны локальным PP-OCRv6 сканером дневника; OCR из PDF-проигрывателя и постраничная навигация OCR не подключены; живой проход по нескольким провайдерам, рисунки и формульный вывод ещё не подтверждены. |
| 26 | **LessCards** | **Частично** | Колоды и карточки имеют графитовые карточки, прогресс повторов, четыре оценки и FSRS-6 с опубликованными параметрами и целевым удержанием 90%. Room сохраняет стабильность, сложность, дату повтора и lapses; миграция 10→11 и резервные копии учитывают эти поля. 95 JVM-тестов проходят; добавлен Android migration test, но он пока не запускался без подключённого эмулятора. Озвучивание, сканирование, статистика и перенос колод остаются открыты. |
| 27 | Обычный калькулятор | Реализовано, проверено частично | Операции, скобки, отрицательные числа, десятичные, проценты, редактирование, очистка, история и копирование. JVM проверяет арифметику, UI проверяет вход и историю, копирование реализовано через Compose Clipboard, отдельного инструментального теста копирования нет. |
| 28 | **LessCalc · математический решатель** | Локальная приёмка Android 16 x86_64 | Отдельный режим с камерой, обрезкой и ручной проверкой OCR/Vision. Офлайн AST, точная арифметика, ограниченная алгебра, шаги и интерактивные графики. Историческая приёмка 4 Android-тестов относится к APK с 311 JVM-тестами; текущая ветка прошла 319 JVM-тестов, но финальный Calculator UI rerun в этом аудите не состоялся из-за нестабильности AVD. Живой Vision и сверка пояснений остаются открыты до подключения модели. Проверяемые классы задач и границы OCR перечислены в [документации](docs/LESSCALC_SOLVER.md). |
| 29 | **AI Engine** | **Частично** | MediaPipe GenAI, OpenAI-compatible HTTPS BYOK, Keystore и consent сохранены. В OpenRouter/совместимый vision-запрос для визуального ответа добавляются до двух страниц PDF, найденных локальным поиском по учебнику; отправка изображений отдельно раскрыта в согласии. Если модель не поддерживает изображения (400/404), запрос автоматически повторяется текстом RAG. Сетевые ошибки и 408/409/425/429/5xx повторяются с экспоненциальной паузой до ответа или Stop; Stop прерывает ожидание/соединение, Continue повторяет сохранённый запрос, состояние учебной сессии восстанавливается из Room. Постоянные ошибки ключа/модели останавливаются с сообщением API. Проверены 95 JVM-тестов, включая backoff/status-классификацию. Сохранённый профиль вновь показывает endpoint и ID модели, а секрет остаётся скрытым; статус сохранения явно подтверждается, настройки доступны во время загрузки локальной модели. Тест шифрования/публичных данных расширен; Android UI-тесты и реальный запрос к выбранному провайдеру ещё не выполнены на устройстве. Качество ответов и лимиты остаются непроверенными; автоматического multi-cloud fallback нет. |
| 30 | **Учебная контрольная** | **Отсутствует** | Нет Android-сессии, заданий, таймера, сохранения ответов, проверки и отчёта об ошибках. |
| 31 | Уведомления | Частично | WorkManager, permission prompt, ongoing Live Update с chronometer/progress и настройки Android присутствуют. Публичный активный урок может отображаться на lock screen при включённых уведомлениях, Live Updates и разрешённом показе на экране блокировки. API 36 проверил продвижение notification 1/1; физический OEM, полный набор событий, контрольные и LessCards остаются открыты. |
| 32 | Android Live Updates | Частично | На Android 16 создаётся ongoing Live Update с countdown MM:SS, прогрессом, следующим предметом и переменой; экран блокировки получает приватную версию. Один будильник AlarmManager назначается на ближайший переход; boot/time receiver восстанавливает планировщик после перезагрузки/смены времени. Постоянный service и polling в фоне не используются. В настройках есть переход к «Точным будильникам»; без спецдоступа ОС может отложить inexact сигнал, а показ требует разрешения уведомлений. Тест API 36 подтвердил ongoing, chronometer и redaction; OEM-ограничения остаются. |
| 33 | Резервное копирование | Реализовано, проверено частично | Экспорт/импорт, версии, проверка структуры и ссылок, preview, замена транзакцией, снимок, откат и защита от дублей. Проверено на Room/JVM и старом формате. Покрытие SAF-провайдеров отдельно неполное. |
| 34 | Локализация Android | Частично | RU/RO/EN через `Words` и локализованные даты. Диакритика и румынский dock на 200% проверены. Есть английские строки в XML виджета, не все системные компоненты следуют языку в приложении. |
| 35 | Настройки Android | Частично | Тема, акцент, анимации, вибрация, язык, резервные копии и часть системных функций есть. Проверка фоновых разрешений теперь показывается один раз при первом запуске и ведёт в настройки приложения; подробные переходы также доступны из Settings. Размеры виджетов доступны из редактора главной страницы. Расширенные параметры расписания, оценок, AI, LessCards и Wear ещё не полны. |
| 36 | Готовность Android | Частично | Отладочная контрольная точка имеет сборки и тесты. LessCards, математика, контрольная, реальный AI, системная и дизайнерская приёмка остаются открыты. |

## Части 37–82 · Lesson Wear, сквозные проверки и выпуск

Для Wear статус «заблокировано» означает, что реализации нет либо она ждёт Android-компаньон/проверку конкретной CN-прошивки. Текущий Vela-прототип и его границы описаны в [wear/lesson-band9pro](wear/lesson-band9pro/README.md).

| № | Часть | Статус | Подтверждение и остаток |
|---:|---|---|---|
| 37 | Целевое устройство Lesson Wear | Частично | Цель подтверждена: Xiaomi Smart Band 9 Pro CN, 336 × 480 (проект Vela designWidth 168). Точный номер прошивки и реальный запуск ещё не проверены. Официальная таблица Xiaomi помечает `system.request` как неподдерживаемый на Band 9/9 Pro. |
| 38 | Сведения m0tral об AIoTJS | Частично | Поднят официальный AIoT-toolkit 2.0.5 и создан компилируемый Vela-проект. Передача данных между текущим Lesson и конкретной CN-прошивкой не проверена; интеграция телефона отсутствует. |
| 39 | Исторический опыт с нативным калькулятором | Частично | Пользователь описал установку через циферблат и потерю приложения после перезагрузки. Совместимость этого механизма с текущей CN и универсальная поддержка ELF не подтверждены. |
| 40 | Выбор RPK либо ELF | Частично | Выбран официальный Vela JS/RPK как первый прототип; нативный ELF отложен. Debug RPK `aiot-toolkit 2.0.5` создан, но не установлен на браслет. |
| 41 | Источники исследования Wear | Частично | Проверены официальные Xiaomi Vela docs: toolkit CLI, manifest, RPK signing, interconnect и API-таблица устройств. Официальные инструкции подтверждают локальную установку RPK через Mi Fitness Debug, но это не подтверждает доступность на конкретной глобальной/CN-прошивке. |
| 42 | Исследование RPK-галерей | Отсутствует | В мастере указаны кандидаты 环间图库 и имена пакетов. В проекте нет проверки доступности, происхождения, совместимости и транспорта этих файлов. |
| 43 | Минимальный аппаратный прототип | Частично | `wear/lesson-band9pro` собирает debug RPK 13 KB; архив структурно проверен (`unzip -t`). Экран и обработчик протокола есть. Установка и PING/PONG/кириллица/сон/переподключение на физическом устройстве не проверены. |
| 44 | Интерфейс WearTransport | Частично | На часах есть interconnect-запрос `lesson.schedule.request` и приём `lesson.schedule.snapshot` версии 1 с валидацией и локальным кэшем. Android-адаптер, ACK/повтор и проверка поддержки на Band 9 Pro ещё отсутствуют. |
| 45 | Протокол Lesson Wear | Частично | В прототипе определён JSON v1 для запроса и снимка расписания; фильтруются некорректные дни/время/предметы. Фрагментация, ACK, дедупликация и восстановление других сущностей не сделаны. |
| 46 | Дизайн Lesson Wear | Частично | Реализована русская минималистичная AMOLED-композиция 168 dp: часы, дата, урок, остаток, прогресс, следующий урок, различимые графитовые поверхности и отсутствие данных. Нужна визуальная/кириллическая приёмка на целевом экране. |
| 47 | Главный экран часов | Частично | Vela-экран показывает локальное время/дату и состояния урока либо пустого расписания. Кабинет, счётчики заданий/оценок, жесты и переход на полный список расписания пока отсутствуют. |
| 48 | Таймер и прогресс на часах | Частично | Состояние вычисляется раз в секунду от расписания: урок, минут до конца, прогресс и следующий урок. Нет точности секунд в остатке; runtime/сон и переходы не проверены на устройстве. |
| 49 | Состояния главного экрана часов | Частично | Есть вычисление активного урока, ближайшего следующего и пустого дня. Перемена, выходной, до первого урока и явное расписание после последнего требуют отдельной UI-приёмки/оформления. |
| 50 | Расписание на часах | Частично | Полученный через протокол снимок сохраняется в `system.storage` и доступен офлайн. Android-передача, отмены, замены, список уроков и эмулятор/браслет не проверены. |
| 51 | Верхняя шторка Wear | Заблокировано | Нет шторки, навигации и проверки свайпа с порогами на устройстве. |
| 52 | Экран подключения Wear | Заблокировано | Нет экрана связи, отметки последней синхронизации и повторной синхронизации. Запрет кнопки отключения Bluetooth зафиксирован в мастере. |
| 53 | Управление мобильными данными | Заблокировано | Нет операции через KernelSU. Нужны подтверждённый транспорт, доверенное устройство, явное разрешение, одна фиксированная операция и проверка результата. |
| 54 | Настройки часов | Заблокировано | Нет локальных настроек Wear и проверок их влияния на цвет, движение, вибрацию, текст, ввод, AI и синхронизацию. |
| 55 | Раздел подготовки на часах | Заблокировано | Wear-навигация к ИИ, математике, запросам, формулам, заметкам и контрольной отсутствует. |
| 56 | Учебная контрольная на часах | Заблокировано | Нет тренировочной сессии, проверки ответов, таймера, сохранения после выключения экрана или подтверждения выхода. |
| 57 | Математическая клавиатура часов | Заблокировано | Не реализованы слои символов, произвольные степени, курсор и передача сложных выражений движку Android. |
| 58 | Текстовый ввод на часах | Заблокировано | Нет русских компактной клавиатуры и QWERTY. Предиктивный словарь и рукописное распознавание отсутствуют. Доступность микрофона и API на CN неизвестна. |
| 59 | Быстрые запросы на часах | Заблокировано | Нет просмотра и отправки настраиваемых пользователем шаблонов. |
| 60 | Редактор быстрых запросов Android | Заблокировано | Отложен до этапа Wear. В Android нет хранилища, CRUD, изменения порядка и синхронизации таких запросов. |
| 61 | Формулы и заметки на часах | Заблокировано | Нет выбора материалов для отправки, локального каталога Wear, поиска, отображения формул и проверки ограничений памяти. |
| 62 | AI-клиент на часах | Заблокировано | Android имеет локальный провайдер MediaPipe. Wear-запросы, поток ответов, выбор модели, отмена и история отсутствуют. Реальный инференс Android требует совместимой модели. |
| 63 | Lesson Wear Manager | Заблокировано | Android-меню ещё не содержит раздела Wear. Парное устройство, версии, синхронизация, разрешения, диагностика и установка остаются открытыми. |
| 64 | Установка RPK | Частично | Xiaomi описывает установку локального RPK через Mi Fitness → About → Debug → Third-Party Apps. Создан только debug-пакет на toolkit-сертификате; для interconnect требуется одинаковая подпись с Android, а установка на текущем Band 9 Pro CN ещё не проверена. |
| 65 | Установка ELF | Заблокировано | Есть историческое наблюдение пользователя о конкретном калькуляторе. Для текущей CN загрузчик, пакет Lesson ELF и поведение после перезагрузки не проверены. Нативный путь не выбран. |
| 66 | Интерактивный симулятор Wear | Заблокировано | В проекте симулятор не найден. После Android-приёмки остаются интерактивные жесты, переходы, ввод, сон и явно обозначенная симуляция связи. |
| 67 | Безопасность | Частично | Android использует SAF, проверку JSON, транзакционное восстановление и последовательные AutoMigration Room до v10; фото заметок находятся в app-private storage либо имеют сохранённый SAF grant. Переносимость фото в JSON backup ещё не закрыта. Хранилище облачных ключей и Wear-аутентификация, защита повторов и root-команды отсутствуют. |
| 68 | Производительность Android | Частично | Сокращены переходы между вкладками и обработка blur-слоёв нижней панели: область размытия теперь рендерится в четверть линейного разрешения; удалён лишний расчёт расписания на завтра, связанный с убранной карточкой; загрузка AI-истории вынесена с главного потока. Debug APK установлен и проверен визуально на API 35 эмуляторе; первый холодный запуск пропустил 151 кадр, поэтому это не считается подтверждением плавности. Физическое устройство/профайлер пока недоступны, и FPS слабого эмулятора не используется как оценка телефона. |
| 69 | Производительность Wear | Заблокировано | Пока нет Wear-приложения и аппаратного профиля. Не измерены шрифты, память, частота обновления, BLE-трафик и расход энергии. |
| 70 | Тестирование Android | Частично | API 35 UI-проверки Today подтверждают ранжирование ближайшей домашней работы/контрольной, прогноз первого урока завтра и переход к подготовке контрольной; прошли оба after-school сценария. LessCards: вход через меню, состояние пустой колоды, прогресс, раскрытие карточки и сохранение Good-повтора прошли. Compose-тесты заранее выдают разрешение уведомлений, чтобы системный диалог не перекрывал Activity. Выбор размера виджета, редактор главной, dock drag и Room close/reopen фото-URI проверялись ранее. Полный UI набор не запускался. |
| 71 | Тестирование дизайна | Частично | Есть DESIGN_AUDIT.md, кадры видеореференса, скриншот пустого Today и UI-проверки dock и крупных шрифтов. Эмуляторный кадр подтвердил серые границы кнопок и плавающий dock; остаётся полный актуальный набор экранов, тем, размеров и состояний. |
| 72 | Тестирование анимаций | Частично | DocumentAndDockTest проверяет drag без двойного выбора и reduced motion. Нужны матрица скоростей, отмена и прерывание жестов, меню и проверка на слабом физическом устройстве. |
| 73 | Тестирование Lesson Wear | Частично | Проверено 2 Node-тестами расчёта расписания; Vela toolkit собрал RPK, проверка целостности архива прошла. Проверка симулятора/физического Band 9 Pro CN, связи, сна и офлайн остаётся. |
| 74 | Сборка Android | Реализовано и проверено частично | APK 8.11 debug arm64/x86_64 собраны; arm64 установлен и запущен на API 36. JVM и целевые API 36 UI-тесты расписания/жеста прошли. APK 8.11 опубликованы как [GitHub prerelease](https://github.com/bunster1488-dev/Lesson/releases/tag/v8.11). Debug-подпись, не production. |
| 75 | Сборка Lesson Wear | Заблокировано | Реальных RPK/ELF Lesson и проверенных инструкций установки, удаления и обновления нет. Зависят от Android-приёмки и выбранной технологии. |
| 76 | Контрольные точки | Частично | TASKS.md, LIVE_STATUS.md, DECISIONS.md, NEXT_SESSION.md, .ai-memory/HANDOFF.md и артефакты проверок существуют. Состояние и передача работы требуют обновления после очередной контрольной точки. |
| 77 | Готовность Android | Частично | APK 8.16 arm64/x86_64 и неизменённый Wear prototype RPK опубликованы в [GitHub prerelease](https://github.com/bunster1488-dev/Lesson/releases/tag/v8.16); asset list и SHA256 проверены через Release API. API 35 прошли 3 адресных UI-теста: переходы с crash-регрессией, открытие LessCards и drag dock. Android 16/API 36, OEM, заполненные экраны и физический Wear требуют проверки. |
| 78 | Готовность Lesson Wear | Заблокировано | Android-приёмка открыта. Совместимость CN, реальная установка, запуск, таймер, двусторонняя связь, синхронизация и AI на браслете не подтверждены. |
| 79 | Отчётность | Реализовано и проверено | FEATURE_MATRIX.md, LIVE_STATUS.md и DESIGN_AUDIT.md обновлены по текущему проходу; API 35 адресная навигация и dock — 3 теста, 0 ошибок. В 8.26 закрыты дефекты расчёта/актуализации виджета и обрезания цветового селектора настроек; JVM-набор 95/95, APK и Android-test APK собираются. APK 8.26 arm64/x86_64 опубликованы и проверены в [GitHub prerelease](https://github.com/bunster1488-dev/Lesson/releases/tag/v8.26); исходный код `9d61499` отправлен в `main`. Физическая и свежая emulator-приёмка остаются ограничением. |
| 80 | Автономность | Реализовано и проверено | AGENT_LEDGER.md, история и артефакты фиксируют выполненные в среде изменения и проверки. Версия прошивки, физическая проверка, модель и ключ владельца остаются внешними зависимостями. |
| 81 | Неприкосновенные требования | Частично | Продолжен существующий бесплатный Android-проект, без обязательного аккаунта, рекламы и сервера. Сохранены отдельное круглое меню и три вкладки. Полнота LessCards, математики, AI, учебной сессии и дизайн-приёмки открыта. Wear отложен до Android. |
| 82 | Последовательность действий | Частично | Замены применяются к урокам; виджеты можно переставлять и менять по размеру. Добавлены именованные AI-профили с зашифрованными ключами, выбор профиля для OCR и генерация пользовательского Home-виджета через local AI либо разрешённый API. Карточка «План на остаток дня» удалена; разовые дополнительные занятия можно добавить из общего «+». API 35 spot-check главного экрана и редактора виджетов выполнен; полный обход всех экранов ещё нужен. Визуальное backdrop blur для каждой прокручиваемой карточки не включено из-за риска вернуть просадки; карточки получили матовые графитовые поверхности, а верхний контур стал выразительнее. |

## Характер доказательств

- [Архитектура](docs/ARCHITECTURE.md), [AI](docs/AI.md), [дизайн](DESIGN_AUDIT.md), [анимации](docs/MOTION.md), [эффекты](docs/EFFECTS.md), [производительность](docs/PERFORMANCE.md).
- Android 16: базовый набор из 64 JVM/Room тестов плюс 3 теста reducer тройного свайпа; Room close/reopen и UI проверки компактного/широкого экрана, RAG-сборка и адресный UI — `artifacts/verification/lesson8-rag-target-api36.log`; полный UI предыдущего блока — `artifacts/verification/lesson8-library-time-api36.log`. Последний полный UI повтор завершился с падением instrumentation процесса: `artifacts/verification/lesson8-rag-full-api36.log`.
- Инструментальный отчёт API 36 — `app/build/outputs/androidTest-results/connected/debug/TEST-lessonApi36(AVD) - 16-_app-.xml`.
- Android 15 и предыдущий этап — `artifacts/verification/lesson7-final-ui.log`. Инструментальная проверка доказывает конкретные сценарии, указанные в соответствующих строках.
- Причина отсутствия официального подписанного выпуска — нужен ключ владельца. Отладочная и неподписанная release-сборки являются отдельными артефактами контрольной точки.

## Дополнения Lesson 8.0

См. [карту продукта](PROJECT_SPEC.md). OCR, дневник/контрольные как учебные события, FSRS, расширенные настройки и Wear остаются открыты. Локальные indexed textbook pages включены в AI RAG только после opt-in; требуется end-to-end тест с реальной моделью.

## Дополнение: контекстный помощник во время урока

- Индексы разделов записаны в локальной карте требований; общий порядок реализации — [PROJECT_SPEC.md](PROJECT_SPEC.md).
- Локальная RAG-передача страниц реализована и покрыта unit/Room тестами; цитирование в реальном ответе ждёт совместимую локальную модель.
- Скрытый запуск AI с целью незаметно получать ответы во время контрольной не реализуется. Безопасное направление — прозрачная учебная сессия/помощник для занятий и подготовка к контрольной до её начала.
- Активное состояние урока (ACTIVE/UPCOMING/FINISHED), большие часы, прогресс, предмет, следующий урок и предметный RAG реализованы. Три отдельных свайпа вниз по карточке активного урока открывают явный экран быстрого доступа; жест можно выключить в настройках, а случайную прокрутку фильтруют порог направления, расстояния, времени и сброс последовательности. Видимая кнопка начинает или продолжает сессию. Компактный помощник переиспользует AiViewModel/RAG. Room v7 хранит историю (до 12 ходов), черновик, ожидающий вопрос и частичный ответ; данные проверены закрытием и повторным открытием БД. В фоне маршрут возвращается на обычную главную, сохранённая сессия остаётся доступна явным продолжением.

## Проверка контекстного режима и облачных провайдеров · 29.11.2026

- Для безопасного учебного сценария добавлены явные тип «контрольная» и уровни важности заданий; данные переживают Room migration 5→6 и round-trip резервной копии.
- Тройной свайп реализован как дополнительная открытая навигация: после жеста показывается явно подписанный экран с кнопкой. Маскировка или подмена системного экрана блокировки не используется.
- Gemini Developer API не подключён: текущие официальные условия ограничивают доступ совершеннолетними и запрещают API-клиенты, предназначенные или вероятно доступные лицам младше 18 лет; бесплатный уровень также может использовать содержимое запросов для улучшения сервисов. См. [условия Gemini API](https://ai.google.dev/gemini-api/terms) и [цены/обработку данных](https://ai.google.dev/gemini-api/docs/pricing). Нужен альтернативный провайдер с подходящими условиями для школьной аудитории, ясной политикой данных и безопасным хранением пользовательского ключа.
- Проверка: `:app:testDebugUnitTest :app:assembleDebug` успешно; `EditorAndHomeworkTest#assignmentEditorSavesRealHomeworkWithSelectedSubjectAndDate` успешно на Android 16; полный класс ранее имел 1 неудачу из-за тестового клика Save вне видимой области, исправлено явной прокруткой и повторно пройдено адресно.

- APK 8.3: explicit quick-access screen, compact AI/RAG helper and Room v7 session restoration; API 36 Room reopen/resume test and compact/wide three-swipe UI tests passed. `:app:assembleDebug` succeeded; SHA-256 `d052540ad3843384257f7245b3bda1aeb0b3210cc37dea2c05903e6548e16f86`. See `docs/releases/8.3.md`.

- APK 8.4 adds a visible, due-date-aware “Prepare with AI” entry for upcoming, incomplete exam tasks. Its Android 16 UI test verifies that only eligible exams expose the action and that selection preserves the task; the session opens with subject/topic/deadline and prep prompts. SHA-256 `8f08acb1881942a00b5f210917d8511e8388cdf41b32cc317ec2319fae1ff93e`.

- APK 8.5: existing daily homework reminder now separately includes upcoming incomplete exams due within the next 7 days, even when no homework is due tomorrow. Targeted Room query test passed.

- APK 8.6 (SHA `58e007a348a1b559d4a029a735a799dcdcbd89ef89d910726aef06c0e5992314`): two persisted Home module switches (timetable and assignments). They affect Today only; Planner continues to show both sections. UI tests covered hiding/restoring sections and preference controls; Robolectric test confirmed DataStore round-trip.


## UI audit checkpoint · 8.19

- **Implemented and verified:** Planner empty-state action remains inside its card at 130% system font; Progress empty-state onboarding routes to subject creation and hides irrelevant grade filters; charcoal surfaces, Unbounded/Google Sans Flex typography, AMOLED black and no-glass visual direction retained.
- **Partially verified:** API 35 screenshots cover Today, Planner, Progress, menu, Settings, LessCards, AI, Calculator, Library, diary scan, substitutions, subject editor and widget editor. Wider Progress layout is inspected.
- **Not yet verified:** populated timetable/grades/RAG states, API 36 visual pass, Redmi/OEM hardware, live remote AI inference and populated OCR outcomes. Planner, menu and Settings were checked at 200% font scale; scrolling keeps actions and controls reachable.
- **Regression check:** `ProgressEmptyStateTest` 1/1 passed; `:app:assembleDebug` and `:app:assembleDebugAndroidTest` succeeded on JDK 17.

- **Contextual exam gesture:** attached to the full active-lesson screen; three down-swipes from separate screen regions open quick access, where `Сейчас контрольная` is visible. The ordinary AI chat remains an independent route. `TripleDownSwipeCounterTest` passed 3/3; a fresh API 35 rerun on 1 Dec passed 2 focused cases; the wide-screen case is recorded separately (3 UI tests total, 0 failures).

## Dock interaction update · 8.20

- **Implemented:** short wallpaper-accent rim pulse on tab release, fades in 260 ms; disabled by Reduce motion. Existing 6 dp inset and continuous capsule outline retained.
- **Verified:** Kotlin compile and all 85 JVM tests pass. API 35 UI tests passed 3/3 (triple swipe, wide screen, dock drag); fresh empty-state screenshots captured. Physical OEM/API 36 visual acceptance remains open.


## Planner exam-break continuation · 8.21

- **Implemented:** previous completed lesson and its due-today EXAM task are resolved in Planner when viewing today's date; the visible break helper resumes the same exam context before the next lesson.
- **Verified:** API 35 Compose UI regression confirms visibility and callback identity; 4 focused UI tests and 85 JVM tests pass.
- **Still open:** real persisted exam data on physical Redmi/OEM and active-lesson runtime screenshot.

## Visual and functional audit · 8.23

- **Schedule changes:** “Go home after lesson N” now keeps lesson N and removes later lessons. A replacement maps to the selected occurrence only, so another occurrence of the same subject keeps its original name. The last-lesson shortcut and OCR fallback use the selected date's effective lesson count. JVM regressions cover cutoff, repeated subjects and parser count.
- **Exam preparation:** the home exam widget and tap action now select the same earliest upcoming, incomplete exam; overdue exams no longer open from that tile.
- **Textbooks and AI:** TXT files open in Lesson's reader. Existing PDF page rendering, local text indexing, RAG citations, up to two relevant page images, and explicit cloud consent are retained. OpenRouter-compatible HTTP/network/empty-response errors keep retrying with capped backoff; Stop cancels the in-flight request or wait, and Continue reuses the saved prompt/context. Live remote inference and image quality remain unverified without a configured provider.
- **Lock-screen Live Update:** the notification is public, ongoing and includes countdown/progress. API 36 device notification service reported package `app.lesson`, channel `lesson-live-class`, `ONGOING_EVENT`, and notification `vis=PUBLIC`. The native countdown is no longer repeated in body text; the body carries next-lesson/break detail. Android keeps channel visibility at `VISIBILITY_NO_OVERRIDE` and inherits the user's system privacy choice. The AVD has no configured keyguard, so it could not verify the rendered lock-screen surface; physical Redmi/OEM and OS privacy settings remain external acceptance checks.
- **Visual pass:** API 36 review covered Today with lessons/homework, Planner with an exam-break card, Progress with a grade, Library, LessCards empty state, AI Engine, Settings, and Progress at 1920×1080. AMOLED/graphite surfaces, Unbounded headings and Google Sans Flex reading text are consistent. No liquid-glass treatment or font substitutions were introduced. Progress remained centered at the wide viewport size.
- **Open visual/acceptance items:** physical Redmi lock-screen behavior, a new large-font screenshot pass across every screen, imported populated book/vision inference, and populated LessCards study flow remain unverified. See [design audit](DESIGN_AUDIT.md).

## 8.24 audit follow-up

- Home tomorrow summary: fully implemented for Russian, Romanian and English count wording.
- Android 16 visual/runtime spot check: Calculator, Diary Scan, Substitutions, Home Widget settings and AI Engine/provider setup opened and inspected. API key fields remain reachable while model options are present.
- Lock-screen Live Update rendering: notification is ongoing and requests public visibility; final appearance remains device/OEM and user-setting dependent, and could not be observed on the current AVD keyguard.

## 8.24 implementation follow-up

- Active lesson: the triple-down detector is attached at the app content root while an active lesson exists; the ordinary lesson screen stays minimal. Automated API 36 coverage was interrupted when the managed emulator disconnected; the remaining swipe scenarios need a fresh device run.
- Illness: “Я болею” is stored by date, suppresses the lesson focus, Live Update and lesson quieting, and shows “Я выздоровел” on Today. The launcher widget reflects the away day too.
- Launcher home screen: Settings can request one-tap placement of the Lesson widget through the Android launcher. The widget uses a native countdown during class/break and refreshes at timetable state transitions, avoiding per-second app wakeups. Placement still requires launcher confirmation.
- Android 16 Live Update: corrected the system promotion-settings action and removed colorization, which Android explicitly rejects for promoted Live Updates. Notification shade/lock-screen eligibility still depends on notification permission, the user's promoted-notification setting and OEM policy.
- Live Update progress bar: uses elapsed lesson/break time at second precision, a moving tracker icon (no fixed end-point marker), and a low-wakeup five-minute background refresh while a lesson or break is active; the native countdown continues each second.
- AI attachments: chat accepts image, PDF and common text/document files; image requests are sent only to an enabled remote provider with consent. OpenRouter model capability lookup uses its official API `input_modalities`; an actual user key/provider response was not available for end-to-end verification.
- The phone emulator dropped offline during the 50-test API 36 run after 40 cases. Six assertions were recorded, including stale screen copy and one duplicated selector; two tests did not finish. Source expectations were updated and the build/test APKs reassembled, but API 36 instrumentation needs a fresh run.
- **Published preview:** GitHub prerelease [v8.24](https://github.com/bunster1488-dev/Lesson/releases/tag/v8.24) contains arm64/x86_64 debug APKs and the existing Wear RPK prototype. This is not a stable app release; Android UI/OEM acceptance and other incomplete matrix items remain.

## 8.27 implementation follow-up

- **Home widget editor:** the Today header opens the on-screen canvas directly. Widgets render as editable cards; long-press drag reorders with spring placement, haptic feedback and edge auto-scroll; S/M/L changes the preview height/content density; add/remove controls edit the actual home layout. Compose UI coverage was added for direct entry and drag reorder. Runtime drag/resize behavior still needs a connected Android device.
- **Lesson state and sick day:** the illness action is kept in Settings/hamburger only; active lesson focus stays limited to lesson information. The global active-lesson gesture handler remains attached above the app scaffold and covers the full content window. A full-screen touch UI test compiles, but device execution is pending.
- **Bottom controls:** dock surface uses translucent graphite with a soft fade behind it, and selected-label foreground is derived from the actual pill fill to avoid black-on-black contrast. Static contrast/source review is complete; visual OEM validation remains pending.
- **Live Updates:** the Android notification continues to provide the system's promoted lock/status surfaces when the OS and user settings allow it; the native launcher AppWidget is separately offered for the home screen. Upcoming all-day lessons are no longer posted as an ambient notification (only within 15 minutes); active breaks and classes continue to update. Activity refresh no longer triggers each second. User notification/promotion settings and OEM rendering remain device-dependent.
- **Wear companion:** Android and Vela now share the same dated `lesson.schedule` payload and `lesson.request` message type; the watch stores its latest schedule and shows live class/break countdown offline. Android exposes explicit first sync, permission feedback and automatic resync after timetable changes once linked. Vela schedule tests pass 4/4 and AIoT builds RPK. Physical band runtime, package signing match and Mi Fitness pairing are not verified; the current RPK is a development build.
- **Build evidence:** `:app:testDebugUnitTest`, `:app:compileDebugAndroidTestKotlin`, `:app:assembleDebug`, and `:app:assembleDebugAndroidTest` pass. No Android device/emulator is attached, so instrumentation tests and screenshot review were not run. This build is a preview, not a stable release.

## 8.28 watch-link correction

- The previous RPK used the AIoT toolkit certificate, while the distributed Android debug APK uses the local Android debug certificate. Xiaomi requires matching RPK/APK signing identities; this explains why Bluetooth in Notify could be connected while Lesson interconnect reported no phone. The preview RPK is now rebuilt from the matching local Android debug keystore. The signing files stay local and are excluded from Git.
- The band clock now reschedules an aligned one-second timeout while visible, restarts after the screen wakes, and applies a gentle opacity tick to the changing time. The phone timestamp offset and 14-day dated schedule are saved together locally and used offline. Sync retries while visible until the first schedule arrives; offline status no longer discards or masks cached schedule data.
- Android now attempts interconnect automatically when Lesson opens; the first connected pairing can request device permission once, while Settings remains the retry path. The full-window swipe recognizer is attached directly to the active lesson view and accepts very fast downward swipes with a more forgiving vertical angle. UI/runtime acceptance still needs the user's band and phone; neither is attached here.

## 8.29 watch sync usability follow-up

- **Clock:** the watch polls its local/phone-corrected clock every 100 ms but updates the visible time only when the second changes. A request/response midpoint estimate removes most one-way transport lag; the subtle opacity tick stays synchronized with the digit change.
- **Connection help:** the watch layout is top-anchored and more compact to avoid clipping. A visible “Проверить связь” action runs Vela `interconnect.diagnosis`, explains missing companion/timeout states, and requests a fresh schedule/time when reachable. Phone settings now give four concrete Notify for Xiaomi steps and result-specific guidance.
- **Offline:** schedule and corrected clock offset remain cached on the watch and are reused when disconnected; this patch does not require a continuous phone connection.
- **Verification:** Vela tests 4/4 and RPK build passed; Android unit tests 95/95, Android test-source compilation, and debug APK assembly passed. APK and RPK signing certificate SHA-256 match. No physical band is attached, so the Notify pairing itself still needs device acceptance.

## 8.30 automatic watch sync retry

- **No Settings dependency:** automatic sync now starts when timetable data loads and whenever Lesson returns to the foreground. It retries discovery with capped backoff for about two minutes, then stops; the first permission request is automatic and a dismissed request can be offered again on a later foreground entry.
- **Verification:** Android unit tests pass 98/98, Android test-source compilation passes, and the 8.30 debug APK assembles. Runtime connection still depends on Notify for Xiaomi having the matching RPK installed and the first phone permission being granted; no physical band is attached to this workspace.

## 8.31 fixed-width clock and Notify pairing note

- **Clock layout:** hours, minutes, and seconds render in fixed-width cells inside a non-wrapping row, preventing digit-width changes from shifting or wrapping the time.
- **Pairing guidance:** Settings and the watch README now explain that Notify should own the Band 9 Pro Bluetooth connection; concurrent Mi Fitness connections can take it over. No code can bypass a Bluetooth connection held by another companion app.
- **Verification:** Vela tests pass 4/4 and RPK build passes; Android tests pass 98/98, instrumentation sources compile, and APK assembly passes. No physical band is available for final visual/pairing acceptance.

## 8.32 contrast and connection entry

- **Text contrast:** the main app Scaffold has an explicit foreground color on its transparent surface. This prevents unspecified inherited text colors from resolving to black over the dark schedule background.
- **Findability:** the watch connection section and retry button are moved to the top of Settings, with a clear note that Nearby permission alone does not pair the watch.
- **Troubleshooting:** connection result messages now distinguish Notify link absence, the separate interconnect permission, and a failed handshake; they explain that Mi Fitness can take over Band 9 Pro Bluetooth.
- **Verification:** Android unit tests pass 98/98, instrumentation source compilation passes, and APK 8.32 assembles. Earlier Redmi Note 10 Pro / Android 17 evidence showed Notify 24.1.0 connected and `Lesson (app.lesson)` listed, but Mi Fitness was absent; XMS returned zero nodes under that setup. Notify can sideload the RPK but is not the XMS sync host. RPK 0.2.4's timeout failed because `onHide()` canceled it when system interconnect took focus. RPK 0.2.5 preserves the deadline across hide/show and recreation; owner-side verification is pending.
- **Transport research:** Lesson already uses Xiaomi's XMS SDK. Settings/status copy now identifies Mi Fitness as the phone peer, detects when Mi Fitness is absent, and separates RPK installation from data sync. The linked gallery post has binary attachments only; [mi-band9-gaodenav](https://github.com/1roundtrip/mi-band9-gaodenav) is an open-source XMS + Vela example. Xiaomi's package/signature requirement is documented [here](https://iot.mi.com/vela/quickapp/en/features/network/interconnect.html). No phone screen was accessed during this review.

## 8.33 Mi Fitness transport correction

- Setup and sync-result messages now route users through Mi Fitness, distinguish “Mi Fitness missing” from “no connected band,” and clarify that RPK sideloading is separate from the XMS data channel. The app manifest explicitly queries the Mi Fitness package names.
- `:app:compileDebugKotlin` and `:app:assembleDebug` pass with JDK 21. No device check was performed, per the user's instruction not to inspect the phone. MiWearBridge remains an optional unofficial LSPosed workaround; it is not embedded in Lesson.

## 8.34 XMS launch ordering

- Explicit phone-side sync now follows the working interconnect sequence: permission → launch the Vela entry page → await `addListener` → send schedule. Background timetable sync does not force-open the band app.
- `:app:assembleDebug` passes with JDK 21; APK and RPK certificate fingerprints match. Real-device confirmation remains pending; the phone screen was not accessed.

## 8.35 XMS authorization diagnosis

- When Mi Fitness is installed but XMS returns no connected node, Settings now reports that condition explicitly. Mi Fitness pairing alone may not authorize third-party `system.interconnect`; this is not fixable by retrying the same sync request.
- Watch timeout copy now names the missing XMS response. README setup no longer tells this user to keep Notify connected while troubleshooting a Mi Fitness session.
- Xiaomi's Vela FAQ routes third-party interconnect access through business-group onboarding; the unofficial rooted-device workaround is documented as optional, external MiWearBridge (LSPosed), not embedded or installed by Lesson.
- **Verification:** Android debug APK 8.35 and Vela development RPK 0.2.6 build successfully. APK signer fingerprint matches the local RPK debug certificate. No phone/watch was inspected and end-to-end sync remains unverified; this change improves diagnosis but cannot grant Xiaomi's third-party XMS authorization.

## 8.36 onboarding, timetable and home layout

- First launch now opens a five-step, full-screen illustrated product tour for timetable, Home, substitutions, textbooks/AI and widgets. The progress and page transitions animate; name/class are collected on the final step and the tour can be replayed from Settings or the menu.
- Empty schedules receive the user's dictated 35-period weekday timetable without overwriting existing lesson rows. The watch carries the same weekly schedule offline. The tour's Monday visual now shows all seven lesson slots.
- The lesson shortcut is three upward swipes within three seconds; the detector is attached to the app content root during an active lesson. The Home widget editor includes a clock tile and uses drag placement with a short lift/settle animation.
- **Verification:** 100 Android unit tests pass; Android test-source compilation and debug APK assembly pass with JDK 17. On API 35, the first-run tour is full screen, Continue/Back have visible touch bounds, Continue advances pages and the five-step path returns to Home. Spot checks covered Today, Planner, Progress, Library, LessCards and AI Engine. This is not yet a full visual audit of every sub-screen; Settings, Calculator, diary scan and substitution workflows remain to review. No physical watch or remote Vision provider is available for end-to-end acceptance.

## 8.38 dock motion, tactile controls, and watch timetable

- Android 12+ draws two GPU blur levels from the live page. A vertical alpha mask transitions from the sharp page above the dock to stronger blur under the controls and gesture area. API 26–30 use a solid dock surface. No screenshot polling or extra window is used.
- The dock and menu share a spring, shrink from 62 dp to 49 dp on vertical list scroll, restore at the top, and retain labeled accessibility actions in compact mode. Damping 0.78 and stiffness 360 are Lesson design choices.
- Common buttons retain native click and accessibility handling. Jelly response includes a fixed-size contact accent where spacing permits, a transient matte overlay, a bounded spring return, and a short directional release trail. The 0.35 return damping is a Lesson design choice. Appearance settings keep automatic system accent, presets, and custom HEX separate.
- The illustrated first-run guide uses the device language and persists dismissal. It remains available on demand.
- Vela 0.2.8 includes an offline weekday timetable with 35 lessons, a day selector, a fixed-width clock aligned to the second, and cached dated updates from the phone where Xiaomi interconnect is available.
- Verification: 100 Android JVM tests and 5 Vela tests passed; both artifacts built. On API 35, populated Planner screenshots show the expanded, compact, and restored dock with background content underneath. The dismissed guide stayed closed on relaunch. Physical watch pairing and high-refresh device motion remain unverified.

## 8.39 matte navigation surface

- On Android 12+, the dock and round menu button each clip a stronger blur to their own shape. A separate weak blur fades upward around the system gesture area. The dock remains legible over populated lists in both spring positions.
- Android debug APK assembled and verified on an API 35 emulator with a populated Planner. Compared 8.38 and 8.39 at the same scroll position and checked compact mode and return scroll.

## Wear 0.2.9 startup recovery

- The clock opens with offline data and connects to Xiaomi interconnect only on request. The weekly timetable is a separate page. The last synced schedule still loads from watch storage.
- Passed 8 JavaScript tests, including first launch/resume without interconnect and weekday navigation. The Vela RPK builds and passes the archive check. The reboot was reported on physical hardware and still needs device verification.

## 8.40 progressive blur below the dock

- Two levels of true backdrop blur blend toward the bottom edge using the navigation inset. At the gesture area the strongest edge layer fully replaces the sharp page pixels. The matte dock remains a separate surface.
- Compared the same populated Planner position in 8.39 and 8.40 on API 35. A timetable row visible below the dock in 8.39 is diffused in 8.40, while the system gesture indicator stays sharp. Also checked the compact dock during scrolling.

## Wear 0.2.10 startup compatibility

- Removed a startup dependency on Array.flatMap, which throws while loading the bundled timetable on runtimes without that method. The timetable remains available offline.
- All 8 tests pass, including cold start with flatMap disabled. The RPK builds and passes the archive check. Whether this resolves the physical Band 9 Pro reboot is still unverified.

## 8.41 scroll rendering performance

- The dock shares one half-resolution input across three blur levels and composites the edge gradients at that resolution. Text and controls stay at full resolution.
- Android unit tests pass (100), and the Android 16 emulator with host graphics retained the matte dock and bottom gradient. In a 12-swipe Planner comparison, median frame time was 28 → 27 ms and p95 stayed at 48 ms. The jank counter was 2.10% → 3.48% in that pair of runs. Redmi frame pacing remains unverified.

## 8.42 fluid controls and diary providers

- Shared controls respond on touch down, take horizontal drags after an axis check, and use a bounded spring return. A shared overlay draws the active button outside the scroller clip. Vertical motion stays with the list.
- Toggles support both tapping and horizontal dragging. Planner days and root tabs transition in the navigation direction, with short fades under Reduce motion. The root uses Android predictive back for Settings and tabs.
- Diary and substitution scanning offer local OCR, Google Cloud Vision, and a user supplied OpenAI-compatible Vision provider. The connection check sends a generated image and stores verified settings with Android Keystore.
- Verified 103 JVM tests and a debug APK build on Android 16. Manual checks covered the three OCR sources, weekday swipes, and a toggle changed by drag and tap. A live provider key and physical-device motion were outside the emulator check.

## 8.43 bounded button drag

- The drag preview draws above the screen inside a dedicated layer. It relinquishes that layer on release or cancellation. In a separate dialog window the fallback uses a local z-index.
- A layout anchor precedes the rendering transform. Movement and every spring frame are bounded by half the control size, 60 px per axis, and the available viewport space with an 8 px margin. The translation resets to zero after settling.
- Passed 106 JVM tests. On Android 16, a 225 px drag moved the Add button exactly 60 px over its neighbor. Cancellation and 20 alternating drags restored the same visible pixels and accessibility bounds. A vertical drag starting on a row button scrolled the Planner.

## 8.44 stationary elastic buttons

- Drag now drives a spring deformation about the button center. The visual center and hit target stay fixed, and the pull gets harder at the edge. A faster spring follows the finger and a softer spring settles on release. The root drag overlay is removed.
- Passed 104 JVM tests. On Android 16, the held Add button increased its silhouette width from 126 to 130 px and reduced its height from 126 to 112 px at the same visual center. Cancellation, 20 rapid drags, and vertical scrolling from a row button passed.

## 8.45 button elasticity refinement

- Reworked the stationary button deformation after comparing the attached product recording. The spring now follows horizontal finger motion with a visible but controlled lag, and the centered outline stretches up to 10 dp per edge and a more visible perpendicular squeeze, within the requested 1.25×/0.85× caps. The layout position and touch bounds remain unchanged; vertical gestures still scroll normally.
- Verified: all 104 unit tests pass; the final 8.45 x86_64 APK installs and launches on the Android 16 emulator. Device-specific tactile response still needs confirmation on physical hardware.

## 8.46 spring-follow button drag

- Replaced stationary scale/deformation with a root-overlay translation. Drag target is pointer position minus the original grab offset, followed by a Compose spring; layout bounds and touch target stay at their base position.
- Translation is resistance-bounded to half the control size or 60 px, viewport-clamped, and returns with a capped handoff from the last five pointer samples. The overlay remains above clipped scrolling parents until the return finishes. Vertical intent is left to scrolling.
- The pointer observer now accepts the initial down even when a child clickable has consumed it; it waits for touch slop and leaves vertical intent unconsumed.
- Passed 106 JVM tests; debug APK assembled. A post-fix visual drag/scroll check on the emulator could not be confirmed because the emulator disconnected during the run. Physical-device verification remains open.

## 8.47 Material 3 button feedback

- Removed spring-follow dragging, shape stretching, release-velocity handling, and the root lift overlay. Shared controls use a short press compression, a slight reduction in corner radius while held, the existing rim glow, and standard Material 3 indications where provided by the component.
- Added 3 dp visual gutters around text actions so neighboring buttons do not sit flush together. Haptics and reduced-motion preference remain respected.
- `:app:compileDebugKotlin` and `:app:assembleDebug` passed; ARM64 and x86_64 APKs are ready. Unit tests were not rerun for this visual-only block; spacing and press feel still need a device visual check.

## 8.48 performance, providers and diary import

- Удалён ненужный послеурочный блок и его расчёт расписания на завтра.
- Сокращены длительность и амплитуда слайдов между вкладками; dock blur работает на четверти линейного разрешения.
- Добавлены именованные AI-профили с Keystore-шифрованием, выбором профиля при сканировании дневника и явным раскрытием ключа в AI Engine.
- В редакторе главного экрана можно запросить один персональный виджет у локальной модели или согласованного удалённого провайдера; ответ сохраняется как плитка на Home.
- OCR-промпт получает сохранённое расписание; в импорте можно выбрать расписание, домашние задания и оценки отдельно; непрочитанный предмет домашней строки сопоставляется по дню и номеру урока.
- `:app:assembleDebug` прошёл; свежий debug APK установлен на API 35 эмулятор, проверены Today и редактор виджетов. Первый холодный запуск пропустил 151 кадр, но слабый эмулятор не используется как оценка телефона; физический профайлер недоступен. Разовые дополнительные занятия сохраняются в DataStore, отображаются в выбранный день Today/Planner, доступны из общего «+» и удаляются по запросу. У интерактивных элементов подсветка сведена к верхнему контуру и совмещена с Material-обводкой; реальные фото для OCR не предоставлены.

## 8.49 отметка предмета в рюкзаке

- В расписании дня повторный предмет получает локализованную метку «Уже в рюкзаке», если он был раньше в текущей неделе. Расчёт учитывает цикличность расписания, замены, закрытые дни и дни отсутствия; второй урок того же предмета в этот день также помечается.
- Метка сравнивает ID предмета (включая предмет, назначенный заменой), а не текст названия.

## 8.50 тематическая иконка Android

- Launcher icon теперь adaptive: отдельные фон и цветной знак, плюс выделенный сплошной monochrome glyph для Android themed icons. Системная маска может менять форму, а системная палитра — цвет; в настройках объяснено, где включить функцию. Auto accent приложения уже использует Android wallpaper dynamic color на Android 12+.
- Проверка ресурсов через сборку APK; поведение launcher на API 36/Android 16+ нужно подтвердить на устройстве с включёнными Themed icons.

## Android — профиль, чаты и резервные копии

- Вкладка «План»: плашка следующего урока использует контрастную пару цветов темы. Из настроек удалена ручная синхронизация часов.
- Профиль: имя и класс редактируются в черновиках и сохраняются вместе. В боковом меню есть отдельный чат с ИИ и локальная история переписок с возможностью продолжения.
- Резервирование: профиль, расписание и чаты включены в системное резервирование Android при доступном защищённом транспорте. Копия с паролем переносит настройки, чаты, учебные данные и API-ключи. Старые JSON-копии поддерживаются. Внешние файлы учебников и пакеты моделей требуют отдельного восстановления.
- Экран быстрого доступа текущего урока позволяет выйти из режима урока. На главной можно вернуться в этот же урок.
- Проверено: debug APK и код инструментальных тестов компилируются. Ввод, переустановка и визуальные сценарии ещё не проверены на устройстве.


## Адресная визуальная правка · кандидат 8.65 · 03.12.2026

- Карточка активного урока в Planner использует нейтральную поверхность темы с тонкой серой границей. Заголовок, таймер, прогресс и кнопка помощника больше не окрашиваются системным/пользовательским акцентом. В AMOLED — графитовая карточка со светлым текстом; в светлой теме — белая с тёмным текстом.
- Два адресных инструментальных теста `ActiveLessonAppearanceTest` прошли на Android16/API36 с намеренно оранжевым акцентом. Проверены реальные пиксели карточки и контраст текста до перемены не ниже4.5:1; снимки обеих тем просмотрены. Это проверка конкретной карточки, не приёмка всего приложения.
- Обычные, не `testOnly`, APK8.65/versionCode66 arm64-v8a и x86_64 собраны. Подписи и16KiB ZIP alignment проверены; эмулятор запускал именно x86_64 APK8.65. На телефоне arm64 не проверялось. Артефакты и точные SHA256 — локально `outputs/8.65/verification.json`, журнал — `artifacts/verification/lesson8-65-card-ui-final.log`. Новый кандидат пока не опубликован.


## Прогрессивное графитовое меню · кандидат8.66 · 03.12.2026

- Общий backdrop рассчитан под панелью и в открытой части страницы. Область градиента расширяется раньше завершения жеста; сила Gaussian/AGSL и плотность графита растут с плавным progress. При полном открытии лицевая матовость достигает примерно95%, размытие у дальнего края — примерно95% максимального радиуса. Текст меню не затухает.
- Матовая подложка под фильтрованными слоями закрывает просвечивание второй резкой копии, включая полупрозрачные края и Android12 fallback. Один cached градиент используется для подложки; по кадрам не создаются новые кисти. Подложка, ширина, радиус и tint следуют одному прогрессу; закрытие возвращает чёткий фон.
- На API36 прошли3 адресные UI-проверки: общий градиент (закрыто/50%/75%/100%/снова закрыто) и обе темы карточки урока. По диагностическому штриховому фону на x96–99%: нормализованный контраст1.0 при50%,0.090 при75%,0.045 при100%; широкие пятна фона сохраняются, что исключает подмену blur простой сплошной заливкой. Снимки просмотрены; значения относятся к QA-сцене, не универсальной психофизической шкале размытия.
- APK8.66/versionCode67 arm64-v8a и x86_64 собраны без testOnly; подписи и16KiB ZIP alignment проверены. Точно проверенные SHA256 — outputs/8.66/verification.json; финальный журнал artifacts/verification/lesson8-66-composite-ui.log. API31–32 и физический телефон не запускались; кандидат не опубликован.


## Обучение тройному свайпу вниз · локальный8.67 · 03.12.2026

- На втором шаге «Обучение» добавлены цель, направление и результат: три отдельных свайпа вниз по карточке/экрану текущего урока открывают быстрый доступ. Подсказка RU/RO/EN и отметка ↓×3 видимы в иллюстрации текущего урока. Обучение доступно через меню; завершённый профиль не принуждается к повторному прохождению.
- Исправлено выявленное противоречие: UI карточки говорил «вниз», но старый TripleUpGesture обрабатывал вверх. Теперь TripleDownGesture принимает положительный dy; настройки также говорят «вниз». Counter переименован в независимый от направления TripleSwipeCounter, схема Room/данные не менялись.
- Проверены4 теста счётчика и5 адресных API36 UI-тестов на финальном APK8.67/68: компактный/широкий экран, три отдельных жеста, неправильное направление, интерактивные дочерние элементы, disabled/no-active-lesson. Реальная страница обучения2 просмотрена и её UI-дерево подтверждает подсказку. RU/RO проверены по исходникам, английская страница — в эмуляторе.
- APK arm64 и x86_64 без testOnly, подписи и16KiB ZIP alignment проверены. outputs/8.67/verification.json фиксирует точные SHA; журнал artifacts/verification/lesson8-67-gesture-final-ui.log. Новая публикация и физическая установка не выполнялись.

## Поля ввода и поиск в настройках

- Общий компонент LessonTextField задаёт фон, скругление, контур и акцент при фокусе для полей чата, редакторов, профиля, поиска и других разделов Android.
- Настройки сгруппированы в десять раскрывающихся разделов с иконками. Поиск по названию и ключевым словам раскрывает подходящие разделы. Подписи локализованы на русский, английский и румынский.
- Debug APK собраны для arm64 и x86_64. На эмуляторе Android 16 проверены обзор настроек, поиск API, очистка поиска и раскрытие полей профиля. Физический телефон требует отдельной проверки.

## Интерактивное обучение и тройной жест · кандидат 8.78 · 03.12.2026

- Полноэкранный гид состоит из 8 практических шагов: разрешения Android, план, урок, поиск настройки, оформление, виджеты, библиотека и профиль. Для экранов с практикой есть анимированный показ, интерактивное действие, конкретная подсказка при ошибке, «Пропустить шаг» и «Пропустить обучение». Повторный запуск доступен из меню `App guide`; выбор темы/акцента и профиль сохраняются по завершении. RU/RO/EN.
- На первом запуске система запрашивает разрешение уведомлений и показывает ссылки на настройки Live Updates, точных сигналов и батарейного режима; повторный запуск приложения не возвращает завершённый/пропущенный гид. Практика расписания изолирована от реальных данных.
- Три отдельных свайпа вверх распознаются на пробном и активном уроке. В обучении свайп вниз показывает направляющую подсказку; после трёх свайпов появляется быстрый доступ с действиями «Сейчас контрольная» и «Выйти из режима урока». Счётчик скидывается по таймауту и игнорирует неверное направление.
- Нижний индикатор dock привязывает координату к месту захвата после touch slop (без скачка при первом движении), остаётся в границах трёх вкладок; скорость ограничена доступным ходом, деформация у краёв плавно затухает. Отмена предыдущей spring-анимации, reduced motion и выбор вкладки нажатием сохранены.
- Подтверждения: 8 API 36 instrumentation тестов в `artifacts/verification/lesson8-78-guide-tests-previous-run.log` покрывают полный гид, неверное направление/три свайпа в тренировке, пропуск шага/гида, док у обоих краёв, а также реальный активный урок (компактный/широкий экран и три раздельных свайпа). Первый запуск и все три Android-ссылки проверены в `lesson8-78-guide-device-previous-run.log`; повторное открытие и сохранение пропуска после перезапуска — ручной ADB-прогон.
- Кандидат 8.78 (`versionCode 79`) и androidTest APK собраны успешно. Новый тест для нажатий обеих кнопок в `LessonQuickAccessScreen` скомпилирован, но не выполнен: API 36 AVD завершался при установке APK. Поэтому фактический tap обоих действий на точной сборке 8.78 остаётся открытым; сборка 8.77 с тем же функциональным кодом прошла предыдущие 8 тестов.
- `artifacts/releases/8.78/` содержит подписанные debug APK arm64-v8a и x86_64. APK локальные, без testOnly; сигнатуры проверены `apksigner`. Установка 8.78, визуальный drag на точном APK, другие API/OEM и физический телефон не подтверждены. Версия 8.78 не опубликована.

## Графитовые переходы и системный жест «Назад»

- Главные вкладки и отдельные экраны Android используют переход справа и обратное движение. Во время системного жеста нижний слой показывает экран назначения с параллаксом, графитовым градиентом и мягким размытием. При отмене верхний экран возвращается пружиной. Для бокового меню системный жест управляет уже существующим стеклянным слоем.
- Предпросмотр предусмотрен для настроек, библиотеки и чтения, сканирования и замен, виджетов, быстрых действий урока, AI Engine, калькулятора, списка чатов и выбранной беседы, выхода из LessCards. Внутренние шаги LessCards, модальные формы и системные окна используют свои обработчики.
- Строки уроков, заданий, допзанятий, оценок, библиотеки, списка чатов и категорий настроек проявляются по мере прокрутки. Панели настроек раскрываются с графитовым переходом и движением векторной иконки. Настройка уменьшения движения отключает графические переходы.
- `:app:assembleDebug` и проверка подписей двух debug APK прошли. Точные хэши и результат установки записаны в `artifacts/verification/graphite-navigation/`. AVD Android 16 отключился во время установки x86_64, поэтому визуальная приёмка и проверка отмены жеста остаются открыты.

## Графитовые переходы и системный жест «Назад»

- Главные вкладки и отдельные экраны Android используют переход справа и обратное движение. Во время системного жеста нижний слой показывает экран назначения с параллаксом, графитовым градиентом и мягким размытием. При отмене верхний экран возвращается пружиной. Для бокового меню системный жест управляет уже существующим стеклянным слоем.
- Предпросмотр предусмотрен для настроек, библиотеки и чтения, сканирования и замен, виджетов, быстрых действий урока, AI Engine, калькулятора, списка чатов и выбранной беседы, выхода из LessCards. Внутренние шаги LessCards, модальные формы и системные окна используют свои обработчики.
- Строки уроков, заданий, допзанятий, оценок, библиотеки, списка чатов и категорий настроек проявляются по мере прокрутки. Панели настроек раскрываются с графитовым переходом и движением векторной иконки. Настройка уменьшения движения отключает графические переходы.
- `:app:assembleDebug` и проверка подписей двух debug APK прошли. Точные хэши и результат установки записаны в `artifacts/verification/graphite-navigation/`. AVD Android 16 отключился во время установки x86_64, поэтому визуальная приёмка и проверка отмены жеста остаются открыты.

## 8.79 · интерактивный гид, быстрый доступ, dock

- **Полноэкранный гид 8 шагов** (RU/RO/EN): разрешения (уведомления, точные будильники, фон), расписание, активный урок (3 свайпа вверх → быстрый доступ), поиск в настройках, тема/акцент, виджеты, меню, профиль. Практика с подсказкой при свайпе вниз, «Skip step», «Skip tour», повторный запуск из меню.
- **Быстрый доступ в активном уроке**: 3 отдельных свайпа вверх открывают экран с кнопками «Сейчас контрольная» (start AI prep) и «Leave lesson mode». Обе кнопки реагируют на tap — подтверждено инструментальным тестом `activeLessonQuickAccessActionsBothRespond`.
- **Dock**: индикатор перетаскивается к левому краю (Today), центральному (Planner), правому (Progress) и выбор вкладки тапом — подтверждено тестом `indicatorCanBeDraggedToBothEndsAndStillSelectByTap`.
- **Первый запуск**: все три системные ссылки открываются, гид пройден полностью, пропуск шага/тур работает, сохранение пропуска после перезапуска проверено.
- **Сборка**: APK 8.79 (versionCode 80) debug arm64/x86_64 и androidTest собраны, подписаны debug-ключом, SHA-256 в `artifacts/releases/8.79/verification.json`. 107 JVM-тестов прошли. GuideAndDockTest 4/4 пройден на API 35 эмуляторе.
- **Ограничение**: визуальная приёмка графитовых переходов на API 36 не выполнена (AVD отключился при установке). Функциональный код переходов не менялся после 8.78.


## Приёмка обучения и перехода настроек после v8.79

- Восстановлены анимированные показы и пропуск отдельного шага. В учебном и настоящем уроке быстрый доступ открывается после трёх свайпов вверх. В пробном уроке свайп вниз даёт подсказку.
- Графитовый переход подключён к настройкам. На Android 16 экран «Сегодня» открывается после завершения жеста «Назад». Отмена возвращает настройки с раскрытым разделом. Нижняя навигация и открытие сканера проверены вручную.
- На итоговом локальном APK прошли 107 JVM и 9 инструментальных тестов. Подписи arm64 и x86_64 проверены. Для Vision проверены обработка ограничений и повтор запроса на уровне тестов. Запрос к реальному провайдеру и физический телефон не проверялись.
- Исходники сохранены в `63bb5f9` и `53b28fe`. На GitHub опубликован предыдущий prerelease v8.79 (`9e3abff`).

## Системные виджеты Lesson

- В галерее Android доступны два независимых виджета: расписание с текущим/следующим уроком, временем, кабинетом и преподавателем при наличии данных, и компактный обратный отсчёт.
- Оба используют расписание с заменами, сокращёнными звонками и днями отсутствия. Таймер работает через системный Chronometer. Визуальный слой статический, с графитовым бликом и усиленной верхней кромкой.
- В системных разрешениях Lesson есть кнопки закрепления обоих вариантов на совместимом лаунчере.

## Расписание дополнительных занятий по дням

- Для одной серии можно выбрать несколько дней недели, указать собственные начало и окончание для каждого, отдельно отметить приблизительное время начала и окончания.
- План показывает соответствующий интервал и знак ≈. Недельные и двухнедельные серии используют дату начала как границу. Старые записи и разовые занятия сохраняют своё расписание.
- Debug APK собран. Три адресных JVM-теста покрывают интервалы по дням, чередование недель и совместимость со старыми записями.

## Информативность и настройка системных виджетов

- В галерее Android три варианта: компактный таймер с числом оставшихся уроков, подробное расписание и настраиваемое расписание. Готовые варианты показывают номер урока и ближайшие предметы, а также число оставшихся уроков. Во время урока счётчик показывает уроки после текущего. На перемене учитывается ближайший урок.
- Редактор настраиваемого экземпляра открывается из лаунчера и по кнопке на виджете. Можно менять заголовок, плотность, акцент и видимость блоков. Настройки хранятся отдельно для каждого экземпляра. Физический размер задаётся лаунчером.
- AI Engine предлагает настройки из поддерживаемых полей. Облачный провайдер используется после явного согласия на запрос. Пользователь видит результат перед сохранением.
- Debug APK собран. Три JVM-теста проверили счётчик и порядок уроков. В манифесте APK проверены три провайдера и Activity конфигурации. Системная галерея и генерация на реальной модели требуют отдельной проверки.

## Выполнение домашних заданий и конструктор виджета

- После подтверждённой записи изменения коротко показывается «Задание выполнено». Последняя обычная домашка со сроком сегодня запускает локальные конфетти и проявление сообщения за 500 мс. Экзамены, будущие задания и пустой список не запускают праздник. При сокращённом движении показ статический.
- В конструкторе виджета вручную меняются видимость и порядок блоков, размер текста, компактность, цвет, заголовок и число следующих предметов. Системный виджет применяет тот же порядок, что и превью. Старые настройки экземпляров поддерживаются.
- Debug APK собран, четыре адресных JVM-теста прошли. Визуальное поведение в лаунчере и анимация на устройстве требуют отдельной проверки.

### Приёмка 8.80 на Android 16

- На точном x86_64 debug APK 8.80/81 прошла проверка двух последовательных завершений домашки. В первом случае появляется «Задание выполнено», после последней домашки на сегодня появляется «На сегодня всё», а завтрашнее задание остаётся. Оба сообщения видны в записи. Длительность конфетти и Reduce Motion в этом прогоне отдельно не измерялись.
- Реальный Pixel Launcher закрепил настраиваемый виджет. Из его настроек сохранены изменённый порядок блоков, компактность, крупный текст и скрытый счётчик. Счётчик исчез с виджета, редактор повторно открыл сохранённый порядок. Robolectric проверил порядок и обновление дочерних RemoteViews с непустыми данными.
- Сборка и 118 JVM-тестов прошли. Установленный APK совпал по SHA-256, подписи обоих debug APK проверены. Активный урок на виджете, другие лаунчеры и физическое устройство остаются отдельной приёмкой.

## Калькулятор оценок, каникулы и быстрые учебные действия

В рабочей копии добавлены прогноз по выбранному предмету, диапазон каникул в «Плане», вход в домашнее задание из строки дополнительного занятия, подсказки для подготовки к контрольной и краткий сезонный снег. Графические визуализации для подготовки, структурированные подзадачи и недельный обзор остаются открыты. UI-приёмка не проводилась.

Приёмка 8.81 (код 82). Сборка и 118 JVM-тестов прошли. На установленном x86_64 APK Android 16 калькулятор для тестового предмета рассчитал балл 9 для цели 9. Диапазон каникул сохранился в Room для всех четырёх выбранных дат, в Плане появился вариант вернуть занятия. SHA-256 установленного APK совпал с артефактом. Анимация снега, реальный ответ ИИ и сценарий дополнительного занятия отдельно на устройстве не приняты.

### Выбор дат каникул

В «Плане → Каникулы» отдельный календарь месяца с полями «С» и «По» показывает границы и выделяет дни внутри периода. Можно перейти в соседний месяц и сохранить диапазон с включёнными первым и последним днями. Запись по-прежнему использует закрытые учебные дни. Сборка прошла. На точном x86_64 APK Android 16 выбран период с 29 декабря по 3 января, оба месяца просмотрены по снимкам, в Room сохранены все шесть дат.

### Быстрый расчёт среднего

Калькулятор оценок принимает оценки по отдельным предметам кнопками 1–10, показывает средний балл предмета и среднее по введённым предметам с равным весом каждого. Желаемый балл сравнивается с общим средним. Есть отмена последней оценки и очистка текущего предмета. Ввод сохраняется при возврате в калькулятор в рамках состояния приложения. Ручные оценки отделены от журнала, прогноз по журналу доступен отдельным режимом. Проверка интерфейса на устройстве открыта.

### Учебная отметка и быстрые действия

Локальный кандидат: PDF/TXT позволяют сохранить тему или параграф, PDF дополнительно сохраняет страницу и последнее место чтения. Из отметки можно явно открыть ИИ с контекстом и индексированным фрагментом при наличии. После сохранения каникул «План» показывает отсчёт до начала и последнего дня, а действие задания подставляет дату периода. Старые отдельные закрытия дней не имеют метаданных каникул. Добавлены быстрые сроки, отмена отметки задания, фильтры и подпись нового кабинета. Визуальная приёмка, полноценные подзадачи, восстановление черновиков домашних заданий, отложенные напоминания и редактирование периодов остаются открытыми.

Продолжение локального кандидата: у новых обычных форм домашки и оценок есть явное сохранение и восстановление черновика, из уведомления можно повторно напомнить о заданиях через 30 минут, а сохранённый период каникул можно изменить или убрать. Редактор периода возвращает только дни, закрытые этим механизмом и не входящие в другие периоды, сохраняя отдельные отмены. Kotlin-компиляция прошла. Уведомления, сохранение черновиков и редактирование диапазона требуют проверки на устройстве.

В локальном кандидате список заданий анимирует добавление, удаление и перемещение строк с учётом настройки снижения движения. На шкале LessNotes добавлена отметка цели. Прошли 118 JVM-тестов (`/tmp/lesson-followup-unit.log`); подзадачи с ИИ, остальная полировка и проверка итогового APK на эмуляторе остаются открыты.

Подзадачи домашних заданий: редактируемый чек-лист, отдельные отметки, предложения ИИ через редактор перед явным сохранением. Room 11→12 добавляет поле с пустым значением по умолчанию. Проверены восстановление чек-листа и импорт старой копии без поля (119 JVM-тестов). На Android 16 x86_64 проверены создание двух шагов, отметка одного и счётчик после перезапуска. Запрос к реальной модели и проверка всего релизного набора остаются открыты.

Совместимость Vision с OpenRouter в 8.84: запросы распознавания отключают рассуждение, проверка получает бюджет 512 токенов, ожидание увеличено до 90 секунд. Пустой и обрезанный ответы различаются в интерфейсе. Есть JVM-проверка, что параметр рассуждения отправляется только на OpenRouter. Ответ с пользовательским ключом отдельно не проверялся.

В локальном кандидате Android унифицированы графитовые верхние панели, переработана метка рюкзака и добавлен обмен временных слотов в Плане. Wear получил обновлённые экран часов и список уроков. В автономное расписание пятницы заложены история на 10:20 и математика на 11:15. Wear прошёл 8 тестов и сборку RPK, физический браслет не проверялся.

Wear 0.2.11 добавляет локальный редактор расписания: выбор предмета из встроенного списка, начало и конец с шагом 1/5 минут, добавление, подтверждённое удаление, проверка пересечений и восстановление изменений из памяти. Отсчёт берёт изменённый день из локальных данных. 10 тестов, development RPK собран; физический Band 9 Pro не проверялся.

Android 8.86: поле и кнопка отправки в чате поднимаются над клавиатурой; дополнительные настройки скрываются на время ввода, черновик сохраняется. Android 16 x86_64 подтвердил видимость текста и кнопки при открытой клавиатуре и восстановление панели после её закрытия. AI Engine и помощник урока используют те же правила системных отступов; их ввод отдельно не прогонялся.

Android 8.87: «Помощник по уроку» принимает фото, PDF и текстовые вложения; выбранную страницу учебника можно передать как изображение независимо от индекса. Явный номер параграфа ищется по заголовкам в индексе предмета. 121 JVM-тест прошёл; запрос к реальной Vision-модели и физический телефон отдельно не проверялись.

Android 8.88: «Поиск в интернете» в помощнике по уроку. Tavily Basic с личным ключом, Википедия без ключа, кликабельные HTTPS-ссылки, сообщения об отсутствии результатов и ошибке. Проверены разбор результата, ограничение ссылок и открытый запрос MediaWiki; Tavily с действующим ключом отдельно не проверялся.

## Шкала оценок

- В профиле настроек и на шаге профиля в обучении доступен выбор шкалы 5 или 10. Он задаёт максимум для новых оценок, диапазон быстрого калькулятора и максимум прогноза при отсутствии записей. Старые оценки сохраняют исходный максимум. Параметр включён в резервную копию.
- Debug-сборка, компиляция Android UI-тестов и тест сохранения/восстановления настройки прошли. UI-тест обучения на устройстве не запускался.

## Направления развития · планирование · 2026-12-04

Это новые направления для уточнения требований, а не заявление о готовой реализации. Перед началом разбить каждое на конкретные acceptance criteria и отметить фактический статус в соответствующей строке ниже/в дополнениях:

| Направление | Точка интеграции | Открытый критерий |
|---|---|---|
| Reminders | Домашние задания, расписание, `system/` | Умные списки в «Плане» добавлены. Продолжают работать существующие настройки уведомлений, ежедневное напоминание и повтор через 30 минут. |
| AI Context | `AiContextEngine`, `AiLibraryContext`, существующие чаты и AI Engine | Выбор темы и источников, RAG/OCR выбранной страницы, сохранение связей, отдельное облачное согласие. Результаты тестов, ошибки и слабые темы подключаются через `AiSourceMaterial` по мере появления вызывающих функций. |
| Внутренние AI-промпты | AI Engine и feature providers | Версионированные RU/RO/EN шаблоны с тестами; не выдавать шаблон за результат модели. |
| Study Pack | AI Context, библиотека, OCR, задания, заметки, LessCards | Пакеты с фактической AI-генерацией, сохранённые тренировки офлайн, интерактивный экзамен, отправка в LessCards после предпросмотра. Переносимая копия пока не включает пакеты. |
| Smart Today с настоящим ИИ | Главный экран, AI Engine, FSRS, Study Pack | План с проверенными ссылками, короткие учебные действия, локальный режим, история. Параметры и результаты хранятся в отдельном DataStore. |
| LessCalc Math Solver | `math/MathEngine.kt`, `ui/MathSolverDestination.kt`, `ai/MathImageMedia.kt` | Локально проверяемые решения, явное подтверждение OCR и необязательные пояснения через AI Engine. Первая очередь описана в [матрице поддержки](docs/LESSCALC_SOLVER.md). |
| Lesson Visual Engine | `visual/`, `VISUAL_GENERATION`, Chat, Study Pack, Smart Today, LessCalc | Native geometry and polynomial graph scenes. Provider, math and renderer verification recorded separately in [VisualSpec v1](docs/LESSON_VISUAL_ENGINE.md). |
| MB9Pro CN Sync | `WearScheduleSync.kt` и Vela package | 0.2.18 локально собран, 10/10 тестов. Физический обмен открыт. Следующий этап — подтвердить запуск офлайн-кандидата, затем проверить XMS через Mi Fitness и ответ с тем же тестовым идентификатором. [Диагностика Wear](docs/Wear/README.md) |
| Wear AI Chat | Android AI provider и Wear transport/UI | Реализация ожидает физически подтверждённого двустороннего обмена на MB9Pro CN. |

Уже существующие Liquid Glass, адаптивный dock, графитовое размытие, меню вложений и Material 3 Expressive не создавать повторно как backlog-задачи.

## Организация заданий в «Плане»

Шесть умных списков поверх текущих записей Room: сегодня, запланировано (сегодня и будущие даты), важное, просрочено, выполнено и все задания. Группы по сроку с закрепляемыми заголовками дат и опциональными подгруппами по предметам. Существующий поиск, фильтры типа и предмета, сортировка внутри дат. Выбранный список, группировка и сортировка хранятся в DataStore. Из карточки доступны срок, приоритет, подзадачи, завершение с отменой и подготовка к контрольной с ИИ.

Собраны debug APK и APK тестов. Прошли 128 JVM-тестов и четыре адресных теста на Android 16 x86_64. Проверка порядка фокуса и озвучивания TalkBack остаётся открытой.


## Lesson 9.9 · даты и Smart Today

- Светлая тема и AMOLED проверены на финальном APK для обычного и пользовательского оранжевого. Текущий и выбранный день различимы, текст контрастен.
- Smart Today читает поздние страницы сканов. Из 9.5 восстановлена маршрутизация отказа OpenRouter по входным изображениям.
- Просмотрщик показывает кнопку «Источник», автора и лицензию над изображением. Проверен сохранённый результат на финальном APK.
- Проверены 505 JVM-тестов, установка поверх публичной 9.8 с сохранением данных, руководство и меню. [Предварительный выпуск](https://github.com/bunster1488-dev/Lesson/releases/tag/v9.9).

## Lesson 9.10 · дизайн и производительность

- Общие элементы Lesson охватывают ввод, выбор, фильтры, поля настроек, диалоги, меню, ползунки, календарь и время. Оформление применено к «Плану», AlarmLess, LessUpdate, Smart Today и чату. Шрифты входят в APK. Проверку специфичных экранов и системных сценариев ведём отдельно.
- В LessCalc встроена камера с рамкой. Текст локального OCR можно проверить до пошагового решения. На итоговом APK проверен полный путь от снимка до решения `x = 3/2` на Android 16. Галерея и PDF передают материал в тот же решатель.
- В Rust работают индекс расписания и выделение областей OCR. В микрозамерах индекс ускорился в 3,15 раза для 31 даты и в 6,48 раза для 365 дат. Подготовка областей OCR ускорилась в 3,77–3,96 раза. Проверка плавности на физическом Android и измерения браслета остаются открытыми.

## Lesson 9.11 · визуальный язык экранов и меню

- Тёплый графит AMOLED, бумажная светлая тема, общая метка заголовков и асимметричные выбранные контролы. Библиотека, LessCards, «Успехи», будильники, напоминания, сканер и другие разделы показывают характерную для них композицию вокруг реальных данных либо первого действия.
- Общие раскрывающиеся меню поддерживают выбор переводом пальца между пунктами с подтверждением при отпускании. В длинном меню быстрый свайп прокручивает список. Выбор модели в чате раскрывается внутри меню. В предварительный выпуск Android вошли эти изменения и камера LessCalc. [Заметки к выпуску](docs/release-notes-9.11.md).

## Lesson для iOS · основа 9.14

В `ios/` добавлено нативное приложение на SwiftUI с Lesson Fold и интерфейсом RU/RO/EN. Первый порт объединяет «Сегодня», расписание и задания, оценки, импорт данных планировщика Android, локальный OCR дневника, библиотеку, LessCards, LessCalc, ИИ-чат и Smart Today, заметки, напоминания, AlarmLess и Lesson Live.

[Функции, проверка и пробелы паритета](ios/README.md).
