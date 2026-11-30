# Scheduled quiet mode and lesson study context

- Quiet mode is enabled by default but performs no device-wide changes until the user grants Android Do Not Disturb policy access. During a scheduled class Lesson allows alarm interruptions, silences ring/notification volumes, and restores only values that it changed if they still have its quiet values.
- A foreground check follows lesson minute boundaries. WorkManager also schedules the next start/end and rechecks Room timetable data, including A/B recurrence and closed days, if Lesson is backgrounded.
- A break card appears only after a lesson matching an exam task due that day, and only until the next scheduled lesson. It opens the same saved exam-preparation session.
- The study helper receives the subject and time context, relevant uncompleted assignments/exam topics, and locally indexed textbook page matches. One-tap prompts run through the local AI and textbook RAG.
- The Today tab omits the all-subject catalogue; the full subject list remains in Planner.
