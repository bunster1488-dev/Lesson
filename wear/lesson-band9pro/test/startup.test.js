const test = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const vm = require('node:vm')
const { join } = require('node:path')

function loadScheduleWithoutFlatMap() {
  const source = readFileSync(join(__dirname, '../src/common/schedule.js'), 'utf8')
  const context = { module: { exports: {} } }
  vm.runInNewContext('Array.prototype.flatMap = undefined;\n' + source, context)
  return context.module.exports
}

function loadPage(name, overrides = {}) {
  const source = readFileSync(new URL('../src/pages/' + name + '/index.ux', 'file://' + __filename), 'utf8')
  const script = source.split('<script>')[1].split('</script>')[0]
    .replace(/^import .*$/gm, '')
    .replace('export default', 'globalThis.page =')
  const context = {
    ...loadScheduleWithoutFlatMap(),
    storage: { get({ fail }) { if (fail) fail() } },
    interconnect: { instance() { throw new Error('Interconnect unavailable') } },
    router: { push() {}, back() {} },
    setTimeout: () => 1,
    clearTimeout() {},
    ...overrides
  }
  vm.runInNewContext(script, context)
  return Object.assign(context.page, context.page.private)
}

test('first launch and resume work without flatMap or interconnect', () => {
  let connectionCalls = 0
  let destination
  const page = loadPage('index', {
    interconnect: { instance() { connectionCalls++; throw new Error('native bridge called on startup') } },
    router: { push({ uri }) { destination = uri } }
  })
  page.onInit()
  page.onShow()
  assert.match(page.clockSeconds, /^\d\d$/)
  assert.equal(page.schedule.length, 0)
  assert.equal(loadScheduleWithoutFlatMap().DEFAULT_WEEKLY_SCHEDULE.length, 35)
  page.onHide()
  assert.equal(page.timer, null)
  page.onShow()
  page.openTimetable()
  assert.equal(destination, 'pages/timetable')
  assert.equal(connectionCalls, 0)
})

test('manual sync with an unavailable bridge gives immediate feedback', () => {
  const page = loadPage('index')
  page.diagnoseAndSync()
  assert.match(page.connectionLabel, /недоступен/)
  assert.equal(page.diagnosisTimer, null)
})

test('timetable opens independently and wraps through seven rows per weekday', () => {
  const page = loadPage('timetable')
  page.onInit()
  page.setDay(1)
  assert.equal(page.rows.length, 7)
  assert.equal(page.rows[0].subject, 'Химия')
  assert.equal(page.rows[6].time, '14:15–15:00')
  page.previousDay()
  assert.equal(page.rows[0].subject, 'Русский')
  assert.equal(page.day, 5)
  page.nextDay()
  assert.equal(page.day, 1)
})
