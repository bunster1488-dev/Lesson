const WEEKLY_SUBJECTS = [
  ["Химия", "Математика", "История", "Информатика", "Румынский", "Немецкий", "Биология"],
  ["Математика", "Физра", "Русский", "Английский", "Немецкий", "Физика", "Музыка"],
  ["Русский", "Русский", "Труд", "Румынский", "География", "Гражданское воспитание", "ИКТРН"],
  ["Немецкий", "Румынский", "Английский", "Биология", "Развитие личности", "Математика", "Физра"],
  ["Русский", "Русский", "Математика", "История", "Физика", "ИЗО", "Румынский"]
]

const LESSON_STARTS = [510, 565, 620, 675, 735, 800, 855]
const LESSON_ENDS = [555, 610, 665, 720, 780, 845, 900]
const DEFAULT_WEEKLY_SCHEDULE = []

WEEKLY_SUBJECTS.forEach((subjects, dayIndex) => {
  subjects.forEach((subject, lessonIndex) => {
    DEFAULT_WEEKLY_SCHEDULE.push({
      day: dayIndex + 1,
      start: LESSON_STARTS[lessonIndex],
      end: LESSON_ENDS[lessonIndex],
      subject,
      number: lessonIndex + 1
    })
  })
})

function cleanLesson(item, fallbackNumber) {
  if (!item || !Number.isInteger(item.start) || item.start < 0 || item.start >= 1440 ||
      !Number.isInteger(item.end) || item.end <= item.start || item.end > 1440 ||
      typeof item.subject !== 'string' || !item.subject.trim()) return null
  return {
    start: item.start,
    end: item.end,
    subject: item.subject.trim().slice(0, 48),
    number: Number.isInteger(item.number) && item.number > 0 ? item.number : fallbackNumber
  }
}

function validateSchedule(items) {
  if (!Array.isArray(items)) return []
  return items.filter(item => item && Number.isInteger(item.day) && item.day >= 0 && item.day <= 6)
    .map((item, index) => {
      const lesson = cleanLesson(item, index + 1)
      return lesson ? { ...lesson, day: item.day } : null
    })
    .filter(Boolean)
    .sort((a, b) => a.day - b.day || a.start - b.start)
}

function validateDatedSchedule(days) {
  if (!Array.isArray(days)) return []
  return days.filter(day => day && typeof day.date === 'string' && /^\d{4}-\d{2}-\d{2}$/.test(day.date) && Array.isArray(day.lessons))
    .map(day => ({
      date: day.date,
      lessons: day.lessons.map((lesson, index) => cleanLesson(lesson, index + 1)).filter(Boolean).sort((a, b) => a.start - b.start)
    }))
    .sort((a, b) => a.date.localeCompare(b.date))
}

function dateKey(now) {
  return `${now.getFullYear()}-${String(now.getMonth() + 1).padStart(2, '0')}-${String(now.getDate()).padStart(2, '0')}`
}

function getScheduleState(schedule, now) {
  const secondsOfDay = now.getHours() * 3600 + now.getMinutes() * 60 + now.getSeconds()
  const dated = Array.isArray(schedule) && schedule.some(item => item && typeof item.date === 'string')
  const lessons = dated
    ? (validateDatedSchedule(schedule).find(item => item.date === dateKey(now))?.lessons || [])
    : validateSchedule(schedule).filter(item => item.day === now.getDay())
  const active = lessons.find(item => secondsOfDay >= item.start * 60 && secondsOfDay < item.end * 60) || null
  const next = active
    ? lessons.find(item => item.start >= active.end) || null
    : lessons.find(item => item.start * 60 > secondsOfDay) || null
  const previous = active ? null : [...lessons].reverse().find(item => item.end * 60 <= secondsOfDay) || null
  const isBreak = !active && !!previous && !!next
  const isUpcoming = !active && !isBreak && !!next
  const remainingSeconds = active
    ? Math.max(0, active.end * 60 - secondsOfDay)
    : next ? Math.max(0, next.start * 60 - secondsOfDay) : 0
  const progress = active
    ? Math.max(0, Math.min(100, Math.floor(((secondsOfDay - active.start * 60) / ((active.end - active.start) * 60)) * 100)))
    : isBreak ? Math.max(0, Math.min(100, Math.floor(((secondsOfDay - previous.end * 60) / ((next.start - previous.end) * 60)) * 100)))
      : 0
  return {
    phase: active ? 'active' : isBreak ? 'break' : isUpcoming ? 'upcoming' : lessons.length ? 'finished' : 'empty',
    lesson: active,
    next,
    previous,
    lessonCount: lessons.length,
    lessonsRemaining: lessons.filter(item => item.end * 60 > secondsOfDay).length,
    remainingSeconds,
    remainingMinutes: Math.ceil(remainingSeconds / 60),
    progress
  }
}

function getVibrationPatterns(now) {
  // Allow a short delay from timer scheduling without replaying old reminders.
  if (now.getSeconds() > 2) return []
  const minute = now.getHours() * 60 + now.getMinutes()
  const lessons = DEFAULT_WEEKLY_SCHEDULE.filter(item => item.day === now.getDay())
  const patterns = []
  lessons.forEach((lesson, index) => {
    if (lesson.end === minute && index < lessons.length - 1) patterns.unshift(3)
    if (lesson.end - 10 === minute) patterns.push(2)
    if (lesson.start - 10 === minute) patterns.push(1)
    if (lesson.start - 5 === minute) patterns.push(2)
    if (lesson.start - 2 === minute && index > 0 && lessons[index - 1].end <= minute) patterns.push(5)
  })
  return patterns
}

module.exports = { DEFAULT_WEEKLY_SCHEDULE, validateSchedule, validateDatedSchedule, getScheduleState, getVibrationPatterns }
