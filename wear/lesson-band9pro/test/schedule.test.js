const test = require('node:test')
const assert = require('node:assert/strict')
const { DEFAULT_WEEKLY_SCHEDULE, getScheduleState, validateSchedule } = require('../src/common/schedule')

test('contains the complete dictated five-day timetable and resolves it offline', () => {
  assert.equal(DEFAULT_WEEKLY_SCHEDULE.length, 35)
  for (let weekday = 1; weekday <= 5; weekday += 1) {
    assert.equal(DEFAULT_WEEKLY_SCHEDULE.filter(item => item.day === weekday).length, 7)
  }
  const monday = getScheduleState(DEFAULT_WEEKLY_SCHEDULE, new Date(2026, 10, 30, 8, 45, 0))
  assert.equal(monday.lesson.subject, 'Химия')
  assert.equal(monday.lesson.number, 1)
  assert.equal(monday.remainingMinutes, 30)
  const friday = getScheduleState(DEFAULT_WEEKLY_SCHEDULE, new Date(2026, 11, 4, 14, 20, 0))
  assert.equal(friday.lesson.subject, 'Румынский')
  assert.equal(friday.lesson.number, 7)
  const fridayMiddle = DEFAULT_WEEKLY_SCHEDULE.filter(item => item.day === 5).slice(2, 4)
  assert.deepEqual(fridayMiddle.map(item => [item.start, item.subject]), [[620, 'История'], [675, 'Математика']])
})

test('selects active lesson, next lesson and exact progress', () => {
  const now = new Date(2026, 10, 30, 9, 15, 0)
  const day = now.getDay()
  const state = getScheduleState([
    { day, number: 1, subject: '  Биология ', start: 8 * 60 + 30, end: 9 * 60 + 30 },
    { day, number: 2, subject: 'Математика', start: 9 * 60 + 40, end: 10 * 60 + 25 }
  ], now)

  assert.equal(state.lesson.subject, 'Биология')
  assert.equal(state.remainingMinutes, 15)
  assert.equal(state.progress, 75)
  assert.equal(state.next.subject, 'Математика')
  assert.equal(state.lessonCount, 2)
})

test('excludes invalid rows and handles between-lesson and after-school states', () => {
  const now = new Date(2026, 10, 30, 9, 35, 0)
  const day = now.getDay()
  const rows = [
    { day, subject: 'Физика', start: 8 * 60, end: 9 * 60 },
    { day, subject: 'Химия', start: 10 * 60, end: 11 * 60 },
    { day: 8, subject: 'bad', start: 0, end: 10 },
    { day, subject: '', start: 0, end: 10 }
  ]

  const between = getScheduleState(rows, now)
  assert.equal(between.lesson, null)
  assert.equal(between.next.subject, 'Химия')
  assert.equal(validateSchedule(rows).length, 2)

  const after = getScheduleState(rows, new Date(2026, 10, 30, 12, 0, 0))
  assert.equal(after.lesson, null)
  assert.equal(after.next, null)
})

test('reads the Android companion dated payload and calculates a second-accurate class countdown', () => {
  const now = new Date(2026, 10, 30, 9, 15, 30)
  const state = getScheduleState([
    { date: '2026-11-30', lessons: [
      { number: 1, subject: 'Биология', start: 8 * 60 + 30, end: 9 * 60 + 30 },
      { number: 2, subject: 'Математика', start: 9 * 60 + 40, end: 10 * 60 + 25 }
    ] }
  ], now)
  assert.equal(state.phase, 'active')
  assert.equal(state.lesson.subject, 'Биология')
  assert.equal(state.remainingSeconds, 14 * 60 + 30)
  assert.equal(state.next.subject, 'Математика')
})

test('shows a progressing break until the next lesson on the same date', () => {
  const state = getScheduleState([
    { date: '2026-11-30', lessons: [
      { number: 1, subject: 'Биология', start: 8 * 60 + 30, end: 9 * 60 + 30 },
      { number: 2, subject: 'Математика', start: 9 * 60 + 40, end: 10 * 60 + 25 }
    ] }
  ], new Date(2026, 10, 30, 9, 35, 0))
  assert.equal(state.phase, 'break')
  assert.equal(state.remainingSeconds, 5 * 60)
  assert.equal(state.progress, 50)
})
