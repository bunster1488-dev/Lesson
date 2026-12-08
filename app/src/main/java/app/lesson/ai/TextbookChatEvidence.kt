package app.lesson.ai

private val homeworkRequest = Regex(
    """(?iu)домаш\p{L}*|(?:реши|выполни|сделай)\p{L}*.{0,36}(?:задан|упражнен)|homework|rezolv\p{L}*.{0,28}(?:temă|tema|exerciț)|tema pentru acasă""",
)
private val mathSubject = Regex("""(?iu)математик|алгебр|геометр|арифметик|matematic|mathematics|algebr|geometr|arithmetic|\bmath\b""")
private val exerciseNumber = Regex("""(?iu)(?:№\s*|(?:упр(?:ажнение)?|exercise|exercițiul)\.?\s+)(\d{1,4})(?!\d)""")
private val genericStudyTerm = Regex(
    """(?iu)(?:помог\p{L}*|математик\p{L}*|алгебр\p{L}*|геометр\p{L}*|домаш\p{L}*|учебник\p{L}*|тем[аыуе]|предмет\p{L}*|урок\p{L}*|задан\p{L}*|материал\p{L}*|подготов\p{L}*|повтор\p{L}*|заняти\p{L}*|разоб\p{L}*|пожалуйста|мне|поработать|начать|этим|этой|help|homework|assignment|math(?:ematics)?|textbook|book|work|start|study|this|with|please|prepar\p{L}*|tem[ăae]|matematic\p{L}*|manual\p{L}*|ajut\p{L}*|acest\p{L}*)""",
)

internal fun requestsTextbookHomework(question: String): Boolean = homeworkRequest.containsMatchIn(question)

internal fun needsHomeworkLocation(question: String, topic: String, sources: List<AiSourceRef>): Boolean {
    if (!requestsTextbookHomework(question) || sources.any { it.kind == AiSourceKind.TEXTBOOK && it.page != null }) {
        return false
    }
    return sequenceOf(question, topic).all { input ->
        !hasExplicitWholeBookTargets(input) && homeworkPageTerms(input).none { !genericStudyTerm.matches(it) }
    }
}

internal fun textbookExerciseNumber(question: String, topic: String): String? =
    exerciseNumber.find(question)?.groupValues?.get(1) ?: exerciseNumber.find(topic)?.groupValues?.get(1)

internal fun isMathTextbook(subject: String, title: String): Boolean =
    mathSubject.containsMatchIn(subject) || mathSubject.containsMatchIn(title)

internal fun StudySnippet.forTextbookChat(subject: String): StudySnippet =
    if (ref()?.kind == AiSourceKind.TEXTBOOK && pageNumber != null && isMathTextbook(subject, title)) {
        copy(text = "")
    } else this
