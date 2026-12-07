package app.lesson.alarmless

import android.content.Context
import app.lesson.ui.Words
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale

internal class AlarmWords(private val words: Words) {
    fun t(en: String, ru: String, ro: String) = words.t(en, ru, ro)

    val alarm get() = t("Alarm", "Будильник", "Alarmă")
    val ringing get() = t("Alarm ringing", "Будильник звонит", "Alarma sună")
    val snooze get() = t("Snooze", "Отложить", "Amână")
    val stop get() = t("Stop alarm", "Остановить будильник", "Oprește alarma")
    val reminder get() = t("Study reminder", "Учебное напоминание", "Memento de studiu")
    val ringChannel get() = t("AlarmLess ringing", "Звонки AlarmLess", "Alarme AlarmLess")
    val reminderChannel get() = t("AlarmLess study reminders", "Учебные напоминания AlarmLess", "Mementouri de studiu AlarmLess")
    val cards get() = t("LessCards review", "Повторение LessCards", "Recapitulare LessCards")
    val deck get() = t("Deck", "Колода", "Pachet")
    val repeat get() = t("Repeat", "Повтор", "Repetare")
    val confirm get() = t("Confirm", "Подтвердить", "Confirmă")
    val edit get() = words.edit
    val cancel get() = words.cancel
    val save get() = words.save
    val unavailable get() = t("This alarm action is no longer available.", "Это действие с будильником больше недоступно.", "Această acțiune pentru alarmă nu mai este disponibilă.")
    val allDecks get() = t("All decks", "Все колоды", "Toate pachetele")
    val allSubjects get() = t("All subjects", "Все предметы", "Toate disciplinele")
    val locale: Locale get() = Locale.forLanguageTag(words.language)

    fun mode(name: String): String = when (name) {
        AlarmMode.CARDS.name -> cards
        AlarmMode.REMINDER.name -> reminder
        else -> t("Standard alarm", "Обычный будильник", "Alarmă standard")
    }

    fun dates(alarm: AlarmLessEntity): String = when (alarm.daysMask) {
        0 -> alarm.dateEpochDay?.let { date(LocalDate.ofEpochDay(it)) }.orEmpty()
        AlarmTime.DAILY -> t("Every day", "Ежедневно", "Zilnic")
        AlarmTime.WEEKDAYS -> t("Weekdays", "По будням", "În zilele lucrătoare")
        else -> (1..7).filter { alarm.daysMask and AlarmTime.dayBit(it) != 0 }
            .joinToString(" · ") { day(it) }
    }

    fun change(status: AlarmChangeStatus): String = when (status) {
        AlarmChangeStatus.SCHEDULED -> t("Alarm scheduled", "Будильник запланирован", "Alarmă programată")
        AlarmChangeStatus.SAVED -> t("Alarm saved", "Будильник сохранён", "Alarmă salvată")
        AlarmChangeStatus.ACCESS_REQUIRED -> t(
            "Alarm saved. Grant Android access to schedule it.",
            "Будильник сохранён. Разрешите планирование будильников в Android.",
            "Alarma a fost salvată. Acordă acces în Android pentru a o programa.",
        )
        AlarmChangeStatus.CONFLICT -> unavailable
        AlarmChangeStatus.INVALID -> t(
            "Review the time, date and study settings.",
            "Проверьте время, дату и настройки учебного режима.",
            "Verifică ora, data și setările de studiu.",
        )
    }

    fun date(value: LocalDate): String = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(value)
    fun day(iso: Int): String = DayOfWeek.of(iso).getDisplayName(TextStyle.SHORT, locale)

    companion object {
        @Volatile var language = "system"
        fun device(context: Context): AlarmWords = AlarmWords(Words(if (language == "system") {
            context.resources.configuration.locales[0]?.language ?: Locale.getDefault().language
        } else language))
    }
}
