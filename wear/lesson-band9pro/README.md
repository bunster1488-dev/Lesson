# Lesson Wear · Xiaomi Smart Band 9 Pro CN

Use ordinary Lesson on Android and the direct Lesson RPK on the band. Both use `app.lesson` and must have matching signing certificates. Set up the connection in **Lesson → LessWear** after pairing in Mi Fitness. [Connection and verification](../../docs/Wear/SCHEDULE_SYNC.md)

## LessWear 0.2.57

The clock opens immediately. In Timetable, scroll through lessons for the selected day and use the arrows to change days. The clock progress bar updates between lesson boundaries. The saved AI question resumes once the phone confirms the chat context, with the original request and thread IDs.

## LessWear 0.2.47

The launcher renders the local time and destinations independently of the clock and phone modules. Open **Clock** for the full clock, saved lesson and phone connection, or go directly to **Timetable** or **Alerts**. XMS and saved schedule parsing do not run on the first screen. The direct package keeps its original signature and data.

If the firmware reboots even on the first screen, a separate **Lesson Test** package can isolate a minimal Vela launch. It declares no native modules and does not replace Lesson. Report whether the reboot happens at the app icon, after opening Clock, or when connecting the phone.

## LessWear 0.2.46

The clock starts with local time, appearance, and the last saved timetable before any connection. Tap **Connect phone** on the clock to enable timetable sync, queued chat, and phone signals for the current app session. Connection status comes from Xiaomi XMS. The selected sections can also connect independently. A fresh app process starts offline so opening the clock never automatically retries a firmware-level connection failure.

## LessWear 0.2.44

The watch updates the countdown every second and reuses the current timetable day and lesson or break until the relevant boundary. A new schedule, a clock change, or returning to the clock refreshes the display.

## LessWear 0.2.43

The watch clock shows the time in white and the date in light gray on a black header, including when the phone uses Light mode. The countdown and controls follow the synced watch palette.

## LessWear 0.2.42

The timetable opens on the current day and preserves the selected date during sync. The day selector and bottom actions sit outside the lesson list. Hold a school lesson to change its order or delete it, and hold an extra class to delete it. The confirmation identifies whether the whole repeating series will be removed. Extra-class deletion requires Lesson 8.108 or later on Android and a fresh timetable synced with editing enabled.

The clock and date share the screen background. The countdown recalculates from the current time on each tick and after returning to the clock. A cached timetable can be shown before the connection opens.

## LessWear 0.2.41

The clock shows the time in the upper-right corner. The larger countdown sits above the current subject and room and shows the time left in class or before the next class. When the day is over or there are no classes, the card shows the day status. Hold the time or swipe up three times to open AI.

## LessWear 0.2.40

The clock uses the phone accent on the time and timetable button, with tinted panels and accented navigation. The time's long-press and the three upward swipes still open AI. The clock, lesson card, footer and press feedback use short animations. Progress animates only during consecutive ticks of the same lesson or break. Reduced Motion disables these effects.

## LessWear 0.2.39

The main clock uses the phone accent for the time and AI shortcut, with a mint fallback. Tap AI to open the chat or tap the next lesson to open the timetable. The next lesson shows a synced room when available and long countdowns show hours, minutes and seconds. A short reveal, press feedback and progress motion respect the phone's Reduced Motion setting.

## LessWear 0.2.38

Swipe from left to right on the main Lesson clock to close the app. The system Back action on that screen closes it too. In-app screens keep their back navigation. Three quick upward swipes on the clock still open the AI menu.

## LessWear 0.2.37

The direct build uses `app.lesson` and the ordinary Lesson APK. Older compatible builds used the separate `app.lesson.wearxms` package.

From **Signals**, the band can create one-time alarms and reminders. In **Notes → LessCards**, it can add a card to an existing or new deck when the corresponding phone permissions are enabled. The AI menu uses the current lesson and indexed homework paragraphs. Its source button can open the original PDF page on the band.

In 0.2.33, hold a timetable row to edit an eligible lesson or extra class. For a recurring extra class, start and end change for the selected weekday. Editing the name changes the series. The separate Study shelf receives the last explicitly shared notes, TXT/Markdown text, or compressed photos. Android confirms a transfer after the band saves the shelf and returns its receipt. An explicit share requests the Study page through Xiaomi XMS. A pending shelf can be delivered again when the receiver becomes available.

0.2.29 refreshes the clock, timetable, and AI chat for the Band 9 Pro, adds Study from the clock, and lets you request timetable edits through the phone. 0.2.28 fixes the symbols keyboard. 0.2.27 added separate wrist-created chats and on-band text entry. The 0.2.24 hardware run verified timetable and diagnostics. Lesson XMS uses `app.lesson.wearxms` on Android and Vela, while offline 0.2.18 uses `app.lesson`. Install the matching Android companion alongside standard Lesson. To receive the timetable, open **Расписание → Включить обмен** and stay on the timetable while refreshing on Android. The timetable wraps long titles and shows the room on its own line. It shows whether the watch is waiting for the phone or has saved a timetable and displays the local XMS send result for the reply.

**Расписание → Проверка связи → Начать** opens a separate manual diagnostic page. It expects a synthetic PING and the exact test text `Lesson link test` from the Android **Проверить связь (PING)** action. To resume timetable transfer, return to the timetable.

## Wrist layout

The clock keeps time, the current class, its remaining time, and the next class above the navigation buttons. The dated timetable shows room names, extra lessons, approximate times, and school-day changes. If edits are enabled in LessWear on the phone, hold an editable lesson to open it or tap **+ Class** to add a lesson. The phone validates recurring timetable edits before saving them.

Timetable sync carries the phone's light, dark or AMOLED theme, accent, language and reduced-motion setting. The watch adjusts accent contrast on its local surfaces and uses the native system font. An isolated AIoT Toolkit 2.0.5 build packaged a local TTF and emitted a font-face record. Xiaomi's public text-component reference leaves font family undocumented, and custom-font rendering on Band 9 Pro firmware awaits physical verification. [Xiaomi Vela text component](https://iot.mi.com/vela/quickapp/en/components/basic/text.html)

## Wear AI Chat

Enable Wear AI Chat in **LessWear** in ordinary Lesson on Android. On the band, open **AI** and tap an AI command. Lesson starts its receiver automatically, and the band connects without opening a conversation. Lesson reads school data and runs AI on the phone. Cloud AI requires its own Wear opt-in and a configured phone provider.

The band saves one pending command for up to two hours and retries the same request when the phone becomes available while a connected section such as Chat or Timetable is visible. It also resumes on reopening Lesson Wear after the band app was closed. The phone replays a completed request for up to 24 hours without repeating generation. The band saves a received answer for two minutes and restores it only after confirming the same Wear chat on the phone. Disabling or resetting Wear chat revokes replies in the previous context. Timetable sync can continue while Chat is open.

**New chat** creates a separate conversation on the band. Use the grouped keyboard, the nine-key keypad or an editable starter. The nine-key keypad opens the letter chooser just above the selected row. Both keyboards support English, Russian (including ё) and Romanian (including ă, â, î, ș and ț). You can switch languages and layouts while typing. Review the text before sending. The band accepts up to 120 UTF-16 units and 360 UTF-8 bytes of text in one question.

Once a new chat is active, **Write a question** and the quick commands continue it. The watch resumes the last active chat after reopening. Use **Daily chat** to return to the original conversation. Earlier independent chats are available in **AI Chat → Watch chats** on Android.

Use the direct RPK with the matching Android Lesson build. For physical acceptance, generate a real answer with the phone screen off, send questions with both layouts, and verify that two chats appear separately on Android. Queue a question with Bluetooth unavailable, and check that the same request and chat resume after reconnect. Repeat with the band app closed and reopened, then sync a new timetable revision while Chat is visible. An Android Force Stop or a fully closed band app needs the owner to reopen the app.

The keyboards use Vela's application components. Xiaomi documents [an app-rendered input method](https://iot.mi.com/vela/quickapp/en/guide/developer-materials/extension-components.html) and lists the Band 9 Pro as unsupported for [Vela audio recording](https://iot.mi.com/vela/quickapp/en/features/system/record.html).

The [physical test procedure](../../docs/Wear/README.md) records the installation pair, the logs to collect, the hardware status and the earlier reboot observations. 0.2.18 remains the offline diagnostic for comparison.

## Local checks

```sh
npm ci
npm test
npm run build
```

The package and JavaScript tests verify the local build and its finite-state logic. A successful physical test requires matching PONG and ACK results on the phone and the received test text on the band.
