const test = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const vm = require('node:vm')
const schedule = require('../src/common/schedule')

function loadPage() {
  const source = readFileSync(new URL('../src/pages/index/index.ux', 'file://' + __filename), 'utf8')
  const script = source.split('<script>')[1].split('</script>')[0]
    .replace(/^import .*$/gm, '')
    .replace('export default', 'globalThis.page =')
  const context = {
    ...schedule,
    setTimeout,
    clearTimeout
  }
  vm.runInNewContext(script, context)
  return Object.assign(context.page, context.page.private)
}

test('starts offline and displays seven bundled lessons for a weekday', () => {
  const page = loadPage()
  page.onInit()
  assert.equal(page.rows.length, 7)
  assert.equal(page.dayLabel, ['Понедельник', 'Вторник', 'Среда', 'Четверг', 'Пятница'][new Date().getDay() - 1] || 'Понедельник')
  assert.equal(page.rows[0].number, 1)
  assert.equal(page.rows[0].time, '08:30–09:15')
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
  assert.doesNotMatch(page, /interconnect|storage|diagnos|sync/i)
  assert.doesNotMatch(manifest, /system\.interconnect|system\.storage|pages\/timetable/)
})
