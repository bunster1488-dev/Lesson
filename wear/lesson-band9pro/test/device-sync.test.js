const test = require('node:test')
const assert = require('node:assert/strict')
const { decodeNotes, openWearNotes } = require('../src/common/wear-notes')
const { actionMatchesAlert, decodeAlerts, openWearAlerts } = require('../src/common/wear-alerts')

function fixture() {
  const frames = []
  const disk = new Map()
  const channel = { send({ data }) { frames.push(data) } }
  return {
    frames, disk, channel, load: () => ({ instance: () => channel }),
    storage: {
      get({ key, default: fallback, success }) { success(disk.get(key) || fallback) },
      set({ key, value, success }) { disk.set(key, value); success() }
    },
    reply(type, fields) {
      channel.onmessage({ data: JSON.stringify({ schemaVersion: 1, messageType: type,
        requestId: frames.at(-1).requestId, status: 'OK', ...fields }) })
    },
    saved() { return [...disk.values()][0] }
  }
}

test('a watch note is saved before XMS and a conflicting phone draft leaves its text intact', () => {
  const env = fixture()
  let visible
  let watch = openWearNotes(env.storage, env.load, notes => { visible = notes })
  watch.save('', 'Cell', 'Chapter 3', () => {})
  assert.equal(decodeNotes(env.saved())[0].status, 'pending')
  watch.stop()

  watch = openWearNotes(env.storage, env.load, notes => { visible = notes })
  assert.equal(env.frames.at(-1).messageType, 'NOTE_UPDATE')
  const id = env.frames.at(-1).noteId
  env.reply('NOTE_ACK', { status: 'CONFLICT' })
  assert.equal(visible[0].status, 'conflict')
  assert.equal(visible[0].text, 'Chapter 3')
  assert.equal(visible[0].id, id)
  watch.stop()
})

test('watch note upload stores the phone revision then accepts a subsequent phone edit', () => {
  const env = fixture()
  let visible
  const watch = openWearNotes(env.storage, env.load, notes => { visible = notes })
  env.reply('NOTE_ITEM', { index: 0, count: 0 })
  watch.save('', 'Cell', 'Chapter 3', () => {})
  const id = env.frames.at(-1).noteId
  env.reply('NOTE_ACK', { revision: 'a'.repeat(24) })
  env.reply('NOTE_ITEM', { index: 0, count: 1,
    note: { id, title: 'Biology', text: 'Chapter 4', revision: 'b'.repeat(24), createdAt: 1, updatedAt: 2 } })
  assert.equal(visible[0].text, 'Chapter 4')
  assert.equal(visible[0].revision, 'b'.repeat(24))
  watch.stop()
})

test('alarms request exact occurrence and persist a review across restart before sending', () => {
  const env = fixture()
  const item = { id: '00000000-0000-0000-0000-000000000004', occurrenceId: '00000000-0000-0000-0000-000000000005',
    mode: 'CARDS', time: 42, title: 'Review', text: '', vibrate: true,
    card: { id: '17', expectedReviews: '4', front: 'Term', back: 'Definition' } }
  let vibrations = 0
  let watch = openWearAlerts(env.storage, env.load, () => {}, () => { vibrations++ })
  env.reply('STATE_SYNC', { index: 0, kind: 'ALARM', count: 1, item })
  env.reply('STATE_SYNC', { index: 0, kind: 'REMINDER', count: 0 })
  assert.equal(vibrations, 1)
  watch.action('FLASHCARD_REVIEW', item, 'GOOD')
  assert.equal(decodeAlerts(env.saved()).actions[0].fields.expectedReviews, '4')
  const request = env.frames.at(-1)
  watch.stop()
  watch = openWearAlerts(env.storage, env.load, () => {}, () => { vibrations++ })
  assert.deepEqual(env.frames.at(-1), request)
  env.reply('REVIEW_ACK', {})
  assert.deepEqual(decodeAlerts(env.saved()).actions, [])
  env.reply('STATE_SYNC', { index: 0, kind: 'ALARM', count: 1, item })
  env.reply('STATE_SYNC', { index: 0, kind: 'REMINDER', count: 0 })
  assert.equal(vibrations, 1)
  watch.action('FLASHCARD_REVIEW', item, 'GOOD', 'Wrong answer')
  env.reply('REVIEW_ACK', { status: 'INVALID' })
  assert.deepEqual(decodeAlerts(env.saved()).actions, [])
  env.reply('STATE_SYNC', { index: 0, kind: 'ALARM', count: 1, item })
  env.reply('STATE_SYNC', { index: 0, kind: 'REMINDER', count: 0 })
  watch.action('ALARM_SNOOZE', item)
  assert.equal(env.frames.at(-1).messageType, 'ALARM_SNOOZE')
  watch.stop()
})

test('due reminders keep exact persisted actions until a matching terminal phone ACK', () => {
  const env = fixture()
  const item = { id: '00000000-0000-0000-0000-000000000004', time: 1796490481524,
    triggered: true, actionable: true, title: 'Review', text: 'Chapter 3' }
  let watch = openWearAlerts(env.storage, env.load, () => {}, () => {})
  try {
    env.reply('STATE_SYNC', { index: 0, kind: 'ALARM', count: 0 })
    env.reply('STATE_SYNC', { index: 0, kind: 'REMINDER', count: 1, item })
    const action = 'REMINDER_SNOOZE'
    watch.action(action, { ...item, triggered: false, actionable: false })
    assert.equal(decodeAlerts(env.saved()).actions.length, 0)

    watch.action(action, item)
    watch.action('REMINDER_COMPLETE', item)
    const request = env.frames.at(-1)
    const [queued] = decodeAlerts(env.saved()).actions
    assert.equal(queued.id, request.requestId)
    assert.equal(request.messageType, action)
    assert.deepEqual(queued.fields, { reminderId: item.id, occurrence: item.time })
    assert.equal(actionMatchesAlert(queued, item, 'REMINDER'), true)
    assert.equal(actionMatchesAlert(queued, { ...item, time: item.time + 1 }, 'REMINDER'), false)
    assert.equal(decodeAlerts(env.saved()).actions.length, 1)

    watch.stop()
    watch = openWearAlerts(env.storage, env.load, () => {}, () => {})
    env.channel.onopen()
    assert.deepEqual(env.frames.at(-1), request)
    env.reply('ALARM_ACK', {})
    env.reply('REMINDER_ACK', { requestId: '1796490481524-aabbaabbaabbaabb' })
    assert.deepEqual(decodeAlerts(env.saved()).actions, [queued])
    env.reply('REMINDER_ACK', {})
    assert.deepEqual(decodeAlerts(env.saved()).actions, [])

    env.reply('STATE_SYNC', { index: 0, kind: 'ALARM', count: 0 })
    const rescheduled = { ...item, time: item.time + 300000 }
    env.reply('STATE_SYNC', { index: 0, kind: 'REMINDER', count: 1, item: rescheduled })
    watch.action('REMINDER_COMPLETE', rescheduled)
    assert.equal(env.frames.at(-1).messageType, 'REMINDER_COMPLETE')
    assert.equal(env.frames.at(-1).occurrence, rescheduled.time)
    env.reply('REMINDER_ACK', { status: 'UNAVAILABLE' })
    assert.deepEqual(decodeAlerts(env.saved()).actions, [])

    env.reply('STATE_SYNC', { index: 0, kind: 'ALARM', count: 0 })
    const recurring = { ...rescheduled, repeating: true }
    env.reply('STATE_SYNC', { index: 0, kind: 'REMINDER', count: 1, item: recurring })
    watch.action('REMINDER_DISABLE', { ...recurring, repeating: false })
    assert.deepEqual(decodeAlerts(env.saved()).actions, [])
    watch.action('REMINDER_DISABLE', recurring)
    const disable = env.frames.at(-1)
    assert.equal(disable.messageType, 'REMINDER_DISABLE')
    assert.equal(disable.reminderId, recurring.id)
    assert.equal(disable.occurrence, recurring.time)
    watch.stop()
    watch = openWearAlerts(env.storage, env.load, () => {}, () => {})
    assert.deepEqual(env.frames.at(-1), disable)
    env.reply('REMINDER_ACK', {})
    assert.deepEqual(decodeAlerts(env.saved()).actions, [])
  } finally {
    watch.stop()
  }
})

test('revoked alert sharing clears cached alerts and queued commands across restart', () => {
  const env = fixture()
  const alarm = { id: '00000000-0000-0000-0000-000000000001',
    occurrenceId: '00000000-0000-0000-0000-000000000002', mode: 'NORMAL',
    time: 1796490481524, title: 'Alarm', text: '', vibrate: false }
  const reminder = { id: '00000000-0000-0000-0000-000000000003',
    time: 1796490481524, triggered: true, actionable: true, title: 'Review', text: '' }
  let visible
  let connected
  let status
  const report = (state, ready, linkUp, message) => {
    visible = state
    connected = linkUp
    status = message
  }
  let watch = openWearAlerts(env.storage, env.load, report, () => {})
  try {
    env.reply('STATE_SYNC', { index: 0, kind: 'ALARM', count: 1, item: alarm })
    env.reply('STATE_SYNC', { index: 0, kind: 'REMINDER', count: 1, item: reminder })
    watch.action('ALARM_SNOOZE', alarm)
    watch.action('REMINDER_COMPLETE', reminder)
    assert.equal(decodeAlerts(env.saved()).actions.length, 2)

    env.reply('ALARM_ACK', { status: 'SHARING_OFF' })
    assert.equal(status, 'disabled')
    assert.equal(connected, false)
    assert.deepEqual(visible.alarms, [])
    assert.deepEqual(visible.reminders, [])
    assert.deepEqual(decodeAlerts(env.saved()).actions, [])

    watch.stop()
    watch = openWearAlerts(env.storage, env.load, report, () => {})
    assert.equal(env.frames.at(-1).messageType, 'STATE_SYNC')
    env.reply('STATE_SYNC', { index: 0, kind: 'ALARM', count: 1, item: alarm })
    env.reply('STATE_SYNC', { index: 0, kind: 'REMINDER', count: 1, item: reminder })
    assert.deepEqual(visible.alarms, [alarm])
    assert.deepEqual(visible.reminders, [reminder])
    assert.equal(connected, true)
  } finally {
    watch.stop()
  }
})

test('revoked alert sharing between polls drops the partial snapshot and prior cache', () => {
  const env = fixture()
  const alarm = { id: '00000000-0000-0000-0000-000000000001',
    upcoming: true, time: 1796490481524, title: 'Alarm', text: '' }
  const reminder = { id: '00000000-0000-0000-0000-000000000003',
    time: 1796490481524, triggered: true, actionable: true, title: 'Review', text: '' }
  env.disk.set('lesson-wear-alerts-v1', JSON.stringify({
    version: 1, alarms: [alarm], reminders: [reminder], actions: [], seen: []
  }))
  let status
  const watch = openWearAlerts(env.storage, env.load, (state, ready, connected, message) => {
    status = message
  }, () => {})
  try {
    env.reply('STATE_SYNC', { index: 0, kind: 'ALARM', count: 1, item: alarm })
    env.reply('STATE_SYNC', { status: 'SHARING_OFF' })
    assert.equal(status, 'disabled')
    assert.deepEqual(decodeAlerts(env.saved()), { alarms: [], reminders: [], actions: [], seen: [] })
  } finally {
    watch.stop()
  }
})

test('alert revocation stays visible and retries erasure after a storage failure', () => {
  const env = fixture()
  const alarm = { id: '00000000-0000-0000-0000-000000000001',
    upcoming: true, time: 1796490481524, title: 'Alarm', text: '' }
  env.disk.set('lesson-wear-alerts-v1', JSON.stringify({
    version: 1, alarms: [alarm], reminders: [], actions: [], seen: []
  }))
  const save = env.storage.set
  env.storage.set = ({ fail }) => fail()
  let visible
  let status
  const watch = openWearAlerts(env.storage, env.load, (state, ready, connected, message) => {
    visible = state
    status = message
  }, () => {})
  try {
    env.reply('STATE_SYNC', { status: 'SHARING_OFF' })
    assert.equal(status, 'error')
    assert.deepEqual(visible.alarms, [])
    assert.deepEqual(decodeAlerts(env.saved()).alarms, [alarm])
    const sent = env.frames.length

    env.storage.set = save
    env.channel.onopen()
    assert.equal(status, 'disabled')
    assert.deepEqual(decodeAlerts(env.saved()).alarms, [])
    assert.equal(env.frames.length, sent)
  } finally {
    watch.stop()
  }
})

for (const seen of [true, false]) {
  test('snooze during refresh flushes immediately after the ' + (seen ? 'unchanged' : 'updated') + ' snapshot', t => {
    const env = fixture()
    const alarm = { id: '00000000-0000-0000-0000-000000000034', occurrenceId: '00000000-0000-0000-0000-000000000035',
      mode: 'NORMAL', time: 1810000000000, title: 'Test', text: '', vibrate: false }
    env.disk.set('lesson-wear-alerts-v1', JSON.stringify({ version: 1, alarms: [alarm], reminders: [], actions: [],
      seen: seen ? [alarm.occurrenceId] : [] }))
    const watch = openWearAlerts(env.storage, env.load, () => {}, () => {})
    t.after(() => watch.stop())
    watch.action('ALARM_SNOOZE', alarm)
    watch.action('ALARM_SNOOZE', alarm)
    const queued = decodeAlerts(env.saved()).actions
    assert.equal(queued.length, 1)
    env.reply('STATE_SYNC', { kind: 'ALARM', index: 0, count: 1, item: alarm })
    assert.deepEqual(env.frames.map(frame => frame.messageType), ['STATE_SYNC', 'STATE_SYNC'])
    env.reply('STATE_SYNC', { kind: 'REMINDER', index: 0, count: 0 })
    assert.equal(env.frames.at(-1).messageType, 'ALARM_SNOOZE')
    assert.equal(env.frames.at(-1).requestId, queued[0].id)
    assert.equal(env.frames.length, 3)
    assert.equal(decodeAlerts(env.saved()).actions.length, 1, 'wait for the phone ACK')
    env.reply('ALARM_ACK', {})
    assert.equal(decodeAlerts(env.saved()).actions.length, 0)
  })
}
