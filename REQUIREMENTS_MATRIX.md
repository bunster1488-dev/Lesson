# Lesson — матрица соответствия мастер-спецификации

Аудит Agent14, проход 1, 2026-11-28. Это проверка реального дерева исходников и имеющихся результатов, а не обещание будущей реализации. Изменения продолжаются параллельно: статус относится к зафиксированному ниже срезу. Полная готовность публичного продукта **не достигнута**. Существует одно приложение `app.lesson`; отдельной Lite/Basic-редакции нет. Незавершённые требования остаются требованиями этого же продукта.

## Значение статусов и доказательства

- **Реализовано** — найден исполняемый путь в коде; это не автоматически означает проверку на устройстве.
- **Частично** — требование покрыто только в указанном объёме, есть функциональные или проверочные пробелы.
- **Нет** — реализации в исследованном дереве нет.
- **Проверено** — есть конкретный результат указанной проверки; не переносить его на другие устройства, последующие изменения или весь продукт.

Пути ниже относительно корня. Префикс `ui/` = `app/src/main/java/app/lesson/ui/`, `data/`, `ai/`, `system/` имеют тот же корень Java. Статус «код» означает проверку исходников, без заявления об успешном пользовательском сценарии.

Фактически прочитаны `app/build/test-results/testDebugUnitTest/TEST-*.xml`: 24 теста, 0 failures/errors, 0 skipped: `InputTest` 1, `LessonMathTest` 4, `BackupSecurityTest` 12, `RoomIntegrityTest` 7. `/tmp/lesson-verification1.log` завершился `BUILD SUCCESSFUL in 2m 59s` для unit tests, debug APK, test APK и lintDebug. Это предыдущий сборочный срез: новые PDF/RAG/recovery-изменения требуют повторной интеграционной проверки. Три Compose-теста **собраны**, но отчётов об их запуске на устройстве в этом срезе нет. Для шести отдельных тестов retrieval есть отчёт специалиста Agent07 (`docs/agent-07.md`), они ещё не входят в прочитанные 24 XML-теста. Реального вывода локальной LLM нет.

## A. Продукт, бюджет и платформа

| ID | Требование | Статус | Реализация / доказательство | Непокрытая часть / проверка |
|---|---|---|---|---|
| A01 | Полноценное нативное Android-приложение | Частично | Kotlin/Compose; `MainActivity.kt`, `app/build.gradle.kts`; debug APK собран | Существенные обязательные функции ниже отсутствуют; development build не public release |
| A02 | Единая полноценная версия, без Lite/Basic | Реализовано, код | Единственный app-модуль и applicationId `app.lesson` | Дальнейшая полнота общего приложения обязательна; отсутствие функции не оправдывать отдельной редакцией |
| A03 | Все функции бесплатно, без подписки/Premium | Реализовано, код | Нет billing/paywall/лимитов тарифов | Нет формального аудита полного dependency graph на всех будущих изменениях |
| A04 | Нулевые обязательные инфраструктурные расходы | Реализовано, код | Локальные Room/DataStore, импортируемая модель; сервер не нужен | Модель должна быть получена отдельно с совместимой лицензией |
| A05 | Без регистрации и обязательного интернета | Реализовано, код | Нет аккаунтов/сетевого API; локальные CRUD и runtime | Нужно квалифицировать все реальные offline-сценарии, включая доступность импортированного URI |
| A06 | Нет рекламы, трекеров, скрытой телеметрии | Реализовано, код | Нет соответствующих интеграций; `SettingsScreen` объясняет локальность | Полный SBOM/анализ транзитивных SDK и network capture ещё не выполнены |
| A07 | Бесплатные сервисы/BYOK только дополнительно | Частично | Обязательные платные сервисы отсутствуют | Пользовательские online AI providers ещё не реализованы |
| A08 | Широкий разумный охват Android | Частично | minSdk26; SDK MediaPipe содержит 4 ABI, universal debug APK | API26/слабые/реальные ARM-устройства не проверены; поддерживаемость targetSdk перед публикацией требует проверки |
| A09 | Автономная ежедневная работа | Частично | Расписание, задания, оценки, заметки, PDF, локальная модель | Ограничения URI-провайдеров, process-death/ошибки носителя и полный школьный день ещё не квалифицированы |
| A10 | Публичная продуктовая готовность | Нет | Версия `0.1.0-dev`, честная маркировка | Подпись, матрица совместимости, все release gates и отсутствующие функции |

## B. Основные школьные функции

| ID | Требование | Статус | Реализация / доказательство | Непокрытая часть / проверка |
|---|---|---|---|---|
| B01 | Предметы: создание/редактирование/хранение | Реализовано | `SubjectEntity`, DAO `@Upsert`, `Editors`; Room parent-upsert тест прошёл | End-to-end UI ещё не выполнен |
| B02 | Предметы: удаление, связанные данные и отмена | Частично | Текущий `LessonApp.remove` сохраняет связанные записи и возвращает их транзакцией; подтверждение | Undo живёт в composition/snackbar и теряется при rotation/process death; новый UI-путь отдельно не проверен |
| B03 | Недельное расписание, времена/длительность/кабинет | Реализовано, код | `LessonEntity`, `PlannerScreen`, `Editors` | Нужны UI-сценарии длинных названий, overlap и редактирования |
| B04 | Уроки: полный CRUD + отмена удаления | Частично | DAO, редактор и `ItemMenu`, Undo | Нет отдельного подтверждённого UI-теста; временная отмена не переживает recreation |
| B05 | Календарь: выбор дня/недели/месяца/возврат к сегодня | Реализовано, код | `PlannerDateControls`, DatePicker и day strip | Срез использует общую selectedDate Today/Planner; семантика Today требует разведения. Новая adaptive-версия не визуально проверена |
| B06 | Разные школьные расписания разных стран | Частично | Дни ISO1–7, свободные start/duration/room | Нет чередования недель, исключений дат/каникул, периодов/смен, настраиваемой первой даты недели и школьных дней |
| B07 | Текущий/следующий урок и прогресс | Частично | `PlannerScreen` current/next hero, время обновляется каждые30с; widget | Нет квалификации границ полуночи/часового пояса/DST, пересекающихся уроков и окончания дня на устройстве |
| B08 | Электронный дневник как школьная ОС | Частично | Локальный grade journal и homework | Нет интеграции внешнего школьного дневника, посещаемости/периодов/других данных; отдельные provider-интеграции не определены |
| B09 | Домашние задания: CRUD, срок и предмет | Реализовано, код | `HomeworkEntity`, `Editors`, `PlannerScreen`; Room roundtrip прошёл | UI-тест сохранения собран, пока не выполнен |
| B10 | Выполнение задания, сохранение выполненных | Реализовано | Данные `completed`, To do/Done/All; Room reopen/roundtrip проверены | Compose toggle/filter тест собран, не запущен |
| B11 | Быстрые повторные нажатия | Частично | Save busy guard; новый SQL `toggleHomeworkCompleted` атомарен | Нужны стресс-UI проверки, Save/rotation/операции-импорт; прочитанный тестовый срез предшествует части изменений |
| B12 | Поиск и фильтрация | Частично | Planner: предмет/текст заданий; Library: title/text; Progress: subject; completion filters | Нет общего поиска, диапазонов дат/сроков/оценок; поведение query и пустых результатов требует UI QA |
| B13 | Оценки: добавление/редактирование/удаление/дата/вес | Реализовано, код | `GradeEntity`, `Editors`, `ProgressScreen`, Undo | Нужен полный UI regression |
| B14 | Различные системы оценивания | Частично | Независимые положительные numeric max и weight, нормализованные проценты | Нет буквенных/зачётных/инвертированных шкал, min>0, правил округления, per-subject scale и школьных периодов |
| B15 | Аналитика успеваемости | Частично | Weighted average, subject bars, grade journal; математика4 unit-теста прошла | Нет истории по периодам, тренда/целей/прогноза и объяснения статистики малых выборок |
| B16 | Учебники и файлы | Частично | SAF OpenDocument + persistent URI, `BookEntity`, Library | Реальный файл может быть облачным/удалённым; URI не является переносимой offline-копией; не хранится размер/availability |
| B17 | Нативное офлайн-чтение учебников | Частично | Новый `DocumentReader.kt` на PdfRenderer, paging, zoom/pan, error state | Не входит в прочитанный успешный build/test срез; нет PDF rendering/device/cancellation теста; text/image открываются внешними приложениями |
| B18 | Конспекты: CRUD, поиск и хранение | Реализовано, код | `NoteEntity`, редактор, Library, Room roundtrip | Нет UI-тестов большого текста; draft200k+Serializable создаёт риск saved-state Bundle |
| B19 | Подготовка к контрольным | Нет | Задания/конспекты можно использовать вручную | Нет отдельного исполняемого workflow контрольной, плана повторения, карточек/тренировки |
| B20 | Автоматизация школьного дня | Частично | Daily homework reminder и виджет | Bell/sound/DND/текущий урок на экране блокировки отсутствуют |
| B21 | Глубокая персонализация | Частично | Тема/акцент/язык/motion/haptics/цвет предмета | Нет полного школьного/типографского/фонового/планировочного набора настроек и preview |

## C. UI, motion, визуальные эффекты и доступность

| ID | Требование | Статус | Реализация / доказательство | Непокрытая часть / проверка |
|---|---|---|---|---|
| C01 | Настоящий AMOLED | Реализовано | `Theme.kt` background #000000; реальный первый screenshot | Последняя нейтральная палитра и все экраны ещё не отсмотрены |
| C02 | Светлая/системная тема | Реализовано, код | Complete Material color roles в `Theme.kt`, settings | Нет актуальных реальных light screenshots и контраста на всех состояниях |
| C03 | Целостная профессиональная дизайн-система | Частично | `docs/DESIGN.md`, typography/shapes/palette, 4 destinations | Независимый критик выявил FAB collision/первый запуск; «премиальный» уровень всех экранов не подтверждён |
| C04 | Индивидуально анимированные иконки | Реализовано, код | `Motion.kt`: clock/calendar/chart/book finite springs | Нет записи реальных interrupted/reduced-motion переходов |
| C05 | Живая пружинная физика | Частично | `Effects.kt` press squash/stretch; nav color/icon springs | Нужна шире интеграция в действия, переходы/перестановки; source наличие не доказывает физическое качество |
| C06 | Инерция/морфинг/перетаскивание/согласованность motion | Частично | Native scrolling; custom icon detail interpolation | Нет целостного проверенного motion всех экранов, drag timetable и morph transitions |
| C07 | Желе/эластичные поверхности | Частично | `lessonElastic`, `ElasticSurface` | Nav использует modifier; готовность остальных surfaces/прерываний не проверена |
| C08 | Локальные glass/blur/динамические обводки/отражения | Частично | `ElasticSurface` cached reflected border, API26 opaque fallback | Blur/AGSL/RenderEffect не используются; выбран restrained вариант, не считать весь перечень эффектов завершённым |
| C09 | Совместимость эффектов со старыми Android | Реализовано, код | Effects используют baseline graphicsLayer/Canvas | API26 visual/performance не проверены |
| C10 | Reduced motion и отсутствие idle loops | Частично | Настройка, spring snap, finite icon/press animations | Нет системного animator-scale и полного scan взаимодействий в runtime |
| C11 | Тактильная отдача | Частично | Toggle homework под настройкой haptics | Нет систематических haptics всех значимых действий и реального phone-test |
| C12 | Удобство пустых состояний | Частично | Реальные пустые Today/Library/Progress, нет seeded данных | Первый screenshot содержит перегруз пустыми секциями; root исправляет, результат не пересмотрен |
| C13 | Загрузка/ошибки/повтор | Частично | Busy indicator, editor retained on failure, AI/PDF error | Часть ошибок generic, нет общего database error/recovery/loading state и per-field grade guidance |
| C14 | Сохранение позиции/состояния | Частично | saveable date/tab/form, SaveableStateHolder, separate Planner list states | Undo и некоторые операции composition-owned; больших drafts/recreation/process death квалификации нет |
| C15 | Маленькие экраны и200% шрифт | Частично | Adaptive calendar control branch, scrollable chips, scalable time gutter | Нет реальных320/360dp200% screenshots всех экранов; header/nav/forms могут требовать исправлений |
| C16 | Планшеты/foldables/landscape | Частично | widthIn(max900dp) | Нет nav rail/two-pane/полной large-screen адаптации; UI не квалифицирован |
| C17 | TalkBack и семантика | Частично | Date full descriptions, tab selection, task check names, декоративные icons null | Switch labels settings/GPU и полные сценарии ещё не проверены TalkBack |
| C18 | Контраст/не только цвет | Частично | Neutral roles, textual overdue/grade labels | Нет числовой контрастной матрицы всех theme/accent-сочетаний и actual render проверки |
| C19 | Зоны нажатия48dp/одна рука | Частично | IconButtons, minimum calendar cells, nav targets, native controls | Не все кликабельные строки и overlays независимо измерены; FAB столкнулся с Add |
| C20 | Клавиатура/IME/Back/dirty discard | Частично | imePadding, scroll editor, BackHandler, discard dialog | Nested subject flow теряет/переиспользует draft; long form/keyboard runtime audit отсутствует |
| C21 | Русский/румынский/английский + auto locale | Реализовано, код | `Words`, system locale fallback, date format locale, preference override | Ручной inline localization, нет полноты переводов/новых экранов на реальном rendered UI |
| C22 | Длинные строки и диакритика | Частично | Wrap, input validation, Unicode editor test собран | Реальный Unicode UI-тест пока не запущен;200% и long text screenshot отсутствуют |

### Приоритетная корректировка дизайна после первого screenshot

`DESIGN_AUDIT.md` и `TASKS.md` фиксируют прямую корректировку пользователя и имеют приоритет над прежней концепцией `docs/DESIGN.md`. Прежняя зелёная палитра/четыре вкладки не являются одобренным дизайном.

| ID | Новое обязательное требование | Статус прохода1 | Доказательство / открытая часть |
|---|---|---|---|
| C23 | Монохромный AMOLED по умолчанию, цвет опционально | В переработке | Сверить новый Theme/preferences и actual screenshot; прежний зелёный screenshot не принят |
| C24 | Компактная точная композиция без oversized пустых hero | В переработке | Указано пользователем; не считать первый EmptyPanel качественным завершением |
| C25 | Отдельный круг меню слева + плавающая пилюля3 вкладок справа | В переработке | Прежний4-tab bar требуется заменить; Library/settings/add через меню |
| C26 | Finger-tracked indicator, пружины/желе/инерция/drag/release/cancel | Не проверено | Нужна новая исполняемая motion реализация и реальная запись; стандартный Material не считается достаточным |
| C27 | Локальное выборочное стекло с непрозрачным fallback | Не проверено | Требуются actual states контраста/старыхAPI/reduced-motion, без full-screen blur |
| C28 | Повторный анализ движения35-секундного видеореференса | Не проверено на этом проходе | Три static frame не доказывают исследование движения; результаты должна фиксировать design/motion команда |

## D. AI/ML и учебные инструменты

| ID | Требование | Статус | Реализация / доказательство | Непокрытая часть / проверка |
|---|---|---|---|---|
| D01 | Реальный локальный LLM-инференс | Частично | `AiProvider`/`MediaPipeProvider` вызывают native SDK, не templates | Нет выполненной генерации с совместимой моделью; API-path не равен квалифицированной функции |
| D02 | Интерфейс AI provider | Реализовано, код | `AiProvider : AutoCloseable`, один MediaPipe implementation | Другие engines/providers не реализованы |
| D03 | Безопасный импорт модели и управление | Частично | Bounded stream, hash, fsync, atomic move, old model retained, remove confirm | Model validity обнаруживается только при load; actual cancelled/corrupt import/device storage tests отсутствуют |
| D04 | Выбор модели по мощности устройства | Частично | User import, memory information, CPU/GPU;32bit limit | Нет device benchmark/автоподбора/каталога и проверенной матрицы моделей |
| D05 | Streaming/cancel/resource lifecycle | Частично | Session async APIs, executor, off-main cancel, scoped close | Нет фактической cancel latency/native failure/rotation инференса проверки |
| D06 | Квантование и оптимизация RAM/thermal | Частично | Совместимые quantized weights импортируются; bounded token/context sizes, unload | Нет converter/quantizer/hardware benchmark/thermal qualification |
| D07 | Локальный RAG | Частично | Новый lexical `NotesRetriever`, opt-in sources, token-aware trimming;6 отдельных unit-тестов по отчёту Agent07 | Нет semantic embeddings/vector search, PDF textbook retrieval; latest integrated build/test pending |
| D08 | Источники/качество/проверяемость ответов | Частично | Source-title/excerpts и prompt citations | Output citations/ответы/галлюцинации не проверены реальной моделью; нет автоматического grounded validation |
| D09 | OCR | Нет | Нет OCR engine | Латиница/кириллица/румынский OCR, crop/import/camera/error pipeline |
| D10 | Распознавание таблиц | Нет | — | Нет extraction/edit/validation/import timetable workflow |
| D11 | Мультимодальные модели/изображения | Нет | — | Text-only SDK workflow |
| D12 | Математические инструменты | Нет | — | Нет вычислителя/symbolic solver/проверки выражений |
| D13 | Внешние API с пользовательским ключом | Нет | — | Нет provider clients/ключей/Keystore/BYOK UI |
| D14 | AI по учебникам | Нет | PDF можно читать, но не извлекать в AI контекст | Нет extraction/chunk/index/citations по страницам |
| D15 | История AI/восстановление | Частично | Вопрос/ответ только ViewModel memory | Нет persisted conversations; process death теряет запрос/результат |
| D16 | Стоимость/приватность/лицензии моделей | Частично | Не bundled/downloaded, нет облачной отправки, UI status/docs | Для реального релиза нужен проверенный лицензированный model path и notice inventory |

## E. Android system, безопасность данных, выпуск

| ID | Требование | Статус | Реализация / доказательство | Непокрытая часть / проверка |
|---|---|---|---|---|
| E01 | Room, DataStore и надёжность локальных данных | Реализовано | FK/indexes, application singleton, transactional replace, settings corruption handler;7 Room и12 backup тестов прошли | Нет стресс/low disk/process-kill/DB corruption набора всех сценариев |
| E02 | Миграции без потери данных | Частично | Schema version1 exported, no destructive fallback | Изменений версии ещё не было; будущие Migration и реальные upgrade/downgrade тесты отсутствуют |
| E03 | Экспорт/импорт backup | Реализовано | Versioned JSON,10MiB/20k/table, strict primitive/ID/ref/depth validation, transaction | UI path новой preview версии не пройден; settings/model/files не включены |
| E04 | Проверяемый preview и восстановление после неудачного restore | Частично | Новый count preview + AtomicFile pre-restore snapshot + restorePrevious | Snapshot/recovery UI и disk-failure тесты ещё не выполнены; состояние операции rotation-sensitive |
| E05 | Переносимость резервных копий | Частично | Школьные записи переносимы | URI книг не переносимы между устройствами; actual files/model/settings не экспортируются |
| E06 | Приватность/безопасность файлов | Частично | internal DB, noBackup models/recovery, SAF permission, no hidden network | Plaintext export предупреждён, но без encryption; full permissions/dependency audit не завершён |
| E07 | API-key storage / Android Keystore | Нет | Нет ключей, поскольку online provider отсутствует | При реализации BYOK требуется Keystore protection, redaction, removal |
| E08 | Live Updates/progress-centric notifications | Нет | — | Новые системные APIs, permission/fallback/UI и device verification |
| E09 | AlarmManager/урочные звонки | Нет | — | Daily reminders используют WorkManager, это не bells |
| E10 | WorkManager и фоновые задания | Реализовано, код | `SchoolBackground`, unique periodic work, bounded retry, cancellation | Нет выполненного worker/reboot/permission/device теста |
| E11 | Homework notification opt-in и отказ | Частично | `SystemSettings`, permissionAPI33, notification-settings link, cancel unique work | Реальные denied/granted/channel-off/reboot tests не выполнены |
| E12 | DND/автоматизация звука | Нет | — | Нет notification policy flow/role-based current API implementation |
| E13 | Экран блокировки/AOD | Нет | Private/public reminder visibility не является AOD feature | Нет persistent current lesson/lockscreen workflow |
| E14 | Home-screen widget | Частично | RemoteViews widget с реальными DAO данными, refresh action,30min updates | Не установлен/не проверен на launcher, нет актуального screenshot, cached state/options/theme testing |
| E15 | Reboot/background ограничения | Частично | WorkManager обеспечивает платформенный persistent scheduling design | Force-stop/OEM background restrictions documented, но не device-qualified |
| E16 | Xiaomi HyperOS | Нет квалификации | Документированы ограничения | Нет реальных Xiaomi результатов |
| E17 | Smart Band9 Pro | Нет прямой интеграции | Документировано возможное companion forwarding | Нет device/band verification; не объявлять поддержкой прямого SDK |
| E18 | Git/версионирование | Частично | Git repository initialized, versionCode1/versionName0.1.0-dev | На срезе нет проверенного commit/release tag/history strategy |
| E19 | Gradle и воспроизводимая сборка | Частично | Pinned dependencies/tool versions; cached wrapper replaced+checksum by Release agent; debug build passed | Чистая checkout/CI/network rebuild и byte reproducibility ещё не выполнены |
| E20 | APK/подпись | Частично | Installable debug APK; explicit owner release-signing config, no debug fallback | Нет владелец-controlled public signing identity и проверенного signed release |
| E21 | GitHub Actions/Releases | Частично | `.github/workflows/android.yml`, `scripts/build.sh` существуют | Workflow не запущен; GitHub repository/publish/release не выполнялись |
| E22 | Менеджер обновлений | Нет | — | Нет package/signer/version verification, install session, failure/recovery workflow |
| E23 | Безопасный откат версии приложения | Нет | Data restore snapshot не является APK downgrade/update rollback | Нет compatible schema/app rollback design/test с подписью |
| E24 | APK security/SBOM/лицензия публикации | Частично | Shrink/minify release, no embedded keys; publication not attempted | No final dependency advisories/SBOM/notices/publication licence selection |
| E25 | Документация | Реализовано, evolving | DECISIONS, agent reports, architecture/design/security/system/release docs | Ledger отстаёт от фактических запусков; после финальных результатов нужна сверка всех claims |

## F. Проверки производительности, качества и мультиагентности

| ID | Требование | Статус | Доказательство | Открытая часть |
|---|---|---|---|---|
| F01 | Unit/integration tests | Частично проверено |24 прошедших XML-теста, real SQLite rollback/reopen;6 retrieval standalone по отчёту | New code verification, edge/network-off/storage/process-death расширение |
| F02 | UI tests | Частично |3 Compose instrumentation tests скомпилированы | Устройство execution/report пока отсутствуют |
| F03 | Offline реальный пользовательский день | Не проверено | Архитектура offline first | Сценарий airplane mode/reboot/timezone/notification/PDF/model не исполнен |
| F04 | Скорость запуска | Не проверено | Первая установка/launch прошла по parent evidence | Нет multiple-run cold/warm startup baseline/release measurements |
| F05 | FPS/плавность/recomposition | Не проверено | Draw-phase spring design/finite loops | Нет frame traces/jank measurements реальных сценариев |
| F06 | RAM/нагрев/батарея | Не проверено | Bounded model import/RAG, no ambient loop | Нет sustained device/model/worker battery run |
| F07 | Слабые устройства | Не проверено | API26-compatible code,4ABI | Нет real low-RAM/oldAPI qualification |
| F08 | Размер APK и адаптивные эффекты | Частично | First universal debug APK ~69MiB, all4ABI; effects can snap | Нет измеренного minified release size, adaptive quality policy/device test |
| F09 | Независимый дизайн-аудит | Частично | Agent13 inspected actual screenshot/reference, reports concrete FAB collision | Нужен второй аудит актуальных populated/light/200%/motion states |
| F10 | Матрица полноты | Реализовано, проход1 | Этот файл, фактические source/test evidence | Нужен проход2 на финальном дереве |
| F11 | Настоящие специализированные агенты | Частично выполнено | Реальные dispatches и specialist-written files в истории/`docs/agent-NN.md` | Не все минимальные проходы закончены; не заменять последовательной ролью без отметки |
| F12 | Ledger фактических запусков | Частично | AGENT_LEDGER существует и не выдумывает rejected launches | Нужна актуализация successful05/06/08/09/12/13/14 и AI pass2, task IDs/files/checks/final polish |
| F13 | Каждый специалист минимум2 прохода | Не выполнено |01 и07 documented2;03 documented2 |02,04,05,06,08,09,11,12,13,14 ещё не имеют2 verified substantive passes;10/15 на срезе ещё не исследованы как completed dispatch |
| F14 | Designer/Motion/Effects минимум3 | Не выполнено |03=2,04=1,05=1 по actual reports | Требуемые последующие implementation/visual/interaction passes |
| F15 | Независимые аудиторы промежуточно+финально | Не выполнено |QA09/security11/critic13/completeness14 first passes | Финальные аудиты не проведены |
| F16 | Excellence Supervisor throughout+final | Не выполнено на срезе | Нет `docs/agent-15.md` | Реальный independent supervisor и исправление release blockers |
| F17 | Экономная оркестрация/0$ | Частично выполнено | Не более3 специалистов+root; separate file ownership | Была реальная concurrent Gradle collision, root централизовал сборки; не скрывать её |
| F18 | Нет выдуманных тестов/фиктивной готовности | Выполнено в аудите | Статусы отделяют source/build/runtime/model | Дальнейшие final claims должны совпасть с отчётами, а не только количеством кода |

## Что блокирует публичный релиз

1. Функциональные пробелы B06/B14/B19, D09–D14, E08–E09/E12–E17/E22–E23 остаются явными обязательными требованиями, а не исключениями из объёма.
2. Реальный локальный model inference, UI instrumentation, актуальные визуальные/motion passes и low-end/API26/OEM qualification не подтверждены.
3. Независимые final audits и требуемые минимальные участия агентов ещё не завершены.
4. Подпись, обновления/откат, data portability/recovery qualification и public release workflow ещё не доведены.
5. На срезе остались конкретные UX/lifecycle defects: FAB overlap, общий Today/Planner date, nested draft switching, ephemeral Undo и большие saved-state drafts. Исправления следует проверять по новому дереву и новым evidence; не считать их устранёнными по намерению.

Эта матрица не запрещает продолжать реализацию и доставлять проверяемую development-сборку. Она запрещает объявлять весь мастер-спек готовым по факту первой успешной сборки или числа созданных файлов. Финальный проход Agent14 должен обновить статусы после интеграционных результатов, включая исправленные пункты, и сохранить открытые обязательства.

## Lesson 7 delta, 2026-11-29

| Requirement | Implementation and verification status |
|---|---|
| SDK 36 | Restored Gradle toolchain. Earlier checkpoint ran on Android 15. Parallel addition of API 36 test image completed on the separate data partition. |
| Dock | Automated drag, reduced-motion click behavior and Romanian 200% targets passed at the earlier Android 15 checkpoint. The recording shows the indicator following manual drag and settling on release. |
| Ordinary calculator | BigDecimal parser with operation precedence and bounded syntax. Checkpoint UI and JVM tests passed. Persistent history is in the follow-on build. |
| PDF | Full-screen native reader. Text note PDF export and Unicode multi-page PDF verification passed on Android 15. SAF provider and chooser coverage remains partial. |
| Backup and data integrity | Existing preview/recovery retained. Room migration v1→v2 and v1 backup import have executable regressions. Compact compatible output for weekly-only data, v2 for teacher/alternating entries. |
| Timetable | Shared A/B recurrence in planner and widget and optional teacher field. Date overrides, cancellations, holidays and shortened days remain open. |
| Grade journal | Date range and normalized simple average added alongside existing weighted average, subject filters and journal. Chart history and fuller assessment metadata remain open. |
| AI Engine | Direct menu entry. R8 retained JNI callback in earlier release checkpoint. Real-model inference, provider and multimodal qualification remain open. |
| Lesson Wear | Android acceptance precedes wearable development. Device-specific communication, packaging and physical validation remain open. |
