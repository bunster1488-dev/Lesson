const test = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const vm = require('node:vm')
const scheduleSource = readFileSync(require.resolve('../src/common/schedule'), 'utf8')

function loadPage(globals = {}) {
  const source = readFileSync(new URL('../src/pages/index/index.ux', 'file://' + __filename), 'utf8')
  const script = source.split('<script>')[1].split('</script>')[0]
    .replace(/^import .*$/gm, '')
    .replace('export default', 'globalThis.page =')
  const context = vm.createContext({ module: { exports: {} }, ...globals })
  vm.runInContext('Array.prototype.flatMap = undefined; String.prototype.padStart = undefined', context)
  vm.runInContext(scheduleSource, context)
  Object.assign(context, context.module.exports)
  vm.runInContext(script, context)
  return Object.assign(context.page, context.page.private)
}

test('starts offline and displays seven bundled lessons without flatMap or padStart', () => {
  const page = loadPage()
  page.onInit()
  assert.equal(page.rows.length, 7)
  assert.equal(page.dayLabel, ['Понедельник', 'Вторник', 'Среда', 'Четверг', 'Пятница'][new Date().getDay() - 1] || 'Понедельник')
  assert.equal(page.rows[0].number, 1)
  assert.equal(page.rows[0].time, '08:30–09:15')
})

test('all five weekdays expose the full time range in the seventh row', () => {
  const page = loadPage()
  for (let day = 1; day <= 5; day += 1) {
    page.setDay(day)
    assert.equal(page.rows.length, 7)
    assert.equal(page.rows[6].number, 7)
    assert.equal(page.rows[6].time, '14:15–15:00')
  }
})

test('weekday controls wrap Monday to Friday and back', () => {
  const page = loadPage()
  page.setDay(1)
  page.previousDay()
  assert.equal(page.day, 5)
  assert.equal(page.dayLabel, 'Пятница')
  page.nextDay()
  assert.equal(page.day, 1)
  assert.equal(page.dayLabel, 'Понедельник')
})

test('watch page and manifest contain no phone sync APIs or secondary route', () => {
  const page = readFileSync(new URL('../src/pages/index/index.ux', 'file://' + __filename), 'utf8')
  const manifest = readFileSync(new URL('../src/manifest.json', 'file://' + __filename), 'utf8')
  assert.doesNotMatch(page, /interconnect|diagnos|sync/i)
  assert.doesNotMatch(manifest, /system\.interconnect|pages\/timetable/)
})

test('dashboard uses local time and updates at class, break and weekend boundaries', () => {
  const page = loadPage()
  page.refresh(new Date(2026, 11, 4, 8, 59, 59))
  assert.equal(page.clock, '08:59')
  assert.equal(page.statusLabel, 'УРОК 1 ИЗ 7')
  assert.equal(page.currentSubject, 'Русский')
  assert.equal(page.nextSubject, 'Русский')
  assert.equal(page.lessonsRemaining, 7)
  assert.equal([page.countdownMinutes, page.countdownSeconds].join(':'), '15:01')
  const progress = page.progress
  page.refresh(new Date(2026, 11, 4, 9, 0))
  assert.ok(page.progress > progress)
  page.refresh(new Date(2026, 11, 4, 9, 15))
  assert.equal(page.currentSubject, 'Перемена')
  assert.equal([page.countdownMinutes, page.countdownSeconds].join(':'), '10:00')
  assert.equal(page.lessonsRemaining, 6)
  page.refresh(new Date(2026, 11, 4, 14, 15))
  assert.equal(page.statusLabel, 'УРОК 7 ИЗ 7')
  assert.equal(page.lessonsRemaining, 1)
  assert.equal(page.nextLabel, 'Понедельник · 08:30')
  page.refresh(new Date(2026, 11, 4, 15, 0))
  assert.equal(page.currentSubject, 'Уроки закончились')
  assert.equal(page.lessonsRemaining, 0)
  page.refresh(new Date(2026, 11, 5, 9, 0))
  assert.equal(page.currentSubject, 'Сегодня выходной')
  assert.equal(page.nextSubject, 'Химия')
  assert.equal(page.hasCountdown, false)
})

test('dashboard keeps one timer and switches to the existing timetable', () => {
  const jobs = new Map()
  let id = 0
  const page = loadPage({
    setTimeout(callback) { jobs.set(++id, callback); return id },
    clearTimeout(handle) { jobs.delete(handle) }
  })
  page.onInit()
  assert.equal(jobs.size, 0)
  page.onShow()
  page.onShow()
  assert.equal(jobs.size, 1)
  const callback = jobs.get(id)
  jobs.delete(id)
  callback()
  assert.equal(jobs.size, 1)
  page.toggleTimetable()
  assert.equal(page.showTimetable, true)
  assert.equal(page.rows.length, 7)
  page.toggleTimetable()
  assert.equal(page.showTimetable, false)
  page.onHide()
  assert.equal(jobs.size, 1)
  page.onShow()
  page.onDestroy()
  assert.equal(jobs.size, 0)
})

test('reminders match the school schedule and separated groups survive a shared boundary', () => {
  const { getVibrationPatterns } = require('../src/common/schedule')
  const friday = (hour, minute, second = 0) => new Date(2026, 11, 4, hour, minute, second)
  assert.deepEqual(getVibrationPatterns(friday(8, 20)), [1])
  assert.deepEqual(getVibrationPatterns(friday(8, 25)), [2])
  assert.deepEqual(getVibrationPatterns(friday(9, 5)), [2])
  assert.deepEqual(getVibrationPatterns(friday(9, 15)), [3, 1])
  assert.deepEqual(getVibrationPatterns(friday(9, 23)), [5])
  assert.deepEqual(getVibrationPatterns(friday(8, 28)), [])
  assert.deepEqual(getVibrationPatterns(friday(9, 23, 30)), [])
  assert.deepEqual(getVibrationPatterns(new Date(2026, 11, 5, 9, 23)), [])
})

test('a five-pulse reminder runs while the page is hidden, once per boundary', () => {
  let pulses = 0
  const delays = new Map()
  const page = loadPage({
    require(name) {
      assert.equal(name, '@system.vibrator')
      return { vibrate({ mode }) { assert.equal(mode, 'short'); pulses += 1 } }
    },
    setTimeout(callback, delay) { delays.set(delay, callback); return delay },
    clearTimeout(handle) { delays.delete(handle) }
  })
  page.onHide()
  page.remind(new Date(2026, 11, 4, 9, 23))
  page.remind(new Date(2026, 11, 4, 9, 23, 1))
  assert.equal(pulses, 1)
  assert.deepEqual([...delays.keys()], [450, 900, 1350, 1800])
  delays.forEach(callback => callback())
  assert.equal(pulses, 5)
  page.onDestroy()
  assert.equal(delays.size, 0)
})

test('accent cycles and persists through storage', () => {
  let stored = '#ffb66e'
  const page = loadPage({
    require(name) {
      assert.equal(name, '@system.storage')
      return {
        get({ success }) { success(stored) },
        set({ value }) { stored = value }
      }
    }
  })
  page.loadColor()
  assert.equal(page.accent, '#ffb66e')
  page.changeColor()
  assert.equal(stored, '#f8a6dd')
  assert.equal(page.accent, stored)
})

test('the large countdown animates changing groups while the header is plain HH:MM', () => {
  const page = loadPage()
  page.refresh(new Date(2026, 11, 4, 9, 13, 58), false)
  assert.equal(page.clock, '09:13')
  assert.equal(page.countdownMinutes, '01')
  assert.equal(page.countdownSeconds, '02')
  page.refresh(new Date(2026, 11, 4, 9, 13, 59))
  assert.equal(page.countdownMinutesMotion, '')
  assert.equal(page.countdownSecondsMotion, 'countdown-roll-a')
  page.refresh(new Date(2026, 11, 4, 9, 14, 1))
  assert.equal(page.clock, '09:14')
  assert.equal(page.countdownMinutesMotion, 'countdown-roll-a')
  assert.equal(page.countdownSecondsMotion, 'countdown-roll-b')
  page.refresh(new Date(2026, 11, 4, 9, 15, 0))
  assert.equal(page.countdownLabel, 'до звонка')
  assert.equal(page.countdownMinutes, '10')
  assert.equal(page.countdownSeconds, '00')
  page.refresh(new Date(2026, 11, 4, 7, 0), false)
  assert.equal(page.countdownHours, '01')
  assert.equal(page.countdownMinutes, '30')
  assert.equal(page.countdownSecondsMotion, '')
})
