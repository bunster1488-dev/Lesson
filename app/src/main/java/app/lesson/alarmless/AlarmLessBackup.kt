package app.lesson.alarmless

import android.content.Context
import app.lesson.data.BackupData
import org.json.JSONArray
import org.json.JSONObject

internal object AlarmLessBackup {
    data class Snapshot(val alarms: List<AlarmLessEntity>, val links: List<AlarmDeckSubjectEntity>)

    suspend fun encode(context: Context, school: BackupData): JSONObject = encode(AlarmLessStore.get(context).backupSnapshot(), school)

    internal fun encode(snapshot: Snapshot, school: BackupData): JSONObject {
        val deckIds = school.lessCardsDecks.mapTo(hashSetOf()) { it.id }
        val subjectIds = school.subjects.mapTo(hashSetOf()) { it.id }
        val links = snapshot.links.filter { it.deckId in deckIds && it.subjectId in subjectIds }
        val linkByDeck = links.associate { it.deckId to it.subjectId }
        val alarms = snapshot.alarms.map { original ->
            val subject = original.subjectId?.takeIf { it in subjectIds }
            val deck = original.deckId?.takeIf { it in deckIds && (subject == null || linkByDeck[it] == subject) }
            val sound = if (original.sound == AlarmSound.CUSTOM.name) AlarmSound.SYSTEM.name else original.sound
            val invalidReminder = original.mode == AlarmMode.REMINDER.name && original.reminder.isBlank() && deck == null && subject == null
            original.copy(
                deckId = deck, subjectId = subject, sound = sound, soundUri = null,
                enabled = original.enabled && !invalidReminder,
            )
        }
        require(alarms.size <= MAX_ALARMS && links.size <= MAX_LINKS)
        return JSONObject().put("version", 1).put("alarms", JSONArray(alarms.map(::encodeAlarm)))
            .put("deckSubjects", JSONArray(links.map { JSONObject().put("deckId", it.deckId).put("subjectId", it.subjectId) }))
    }

    fun decode(json: JSONObject, school: BackupData): Snapshot {
        require(json.keys().asSequence().toSet() == setOf("version", "alarms", "deckSubjects") && json.long("version", 1L..1L) == 1L)
        val deckIds = school.lessCardsDecks.mapTo(hashSetOf()) { it.id }
        val subjectIds = school.subjects.mapTo(hashSetOf()) { it.id }
        val links = json.getJSONArray("deckSubjects").objects(MAX_LINKS).map { item ->
            require(item.keys().asSequence().toSet() == setOf("deckId", "subjectId"))
            val deckId = item.long("deckId", ID_RANGE)
            val subjectId = item.long("subjectId", ID_RANGE)
            require(deckId in deckIds && subjectId in subjectIds)
            AlarmDeckSubjectEntity(deckId, subjectId)
        }
        require(links.distinctBy { it.deckId }.size == links.size)
        val linkByDeck = links.associate { it.deckId to it.subjectId }
        val alarms = json.getJSONArray("alarms").objects(MAX_ALARMS).map { item ->
            val alarm = readAlarm(item)
            require(alarm.deckId == null || alarm.deckId in deckIds)
            require(alarm.subjectId == null || alarm.subjectId in subjectIds)
            require(alarm.deckId == null || alarm.subjectId == null || linkByDeck[alarm.deckId] == alarm.subjectId)
            alarm
        }
        require(alarms.distinctBy { it.id }.size == alarms.size)
        return Snapshot(alarms, links)
    }

    suspend fun restore(context: Context, snapshot: Snapshot) = AlarmLessStore.get(context).restoreBackup(snapshot)

    private fun encodeAlarm(alarm: AlarmLessEntity) = JSONObject()
        .put("id", alarm.id).put("enabled", alarm.enabled).put("title", alarm.title)
        .put("minuteOfDay", alarm.minuteOfDay).put("date", alarm.dateEpochDay ?: JSONObject.NULL).put("daysMask", alarm.daysMask)
        .put("mode", alarm.mode).put("deckId", alarm.deckId ?: JSONObject.NULL).put("subjectId", alarm.subjectId ?: JSONObject.NULL)
        .put("selection", alarm.cardSelection).put("count", alarm.cardCount).put("correct", alarm.requireCorrect)
        .put("reminder", alarm.reminder).put("sound", alarm.sound).put("vibrate", alarm.vibrate)
        .put("volume", alarm.volumePercent).put("snooze", alarm.snoozeMinutes).put("fullScreen", alarm.fullScreen)

    private fun readAlarm(item: JSONObject): AlarmLessEntity = with(item) {
        require(keys().asSequence().toSet() == ALARM_FIELDS)
        val alarm = AlarmLessEntity(
            id = string("id", 36), enabled = bool("enabled"), title = string("title", 120),
            minuteOfDay = long("minuteOfDay", 0L..1439L).toInt(), dateEpochDay = optionalLong("date", AlarmTime.dateRange),
            daysMask = long("daysMask", 0L..127L).toInt(), mode = string("mode", 12),
            deckId = optionalLong("deckId", ID_RANGE), subjectId = optionalLong("subjectId", ID_RANGE),
            cardSelection = string("selection", 12), cardCount = long("count", 1L..20L).toInt(), requireCorrect = bool("correct"),
            reminder = string("reminder", 4_000), sound = string("sound", 12), vibrate = bool("vibrate"),
            volumePercent = long("volume", 0L..100L).toInt(), snoozeMinutes = long("snooze", 1L..60L).toInt(), fullScreen = bool("fullScreen"),
        )
        require(alarm.sound != AlarmSound.CUSTOM.name && validAlarmStructure(alarm))
        alarm
    }

    private fun JSONArray.objects(limit: Int): List<JSONObject> {
        require(length() <= limit)
        return List(length()) { getJSONObject(it) }
    }

    private fun JSONObject.string(name: String, limit: Int) = (get(name) as String).also { require(it.length <= limit) }
    private fun JSONObject.bool(name: String) = get(name) as Boolean
    private fun JSONObject.optionalLong(name: String, range: LongRange) = if (isNull(name)) null else long(name, range)
    private fun JSONObject.long(name: String, range: LongRange): Long {
        val value = get(name)
        require(value is Int || value is Long)
        return (value as Number).toLong().also { require(it in range) }
    }

    private const val MAX_ALARMS = 500
    private const val MAX_LINKS = 10_000
    private val ID_RANGE = 1L..9_007_199_254_740_991L
    private val ALARM_FIELDS = setOf("id", "enabled", "title", "minuteOfDay", "date", "daysMask", "mode", "deckId", "subjectId",
        "selection", "count", "correct", "reminder", "sound", "vibrate", "volume", "snooze", "fullScreen")
}
