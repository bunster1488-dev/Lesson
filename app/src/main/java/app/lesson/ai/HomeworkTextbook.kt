package app.lesson.ai

import app.lesson.data.HomeworkEntity
import app.lesson.data.hasDeadline

/** The active assignment is shared by the textbook reader and the Wear lesson context. */
internal fun currentTextbookHomework(assignments: List<HomeworkEntity>, subjectId: Long, today: Long): HomeworkEntity? =
    assignments.asSequence().filter { it.subjectId == subjectId && it.kind == "HOMEWORK" && !it.completed }
        .minWithOrNull(compareBy(
            { if (!it.hasDeadline) 2 else if (it.dueEpochDay >= today) 0 else 1 },
            { if (!it.hasDeadline) 0 else if (it.dueEpochDay >= today) it.dueEpochDay else -it.dueEpochDay },
            { -it.id },
        ))

private val headingPrefix = Regex("""(?iu)^\s*(?:§|параграф|paragraph|section|paragraf)?\s*\d{1,3}(?:[.,]\d{1,3}){0,3}[. :–—-]*""")
private val topicLabel = Regex("""(?iu)(?:^|[\n;])\s*(?:тема|topic|subiect(?:ul)?|tema)\s*:\s*([^\n;]+)""")
private val readTopic = Regex("""(?iu)(?:^|[\n;])\s*(?:прочитать|изучить|повторить|read|review|citește|studiază)\s+([^\n;]+)""")
private val quotedTopic = Regex("""[«“"]([^»”"\n]+)[»”"]""")

internal fun sectionTitle(heading: String): String =
    heading.replace(headingPrefix, "").trim().take(140)

internal fun namedHomeworkTopic(text: String): String? {
    val topic = topicLabel.find(text)?.groupValues?.get(1) ?: quotedTopic.find(text)?.groupValues?.get(1)
        ?: readTopic.find(text)?.groupValues?.get(1)
    return topic?.trim(' ', '"', '«', '»', '.', ':')?.takeIf { it.length in 4..140 && it.count(Char::isLetter) >= 4 }
}
