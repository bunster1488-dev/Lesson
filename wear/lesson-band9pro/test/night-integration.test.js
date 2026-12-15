const test = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { createRequire } = require('node:module')
const { join } = require('node:path')
const vm = require('node:vm')
const manifest = require('../src/manifest.json')
const { wearApp } = require('./wear-app')
const { checksum, decodeSaved } = require('../src/common/schedule-link')

const scheduleKey = 'lesson-dated-schedule-v1'

// Execute the actual page controllers. Only the Vela imports, timer queue and
// system APIs are adapted; this does not render views or establish a radio link.
function controller(name, runtime = {}) {
  const path = join(__dirname, '../src/pages', name, 'index.ux')
  const source = readFileSync(path, 'utf8')
  const local = createRequire(path)
  const scope = vm.createContext({
    require(id) {
      if (id.startsWith('@system.')) return runtime[id] || {}
      return local(id)
    },
    Date: runtime.Date || Date, setTimeout: runtime.setTimeout, clearTimeout: runtime.clearTimeout
  })
  const script = source.split('<script>')[1].split('</script>')[0]
    .replace(/^import (.+) from ('[^']+')$/gm, 'const $1 = require($2)')
    .replace('export default', 'globalThis.definition =')
  vm.runInContext(script, scope, { filename: path })
  const definition = scope.definition
  const page = Object.assign(definition, definition.public, definition.private, { $app: runtime.app })
  const labels = vm.runInContext(script.match(/const (LABELS|LOCALES|words) = /)[1], scope)
  return { page, labels, source, template: source.split('</template>')[0] }
}

function frames(revision, secondSubject, room) {
  const days = Array.from({ length: 7 }, (_, day) => ({
    date: '2026-12-' + String(7 + day).padStart(2, '0'), lessons: []
  }))
  days[1].lessons = [
    { number: 1, start: 510, end: 555, subject: 'Română', room: 'A2' },
    { number: 2, start: 565, end: 610, subject: secondSubject, room, change: 'replacement' }
  ]
  const body = JSON.stringify({ date: days[0].date, timezone: 'Europe/Chisinau', days,
    accent: '#345678', appearance: { language: 'ro', theme: 'light', reducedMotion: true } })
  return timetableParts(revision, body)
}

function timetableParts(revision, body) {
  const chunks = body.match(/[\s\S]{1,96}/g)
  return chunks.map((payload, index) => JSON.stringify({
    schemaVersion: 1, messageType: 'SCHEDULE_PART', messageId: '11111111-2222-4333-8444-5555555555' + revision,
    revision, index, count: chunks.length, checksum: checksum(body), payload
  }))
}

test('the clock keeps the last committed class through a partial transfer, cold start and timetable retry', t => {
  const disk = new Map([['lesson-link-enabled-v1', 'yes']])
  const reads = []
  const storage = () => ({
    get({ key, success }) { reads.push(key); success(disk.get(key) || '') },
    set({ key, value, success }) { disk.set(key, value); success() }
  })
  const acks = []
  const native = {
    send({ data, success }) {
      if (data.messageType === 'SCHEDULE_ACK') {
        const saved = decodeSaved(disk.get(scheduleKey))
        acks.push([data.messageId, data.revision, data.checksum, saved.revision, saved.checksum])
      }
      if (success) success()
    }
  }

  // The first receiver has its own module scope. Its RAM cache cannot be used
  // on cold launch; the only shared state is what storage successfully wrote.
  const path = require.resolve('../src/common/schedule-link')
  const module = { exports: {} }
  vm.runInNewContext(readFileSync(path, 'utf8'), { module, require: createRequire(path), setTimeout, clearTimeout })
  const initial = module.exports.openScheduleReceiver(storage(), native)
  const first = frames(41, 'Istorie', 'B3')
  const changed = frames(42, 'Fizică', 'C4')
  first.forEach(initial.packet)
  changed.slice(0, -1).forEach(initial.packet)
  initial.stop()
  const expectedAck = packets => {
    const { messageId, revision, checksum } = JSON.parse(packets[0])
    return [messageId, revision, checksum, revision, checksum]
  }
  assert.deepEqual(acks, [expectedAck(first)])
  reads.length = 0

  let now = new Date(2026, 11, 8, 9, 14, 59).getTime()
  let connections = 0
  const routes = [manifest.router.entry]
  const timers = new Map()
  let nextTimer = 0
  const runtime = {
    app: wearApp(),
    Date: class extends Date {
      constructor(...args) { super(...(args.length ? args : [now])) }
      static now() { return now }
    },
    setTimeout(action, delay) { timers.set(++nextTimer, { action, delay }); return nextTimer },
    clearTimeout(id) { timers.delete(id) },
    '@system.router': { push({ uri }) { routes.push(uri) }, back() { routes.pop() } },
    '@system.storage': storage(),
    '@system.interconnect': { instance() { connections++; return native } }
  }
  function run(delay) {
    const entry = [...timers].find(([, timer]) => timer.delay === delay)
    assert.ok(entry, 'Missing deferred page action at ' + delay + 'ms')
    timers.delete(entry[0])
    entry[1].action()
  }
  const clock = controller('clock', runtime).page
  const timetable = controller('timetable', runtime).page
  const diagnostics = controller('link', runtime).page
  t.after(() => { clock.onDestroy(); timetable.onDestroy(); diagnostics.onDestroy() })

  clock.onShow()
  assert.equal(clock.clockLabel, '09:14')
  assert.deepEqual(reads, [])
  run(140)
  assert.ok(reads.includes(scheduleKey))
  assert.equal(clock.subjectLabel, 'Română')
  assert.equal(clock.remainingLabel, '00:01')
  assert.equal(clock.nextMeta, 'Urmează · Sala B3')
  assert.equal(clock.theme.reducedMotion, true)
  now += 1000
  run(1004)
  assert.equal(clock.phaseLabel, 'Pauză')
  assert.equal(clock.remainingLabel, '10:00')
  assert.equal(clock.nextLabel, 'Istorie')
  clock.openTimetable()
  clock.onHide()
  assert.equal(timers.size, 0)
  timetable.onInit()
  timetable.onShow()
  assert.equal(connections, 0)
  assert.equal(timetable.selectedDate, '2026-12-08')
  assert.equal(timetable.rows[1].caption, 'Sala B3 · Înlocuire')
  assert.equal(reads.filter(key => key === scheduleKey).length, 1)

  run(300)
  assert.equal(connections, 1)
  changed.slice(0, -1).forEach(data => native.onmessage({ data }))
  assert.equal(timetable.rows[1].subject, 'Istorie')
  assert.deepEqual(acks, [expectedAck(first)])
  native.onmessage({ data: changed.at(-1) })
  assert.deepEqual(acks, [expectedAck(first), expectedAck(changed)])
  assert.equal(timetable.selectedDate, '2026-12-08')
  first.forEach(data => native.onmessage({ data }))
  assert.equal(timetable.rows[1].caption, 'Sala C4 · Înlocuire')
  assert.equal(acks.length, 2, 'a stale revision is not acknowledged after reconnect')
  timetable.openLink()
  timetable.onHide()
  diagnostics.onReady()
  diagnostics.onShow()
  assert.equal(native.onmessage, null)
  assert.equal(diagnostics.labels.title, 'Test conexiune')
  assert.equal(diagnostics.theme.accent, clock.theme.accent)
  assert.equal(connections, 1, 'opening diagnostics must not automatically run the probe')
  assert.deepEqual(routes, ['pages/clock', 'pages/timetable', 'pages/link'])
  diagnostics.back()
  diagnostics.onHide()
  timetable.onShow()
  timetable.back()
  timetable.onHide()
  assert.deepEqual(routes, ['pages/clock'])
  assert.equal(timers.size, 0)

  now += 10 * 60 * 1000
  clock.onShow()
  run(140)
  assert.equal(clock.snapshot.revision, 42)
  assert.equal(clock.subjectLabel, 'Fizică')
  assert.equal(clock.lessonsLabel, 'Lecția 2 din 2 · Sala C4')
  assert.equal(clock.remainingLabel, '45:00')
  assert.equal(clock.progressPercent, 0)
  assert.equal(connections, 1)
})

test('all ten routes retain their entry actions, translated labels and pinned navigation space', () => {
  assert.equal(manifest.config.designWidth, 168)
  assert.equal(manifest.router.entry, 'pages/clock')
  const actions = {
    clock: 'openTimetable openStudy openAlerts openChat handleClockSwipe',
    timetable: 'previousDay nextDay addLesson editLesson openLink back',
    link: 'startLink stopLink back',
    study: 'openNote openPhoto openNotes openCards back',
    notes: 'create search save confirmRemove back',
    cards: 'createCard reveal rate back',
    alerts: 'createAlarm createReminder dismiss snooze confirmAction back',
    chat: 'newChat sendQuestion openQueue openModels showBookPage back',
    create: 'edit confirm back',
    edit: 'applyName applyTime review send back'
  }
  const routes = Object.keys(manifest.router.pages)
  const reachable = new Set([manifest.router.entry])
  for (const route of reachable) {
    assert.equal(manifest.router.pages[route].component, 'index')
    const name = route.slice('pages/'.length)
    const { source, template, page, labels } = controller(name)
    for (const [, target] of source.matchAll(/['"](pages\/\w+)['"]/g)) {
      assert.ok(routes.includes(target), route + ' references unregistered destination ' + target)
      reachable.add(target)
    }
    const handlers = new Set()
    for (const [, handler] of template.matchAll(/(?:\bon\w+|@swipe)="(\w+)/g)) {
      assert.equal(typeof page[handler], 'function', route + ': ' + handler)
      handlers.add(handler)
    }
    assert.ok(actions[name], 'Define critical actions for ' + route)
    for (const action of actions[name].split(' ')) {
      assert.ok(handlers.has(action), route + ': missing ' + action)
    }
    for (const [, key] of template.matchAll(/\blabels\.(\w+)/g)) {
      for (const language of ['ru', 'ro', 'en']) {
        assert.ok(labels[language][key], route + ': ' + language + '.' + key)
      }
    }
    // Values are design-space dimensions, not measurements of a rendered band.
    const height = selector => Number(source.match(new RegExp('\\.' + selector +
      ' \\{[^}]*?height: (\\d+)px;'))[1])
    const top = height(name === 'clock' ? 'clock-heading' : 'header')
    const bottom = height(name === 'clock' ? 'actions' : 'footer') +
      (name === 'chat' ? height('footer-divider') : 0)
    assert.equal(bottom, 42, route)
    assert.ok(240 - top - bottom >= 150, route)
  }
  assert.deepEqual([...reachable].sort(), routes.sort())
  for (const name of Object.keys(actions)) assert.ok(reachable.has('pages/' + name), name)
})

// Each invocation builds a fresh page and native adapters. Only the supplied
// storage map is actually shared across launches; packets are deterministic.
function offlineHost(t, disk, online = false, options = {}) {
  let now = options.now ?? new Date(2026, 11, 8, 9, 5).getTime()
  const timers = new Map()
  const frames = []
  const routes = []
  const native = {
    send({ data, success }) { frames.push(typeof data === 'string' ? JSON.parse(data) : data); if (success) success() },
    getReadyState({ success }) { success({ status: online ? 1 : 2 }) }
  }
  const runtime = {
    app: wearApp(),
    Date: class extends Date {
      constructor(...args) { super(...(args.length ? args : [now])) }
      static now() { return now }
    },
    setTimeout(action, delay) { timers.set(action, delay); return action },
    clearTimeout(action) { timers.delete(action) },
    '@system.router': { push(route) { routes.push(route) }, back() { routes.push('back') } },
    '@system.storage': {
      get({ key, success }) { success(disk.get(key) || '') },
      set({ key, value, success }) {
        const commit = () => { disk.set(key, value); success() }
        if (key === scheduleKey && options.writeSchedule) options.writeSchedule(commit)
        else commit()
      }
    },
    '@system.interconnect': { instance() { return native } }
  }
  return {
    frames, routes,
    page(name, params) {
      const view = Object.assign(controller(name, runtime).page, params)
      t.after(() => view.onDestroy())
      if (view.onInit) view.onInit()
      view.onShow()
      return view
    },
    advance(ms) { now += ms },
    run(delay) {
      const pair = [...timers].find(([, wait]) => wait === delay)
      assert.ok(pair)
      timers.delete(pair[0])
      pair[0]()
    },
    setOnline(value) { online = value },
    connect() { online = true; native.onopen() },
    receive(fields) { native.onmessage({ data: JSON.stringify({ schemaVersion: 1, ...fields }) }) }
  }
}

test('editing offline changes the countdown and list across restart; a phone conflict restores the original day', t => {
  const disk = new Map([['lesson-link-enabled-v1', 'yes']])
  const value = JSON.parse(frames(41, 'Istorie', 'B3').map(raw => JSON.parse(raw).payload).join(''))
  value.scheduleEdit = true
  value.days[1].editable = true
  Object.assign(value.days[1].lessons[0], { editId: '11', repeat: 'WEEKLY' })
  const body = JSON.stringify(value)
  const original = JSON.stringify({ revision: 650, body, checksum: checksum(body) })
  disk.set(scheduleKey, original)
  const first = offlineHost(t, disk)
  const editor = first.page('edit', { date: '2026-12-08', row: '11' })
  editor.startDetails()
  editor.subject = 'Muzică'
  editor.end = 550
  editor.updateLabels()
  editor.review()
  editor.send()
  assert.equal(editor.feedback, editor.labels.queued)
  assert.equal(first.frames.length, 0)
  editor.onHide()

  const reopened = offlineHost(t, disk)
  const clock = reopened.page('clock')
  reopened.run(140)
  assert.equal(clock.subjectLabel, 'Muzică')
  assert.equal(clock.remainingLabel, '05:00')
  assert.equal(clock.planStatus, 'queued')
  assert.equal(clock.snapshot.value.days[1].lessons[0].subject, 'Română')
  clock.onHide()
  const timetable = reopened.page('timetable')
  assert.equal(timetable.rows[0].subject, 'Muzică')
  assert.equal(timetable.editable, false)
  assert.equal(timetable.planState, 'queued')
  assert.equal(timetable.reviewable, false)
  reopened.run(300)
  reopened.connect()
  const edits = () => reopened.frames.filter(frame => frame.messageType === 'SCHEDULE_EDIT')
  assert.equal(edits().length, 1)
  reopened.receive({ messageType: 'SCHEDULE_EDIT_RESULT', messageId: edits()[0].messageId, status: 'CONFLICT' })
  assert.equal(timetable.rows[0].subject, 'Română')
  assert.equal(timetable.planState, 'conflict')
  assert.equal(timetable.reviewable, true)
  timetable.dismissEdit()
  assert.equal(timetable.planState, '')
  assert.equal(timetable.editable, true)
  assert.equal(edits().length, 1)
  assert.equal(disk.get(scheduleKey), original)
})

test('an alarm draft survives leaving the form and cannot send twice after rapid taps or a late hide', t => {
  const disk = new Map()
  const first = offlineHost(t, disk)
  const form = first.page('create', { kind: 'ALARM_CREATE' })
  form.date = '2100-04-22'
  form.time = '0830'
  form.edit('title')
  form.buffer = 'История'
  form.confirm()
  form.confirm()
  assert.equal(disk.has('lesson-wear-outbox-v1'), false)
  first.advance(350)
  form.confirm()
  assert.equal(form.localState, 'QUEUED')
  assert.equal(form.status, form.labels.QUEUED)
  assert.deepEqual(first.routes, [])
  form.onHide()
  const second = offlineHost(t, disk)
  const alerts = second.page('alerts')
  assert.equal(alerts.draftTime, '2100-04-22 08:30')
  alerts.resumeAlarm()
  alerts.onHide()
  const resumed = second.page('create', second.routes[0].params)
  assert.equal(resumed.title, 'История')
  resumed.edit('time')
  resumed.buffer = '0915'
  resumed.confirm()
  second.advance(350)
  resumed.confirm()
  second.connect()
  const creates = () => second.frames.filter(row => row.messageType === 'ALARM_CREATE')
  assert.equal(creates().length, 1)
  assert.equal(creates()[0].when, '2100-04-22T09:15')
  assert.equal(resumed.locked, true)
  second.receive({ messageType: 'CREATE_ACK', requestId: creates()[0].requestId, status: 'OK' })
  resumed.confirm()
  assert.equal(creates().length, 1)
  assert.equal(resumed.finished, true)
  assert.deepEqual(second.routes.slice(1), ['back'])
})

test('an 800-byte phone state opens the time-only form; offline changes stay separate until versioned ACK', t => {
  const disk = new Map()
  const phone = offlineHost(t, disk, true)
  const alerts = phone.page('alerts')
  const item = { id: '11111111-2222-4333-8444-555555555555',
    editOccurrenceId: '22222222-3333-4444-8555-666666666666', baseRevision: '9223372036854775806',
    upcoming: true, when: '2100-04-22T07:15', title: '学'.repeat(45), text: '',
    time: new Date(2100, 3, 22, 7, 15).getTime() }
  const state = { schemaVersion: 1, messageType: 'STATE_SYNC', requestId: phone.frames[0].requestId,
    status: 'OK', kind: 'ALARM', index: 0, count: 1, alarmEditVersion: 1, item }
  const room = 800 - Buffer.byteLength(JSON.stringify(state), 'utf8')
  item.text = '文'.repeat(Math.floor(room / 3)) + 'x'.repeat(room % 3)
  assert.ok(item.text.length <= 120)
  assert.equal(Buffer.byteLength(JSON.stringify(state), 'utf8'), 800)
  phone.receive(state)
  phone.receive({ messageType: 'STATE_SYNC', requestId: phone.frames[1].requestId,
    status: 'OK', kind: 'REMINDER', index: 0, count: 0 })
  alerts.open(item.id)
  assert.equal(alerts.current.canMove, true)
  alerts.moveAlarm()
  alerts.onHide()
  assert.equal(phone.routes[0].params.kind, 'ALARM_UPDATE')
  const offline = offlineHost(t, disk)
  const form = offline.page('create', phone.routes[0].params)
  assert.equal(form.time, '0715')
  form.edit('title')
  assert.equal(form.field, '')
  form.edit('time')
  form.buffer = '0925'
  form.confirm()
  offline.advance(350)
  form.confirm()
  assert.equal(form.localState, 'QUEUED')
  assert.equal(offline.frames.length, 0)
  form.onHide()
  const cold = offlineHost(t, disk)
  const reopened = cold.page('alerts')
  assert.equal(reopened.draftTime, '2100-04-22 09:25')
  assert.equal(reopened.items[0].when, item.when)
  cold.connect()
  const probe = cold.frames.at(-1)
  assert.equal(probe.messageType, 'STATE_SYNC')
  assert.equal(probe.kind, 'ALARM')
  cold.receive({ ...state, item: undefined, requestId: probe.requestId, count: 0 })
  const update = cold.frames.at(-1)
  assert.equal(update.messageType, 'ALARM_UPDATE')
  assert.equal(update.when, '2100-04-22T09:25')
  assert.equal(update.title, undefined)
  assert.equal(reopened.items[0].when, item.when)
  cold.receive({ messageType: 'ALARM_UPDATE_ACK', requestId: update.requestId, status: 'OK' })
  assert.equal(reopened.draftTime, '')
  assert.equal(cold.frames.some(row => row.messageType === 'ALARM_CREATE'), false)
})

test('a legacy state response never enables alarm editing based on untrusted item fields alone', t => {
  const disk = new Map()
  const phone = offlineHost(t, disk, true)
  const alerts = phone.page('alerts')
  const item = { id: '11111111-2222-4333-8444-555555555555', title: 'Test', text: '', upcoming: true,
    time: new Date(2100, 3, 22, 7, 15).getTime(), when: '2100-04-22T07:15',
    editOccurrenceId: '22222222-3333-4444-8555-666666666666', baseRevision: '1', alarmEditVersion: 1 }
  phone.receive({ messageType: 'STATE_SYNC', requestId: phone.frames[0].requestId,
    kind: 'ALARM', count: 1, index: 0, status: 'OK', item })
  phone.receive({ messageType: 'STATE_SYNC', requestId: phone.frames[1].requestId,
    kind: 'REMINDER', count: 0, index: 0, status: 'OK' })
  alerts.open(item.id)
  assert.equal(alerts.current.canMove, false)
  alerts.moveAlarm()
  assert.equal(phone.routes.length, 0)
  alerts.onHide()
  const injected = phone.page('create', { kind: 'ALARM_UPDATE', alarmId: item.id })
  assert.equal(injected.locked, true)
  assert.equal(injected.status, injected.labels.checkAlarm)
  injected.confirm()
  assert.ok(!disk.has('lesson-wear-outbox-v1'))
})

function datedWeek(first, language, revision) {
  const days = Array.from({ length: 7 }, (_, offset) => {
    const date = new Date(Date.parse(first + 'T00:00:00Z') + offset * 86400000).toISOString().slice(0, 10)
    return { date, editable: true, lessons: [] }
  })
  days[1].lessons = [
    { number: 1, subject: 'Istorie', room: 'B3', start: 510, end: 555, editId: '41', repeat: 'WEEKLY' },
    { number: 2, subject: 'Pian', room: '', start: 580, end: 625, extra: true, extraEditId: '5', extraRepeat: 'ONCE' }
  ]
  days[2] = { date: days[2].date, closed: true, lessons: [] }
  const value = { date: first, timezone: 'Europe/Chisinau', scheduleEdit: true, days,
    appearance: { language, theme: 'dark', reducedMotion: true } }
  const body = JSON.stringify(value)
  return { revision, body, checksum: checksum(body), value }
}

test('the editor rejects an empty change and a newer revision with identical content', t => {
  for (const language of ['ru', 'ro', 'en']) {
    const saved = datedWeek('2026-12-07', language, 791)
    const disk = new Map([[scheduleKey, JSON.stringify(saved)]])
    const host = offlineHost(t, disk, true)
    const editor = host.page('edit', { date: '2026-12-08', row: '41' })
    editor.startDetails()
    editor.review()
    editor.send()
    assert.ok(editor.labels.unchanged)
    assert.equal(editor.feedback, editor.labels.unchanged)
    assert.equal(editor.view, 'details')
    editor.end--
    editor.review()
    assert.equal(editor.view, 'confirm')
    editor.latest = { ...saved, revision: saved.revision + 1 }
    editor.send()
    assert.equal(editor.feedback, editor.labels.stale)
    assert.equal(disk.has('lesson-wear-outbox-v1'), false)
    assert.equal(host.frames.some(frame => frame.messageType === 'SCHEDULE_EDIT'), false)
    editor.onHide()
  }
})

function pendingEditor(t) {
  const saved = datedWeek('2026-12-07', 'ro', 792)
  const disk = new Map([[scheduleKey, JSON.stringify(saved)], ['lesson-link-enabled-v1', 'yes']])
  const host = offlineHost(t, disk)
  const editor = host.page('edit', { date: '2026-12-08', row: '41' })
  editor.startDetails()
  editor.end = 550
  editor.updateLabels()
  editor.review()
  assert.equal(editor.view, 'confirm')
  return { saved, disk, host, editor, sent: () => host.frames.filter(f => f.messageType === 'SCHEDULE_EDIT') }
}

test('resuming a queued editor reconnects once with the committed ID and stops on its ACK', t => {
  const { disk, host, editor, sent } = pendingEditor(t)
  editor.send()
  const queued = JSON.parse(disk.get('lesson-wear-outbox-v1')).edit
  assert.equal(queued.state, 'QUEUED')
  editor.onHide()
  assert.equal(editor.retry, null)
  host.setOnline(true)
  assert.equal(sent().length, 0)
  editor.onShow()
  assert.deepEqual(sent(), [queued.frame])
  host.connect()
  host.receive({ messageType: 'SCHEDULE_EDIT_RESULT', messageId: queued.frame.messageId, status: 'SAVED' })
  assert.equal(editor.feedback, editor.labels.saved)
  editor.onHide()
  editor.onShow()
  assert.equal(sent().length, 1)
})

test('hiding the editor cannot confirm, resurrect a cancelled change or send after a write failure', t => {
  for (const stage of ['review', 'back', 'diskError']) {
    const { disk, host, editor, sent } = pendingEditor(t)
    if (stage === 'back') editor.back()
    if (stage === 'diskError') {
      const set = disk.set.bind(disk)
      disk.set = (key, value) => {
        if (key === 'lesson-wear-outbox-v1') throw new Error('full')
        return set(key, value)
      }
      editor.send()
      assert.equal(editor.feedback, editor.labels.error)
    }
    editor.onHide()
    host.setOnline(true)
    editor.onShow()
    assert.equal(editor.view, stage === 'review' ? 'confirm' : 'details')
    assert.equal(editor.retry, null)
    assert.equal(disk.has('lesson-wear-outbox-v1'), false)
    assert.equal(sent().length, 0)
    editor.onHide()
  }
})

test('a resumed editor checks the newly saved week before reconnecting, even for an identical checksum', t => {
  const { saved, host, editor, sent } = pendingEditor(t)
  editor.send()
  editor.onHide()
  const other = host.page('edit', { date: '2026-12-08', row: '41' })
  const chunks = saved.body.match(/[\s\S]{1,96}/g)
  chunks.forEach((payload, index) => host.receive({
    messageType: 'SCHEDULE_PART', messageId: '22222222-3333-4444-8555-666666666666',
    revision: saved.revision + 1, checksum: saved.checksum, count: chunks.length, index, payload
  }))
  other.onHide()
  host.setOnline(true)
  editor.onShow()
  assert.equal(editor.feedback, editor.labels.stale)
  assert.equal(sent().length, 0)
})

test('a resumed editor cannot adopt another queued request or assume its own request succeeded', t => {
  const { saved, disk, host, editor, sent } = pendingEditor(t)
  editor.send()
  editor.onHide()
  const box = editor.$app.$def.wearOutbox
  box.whenReady(({ edit }) => {
    box.transition('edit', edit, null)
    box.saveEdit(saved, { ...edit.frame, messageId: '22222222-3333-4444-8555-666666666666' })
  })
  host.setOnline(true)
  editor.onShow()
  assert.equal(sent().length, 0)
  assert.equal(editor.feedback, editor.labels.failed)
  assert.equal(JSON.parse(disk.get('lesson-wear-outbox-v1')).edit.state, 'QUEUED')
})

test('an expired week cannot masquerade as another Tuesday or a free day in any locale', t => {
  const copy = {
    ru: ['Обновите расписание', 'Последняя копия'],
    ro: ['Actualizează orarul', 'Ultima copie'],
    en: ['Refresh timetable', 'Last saved copy']
  }
  for (const [i, language] of ['ru', 'ro', 'en'].entries()) {
    const stale = datedWeek('2026-12-07', language, 800 + 2 * i)
    const disk = new Map([[scheduleKey, JSON.stringify(stale)]])
    const band = offlineHost(t, disk)
    band.advance(7 * 24 * 60 * 60 * 1000)
    const clock = band.page('clock')
    band.run(140)
    assert.equal(clock.phaseLabel, copy[language][0])
    assert.equal(clock.lastCopy, true)
    assert.equal(clock.subjectLabel, '')
    assert.equal(clock.remainingLabel, '')
    clock.onHide()
    const list = band.page('timetable')
    assert.equal(list.selectedDate, '2026-12-15')
    assert.equal(list.dayDate, '15.12')
    assert.equal(list.missing, true)
    assert.equal(list.rows.length, 0)
    assert.equal(list.emptyText, copy[language][0])
    assert.match(list.rangeNotice, new RegExp(copy[language][1]))
    assert.ok(list.rangeNotice.includes('07.12') && list.rangeNotice.includes('13.12'))
    list.previousDay()
    assert.equal(list.selectedDate, '2026-12-13')
    list.nextDay()
    list.nextDay()
    assert.equal(list.selectedDate, '2026-12-08')
    assert.equal(list.rows[0].subject, 'Istorie')
    assert.equal(list.expired, true)
    assert.equal(list.editable, false)
    assert.equal(list.extraEditable, false)
    list.addLesson()
    list.editLesson(list.rows[0].rowKey)
    list.editLesson(list.rows[1].rowKey)
    assert.deepEqual(band.routes, [])
    const updated = datedWeek('2026-12-14', language, stale.revision + 1)
    list.applySnapshot(updated)
    assert.equal(list.selectedDate, '2026-12-08', 'a refresh may not swap a chosen date for the same weekday')
    assert.equal(list.missing, true)
    assert.equal(list.emptyText, list.labels.outside)
    list.nextDay()
    assert.equal(list.selectedDate, '2026-12-14')
    assert.equal(list.expired, false)
    assert.equal(list.emptyText, list.labels.empty)
    list.nextDay()
    assert.equal(list.editable, true)
    list.nextDay()
    assert.equal(list.emptyText, list.labels.closed)
    list.onHide()
  }
})

// The two Mondays have the same clock time, but only the first is in the old copy.
test('winter break: a closed day becomes an expired copy, then a confirmed lesson after reconnect', t => {
  const old = JSON.stringify({
    date: '2026-12-24', timezone: 'Europe/Chisinau',
    days: Array.from({ length: 7 }, (_, i) => ({ date: '2026-12-' + (24 + i), closed: i > 0, lessons: [] }))
  })
  const fresh = JSON.stringify({
    date: '2027-01-05', timezone: 'Europe/Chisinau',
    days: Array.from({ length: 7 }, (_, i) => ({
      date: '2027-01-' + String(5 + i).padStart(2, '0'), closed: i < 6,
      lessons: i < 6 ? [] : [{ number: 1, subject: 'Matematică', room: '7', start: 540, end: 585 }]
    }))
  })
  const disk = new Map([[scheduleKey, JSON.stringify({ revision: 91, body: old, checksum: checksum(old) })],
    ['lesson-link-enabled-v1', 'yes']])
  const writes = []
  const holiday = new Date(2026, 11, 28, 9, 5).getTime()
  const returnDay = new Date(2027, 0, 11, 9, 5).getTime()
  const band = offlineHost(t, disk, false, { now: holiday, writeSchedule: commit => writes.push(commit) })
  const clock = band.page('clock')
  band.run(140)
  assert.equal(clock.phaseLabel, clock.labels.closed)
  assert.equal(clock.lastCopy, false)
  band.advance(returnDay - holiday)
  band.run(1004)
  assert.equal(clock.phaseLabel, clock.labels.refresh)
  assert.equal(clock.lastCopy, true)
  assert.equal(clock.subjectLabel, '')
  assert.equal(clock.nextLabel, '')
  assert.equal(clock.remainingLabel, '')
  clock.openTimetable()
  clock.onHide()
  assert.equal(band.routes.at(-1).uri, 'pages/timetable')
  const list = band.page('timetable')
  assert.equal(list.selectedDate, '2027-01-11')
  assert.equal(list.emptyText, list.labels.refresh)
  assert.match(list.rangeNotice, /24\.12–30\.12/)
  assert.equal(list.editable, false)
  assert.equal(list.rows.length, 0)

  band.run(300)
  band.setOnline(true) // A passive timetable receiver listens for parts, not open events.
  const parts = timetableParts(92, fresh).map(raw => JSON.parse(raw))
  const deliver = () => parts.forEach(part => band.receive(part))
  const acks = () => band.frames.filter(frame => frame.messageType === 'SCHEDULE_ACK')
  deliver()
  deliver() // Storage is still busy. No early ACK or parallel write.
  assert.equal(writes.length, 1)
  assert.equal(acks().length, 0)
  assert.equal(decodeSaved(disk.get(scheduleKey)).revision, 91)
  assert.equal(list.expired, true)
  assert.equal(list.rows.length, 0)
  writes[0]()
  assert.equal(acks().length, 1)
  const ack = acks()[0]
  assert.equal(ack.messageId, parts[0].messageId)
  assert.equal(ack.revision, 92)
  assert.equal(ack.checksum, checksum(fresh))
  assert.equal(decodeSaved(disk.get(scheduleKey)).body, fresh)
  assert.equal(list.expired, false)
  assert.equal(list.rangeNotice, '')
  assert.equal(list.rows.length, 1)
  assert.equal(list.rows[0].subject, 'Matematică')
  deliver() // The phone missed the ACK, not the write.
  assert.deepEqual(acks(), [ack, ack])
  assert.equal(writes.length, 1)
  list.onHide()

  const reopened = offlineHost(t, disk, false, { now: returnDay })
  const resumed = reopened.page('clock')
  reopened.run(140)
  assert.equal(resumed.snapshot.revision, 92)
  assert.equal(resumed.lastCopy, false)
  assert.equal(resumed.subjectLabel, 'Matematică')
  assert.equal(resumed.remainingLabel, '40:00')
})

test('midnight invalidates a visible week and a pending confirmation before any save', t => {
  const snap = datedWeek('2026-12-02', 'en', 900)
  const disk = new Map([[scheduleKey, JSON.stringify(snap)]])
  const band = offlineHost(t, disk)
  const clock = band.page('clock')
  band.run(140)
  assert.equal(clock.phaseLabel, clock.labels.empty)
  assert.equal(clock.lastCopy, false)
  const tomorrow = new Date(2026, 11, 9, 0, 0, 0, 100).getTime() - new Date(2026, 11, 8, 9, 5).getTime()
  band.advance(tomorrow)
  clock.tick()
  assert.equal(clock.phaseLabel, clock.labels.refresh)
  assert.equal(clock.lastCopy, true)
  clock.onHide()
  const before = offlineHost(t, disk)
  const list = before.page('timetable')
  assert.equal(list.selectedDate, '2026-12-08')
  assert.equal(list.editable, true)
  before.advance(tomorrow)
  before.run(tomorrow)
  assert.equal(list.selectedDate, '2026-12-09')
  assert.equal(list.editable, false)
  list.onHide()
  const editorHost = offlineHost(t, disk)
  const editor = editorHost.page('edit', { date: '2026-12-08', row: '' })
  editor.subject = 'Art'
  editor.review()
  assert.equal(editor.view, 'confirm')
  editorHost.advance(tomorrow)
  editor.send()
  assert.equal(editor.feedback, editor.labels.stale)
  assert.equal(disk.has('lesson-wear-outbox-v1'), false)
  editor.onHide()
  const oldPage = editorHost.page('edit', { date: '2026-12-03', row: '41' })
  assert.equal(oldPage.feedback, oldPage.labels.stale)
  assert.equal(oldPage.view, 'result')
})

test('a lost alarm ACK and a changed phone revision never imply the original time is still in force', t => {
  const labels = {
    ru: ['Время телефона. После синхронизации проверьте время в Lesson.',
      'Разрешите будильники на телефоне и проверьте время в Lesson.'],
    ro: ['Ora telefonului. După sincronizare, verifică ora alarmei în Lesson.',
      'Permite alarmele pe telefon și verifică ora în Lesson.'],
    en: ['Phone time. After sync, check the alarm time in Lesson.',
      'Allow alarms on your phone and check the time in Lesson.']
  }
  const alarm = { id: '11111111-2222-4333-8444-555555555555', title: 'Test', text: '', upcoming: true,
    time: new Date(2100, 3, 22, 7, 15).getTime(), when: '2100-04-22T07:15',
    editOccurrenceId: '22222222-3333-4444-8555-666666666666', baseRevision: '17', alarmEditVersion: 1 }
  const newer = { ...alarm, baseRevision: '18', when: '2100-04-22T09:20',
    editOccurrenceId: '33333333-4444-4555-8666-777777777777', time: new Date(2100, 3, 22, 9, 20).getTime() }
  const probe = (host, item) => host.receive({ messageType: 'STATE_SYNC', requestId: host.frames[0].requestId,
    status: 'OK', kind: 'ALARM', index: 0, count: 1, alarmEditVersion: 1, item })
  for (const [language, [before, check]] of Object.entries(labels)) {
    const disk = new Map([
      ['lesson-wear-appearance-v1', JSON.stringify({ revision: 1, appearance: { theme: 'dark', language } })],
      ['lesson-wear-alerts-v1', JSON.stringify({ version: 1, alarms: [alarm], reminders: [], actions: [], seen: [] })]
    ])
    const first = offlineHost(t, disk, true)
    const page = first.page('create', { kind: 'ALARM_UPDATE', alarmId: alarm.id })
    assert.equal(page.status, before)
    page.time = '0920'
    page.confirm()
    probe(first, alarm)
    assert.equal(page.localState, 'SENT')
    const update = first.frames[1]
    assert.equal(update.messageType, 'ALARM_UPDATE')
    assert.equal(update.baseRevision, '17')
    assert.equal(update.when, newer.when)
    // The phone may have applied this, then lost permission before retry.
    page.onHide()
    const cold = offlineHost(t, disk, true)
    const retry = cold.page('create', { kind: 'ALARM_CREATE', resume: 'yes' })
    probe(cold, newer)
    assert.deepEqual(cold.frames[1], update)
    cold.receive({ messageType: 'ALARM_UPDATE_ACK', requestId: update.requestId, status: 'ACCESS_REQUIRED' })
    assert.equal(retry.status, check)
    assert.equal(retry.localState, 'ACCESS_REQUIRED')
    assert.equal(retry.finished, false)
    retry.confirm()
    assert.equal(cold.frames.length, 2)
    assert.deepEqual(cold.routes, [])
    retry.onHide()
  }
})

test('an unchanged queued alarm reconnects after the same form resumes and freezes before dispatch', t => {
  const disk = new Map()
  const host = offlineHost(t, disk)
  const form = host.page('create', { kind: 'ALARM_CREATE' })
  Object.assign(form, { title: 'Test', date: '2100-04-22', time: '0830' })
  form.confirm()
  assert.equal(form.localState, 'QUEUED')
  const queued = JSON.parse(disk.get('lesson-wear-outbox-v1')).alarm
  form.onHide()
  form.onShow()
  assert.ok(form.retry)
  host.connect()
  assert.equal(form.localState, 'SENT')
  assert.deepEqual(host.frames, [{ schemaVersion: 1, messageType: 'ALARM_CREATE', requestId: queued.id,
    title: 'Test', when: queued.when }])
  form.edit('time')
  form.clearAlarm()
  form.clearAlarm()
  form.confirm()
  assert.equal(form.field, '')
  assert.equal(form.removeArmed, false)
  assert.equal(host.frames.length, 1)
  assert.equal(JSON.parse(disk.get('lesson-wear-outbox-v1')).alarm.id, queued.id)
})

test('resuming with an open input, a changed field or a changed day does not send the previous or unfinished time', t => {
  for (const stage of ['input', 'done', 'day']) {
    const disk = new Map()
    const host = offlineHost(t, disk)
    const form = host.page('create', { kind: 'ALARM_CREATE' })
    Object.assign(form, { title: 'Test', date: '2100-04-22', time: '0830' })
    form.confirm()
    const queued = JSON.parse(disk.get('lesson-wear-outbox-v1')).alarm
    if (stage === 'day') form.changeDay(1)
    else {
      form.edit('time')
      form.buffer = '0915'
      if (stage === 'done') form.confirm()
    }
    form.onHide()
    host.setOnline(true)
    form.onShow()
    assert.equal(host.frames.length, 0)
    if (stage === 'input') {
      assert.equal(form.field, 'time')
      assert.equal(form.buffer, '0915')
      form.confirm()
    }
    assert.equal(form.time, stage === 'day' ? '0830' : '0915')
    assert.equal(form.date, stage === 'day' ? '2100-04-23' : '2100-04-22')
    assert.equal(form.status, form.labels.unsaved)
    assert.equal(host.frames.length, 0)
    assert.deepEqual(JSON.parse(disk.get('lesson-wear-outbox-v1')).alarm, queued)
    host.advance(350)
    form.confirm()
    assert.equal(host.frames.length, 1)
    assert.equal(host.frames[0].requestId, queued.id)
    assert.equal(host.frames[0].when, stage === 'day' ? '2100-04-23T08:30' : '2100-04-22T09:15')
    form.onHide()
  }
})

test('direct phone launch of study works before clock or timetable, then stops and resumes the channel', t => {
  const frames = []
  const disk = new Map([['lesson-link-enabled-v1', 'yes']])
  const native = { send({ data, success }) { frames.push(data); success() } }
  const runtime = {
    app: wearApp(),
    '@system.configuration': { getLocale() { return { language: 'ru' } } },
    '@system.storage': {
      get({ key, success }) { success(disk.get(key) || '') },
      set({ key, value, success }) { disk.set(key, value); success() }
    },
    '@system.interconnect': { instance() { return native } }
  }
  const page = controller('study', runtime).page
  t.after(() => page.onDestroy())
  page.onInit()
  page.onShow()
  assert.equal(frames[0].messageType, 'STUDY_READY')
  const body = JSON.stringify([{ id: '11111111-2222-4333-8444-555555555555', title: 'Тема', text: 'Заметка' }])
  const chunks = body.match(/[\s\S]{1,96}/g)
  chunks.forEach((payload, index) => native.onmessage({ data: JSON.stringify({
    schemaVersion: 1, messageType: 'STUDY_PART', messageId: '11111111-2222-4333-8444-555555555556',
    revision: 19, index, count: chunks.length, checksum: checksum(body), payload
  }) }))
  assert.equal(page.items[0].text, 'Заметка')
  assert.equal(frames.at(-1).messageType, 'STUDY_ACK')
  assert.ok(disk.has('lesson-study-shelf-v1'))
  page.onHide()
  assert.equal(native.onmessage, null)
  assert.equal(native.onopen, null)
  page.onShow()
  assert.equal(page.items[0].text, 'Заметка')
  assert.equal(frames.at(-1).messageType, 'STUDY_READY')
  page.onDestroy()
  assert.equal(native.onmessage, null)
})

test('Chat opens without Clock, reads persisted preferences, and releases its link on hide', t => {
  const disk = new Map()
  const host = offlineHost(t, disk)
  const page = host.page('chat')
  assert.equal(page.uiLanguage, 'ru')
  assert.equal(host.frames.length, 0)
  host.run(600)
  const probe = host.frames.find(frame => frame.action === 'OPEN')
  assert.ok(probe)
  page.compose()
  page.switchLanguage()
  page.setDraft('ș = 2')
  host.receive({ messageType: 'CHAT_RESPONSE', messageId: 'CHAT_RESPONSE-' + probe.requestId,
    requestId: probe.requestId, selectionId: 97, timestamp: Date.now(),
    kind: 'CONTEXT', text: 'Lesson is ready', moreOnPhone: false })
  assert.equal(page.uiLanguage, 'en')
  assert.equal(page.language, 'ro')
  assert.equal(page.draft, 'ș = 2')
  assert.equal(JSON.parse(disk.get('lesson-wear-chat-v1')).phoneLanguage, 'en')
  page.onHide()
  assert.equal(page.link, null)
  assert.equal(page.studyLink, null)
  const reopened = host.page('chat')
  host.run(600)
  assert.equal(reopened.uiLanguage, 'en')
  assert.equal(reopened.language, 'en')
  reopened.onDestroy()
})

test('the cumulative route releases hidden readers, reacquires page wrappers and stops every listener', t => {
  const app = wearApp()
  const storage = new Map([['lesson-link-enabled-v1', 'yes']])
  const chatKey = 'lesson-wear-chat-v1'
  const reads = []
  const unanswered = []
  const visits = ['clock', 'study', 'notes', 'study', 'cards', 'study', 'clock', 'chat', 'clock', 'alerts', 'create']
  for (const name of visits) {
    const timers = new Map()
    const frames = []
    const native = {
      send({ data, success }) { frames.push(data); if (success) success() },
      getReadyState({ success }) { success({ status: 2 }) }
    }
    const runtime = {
      app,
      setTimeout(fn, delay) { timers.set(fn, delay); return fn },
      clearTimeout(fn) { timers.delete(fn) },
      '@system.configuration': { getLocale() { return { language: 'en-US' } } },
      '@system.interconnect': { instance: () => native },
      '@system.storage': {
        get({ key, success }) {
          if (key === chatKey) {
            reads.push(name)
            if (name !== 'chat') { unanswered.push(success); return }
          }
          success(storage.get(key) || '')
        },
        set({ key, value, success }) { storage.set(key, value); success() }
      }
    }
    const page = controller(name, runtime).page
    t.after(() => page.onDestroy())
    if (name === 'create') page.kind = 'ALARM_CREATE'
    if (page.onInit) page.onInit()
    page.onShow()
    function fire(timer) {
      assert.ok(timers.delete(timer), name)
      timer()
    }
    if (name === 'clock') {
      fire(page.cacheTimer)
      fire(page.phoneTimer)
    }
    if (name === 'chat') {
      fire(page.startTimer)
      assert.equal(page.labels.title, 'ИИ-чат')
      assert.equal(frames.filter(frame => frame.action === 'OPEN').length, 1)
      unanswered.splice(0).forEach(finish => finish('invalid stale storage data'))
      assert.equal(storage.has(chatKey), false)
      assert.equal(frames.filter(frame => frame.action === 'OPEN').length, 1)
    }
    page.onHide()
    assert.equal(timers.size, 0, name)
    assert.ok(!app.$def.wearInterconnect, name)
    for (const event of ['onmessage', 'onopen', 'onclose', 'onerror']) assert.ok(!native[event], name + ':' + event)
  }
  assert.deepEqual(reads, visits.filter(name => name !== 'cards' && name !== 'create'))
})

for (const [language, theme, title, ask, letter] of [
  ['ru', 'amoled', 'ИИ-чат', 'Написать вопрос', 'а'],
  ['ro', 'light', 'Chat IA', 'Scrie o întrebare', 'a'],
  ['en', 'dark', 'AI Chat', 'Write a question', 'a']
]) {
  test(language + ': an offline local read enables compose; keyboard, review and back never submit or navigate', t => {
    const disk = new Map([['lesson-wear-appearance-v1', JSON.stringify({
      revision: 7, appearance: { theme, language, reducedMotion: true }
    })]])
    const host = offlineHost(t, disk)
    const page = host.page('chat')
    assert.equal(page.ready, false)
    assert.equal(host.frames.length, 0)
    host.run(600)
    assert.equal(page.ready, true)
    assert.equal(page.busy, false)
    assert.equal(page.theme.mode, theme)
    assert.equal(page.labels.title, title)
    assert.equal(page.labels.ask, ask)
    assert.equal(page.language, language)
    page.compose()
    assert.equal(page.editor, 'method')
    page.openKeyboard()
    assert.equal(page.editor, 'keys')
    page.key(page.keyTiles[0].value)
    page.key(page.keyTiles[0].value)
    assert.equal(page.draft, letter)
    page.review()
    assert.equal(page.editor, 'review')
    assert.equal(page.trimmedDraft, letter)
    page.onBackPress()
    assert.equal(page.editor, 'keys')
    assert.equal(page.draft, letter)
    page.showInputMethods()
    page.openNineKey()
    assert.equal(page.dialRows.length, 3)
    page.showInputMethods()
    page.openQwerty()
    assert.equal(page.layoutRows.length, 3)
    assert.equal(page.draft, letter)
    page.back()
    assert.equal(page.editor, '')
    assert.deepEqual(host.routes, [])
    assert.ok(!disk.has('lesson-wear-chat-v1'))
    assert.deepEqual(host.frames.filter(frame => frame.action).map(frame => frame.action), ['OPEN'])
    page.back()
    assert.deepEqual(host.routes, ['back'])
    assert.ok(!page.$app.$def.wearInterconnect)
  })
}

test('a hidden Chat cannot deliver its old palette into a reopened screen with the same storage wrapper', t => {
  const deferred = []
  const timers = new Set()
  const runtime = {
    app: wearApp(),
    setTimeout(fn) { timers.add(fn); return fn },
    clearTimeout(fn) { timers.delete(fn) },
    '@system.storage': {
      get({ key, success }) {
        if (key === 'lesson-wear-appearance-v1') deferred.push(success)
        else success('')
      }
    },
    '@system.interconnect': { instance() { return null } }
  }
  const page = controller('chat', runtime).page
  t.after(() => page.onDestroy())
  page.onInit()
  for (let index = 0; index < 2; index++) {
    if (index) page.onHide()
    page.onShow()
    const start = page.startTimer
    assert.ok(timers.delete(start))
    start()
  }
  assert.equal(deferred.length, 2, 'do not join the stale read owned by a hidden page')
  deferred[1](JSON.stringify({ revision: 4, appearance: { theme: 'light', language: 'ro' } }))
  deferred[0](JSON.stringify({ revision: 5, appearance: { theme: 'dark', language: 'en' } }))
  assert.equal(page.uiLanguage, 'ro')
  assert.equal(page.appearanceRevision, 4)
  assert.equal(page.theme.mode, 'light')
  page.onHide()
  assert.equal(timers.size, 0)
})

test('a failed offline question write keeps the review open and retry produces only one pending question', t => {
  let blocked = true
  const disk = new class extends Map {
    set(key, value) {
      if (blocked && key === 'lesson-wear-chat-v1') throw Error('no space')
      return super.set(key, value)
    }
  }()
  const host = offlineHost(t, disk)
  const page = host.page('chat')
  host.run(600)
  assert.equal(page.ready, true)
  page.compose()
  page.openKeyboard()
  page.insert('3+5?')
  page.review()
  page.sendQuestion()
  assert.equal(page.composerError, page.labels.status.STORAGE_ERROR)
  assert.equal(page.editor, 'review')
  assert.equal(page.draft, '3+5?')
  assert.ok(!disk.has('lesson-wear-chat-v1'))
  blocked = false
  page.sendQuestion()
  assert.equal(page.editor, '')
  const record = JSON.parse(disk.get('lesson-wear-chat-v1'))
  assert.equal(record.pending.fields.text, '3+5?')
  assert.equal(record.waiting.length, 0)
  page.onHide()
  const resumed = host.page('chat')
  host.run(600)
  assert.equal(resumed.queue.length, 1)
  assert.equal(resumed.queue[0].id, record.pending.id)
  assert.ok(!host.frames.some(frame => frame.action === 'CUSTOM' || frame.messageType === 'CHAT_ACK'))
})
