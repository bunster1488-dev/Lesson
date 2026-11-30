function validateSchedule(items) {
  if (!Array.isArray(items)) return []
  return items.filter(item => item &&
    Number.isInteger(item.day) && item.day >= 0 && item.day <= 6 &&
    Number.isInteger(item.start) && item.start >= 0 && item.start < 1440 &&
    Number.isInteger(item.end) && item.end > item.start && item.end <= 1440 &&
    typeof item.subject === 'string' && item.subject.trim().length > 0
  ).map((item, index) => ({
    day: item.day,
    start: item.start,
    end: item.end,
    subject: item.subject.trim().slice(0, 40),
    number: Number.isInteger(item.number) && item.number > 0 ? item.number : index + 1
  })).sort((a, b) => a.day - b.day || a.start - b.start)
}

function getScheduleState(schedule, now) {
  const minute = now.getHours() * 60 + now.getMinutes()
  const lessons = validateSchedule(schedule).filter(item => item.day === now.getDay())
  const activeIndex = lessons.findIndex(item => minute >= item.start && minute < item.end)
  const next = lessons.find(item => item.start > minute) || null
  const lesson = activeIndex >= 0 ? lessons[activeIndex] : null
  return {
    lesson,
    next,
    lessonCount: lessons.length,
    remainingMinutes: lesson ? lesson.end - minute : 0,
    progress: lesson ? Math.max(0, Math.min(100, Math.floor(((minute - lesson.start) / (lesson.end - lesson.start)) * 100))) : 0
  }
}

module.exports = { validateSchedule, getScheduleState }
