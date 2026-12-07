package app.lesson.alarmless

import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import org.json.JSONArray
import org.json.JSONObject

sealed interface AlarmToolCall {
    data object ListAlarms : AlarmToolCall
    data class ProposeAlarm(val alarm: AlarmLessEntity) : AlarmToolCall
    data class UpdateAlarm(val alarmId: String, val revision: Long, val patch: AlarmToolPatch) : AlarmToolCall
    data class ConfigureAlarmLearningMode(val alarmId: String, val revision: Long, val patch: AlarmToolPatch) : AlarmToolCall
    data class EnableAlarm(val alarmId: String, val revision: Long) : AlarmToolCall
    data class DisableAlarm(val alarmId: String, val revision: Long) : AlarmToolCall
    data class ProposeDeleteAlarm(val alarmId: String, val revision: Long) : AlarmToolCall
    data class SnoozeAlarm(val alarmId: String, val occurrenceId: String) : AlarmToolCall
}

data class AlarmToolPatch internal constructor(
    internal val minuteOfDay: Int? = null,
    internal val dateEpochDay: Long? = null,
    internal val daysMask: Int? = null,
    internal val title: String? = null,
    internal val mode: String? = null,
    internal val deckId: Long? = null,
    internal val subjectId: Long? = null,
    internal val clearDeck: Boolean = false,
    internal val clearSubject: Boolean = false,
    internal val cardCount: Int? = null,
    internal val cardSelection: String? = null,
    internal val requireCorrect: Boolean? = null,
    internal val reminder: String? = null,
    internal val snoozeMinutes: Int? = null,
) {
    internal fun apply(alarm: AlarmLessEntity): AlarmLessEntity = alarm.copy(
        minuteOfDay = minuteOfDay ?: alarm.minuteOfDay,
        dateEpochDay = when { dateEpochDay != null -> dateEpochDay; daysMask != null -> null; else -> alarm.dateEpochDay },
        daysMask = when { dateEpochDay != null -> 0; daysMask != null -> daysMask; else -> alarm.daysMask },
        title = title ?: alarm.title,
        mode = mode ?: alarm.mode,
        fullScreen = alarm.fullScreen || (mode == AlarmMode.CARDS.name && alarm.mode != AlarmMode.CARDS.name),
        deckId = if (clearDeck) null else deckId ?: alarm.deckId,
        subjectId = if (clearSubject) null else subjectId ?: alarm.subjectId,
        cardCount = cardCount ?: alarm.cardCount,
        cardSelection = cardSelection ?: alarm.cardSelection,
        requireCorrect = requireCorrect ?: alarm.requireCorrect,
        reminder = reminder ?: alarm.reminder,
        snoozeMinutes = snoozeMinutes ?: alarm.snoozeMinutes,
    )
}

object AlarmToolCodec {
    const val instructions = """
    When proposing or inspecting a Lesson alarm, return an ALARM_TOOL block in blocks. Use at most one alarm tool block per answer. Fields are kind: "ALARM_TOOL" and operation: one of the following exact names.
    listAlarms: no additional fields. The application will look up existing alarms.
    proposeAlarm: settings object with time and exactly one of date or days; other settings are optional.
    updateAlarm or configureAlarmLearningMode: alarmId, revision, settings object with only the requested changes. configureAlarmLearningMode takes learning settings only.
    enableAlarm, disableAlarm or proposeDeleteAlarm: alarmId and revision.
    snoozeAlarm: alarmId and occurrenceId copied from an active occurrence.
    Settings fields: time (24-hour HH:mm), date (YYYY-MM-DD for a one-time alarm), days (number array using Monday=1 to Sunday=7; all seven means daily), title, mode (NORMAL, CARDS or REMINDER), deckId (known positive integer or null to clear), subjectId (known positive integer or null to clear), cardCount (1–20), cardSelection (DUE, RANDOM or DIFFICULT), requireCorrect (boolean), reminder (text), snoozeMinutes (1–60).
    Copy target IDs, revision, deck IDs and subject IDs from the supplied facts exactly. Respect existing sleep and lesson time. Use the provided date and time zone. For a request with a clock time and no repetition, propose the next occurrence as a one-time alarm. Clarify an unspecified or ambiguous clock time or alarm target. Omit unrelated settings. For REMINDER set reminder text or use a known deck or subject. Do not say the operation happened before the application confirms it.
    """

    private val clock = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
    private val allowedSettings = setOf(
        "time", "date", "days", "title", "mode", "deckId", "subjectId", "cardCount", "cardSelection", "requireCorrect", "reminder", "snoozeMinutes",
    )
    private val learningSettings = setOf("mode", "deckId", "subjectId", "cardCount", "cardSelection", "requireCorrect", "reminder")

    fun decode(block: JSONObject): AlarmToolCall? = runCatching {
        require(block.string("kind", 30) == "ALARM_TOOL")
        val operation = block.string("operation", 40)
        val allowed = when (operation) {
            "listAlarms" -> emptySet()
            "proposeAlarm" -> setOf("settings")
            "updateAlarm", "configureAlarmLearningMode" -> setOf("alarmId", "revision", "settings")
            "enableAlarm", "disableAlarm", "proposeDeleteAlarm" -> setOf("alarmId", "revision")
            "snoozeAlarm" -> setOf("alarmId", "occurrenceId")
            else -> error("Unknown operation")
        }
        require(block.keys().asSequence().toSet() == (allowed + "kind" + "operation"))
        when (operation) {
            "listAlarms" -> AlarmToolCall.ListAlarms
            "proposeAlarm" -> {
                val settings = block.getJSONObject("settings")
                require(settings.has("time") && (settings.has("date") xor settings.has("days")))
                val alarm = patch(settings, allowedSettings).apply(AlarmLessEntity())
                require(validAlarmStructure(alarm))
                AlarmToolCall.ProposeAlarm(alarm)
            }
            "updateAlarm" -> AlarmToolCall.UpdateAlarm(block.id("alarmId"), block.revision(), patch(block.getJSONObject("settings"), allowedSettings))
            "configureAlarmLearningMode" -> AlarmToolCall.ConfigureAlarmLearningMode(block.id("alarmId"), block.revision(), patch(block.getJSONObject("settings"), learningSettings))
            "enableAlarm" -> AlarmToolCall.EnableAlarm(block.id("alarmId"), block.revision())
            "disableAlarm" -> AlarmToolCall.DisableAlarm(block.id("alarmId"), block.revision())
            "proposeDeleteAlarm" -> AlarmToolCall.ProposeDeleteAlarm(block.id("alarmId"), block.revision())
            "snoozeAlarm" -> AlarmToolCall.SnoozeAlarm(block.id("alarmId"), block.id("occurrenceId"))
            else -> error("Unknown operation")
        }
    }.getOrNull()

    internal fun encodeAlarm(alarm: AlarmLessEntity): JSONObject = JSONObject()
        .put("id", alarm.id).put("revision", alarm.revision).put("enabled", alarm.enabled)
        .put("title", alarm.title).put("time", LocalTime.of(alarm.minuteOfDay / 60, alarm.minuteOfDay % 60).format(clock))
        .put("mode", alarm.mode).put("deckId", alarm.deckId ?: JSONObject.NULL).put("subjectId", alarm.subjectId ?: JSONObject.NULL)
        .put("cardSelection", alarm.cardSelection).put("cardCount", alarm.cardCount).put("requireCorrect", alarm.requireCorrect)
        .put("snoozeMinutes", alarm.snoozeMinutes).apply {
            val day = alarm.dateEpochDay
            if (day != null) put("date", LocalDate.ofEpochDay(day).toString())
            else put("days", JSONArray((1..7).filter { alarm.daysMask and AlarmTime.dayBit(it) != 0 }))
        }

    private fun patch(settings: JSONObject, allowed: Set<String>): AlarmToolPatch = with(settings) {
        val keys = keys().asSequence().toSet()
        require(keys.isNotEmpty() && allowed.containsAll(keys) && !(has("date") && has("days")))
        val time = optionalString("time", 5)?.also { require(it.matches(Regex("(?:[01][0-9]|2[0-3]):[0-5][0-9]"))) }
            ?.let { LocalTime.parse(it, clock) }?.let { it.hour * 60 + it.minute }
        val date = optionalString("date", 10)?.let { LocalDate.parse(it).toEpochDay() }?.also { require(it in AlarmTime.dateRange) }
        val mask = if (has("days")) {
            val list = getJSONArray("days")
            require(list.length() in 1..7)
            val days = (0 until list.length()).map { numericLong(list.get(it), 1..7L).toInt() }
            require(days.distinct().size == days.size)
            days.fold(0) { bits, day -> bits or AlarmTime.dayBit(day) }
        } else null
        AlarmToolPatch(
            minuteOfDay = time, dateEpochDay = date, daysMask = mask,
            title = optionalString("title", 120),
            mode = optionalString("mode", 12)?.also { value -> require(AlarmMode.entries.any { it.name == value }) },
            deckId = optionalLong("deckId", 1..MAX_ID), subjectId = optionalLong("subjectId", 1..MAX_ID),
            clearDeck = has("deckId") && isNull("deckId"), clearSubject = has("subjectId") && isNull("subjectId"),
            cardCount = if (has("cardCount")) numericLong(get("cardCount"), 1..20L).toInt() else null,
            cardSelection = optionalString("cardSelection", 12)?.also { value -> require(AlarmCardSelection.entries.any { it.name == value }) },
            requireCorrect = if (has("requireCorrect")) get("requireCorrect") as Boolean else null,
            reminder = optionalString("reminder", 4_000),
            snoozeMinutes = if (has("snoozeMinutes")) numericLong(get("snoozeMinutes"), 1..60L).toInt() else null,
        )
    }

    private fun JSONObject.id(name: String) = string(name, 36).also { require(isAlarmId(it)) }
    private fun JSONObject.revision() = numericLong(get("revision"), 1..MAX_ID)
    private fun JSONObject.string(name: String, limit: Int) = (get(name) as String).also { require(it.length <= limit) }
    private fun JSONObject.optionalString(name: String, limit: Int) = if (has(name)) string(name, limit) else null
    private fun JSONObject.optionalLong(name: String, range: LongRange) = if (!isNull(name)) numericLong(get(name), range) else null
    private fun numericLong(value: Any, range: LongRange): Long {
        require(value is Int || value is Long)
        return (value as Number).toLong().also { require(it in range) }
    }

    private const val MAX_ID = 9_007_199_254_740_991L
}
