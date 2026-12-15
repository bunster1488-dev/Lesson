const test = require('node:test')
const assert = require('node:assert/strict')
const { createEdit } = require('../src/common/schedule-edit')
const { wearOutbox } = require('../src/common/wear-outbox')
const { openWearRetry } = require('../src/common/wear-retry')

const day = { date: '2026-12-08', editable: true, lessons: [
  { editId: '41', subject: 'Istorie', repeat: 'WEEKLY', start: 510, end: 555, number: 1 }
] }
const base = { revision: 11, checksum: 'abcd0001', value: { days: [day] } }
const newer = { ...base, revision: 12, checksum: 'abcd0002' }
const frame = createEdit(base, day, 'UPDATE', { row: '41', start: 510, end: 550 }, '11111111-2222-4333-8444-555555555555')
const edit = { revision: 11, frame, state: 'QUEUED' }
const alarm = { state: 'SENT', id: '1891111111111-abcdefabcdef1234', title: 'Seminar', when: '2100-04-22T09:15' }
const saved = { messageType: 'SCHEDULE_EDIT_RESULT', messageId: frame.messageId, status: 'SAVED' }
const created = { messageType: 'CREATE_ACK', requestId: alarm.id, status: 'OK' }

function fixture(t, initial, snapshot = base, failures = 0) {
  let disk = JSON.stringify({ version: 1, edit: null, alarm: null, ...initial })
  let writes = 0
  const storage = {
    get({ success }) { success(disk) },
    set({ value, success, fail }) {
      writes++
      if (failures > 0) { failures--; fail(); return }
      disk = value
      success()
    }
  }
  const sent = []
  const app = { $def: {} }
  function show(owner = app) {
    const box = wearOutbox(storage, owner)
    const channel = {
      send({ data }) { sent.push(typeof data === 'string' ? JSON.parse(data) : data) },
      getReadyState({ success }) { success({ status: 1 }) }
    }
    let state
    const retry = openWearRetry(box, () => ({ instance: () => channel }), () => snapshot, next => { state = next })
    t.after(() => retry.stop())
    return {
      ...retry, box, get state() { return state },
      receive(reply) { channel.onmessage({ data: JSON.stringify({ schemaVersion: 1, ...reply }) }) }
    }
  }
  return { sent, show, storage, get writes() { return writes }, read: () => JSON.parse(disk), recover() { failures = 0 } }
}

test('a failed SAVED write retries storage only, is bounded, and survives closing the foreground page', t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  const rig = fixture(t, { edit }, base, Infinity)
  const page = rig.show()
  page.receive(saved)
  assert.equal(page.state.edit.state, 'QUEUED')
  assert.equal(rig.read().edit.state, 'QUEUED')
  for (let i = 0; i < 8; i++) t.mock.timers.tick(20000)
  assert.deepEqual(rig.sent, [frame])
  assert.equal(rig.writes, 4)
  page.stop()
  rig.recover()
  t.mock.timers.tick(90000)
  assert.equal(rig.writes, 4)
  const visible = rig.show()
  assert.equal(visible.state.edit.state, 'SAVED')
  visible.stop()
  assert.equal(rig.show({ $def: {} }).state.edit.state, 'SAVED')
  assert.deepEqual(rig.sent, [frame])
})

test('a failed CREATE_ACK deletion retries after 20 seconds without recreating the alarm', t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  const rig = fixture(t, { alarm }, base, 1)
  const page = rig.show()
  page.receive(created)
  t.mock.timers.tick(19999)
  assert.equal(page.state.alarm.state, 'SENT')
  assert.equal(rig.writes, 1)
  t.mock.timers.tick(1)
  assert.equal(page.state.alarm, null)
  assert.equal(rig.writes, 2)
  page.stop()
  assert.equal(rig.show({ $def: {} }).state.alarm, null)
  assert.deepEqual(rig.sent.map(item => item.messageType), ['ALARM_CREATE'])
})

test('refresh during an in-flight write neither replays the edit nor consumes the retry budget', t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  const rig = fixture(t, { edit })
  const write = rig.storage.set
  let pending
  rig.storage.set = request => { pending = request }
  const page = rig.show()
  page.receive(saved)
  for (let i = 0; i < 5; i++) page.refresh()
  rig.storage.set = write
  pending.fail()
  t.mock.timers.tick(20000)
  assert.equal(page.state.edit.state, 'SAVED')
  assert.deepEqual(rig.sent, [frame])
})

test('a failed ALARM_UPDATE_ACK write waits while hidden and reopens without a second probe or update', t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  const target = { alarmId: '11111111-2222-4333-8444-555555555555',
    editOccurrenceId: '22222222-3333-4444-8555-666666666666', baseRevision: '11' }
  const rig = fixture(t, { alarm: { ...alarm, target } }, base, 1)
  const page = rig.show()
  page.receive({ messageType: 'STATE_SYNC', requestId: rig.sent[0].requestId, status: 'OK',
    kind: 'ALARM', index: 0, count: 0, alarmEditVersion: 1 })
  page.receive({ messageType: 'ALARM_UPDATE_ACK', requestId: alarm.id, status: 'ACCESS_REQUIRED' })
  page.stop()
  t.mock.timers.tick(60000)
  assert.equal(rig.writes, 1)
  assert.equal(rig.read().alarm.state, 'SENT')
  assert.equal(rig.show().state.alarm.state, 'ACCESS_REQUIRED')
  assert.deepEqual(rig.sent.map(item => item.messageType), ['STATE_SYNC', 'ALARM_UPDATE'])
})

test('a failed local edit transition leaves the independent alarm live', t => {
  for (const state of ['QUEUED', 'SAVED']) {
    const rig = fixture(t, { edit: { ...edit, state }, alarm }, newer, 1)
    const page = rig.show()
    assert.equal(page.state.edit.state, state)
    assert.deepEqual(rig.sent.map(item => item.messageType), ['ALARM_CREATE'])
    page.receive(created)
    page.refresh()
    assert.equal(rig.read().alarm, null)
    assert.deepEqual(rig.read().edit, state === 'SAVED' ? null : { ...edit, state: 'STALE' })
    assert.equal(rig.sent.length, 1)
    page.stop()
  }
})

test('a failed expiry write does not stall the edit or clobber a replacement with the same alarm ID', t => {
  t.mock.timers.enable({ apis: ['setTimeout'] })
  const old = { ...alarm, when: '2001-01-01T08:00', state: 'QUEUED' }
  const rig = fixture(t, { edit, alarm: old }, base, 1)
  const page = rig.show()
  assert.deepEqual(rig.sent, [frame])
  page.receive(saved)
  assert.deepEqual(page.state.alarm, old)
  page.box.saveAlarm(page.state.alarm, { title: 'Exam', when: alarm.when })
  assert.equal(rig.read().edit.state, 'SAVED')
  assert.deepEqual(rig.read().alarm, { ...alarm, title: 'Exam' })
  page.receive(created)
  t.mock.timers.tick(20000)
  assert.equal(rig.read().alarm, null)
  assert.deepEqual(rig.sent.map(item => item.messageType), ['SCHEDULE_EDIT', 'ALARM_CREATE'])
})
