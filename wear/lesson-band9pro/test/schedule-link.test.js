const test = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const vm = require('node:vm')
const { wearApp } = require('./wear-app')
const { checksum, decodeSaved, decodeSavedStudy, receiver, openScheduleLink } = require('../src/common/schedule-link')

const id = '11111111-2222-4333-8444-555555555555'
const body = JSON.stringify({ date: '2026-12-05', timezone: 'Europe/Chisinau',
  days: Array.from({ length: 7 }, (_, i) => ({
    date: '2026-12-' + String(5 + i).padStart(2, '0'),
    lessons: i === 0 ? [{ subject: 'Математика', room: 'A12', start: 510, end: 550, number: 1 }] : []
  })) })
const hash = checksum(body)

function parts(value, revision, messageId = id, sum = checksum(value), messageType = 'SCHEDULE_PART') {
  const chunks = value.match(/[\s\S]{1,96}/g)
  return chunks.map((payload, index) => JSON.stringify({
    schemaVersion: 1, messageType, messageId, revision, payload, checksum: sum, index, count: chunks.length
  }))
}

test('phone connection from the clock saves a timetable and receives live alarm signals', async () => {
  const { openClockPhone } = require('../src/common/clock-phone')
  const { setTimeout: nextTick } = require('node:timers/promises')
  const values = new Map()
  const reports = []
  const frames = []
  let alarmCount = 0
  let vibrations = 0
  const storage = {
    get({ key, success }) { success(values.get(key) || '') },
    set({ key, value, success }) { values.set(key, value); success() }
  }
  const native = {
    getReadyState({ success }) { success({ status: 1 }) },
    send({ data, success }) {
      frames.push(data)
      if (success) success()
      if (data.messageType !== 'STATE_SYNC') return
      const alarm = { id, title: 'Test alarm', text: '', time: 1786600000000,
        occurrenceId: '01234567-89ab-4def-8123-456789abcdef', mode: 'NORMAL', vibrate: true }
      const reply = { ...data, status: 'OK', count: data.kind === 'ALARM' ? 1 : 0,
        item: data.kind === 'ALARM' ? alarm : undefined }
      queueMicrotask(() => this.onmessage({ data: JSON.stringify(reply) }))
    }
  }
  const link = openClockPhone(
    storage, () => ({ instance() { return native } }),
    saved => reports.push(saved), count => { alarmCount = count }, () => { vibrations++ }, wearApp()
  )
  try {
    await nextTick(0)
    assert.equal(values.get('lesson-link-enabled-v1'), 'yes')
    assert.equal(alarmCount, 1)
    assert.equal(vibrations, 1)
    for (const part of parts(body, 53)) native.onmessage({ data: part })
    assert.equal(reports.at(-1).revision, 53)
    assert.equal(decodeSaved(values.get('lesson-dated-schedule-v1')).value.days[0].lessons[0].subject, 'Математика')
    assert.ok(frames.some(frame => frame.messageType === 'SCHEDULE_ACK' && frame.revision === 53))
  } finally {
    link.stop()
  }
  assert.equal(native.onopen, null)
  assert.equal(native.onmessage, null)
})

test('UTF-16 checksum agrees with Android for Cyrillic and a surrogate pair', () => {
  assert.equal(checksum('Привет 🌍'), '499d105e')
})

test('automatic schedule activation recovers from one native startup failure', () => {
  const timers = new Map()
  let timerId = 0
  const runtime = {
    module: { exports: {} },
    require: name => require('../src/common/' + name.slice(2)),
    setTimeout(fn, delay) { timers.set(++timerId, { fn, delay }); return timerId },
    clearTimeout(id) { timers.delete(id) }
  }
  vm.runInNewContext(readFileSync(require.resolve('../src/common/schedule-link'), 'utf8'), runtime)
  const native = { send() {} }
  const states = []
  let opens = 0
  const storage = {
    get({ key, success }) { success(key === 'lesson-link-enabled-v1' ? 'yes' : '') },
    set() { assert.fail('The enabled flag was already saved') }
  }
  const link = runtime.module.exports.openScheduleLink(storage, () => ({
    instance() {
      if (++opens === 1) throw new Error('Native module is not ready')
      return native
    }
  }), (_snapshot, _enabled, status) => states.push(status), false, undefined, true)
  const [id, retry] = [...timers.entries()].find(([, timer]) => timer.delay === 2000)
  timers.delete(id)
  retry.fn()
  assert.equal(opens, 2)
  assert.deepEqual(states, ['failed', 'waiting'])
  assert.equal(typeof native.onmessage, 'function')
  link.stop()
  assert.equal(native.onmessage, null)
})

test('an extra class uses its own edit reference on an editable date', () => {
  const value = JSON.parse(body)
  const day = value.days[0]
  day.editable = true
  const lesson = day.lessons[0]
  Object.assign(lesson, { extra: true, extraEditId: '77', extraRepeat: 'FORTNIGHTLY' })
  function read() {
    const snapshot = JSON.stringify(value)
    return decodeSaved(JSON.stringify({ revision: 10, body: snapshot, checksum: checksum(snapshot) }))
  }
  assert.equal(read().value.days[0].lessons[0].extraEditId, '77')
  day.editable = false
  assert.equal(read(), null)
  day.editable = true
  lesson.editId = '77'
  assert.equal(read(), null)
})

test('an independently editable extra leaves school rows locked during changes or special bells', () => {
  const value = JSON.parse(body)
  value.scheduleEdit = true
  const day = value.days[0]
  day.editLock = 'changes'
  day.extraEditable = true
  const ref = { id: '77', repeat: 'ONCE' }
  const school = day.lessons[0]
  const extra = { ...school, start: 570, end: 610, number: 2, extra: true, extraEdit: ref }
  day.lessons.push(extra)
  const read = () => {
    const snapshot = JSON.stringify(value)
    return decodeSaved(JSON.stringify({ revision: 10, body: snapshot, checksum: checksum(snapshot) }))
  }
  assert.deepEqual(read().value.days[0].lessons[1].extraEdit, ref)
  day.editLock = 'bells'
  assert.equal(read().value.days[0].editable, undefined)
  school.editId = '77'
  school.repeat = 'WEEKLY'
  assert.equal(read(), null)
  delete school.editId
  delete school.repeat
  day.closed = true
  assert.equal(read(), null)
  delete day.closed
  value.scheduleEdit = false
  assert.equal(read(), null)
})

test('ACK follows successful durable write; reopen keeps dates, room and empty days', () => {
  let stored
  let finish
  const acks = []
  const results = []
  const link = receiver({ set({ value, success }) { stored = value; finish = success } },
    (ack, value) => { acks.push(ack); results.push(value) }, null)
  const frames = parts(body, 10)
  link.packet(frames[0])
  link.packet(frames[0])
  frames.slice(1).reverse().forEach(frame => link.packet(frame))
  assert.equal(acks.length, 0)
  assert.equal(results.length, 0)
  finish()
  assert.equal(acks.length, 1)
  assert.deepEqual(acks[0], { schemaVersion: 1, messageType: 'SCHEDULE_ACK', messageId: id, revision: 10, checksum: hash })
  assert.equal(results[0].revision, 10)
  assert.equal(decodeSaved(stored).value.days[0].lessons[0].room, 'A12')
  assert.deepEqual(decodeSaved(stored).value.days[1].lessons, [])
  const reopened = receiver({ set() { assert.fail('duplicate wrote to disk') } }, ack => acks.push(ack),
    decodeSaved(stored))
  frames.forEach(frame => reopened.packet(frame))
  parts(body, 9).forEach(frame => reopened.packet(frame))
  assert.equal(acks.length, 2)
})

test('corrupt, invalid and timed-out data cannot replace the last saved schedule', () => {
  const old = decodeSaved(JSON.stringify({ revision: 9, body, checksum: hash }))
  let time = 0
  const link = receiver({ set() { assert.fail('wrote invalid data') } }, () => assert.fail('acknowledged invalid data'),
    old, () => time)
  parts(body, 10, id, 'deadbeef').forEach(frame => link.packet(frame))
  parts(body.replace('2026-12-11', '2026-12-99'), 11).forEach(frame => link.packet(frame))
  const frames = parts(body, 12)
  link.packet(frames[0])
  time = 61000
  frames.slice(1).forEach(frame => link.packet(frame))
  assert.equal(old.value.days[0].lessons[0].subject, 'Математика')
})

test('storage failure is never acknowledged and a retry can deliver the same revision', () => {
  let attempts = 0
  let acks = 0
  const link = receiver({ set({ success, fail }) { if (++attempts === 1) fail(); else success() } },
    () => { acks++ }, null)
  parts(body, 10).forEach(frame => link.packet(frame))
  assert.equal(acks, 0)
  parts(body, 10).forEach(frame => link.packet(frame))
  assert.equal(acks, 1)
})

test('matches the Android daily row limit and validates optional color and extra-class fields', () => {
  const document = JSON.parse(body)
  document.accent = '#BA278a'
  document.days[0].lessons = Array.from({ length: 74 }, (_, i) => ({
    subject: 'Робототехника', room: 'A12', start: 510 + i, end: 550 + i, number: i + 1,
    color: '#AABBCC', extra: true, approxStart: true, approxEnd: false
  }))
  function fromStorage() {
    const update = JSON.stringify(document)
    return decodeSaved(JSON.stringify({ revision: 10, body: update, checksum: checksum(update) }))
  }
  assert.equal(fromStorage().value.days[0].lessons.length, 74)
  assert.equal(fromStorage().value.days[0].lessons[0].approxEnd, false)
  document.days[0].lessons[0].color = 'red'
  assert.equal(fromStorage(), null)
  document.days[0].lessons[0].color = '#AABBCC'
  document.days[0].lessons[0].extra = 'true'
  assert.equal(fromStorage(), null)
  document.days[0].lessons[0].extra = true
  document.days[0].lessons.push({ ...document.days[0].lessons[73], number: 75 })
  assert.equal(fromStorage(), null)
})

test('keeps phone appearance, substitutions and eligible edit handles in the dated snapshot', () => {
  const data = JSON.parse(body)
  data.appearance = { theme: 'light', language: 'ro', reducedMotion: true }
  data.days[0].editable = true
  data.days[0].changes = [{ kind: 'cancelled', from: 2, to: 3 }]
  data.days[0].lessons[0].editId = '123'
  data.days[0].lessons[0].repeat = 'WEEKLY'
  const validate = () => {
    const update = JSON.stringify(data)
    return decodeSaved(JSON.stringify({ revision: 10, body: update, checksum: checksum(update) }))
  }
  assert.equal(validate().value.appearance.language, 'ro')
  assert.deepEqual(validate().value.days[0].changes, data.days[0].changes)
  data.days[0].editable = false
  assert.equal(validate(), null)
  data.days[0].editable = true
  data.days[0].changes[0].to = 40
  assert.equal(validate(), null)
  data.days[0].changes[0].to = 3
  data.appearance.theme = 'unknown'
  assert.equal(validate(), null)
})

test('preserves a protected day reason and rejects editing metadata after permission is revoked', () => {
  const data = JSON.parse(body)
  const validate = () => {
    const update = JSON.stringify(data)
    return decodeSaved(JSON.stringify({ revision: 10, body: update, checksum: checksum(update) }))
  }
  data.scheduleEdit = true
  data.days[0].editLock = 'bells'
  assert.equal(validate().value.days[0].editLock, 'bells')
  data.days[0].editable = true
  assert.equal(validate(), null)
  delete data.days[0].editLock
  assert.equal(validate().value.days[0].editable, true)
  data.scheduleEdit = false
  assert.equal(validate(), null)
  delete data.days[0].editable
  assert.equal(validate().value.scheduleEdit, false)
})

test('a timetable without room for the study shelf preserves it until an explicit clear', () => {
  const data = JSON.parse(body)
  const material = { id: '11111111-2222-4333-8444-555555555555', title: 'Алгебра', text: 'Повтори формулу' }
  const original = JSON.stringify({ ...data, study: [material] })
  const stored = decodeSaved(JSON.stringify({ revision: 1, body: original, checksum: checksum(original) }))
  let disk
  const link = receiver({ set({ value, success }) { disk = value; success() } }, () => {}, stored)
  parts(body, 2).forEach(part => link.packet(part))
  assert.deepEqual(decodeSaved(disk).value.study, [material])
  parts(JSON.stringify({ ...data, study: [] }), 3).forEach(part => link.packet(part))
  assert.deepEqual(decodeSaved(disk).value.study, [])
})

test('study sends ready when attached, persists independently, and confirms only after saving', () => {
  const entries = [{ id, title: 'Algebra', text: 'Linear equations' }]
  const sent = []
  const writes = []
  const states = []
  const connection = { send({ data }) { sent.push(data) } }
  const stored = new Map([
    ['lesson-link-enabled-v1', 'yes'],
    ['lesson-dated-schedule-v1', JSON.stringify({ revision: 2, body, checksum: hash })]
  ])
  const storage = {
    get({ key, success }) { success(stored.get(key) || '') },
    set({ key, value, success, fail }) {
      writes.push({ key, success() { stored.set(key, value); success() }, fail })
    }
  }
  const connect = () => ({ instance: () => connection })
  const report = (schedule, _enabled, _state, _ack, shelf) => states.push({ schedule, shelf })
  const open = () => openScheduleLink(storage, connect, report, true)
  const first = open()
  assert.equal(sent[0].messageType, 'STUDY_READY')
  const receive = (items, revision) => {
    const value = JSON.stringify(items)
    parts(value, revision, id, checksum(value), 'STUDY_PART').forEach(data => connection.onmessage({ data }))
  }
  receive(entries, 9)
  assert.equal(writes[0].key, 'lesson-study-shelf-v1')
  assert.equal(sent.length, 1)
  writes[0].fail()
  assert.equal(sent.length, 1)
  receive(entries, 9)
  writes[1].success()
  assert.equal(sent.at(-1).messageType, 'STUDY_ACK')
  assert.deepEqual(states.at(-1).shelf.value, entries)
  assert.equal(states.at(-1).schedule.revision, 2)
  first.stop()
  const second = open()
  assert.deepEqual(states.at(-1).shelf.value, entries)
  receive(entries, 8)
  assert.equal(writes.length, 2)
  receive([], 10)
  writes[2].success()
  assert.deepEqual(decodeSavedStudy(stored.get('lesson-study-shelf-v1')).value, [])
  second.stop()
})

test('reports attach failure, retries and leaves the next page listener intact', () => {
  let connectFails = true
  let flag = ''
  const connection = { send() {} }
  const storage = {
    get({ key, success }) { success(key === 'lesson-link-enabled-v1' ? flag : '') },
    set({ value, success }) { flag = value; success() }
  }
  const seen = []
  const load = () => ({
    instance() {
      if (connectFails) throw new Error('XMS unavailable')
      return connection
    }
  })
  const first = openScheduleLink(storage, load, (_snapshot, _enabled, state) => seen.push(state))
  first.enable()
  assert.deepEqual(seen, ['off', 'loading', 'failed'])
  connectFails = false
  first.enable()
  assert.equal(seen.at(-1), 'waiting')
  const second = openScheduleLink(storage, load, () => {})
  const latestListener = connection.onmessage
  first.stop()
  assert.equal(connection.onmessage, latestListener)
  second.stop()
  assert.equal(connection.onmessage, null)
})

function openEnabledLink(connection, report, openLink = openScheduleLink) {
  let stored = ''
  let remainingWrite
  const storage = {
    get({ key, success }) { success(key === 'lesson-link-enabled-v1' ? 'yes' : stored) },
    set({ value, success }) {
      remainingWrite = () => { stored = value; success() }
    }
  }
  const open = () => openLink(storage, () => ({ instance: () => connection }), report)
  return { open, finishWrite: () => remainingWrite(), stored: () => decodeSaved(stored) }
}

function receive(connection, revision) {
  parts(body, revision).forEach(data => connection.onmessage({ data }))
}

test('native send starts after durable storage and before the timetable report', () => {
  const events = []
  let callbacks
  const connection = { send(options) { events.push('send'); callbacks = options } }
  const fixture = openEnabledLink(connection, (snapshot, _enabled, state, ack) => {
    if (state === 'saved') events.push([snapshot.revision, ack.state])
  })
  const link = fixture.open()
  try {
    receive(connection, 20)
    assert.deepEqual(events, [])
    fixture.finishWrite()
    assert.deepEqual(events, ['send', [20, 'pending']])
    assert.deepEqual(callbacks.data, { schemaVersion: 1, messageType: 'SCHEDULE_ACK', messageId: id,
      revision: 20, checksum: hash })
    callbacks.success()
    callbacks.fail('late failure', 7)
    assert.deepEqual(events, ['send', [20, 'pending'], [20, 'sent']])
    assert.equal(fixture.stored().revision, 20)
  } finally { link.stop() }
  const reopened = fixture.open()
  try {
    assert.deepEqual(events, ['send', [20, 'pending'], [20, 'sent'], [20, 'sent']])
  } finally { reopened.stop() }
})

test('native failure and throws keep the saved timetable and expose only bounded codes', () => {
  const scenarios = [
    [{ state: 'failed', code: 1234567 }, ({ fail }) => fail('native message', 1234567)],
    [{ state: 'failed', code: 1006 }, ({ fail }) => fail({ code: '1006', data: 'native message' })],
    [{ state: 'failed' }, ({ fail }) => fail('native message', 12345678)],
    [{ state: 'threw' }, () => { throw new Error('raw exception') }]
  ]
  scenarios.forEach(([expected, send], i) => {
    let latest
    let sends = 0
    const revision = i + 21
    const connection = { send(options) { sends++; send(options) } }
    const fixture = openEnabledLink(connection, (snapshot, _enabled, state, ack) => { latest = [snapshot, state, ack] })
    const link = fixture.open()
    try {
      receive(connection, revision)
      fixture.finishWrite()
      assert.equal(sends, 1)
      assert.deepEqual(latest, [fixture.stored(), 'saved', expected])
      assert.equal(latest[0].revision, revision)
    } finally { link.stop() }
  })
})

test('no native callback is distinguishable from failure and stale callbacks are ignored', () => {
  const timers = new Map()
  let timerId = 0
  const runtime = {
    module: { exports: {} },
    require: name => require('../src/common/' + name.slice(2)),
    setTimeout(fn, delay) { timers.set(++timerId, { fn, delay }); return timerId },
    clearTimeout(id) { timers.delete(id) }
  }
  vm.runInNewContext(readFileSync(require.resolve('../src/common/schedule-link'), 'utf8'), runtime)
  const seen = []
  let callbacks
  const connection = { send(options) { callbacks = options } }
  const fixture = openEnabledLink(connection, (_snapshot, _enabled, state, ack) => {
    if (state === 'saved') seen.push(ack.state)
  }, runtime.module.exports.openScheduleLink)
  const first = fixture.open()
  receive(connection, 24)
  fixture.finishWrite()
  const expired = callbacks
  const [timer] = timers.values()
  assert.equal(timer.delay, 5000)
  timer.fn()
  expired.success()
  assert.deepEqual(seen, ['pending', 'unreported'])
  receive(connection, 24)
  const superseded = callbacks
  receive(connection, 24)
  const closed = callbacks
  superseded.success()
  assert.equal(timers.size, 1)
  first.stop()
  const second = fixture.open()
  try {
    closed.fail('closed session', 12)
    assert.equal(timers.size, 0)
    assert.deepEqual(seen, ['pending', 'unreported', 'pending', 'pending', 'unreported'])
  } finally { second.stop() }
})

test('a full week at 200/250 ms per part can still fit in the Android 65 s window, not at 255 ms', () => {
  const days = Array.from({ length: 7 }, (_, day) => ({
    date: '2026-12-' + String(7 + day).padStart(2, '0'), editable: true,
    lessons: Array.from({ length: day < 5 ? 21 : 20 }, (_, slot) => ({
      subject: 'Ж'.repeat(40), room: 'A'.repeat(16), start: 390 + slot * 45, end: 435 + slot * 45,
      number: slot + 1, editId: String(slot * 7 + day + 1), repeat: 'WEEKLY', color: '#123456'
    }))
  }))
  const text = JSON.stringify({ date: days[0].date, timezone: 'Europe/Chisinau', accent: '#855000',
    appearance: { language: 'ru', theme: 'dark', reducedMotion: false }, scheduleEdit: true, extraDelete: true, days })
  const frames = parts(text, 29)
  assert.ok(text.length <= 24576)
  assert.equal(frames.length, 256)
  assert.ok(frames.every(raw => Buffer.byteLength(raw, 'utf8') <= 800))
  // This is measured from the first part, not worker registration. Android
  // still needs time for startup, its final 25 ms delay and the storage ACK.
  for (const [step, elapsed, delivered] of [[200, 51000, true], [250, 63750, true], [255, 65025, false]]) {
    let time = 0
    const writes = []
    const acks = []
    const link = receiver({ set({ key, value, success }) {
      if (key === 'lesson-dated-schedule-v1') writes.push(decodeSaved(value))
      success()
    } }, ack => acks.push(ack), null, () => time)
    try {
      frames.forEach((frame, index) => { time = step * index; link.packet(frame) })
      assert.equal(time, elapsed)
      assert.equal(writes.length, Number(delivered), 'durable writes at ' + step + ' ms/part')
      assert.equal(acks.length, Number(delivered))
      if (delivered) {
        assert.equal(writes[0].body, text)
        assert.equal(acks[0].checksum, writes[0].checksum)
        assert.equal(acks[0].revision, 29)
      }
    } finally { link.stop() }
  }
})

test('only a previously unseen valid part grants progress; duplicates never extend an idle transfer', () => {
  const frames = parts(body, 31)
  for (const progress of [false, true]) {
    let time = 0
    let writes = 0
    const acks = []
    const link = receiver({ set({ success }) { writes++; success() } }, ack => acks.push(ack), null, () => time)
    try {
      link.packet(frames[0])
      time = 59000
      link.packet(frames[progress ? 1 : 0])
      time = 61000
      frames.slice(1).forEach(frame => link.packet(frame))
      assert.equal(writes, Number(progress))
      assert.equal(acks.length, Number(progress))
    } finally { link.stop() }
  }
})

test('a timed-out schedule read is not an empty key, even if storage responds after a retry', () => {
  const timers = new Map()
  const runtime = {
    module: { exports: {} }, require: require('node:module').createRequire(require.resolve('../src/common/schedule-link')),
    setTimeout(callback, delay) { timers.set(callback, delay); return callback },
    clearTimeout(callback) { timers.delete(callback) }
  }
  vm.runInNewContext(readFileSync(require.resolve('../src/common/schedule-link'), 'utf8'), runtime)
  const { readSavedSchedule } = runtime.module.exports
  const reads = []
  const storage = { get({ success }) { reads.push(success) } }
  const results = []
  const report = (snapshot, missing) => results.push([snapshot, missing])
  readSavedSchedule(storage, report)
  readSavedSchedule(storage, report)
  assert.equal(reads.length, 1)
  assert.deepEqual([...timers.values()], [900])
  const expire = [...timers.keys()][0]
  expire()
  assert.deepEqual(results, [[null, false], [null, false]])
  readSavedSchedule(storage, report)
  reads[0]('')
  assert.equal(results.length, 2)
  reads[1]('')
  assert.deepEqual(results[2], [null, true])
  assert.equal(timers.size, 0)
})

test('incomplete schedules have a single bounded cleanup timer that cannot clear a newer transfer', () => {
  const timers = new Map()
  const runtime = {
    module: { exports: {} }, require: require('node:module').createRequire(require.resolve('../src/common/schedule-link')),
    setTimeout(callback, delay) { timers.set(callback, delay); return callback },
    clearTimeout(callback) { timers.delete(callback) }
  }
  vm.runInNewContext(readFileSync(require.resolve('../src/common/schedule-link'), 'utf8'), runtime)
  const acks = []
  const link = runtime.module.exports.receiver({ set({ success }) { success() } }, ack => acks.push(ack), null)
  const first = parts(body, 10)
  const second = parts(body, 11, '11111111-2222-4333-8444-555555555556')
  link.packet(first[0])
  link.packet(first[1])
  assert.deepEqual([...timers.values()], [65000])
  const expired = [...timers.keys()][0]
  expired()
  first.slice(2).forEach(link.packet)
  assert.equal(acks.length, 0)
  link.packet(second[0])
  expired()
  second.slice(1).forEach(link.packet)
  assert.equal(acks[0].revision, 11)
  assert.equal(timers.size, 0)
  link.packet(parts(body, 12)[0])
  link.stop()
  assert.equal(timers.size, 0)
})
