# Android system integration

## Implemented first pass — 2026-11-28

- `app.lesson.system.SystemSettings()` provides an explicit opt-in for daily homework reminders. Android13+ notification permission is requested only when enabling. Denied/disabled notifications offer a direct system-settings action. Disabling cancels unique work and the active reminder.
- `SchoolReminders` creates one WorkManager periodic task, initially near the next local18:00 and repeated every24h. No exact alarm permission, foreground service or wake lock code is added by Lesson. WorkManager itself manages its required platform components. Android can defer delivery; this is stated in the UI. Changes in timezone/DST may shift the approximate local delivery time until re-enabled; no exact-time promise is made.
- `HomeworkReminderWorker` reads actual Room assignments that are incomplete and due by tomorrow, including overdue work. It posts at most once per local calendar day, with a private lockscreen version and generic public content. Zero due assignments cancel a stale notification. Retries are bounded and cancellations propagate.
- `LessonWidget` is a home-screen RemoteViews widget. A background worker reads subjects, same-day active/next lesson and due tasks from Room. The displayed update timestamp makes cached state visible. It offers manual refresh and opens Lesson. Platform periodic updates are every30min; no second continuously-running background loop. Schoolwork changes require refresh or the next platform update. It does not advertise lockscreen/AOD support.
- All pending intents are explicit and immutable. No broadcasts expose school data. The receiver is not exported. Default widget style is a high-contrast dark surface; automatic appearance/accent synchronisation is pending.

Root integration required: dependency `androidx.work:work-runtime-ktx:2.9.1` and call `SystemSettings()` inside SettingsScreen. Manifest declarations (notification permission and widget receiver) are already added.

## Compatibility boundaries

Reminders persist through ordinary process death/reboot using WorkManager. Force-stop, disabled notifications, vendor battery restrictions and disabled app background work can prevent delivery. The UI does not claim otherwise. HyperOS-specific device testing remains outstanding. Xiaomi Smart Band9 Pro can only receive forwarded Lesson notifications when its companion app, permissions and connection allow it; there is no direct band SDK integration. Live Updates/progress-centric notifications, DND/sound automation, AlarmManager bells, lockscreen and AOD features are still unimplemented requirements.

## Primary references

- https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work — periodic scheduling is inexact and constrained by Android;15min minimum.
- https://developer.android.com/develop/ui/views/appwidgets/advanced — widget periodic updates have30min minimum and long operations belong in background workers.
- https://developer.android.com/develop/ui/compose/notifications/notification-permission — Android13 notification runtime permission.
- https://www.mi.com/global/support/faq/details/KA-515585/ — Xiaomi documents Mi Fitness notification mirroring and permission requirements.
- https://www.mi.com/global/support/faq/details/KA-515543/ — Band9 Pro forwarded notifications require phone connection and companion background permissions.

No device-delivery, reboot, vendor or band validation is claimed in first pass. Root owns centralized Gradle verification.
