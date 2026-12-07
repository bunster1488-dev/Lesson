package app.lesson.ai

import app.lesson.data.HomeworkEntity
import app.lesson.data.SubjectEntity
import app.lesson.ui.Words
import java.time.LocalDateTime

/** A local invitation shown before the first message. It is never a conversation turn. */
internal fun lessonChatGreeting(
    name: String,
    homework: List<HomeworkEntity>,
    subjects: List<SubjectEntity>,
    now: LocalDateTime,
    chatId: String,
    words: Words,
): String {
    val day = now.toLocalDate().toEpochDay()
    val names = subjects.associate { it.id to it.name.cleanGreetingLabel(60) }
    val next = homework.asSequence()
        .filter { !it.completed && it.dueEpochDay in day..(day + 2) && !names[it.subjectId].isNullOrBlank() }
        .minWithOrNull(compareBy<HomeworkEntity> { it.dueEpochDay }
            .thenBy { it.kind != "EXAM" }.thenByDescending { it.importance }.thenBy { it.id })
    val subject = next?.subjectId?.let(names::get)
    val prompts = when {
        now.hour >= 23 || now.hour < 6 -> listOf(
            words.t("Still awake? Want to talk through a question?", "Не спится? Хочешь спокойно разобрать один вопрос?",
                "Nu poți dormi? Vrei să discutăm liniștit o întrebare?"),
            words.t("Anything on your mind tonight?", "Что у тебя на уме этой ночью?", "La ce te gândești în seara asta?"),
            words.t("Want a quick recap before calling it a night?", "Хочешь быстро повторить тему перед сном?",
                "Vrei să recapitulezi un subiect înainte de culcare?"),
        )
        next?.kind == "EXAM" && subject != null -> listOf(
            words.t("How's preparation for the test in $subject going?",
                "Как идёт подготовка к контрольной по предмету «$subject»?", "Cum merge pregătirea pentru testul la $subject?"),
            words.t("Want to check what you remember for the $subject test?",
                "Хочешь проверить, что уже знаешь к контрольной по предмету «$subject»?", "Vrei să verifici ce știi pentru testul la $subject?"),
            words.t("Is there anything in $subject you'd like to review before the test?",
                "Есть тема по предмету «$subject», которую хочется повторить до контрольной?", "Ce vrei să recapitulezi la $subject înainte de test?"),
        )
        subject != null -> listOf(
            words.t("How's your $subject homework coming along?",
                "Как продвигается домашка по предмету «$subject»?", "Cum merge tema la $subject?"),
            words.t("Have you had a chance to finish your $subject homework?",
                "Уже получилось закончить домашку по предмету «$subject»?", "Ai reușit să termini tema la $subject?"),
            words.t("Want help getting started on your $subject homework?",
                "Хочешь вместе начать домашку по предмету «$subject»?", "Vrei să începem împreună tema la $subject?"),
        )
        now.hour < 12 -> listOf(
            words.t("What would you like to start with this morning?", "С чего хочешь начать это утро?", "Cu ce vrei să începi dimineața?"),
            words.t("Is there a topic you'd like to review before class?", "Хочешь повторить какую-нибудь тему перед уроками?",
                "Vrei să recapitulezi ceva înainte de ore?"),
            words.t("What are you curious about today?", "В чём хочется разобраться сегодня?", "Ce ai vrea să înțelegi azi?"),
        )
        now.hour < 18 -> listOf(
            words.t("Was there anything tricky in class today?", "На уроках сегодня было что-то сложное?",
                "A fost ceva mai dificil la ore azi?"),
            words.t("What shall we work through together today?", "Что сегодня разберём вместе?", "Ce lămurim împreună azi?"),
            words.t("What caught your attention today?", "Что сегодня тебя заинтересовало?", "Ce te-a interesat azi?"),
        )
        else -> listOf(
            words.t("Want to go over anything from today's classes?", "Хочешь разобрать что-нибудь с сегодняшних уроков?",
                "Vrei să mai discutăm ceva de la orele de azi?"),
            words.t("Is there anything you'd like to prepare for tomorrow?", "К чему хочется подготовиться на завтра?",
                "Ai vrea să pregătești ceva pentru mâine?"),
            words.t("Anything you didn't get to finish today?", "Осталось что-то, что сегодня не удалось закончить?",
                "A rămas ceva ce nu ai reușit să termini azi?"),
        )
    }
    val question = prompts[Math.floorMod(chatId.hashCode(), prompts.size)]
    val student = name.cleanGreetingLabel(60)
    return if (student.isEmpty()) question else "$student, " + question.replaceFirstChar { it.lowercaseChar() }
}

private fun String.cleanGreetingLabel(limit: Int): String =
    lineSequence().firstOrNull().orEmpty().filterNot(Char::isISOControl).trim().take(limit)
