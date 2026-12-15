const WEEKDAY_SUBJECTS = [
  ["Химия", "Математика", "История", "Информатика", "Румынский", "Немецкий", "Биология"],
  ["Математика", "Физра", "Русский", "Английский", "Немецкий", "Физика", "Музыка"],
  ["Русский", "Русский", "Труд", "Румынский", "География", "Гражданское воспитание", "ИКТРН"],
  ["Немецкий", "Румынский", "Английский", "Биология", "Развитие личности", "Математика", "Физра"],
  ["Русский", "Русский", "История", "Математика", "Физика", "ИЗО", "Румынский"]
]

const STARTS = [510, 565, 620, 675, 735, 800, 855]
const ENDS = [555, 610, 665, 720, 780, 845, 900]

function buildWeeklySchedule() {
  const lessons = []
  for (let day = 0; day < WEEKDAY_SUBJECTS.length; day++) {
    const subjects = WEEKDAY_SUBJECTS[day]
    for (let slot = 0; slot < subjects.length; slot++) {
      lessons.push({
        day: day + 1,
        start: STARTS[slot],
        end: ENDS[slot],
        subject: subjects[slot],
        number: slot + 1
      })
    }
  }
  return lessons
}

const DEFAULT_WEEKLY_SCHEDULE = buildWeeklySchedule()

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

// A dated phone snapshot is not a weekly template, even after its last day.
function coversScheduleDate(snapshot, date) {
  return !!(snapshot && snapshot.value.days.some(day => day.date === date))
}

function getScheduleState(schedule, now) {
  const dated = Array.isArray(schedule) && schedule.some(item => item && typeof item.date === 'string')
  const datedDay = dated ? validateDatedSchedule(schedule).find(item => item.date === dateKey(now)) : null
  const lessons = dated
    ? (datedDay ? datedDay.lessons : [])
    : (schedule === DEFAULT_WEEKLY_SCHEDULE ? schedule : validateSchedule(schedule))
      .filter(item => item.day === now.getDay())
  return getLessonState(lessons, now)
}

function getLessonState(lessons, now) {
  const secondsOfDay = now.getHours() * 3600 + now.getMinutes() * 60 + now.getSeconds()
  const { endsAt, progressFrom, ...state } = getLessonPhase(lessons, secondsOfDay)
  const remainingSeconds = endsAt === null ? 0 : Math.max(0, endsAt - secondsOfDay)
  return {
    ...state,
    remainingSeconds,
    remainingMinutes: Math.ceil(remainingSeconds / 60),
    progress: Math.floor(lessonProgress(progressFrom, endsAt, secondsOfDay))
  }
}

function getLessonPhase(lessons, secondsOfDay) {
  const active = lessons.find(item => secondsOfDay >= item.start * 60 && secondsOfDay < item.end * 60) || null
  const next = active
    ? lessons.find(item => item.start >= active.end) || null
    : lessons.find(item => item.start * 60 > secondsOfDay) || null
  let previous = null
  if (!active) {
    for (let index = lessons.length - 1; index >= 0; index--) {
      if (lessons[index].end * 60 <= secondsOfDay) {
        previous = lessons[index]
        break
      }
    }
  }
  const isBreak = !active && !!previous && !!next
  const isUpcoming = !active && !isBreak && !!next
  return {
    phase: active ? 'active' : isBreak ? 'break' : isUpcoming ? 'upcoming' : lessons.length ? 'finished' : 'empty',
    lesson: active,
    next,
    previous,
    lessonCount: lessons.length,
    endsAt: active ? active.end * 60 : next ? next.start * 60 : null,
    progressFrom: active ? active.start * 60 : isBreak ? previous.end * 60 : null
  }
}

function lessonProgress(progressFrom, endsAt, secondsOfDay) {
  if (progressFrom === null || endsAt <= progressFrom) return 0
  const percent = ((secondsOfDay - progressFrom) / (endsAt - progressFrom)) * 100
  return Math.max(0, Math.min(100, percent))
}

const EDITED_WEEK_KEY = 'lesson-edited-week-v1'
function orderDay(rows) {
  return rows.slice().sort((a, b) => a.start - b.start).map((item, index) => ({
    ...item, number: index + 1
  }))
}

function readEditedWeek(value) {
  try {
    const data = typeof value === 'string' ? JSON.parse(value) : value
    const result = {}
    for (let day = 1; day <= 5; day++) {
      const rows = data && data[day]
      if (Array.isArray(rows) && rows.length <= 9 && rows.every(row => row && row.day === day && cleanLesson(row, 1))) {
        const ordered = orderDay(rows)
        if (ordered.every((item, index) => !index || ordered[index - 1].end <= item.start)) result[day] = ordered
      }
    }
    return result
  } catch (_) { return {} }
}

function editedDay(week, day) {
  return week[day] || DEFAULT_WEEKLY_SCHEDULE.filter(item => item.day === day)
}

module.exports = { DEFAULT_WEEKLY_SCHEDULE, validateSchedule, validateDatedSchedule, getScheduleState, getLessonState, getLessonPhase, lessonProgress, dateKey, coversScheduleDate, EDITED_WEEK_KEY, readEditedWeek, editedDay }
