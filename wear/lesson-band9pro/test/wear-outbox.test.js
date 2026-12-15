const { test } = require('node:test')
const assert = require('node:assert/strict')
const { createEdit } = require('../src/common/schedule-edit')
const { wearOutbox, decodeOutbox, editPreview, alarmTarget } = require('../src/common/wear-outbox')
const { openWearRetry } = require('../src/common/wear-retry')

const messageId = '11111111-2222-4333-8444-555555555555'
const alarm = { title: 'Семинар', when: '2100-04-22T07:30' }

function fixture() {
  const day = { date: '2026-12-08', editable: true, lessons: [
    { number: 1, editId: '1', subject: 'Istorie', repeat: 'WEEKLY', start: 480, end: 525, room: 'B3' },
    { number: 2, extra: true, extraEditId: '1', extraRepeat: 'ONCE', subject: 'Pian', start: 500, end: 520 },
    { number: 3, editId: '2', subject: 'Fizică', repeat: 'WEEKLY', start: 535, end: 580, room: 'B2' }
  ] }
  const snapshot = { revision: 11, checksum: '0102abcd', value: { extraDelete: true, days: [day] } }
  const edit = (action, fields = {}) => createEdit(snapshot, day, action, { row: '1', ...fields }, messageId)
  const frame = edit('UPDATE', { start: 490, end: 525, subject: 'Muzică' })
  return { snapshot, day, edit, frame }
}

function disk() {
  const data = new Map()
  return {
    get({ key, success }) { success(data.get(key) || '') },
    set({ key, value, success }) { data.set(key, value); success() }
  }
}
function session(t, storage, snapshot, online = false) {
  let state, problem, ready = online
  const sent = []
  const channel = {
    send({ data }) { sent.push(typeof data === 'string' ? JSON.parse(data) : data) },
    getReadyState({ success }) { success({ status: ready ? 1 : 2 }) }
  }
  const box = wearOutbox(storage, { $def: {} })
  const retry = openWearRetry(box, () => ({ instance: () => channel }), () => snapshot,
    (value, warning) => { state = value; problem = warning })
  t.after(() => retry.stop())
  return { box, sent, retry, get state() { return state }, get problem() { return problem },
    close() { ready = false; channel.onclose() },
    open() { ready = true; channel.onopen() },
    receive(obj) { channel.onmessage({ data: JSON.stringify({ schemaVersion: 1, ...obj }) }) } }
}

test('schedule projection keeps the confirmed copy intact, including legacy extra IDs that match school IDs', () => {
  const { snapshot, day, edit, frame } = fixture()
  const original = JSON.stringify(snapshot)
  const view = record => editPreview(snapshot, { revision: snapshot.revision, frame: record, state: 'QUEUED' })
  assert.deepEqual(view(frame).lessons.map(row => row.subject), ['Muzică', 'Pian', 'Fizică'])
  assert.deepEqual(view(edit('MOVE', { other: '2' })).lessons.map(row => [row.subject, row.start, row.number]),
    [['Fizică', 480, 1], ['Pian', 500, 2], ['Istorie', 535, 3]])
  assert.deepEqual(view(edit('DELETE')).lessons.map(row => row.subject), ['Pian', 'Fizică'])
  assert.deepEqual(view(edit('DELETE_EXTRA')).lessons.map(row => row.subject), ['Istorie', 'Fizică'])
  assert.equal(view(edit('UPDATE_EXTRA', { start: 440, end: 490 })).lessons[0].subject, 'Pian')
  assert.equal(view(edit('COLOR', { color: '#FFC78E' })).lessons[0].color, '#FFC78E')
  assert.equal(view(edit('ADD', { start: 600, end: 645, subject: 'Art' })).lessons[3].number, 4)
  assert.equal(view(edit('ADD', { start: 505, end: 570, subject: 'Art' })), null)
  assert.equal(view({ ...frame, unexpected: true }), null)
  assert.equal(JSON.stringify(snapshot), original)
  day.editable = false
  assert.equal(view(frame), null)
  assert.equal(view(edit('DELETE_EXTRA')), null)
})

test('write failure is never reported as queued, even with a connected phone', t => {
  const { snapshot, frame } = fixture()
  const storage = disk()
  let write
  storage.set = request => { write = request }
  const client = session(t, storage, snapshot, true)
  let result
  client.box.saveEdit(snapshot, frame, status => { result = status })
  assert.equal(result, undefined)
  assert.deepEqual(client.sent, [])
  write.fail()
  assert.equal(result, 'error')
  assert.equal(client.state.edit, null)
  assert.deepEqual(client.sent, [])
  assert.equal(decodeOutbox('{"version":2}'), null)
  assert.equal(decodeOutbox('broken'), null)
  const broken = session(t, { ...storage, get({ fail }) { fail() } }, snapshot)
  broken.box.saveAlarm(null, alarm, status => { result = status })
  assert.equal(result, 'error')
})

test('a confirmed edit survives cold start and a lost ACK without mutating the confirmed snapshot', t => {
  const { snapshot, frame } = fixture()
  const storage = disk()
  const first = session(t, storage, snapshot)
  first.box.saveEdit(snapshot, frame, result => assert.equal(result, 'ok'))
  first.box.saveEdit(snapshot, frame, result => assert.equal(result, 'occupied'))
  assert.equal(first.state.edit.state, 'QUEUED')
  assert.deepEqual(first.sent, [])
  first.retry.stop()
  const resumed = session(t, storage, snapshot)
  resumed.open()
  resumed.open()
  assert.deepEqual(resumed.sent, [frame])
  resumed.retry.stop()
  const afterLoss = session(t, storage, snapshot, true)
  assert.deepEqual(afterLoss.sent, [frame])
  afterLoss.receive({ messageId: 'other', messageType: 'SCHEDULE_EDIT_RESULT', status: 'SAVED' })
  assert.equal(afterLoss.state.edit.state, 'QUEUED')
  afterLoss.receive({ messageId, messageType: 'SCHEDULE_EDIT_RESULT', status: 'SAVED' })
  assert.equal(afterLoss.state.edit.state, 'SAVED')
  assert.equal(editPreview(snapshot, afterLoss.state.edit).lessons[0].start, 490)
  snapshot.revision++
  snapshot.checksum = '77777777'
  afterLoss.retry.refresh()
  assert.equal(afterLoss.state.edit, null)
})

test('changed or refused schedules stop replay and keep an explicit conflict until reviewed', t => {
  const { snapshot, frame } = fixture()
  const storage = disk()
  const first = session(t, storage, snapshot)
  first.box.saveEdit(snapshot, frame)
  first.retry.stop()
  const other = { ...snapshot, revision: 12, checksum: '44444444' }
  const client = session(t, storage, other, true)
  assert.equal(client.state.edit.state, 'STALE')
  assert.equal(editPreview(other, client.state.edit), null)
  assert.deepEqual(client.sent, [])
  client.retry.stop()
  const rejected = session(t, disk(), snapshot, true)
  rejected.box.saveEdit(snapshot, frame)
  rejected.receive({ messageId, messageType: 'SCHEDULE_EDIT_RESULT', status: 'CONFLICT' })
  assert.equal(rejected.state.edit.state, 'CONFLICT')
  assert.equal(editPreview(snapshot, rejected.state.edit), null)
  rejected.retry.refresh()
  assert.equal(rejected.sent.length, 1)
})

test('identical checksums never replay an edit on an older or a newer revision', t => {
  const { snapshot, frame } = fixture()
  const storage = disk()
  const first = session(t, storage, snapshot)
  first.box.saveEdit(snapshot, frame)
  first.retry.stop()
  const cache = { ...snapshot, revision: snapshot.revision - 1 }
  const behind = session(t, storage, cache, true)
  assert.equal(behind.sent.length, 0)
  assert.equal(behind.state.edit.state, 'QUEUED')
  assert.equal(editPreview(cache, behind.state.edit), null)
  cache.revision = snapshot.revision
  behind.retry.refresh()
  assert.deepEqual(behind.sent, [frame])
  behind.retry.stop()
  cache.revision++
  const newer = session(t, storage, cache, true)
  assert.equal(newer.sent.length, 0)
  assert.equal(newer.state.edit.state, 'STALE')
  assert.equal(editPreview(cache, newer.state.edit), null)
})

test('a newer revision that looks applied is not a receipt after a lost edit ACK', t => {
  const { snapshot, frame } = fixture()
  const storage = disk()
  const live = session(t, storage, snapshot, true)
  live.box.saveEdit(snapshot, frame)
  assert.deepEqual(live.sent, [frame])
  const day = editPreview(snapshot, live.state.edit)
  Object.assign(snapshot, { revision: 12, checksum: '33333333', value: { days: [day] } })
  live.retry.refresh()
  assert.equal(live.state.edit.state, 'QUEUED')
  live.retry.stop()
  const cold = session(t, storage, snapshot, true)
  assert.equal(cold.state.edit.state, 'STALE')
  assert.equal(cold.sent.length, 0)
})

test('unchanged school times, extra classes and explicit colors never occupy the edit slot', t => {
  const { snapshot, day, edit } = fixture()
  day.lessons[0].color = '#bced8f'
  const live = session(t, disk(), snapshot, true)
  for (const frame of [edit('UPDATE', { start: 480, end: 525 }),
    edit('UPDATE_EXTRA', { start: 500, end: 520, subject: 'Pian' }),
    edit('COLOR', { color: '#BCED8F' })]) {
    let status
    live.box.saveEdit(snapshot, frame, result => { status = result })
    assert.equal(status, 'unchanged')
    assert.equal(live.state.edit, null)
  }
  assert.equal(live.sent.length, 0)
})

test('only a confirmed no-op on the original snapshot can retire without a revision change', t => {
  const { snapshot, day, edit } = fixture()
  day.lessons[0].color = '#bced8f'
  function restore(frame, state = 'SAVED', base = snapshot) {
    const storage = disk()
    storage.set({ key: 'lesson-wear-outbox-v1', success() {},
      value: JSON.stringify({ version: 1, edit: { revision: snapshot.revision, frame, state }, alarm: null }) })
    return session(t, storage, base)
  }
  const times = { start: 480, end: 525 }
  const noop = edit('UPDATE', times)
  assert.equal(restore(noop, 'QUEUED').state.edit.state, 'QUEUED')
  assert.equal(restore(noop, 'SAVED', { ...snapshot, revision: 10 }).state.edit.state, 'SAVED')
  assert.equal(restore(noop, 'SAVED', { ...snapshot, checksum: 'faceb00c' }).state.edit.state, 'SAVED')
  for (const frame of [noop, edit('UPDATE', { ...times, subject: 'Istorie' }),
    edit('UPDATE_EXTRA', { start: 500, end: 520 }), edit('COLOR', { color: '#BCED8F' })]) {
    assert.equal(restore(frame).state.edit, null)
  }
  for (const frame of [edit('UPDATE', { ...times, subject: 'Pian' }), edit('UPDATE', { ...times, end: 520 }),
    edit('UPDATE_EXTRA', times), edit('COLOR', { color: '#ABC5FF' }), edit('DELETE'), { ...noop, unexpected: true }]) {
    assert.equal(restore(frame).state.edit.state, 'SAVED')
  }
  delete day.lessons[0].color
  assert.equal(restore(edit('COLOR', { color: '#E7E7E9' })).state.edit.state, 'SAVED')
})

test('retiring a confirmed no-op is a guarded write and leaves the alarm slot intact', t => {
  const { snapshot, edit } = fixture()
  const storage = disk()
  const seed = session(t, storage, snapshot)
  seed.box.saveAlarm(null, alarm)
  seed.retry.stop()
  const saved = { revision: snapshot.revision, frame: edit('UPDATE', { start: 480, end: 525 }), state: 'SAVED' }
  storage.set({ key: 'lesson-wear-outbox-v1', success() {},
    value: JSON.stringify({ ...seed.state, edit: saved }) })
  const write = storage.set
  storage.set = ({ fail }) => fail()
  const retry = session(t, storage, snapshot)
  assert.deepEqual(retry.state.edit, saved)
  assert.deepEqual(retry.state.alarm, seed.state.alarm)
  storage.set = write
  retry.retry.refresh()
  assert.equal(retry.state.edit, null)
  assert.deepEqual(retry.state.alarm, seed.state.alarm)
  retry.retry.stop()
  assert.deepEqual(session(t, storage, snapshot).state, seed.state)
})

test('draft alarms can change offline; after dispatch even a cold retry uses the unmodified durable request ID', t => {
  const storage = disk()
  const first = session(t, storage, null)
  first.box.saveAlarm(null, { ...alarm, when: '2100-02-29T08:00' }, result => assert.equal(result, 'invalid'))
  first.box.saveAlarm(null, { ...alarm, when: '2020-01-01T08:00' }, result => assert.equal(result, 'invalid'))
  first.box.saveAlarm(null, alarm, result => assert.equal(result, 'ok'))
  const id = first.state.alarm.id
  assert.deepEqual(first.sent, [])
  first.retry.stop()
  const resumed = session(t, storage, null)
  resumed.box.saveAlarm(resumed.state.alarm, { ...alarm, title: 'Экзамен' })
  assert.equal(resumed.state.alarm.id, id)
  resumed.open()
  assert.equal(resumed.state.alarm.state, 'SENT')
  resumed.box.saveAlarm(resumed.state.alarm, alarm, status => assert.equal(status, 'occupied'))
  resumed.retry.stop()
  const retry = session(t, storage, null, true)
  assert.deepEqual(retry.sent, [{ schemaVersion: 1, messageType: 'ALARM_CREATE', requestId: id,
    title: 'Экзамен', when: alarm.when }])
  assert.deepEqual(retry.sent, resumed.sent)
  retry.receive({ requestId: id, messageType: 'ALARM_ACK', status: 'OK' })
  assert.equal(retry.state.alarm.id, id)
  retry.receive({ requestId: id, messageType: 'CREATE_ACK', status: 'OK' })
  assert.equal(retry.state.alarm, null)
  const after = session(t, storage, null, true)
  assert.deepEqual(after.sent, [])
})

test('no alarm leaves the band before a durable freeze or after local expiration', t => {
  const storage = disk()
  const client = session(t, storage, null)
  client.box.saveAlarm(null, alarm)
  let freeze
  storage.set = request => { freeze = request }
  client.open()
  assert.deepEqual(client.sent, [])
  freeze.fail()
  assert.deepEqual(client.sent, [])
  assert.equal(client.state.alarm.state, 'QUEUED')
  const expired = session(t, { ...disk(), get({ success }) {
    success(JSON.stringify({ ...client.state, alarm: { ...client.state.alarm, when: '2021-01-01T07:00' } }))
  } }, null, true)
  assert.equal(expired.state.alarm.state, 'EXPIRED')
  assert.deepEqual(expired.sent, [])
})

const upcoming = {
  id: '11111111-2222-4333-8444-555555555555',
  editOccurrenceId: '22222222-3333-4444-8555-666666666666',
  baseRevision: '9223372036854775806', upcoming: true, alarmEditVersion: 1, when: '2100-04-22T07:15',
  title: '学'.repeat(45), text: '文'.repeat(45), time: new Date(2100, 3, 22, 7, 15).getTime()
}

test('time editing requires the live capability, valid opaque revision and a future, non-ringing item', () => {
  assert.deepEqual(alarmTarget(upcoming), { alarmId: upcoming.id, editOccurrenceId: upcoming.editOccurrenceId,
    baseRevision: upcoming.baseRevision })
  for (const patch of [{ alarmEditVersion: undefined }, { time: 111111 }, { when: '2100-02-29T09:30' },
    { occurrenceId: upcoming.id }, { mode: 'CARDS' }, { mode: 'REMINDER' }, { card: {} }, { upcoming: false },
    { editOccurrenceId: 'invalid' }, { baseRevision: 3 }, { baseRevision: '00' }, { baseRevision: '9223372036854775807' }]) {
    assert.equal(alarmTarget({ ...upcoming, ...patch }), null)
  }
})

test('an old phone cannot turn a pending alarm update into a create; reconnect re-probes and replays immutable fields', t => {
  const storage = disk()
  const first = session(t, storage, null, true)
  const target = alarmTarget(upcoming)
  first.box.saveAlarm(null, { ...alarm, title: upcoming.title, target })
  const id = first.state.alarm.id
  const firstProbe = first.sent[0]
  assert.equal(firstProbe.messageType, 'STATE_SYNC')
  const emptyList = { messageType: 'STATE_SYNC', kind: 'ALARM', count: 0, index: 0, status: 'OK' }
  first.receive({ ...emptyList, requestId: firstProbe.requestId })
  assert.equal(first.problem, 'upgrade')
  assert.equal(first.state.alarm.state, 'QUEUED')
  assert.equal(first.sent.length, 1)
  first.close()
  first.open()
  const probe = first.sent[1]
  assert.notEqual(probe.requestId, firstProbe.requestId)
  first.receive({ ...emptyList, requestId: firstProbe.requestId, alarmEditVersion: 1 })
  assert.equal(first.sent.length, 2)
  first.receive({ ...emptyList, requestId: probe.requestId, alarmEditVersion: 1 })
  const expected = { schemaVersion: 1, messageType: 'ALARM_UPDATE', requestId: id,
    alarmId: upcoming.id, editOccurrenceId: upcoming.editOccurrenceId, baseRevision: upcoming.baseRevision, when: alarm.when }
  assert.deepEqual(first.sent[2], expected)
  assert.equal(first.sent.length, 3)
  assert.equal(first.state.alarm.state, 'SENT')
  assert.ok(Buffer.byteLength(JSON.stringify(expected), 'utf8') <= 800)
  first.retry.stop()
  const retry = session(t, storage, null, true)
  assert.equal(retry.sent[0].messageType, 'STATE_SYNC')
  retry.receive({ ...emptyList, count: 1, item: { ...upcoming, baseRevision: '9' },
    requestId: retry.sent[0].requestId, alarmEditVersion: 1 })
  assert.deepEqual(retry.sent[1], expected)
  retry.receive({ requestId: id, messageType: 'CREATE_ACK', status: 'OK' })
  assert.ok(retry.state.alarm)
  retry.receive({ requestId: id, messageType: 'ALARM_UPDATE_ACK', status: 'ERROR' })
  assert.ok(retry.state.alarm)
  retry.receive({ requestId: id, messageType: 'ALARM_UPDATE_ACK', status: 'OK' })
  assert.equal(retry.state.alarm, null)
  assert.equal(retry.sent.length, 2)
  assert.equal(session(t, storage, null, true).sent.length, 0)
})

test('conflict, revoked sharing and insufficient permissions never claim that a phone alarm moved', t => {
  for (const status of ['CONFLICT', 'SHARING_OFF', 'INVALID', 'ACCESS_REQUIRED']) {
    const storage = disk()
    const client = session(t, storage, null, true)
    client.box.saveAlarm(null, { ...alarm, target: alarmTarget(upcoming) })
    client.receive({ messageType: 'STATE_SYNC', kind: 'ALARM', count: 0, index: 0, status: 'OK',
      requestId: client.sent[0].requestId, alarmEditVersion: 1 })
    client.receive({ requestId: client.state.alarm.id, messageType: 'ALARM_UPDATE_ACK', status })
    assert.equal(client.state.alarm.state, status)
    const reopened = session(t, storage, null, true)
    assert.equal(reopened.state.alarm.state, status)
    assert.equal(reopened.sent.length, 0)
  }
})

test('one shared writer serializes two pages and ignores a late guard from the old alarm draft', t => {
  const storage = disk()
  const app = { $def: {} }
  const pending = []
  const save = storage.set
  storage.set = op => pending.push(() => save(op))
  const a = wearOutbox(storage, app)
  const b = wearOutbox(storage, app)
  assert.equal(a, b)
  let state, late
  const off = a.subscribe(value => { state = value })
  t.after(off)
  const { snapshot, frame } = fixture()
  a.saveAlarm(null, alarm)
  b.saveEdit(snapshot, frame)
  assert.equal(pending.length, 1)
  pending.shift()()
  const old = state.alarm
  assert.equal(state.edit, null)
  pending.shift()()
  assert.equal(state.edit.frame.messageId, messageId)
  b.saveAlarm(old, { ...alarm, title: 'Exam' })
  a.transition('alarm', old, 'SENT', status => { late = status })
  pending.shift()()
  assert.equal(late, 'changed')
  assert.equal(state.alarm.title, 'Exam')
  assert.equal(state.alarm.state, 'QUEUED')
  const cold = session(t, storage, snapshot)
  assert.deepEqual(cold.state, state)
})
