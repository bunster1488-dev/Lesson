const test = require('node:test')
const assert = require('node:assert/strict')
const { readWearAppearance, rememberWearAppearance } = require('../src/common/wear-appearance')
const { checksum, receiver } = require('../src/common/schedule-link')

const key = 'lesson-wear-appearance-v1'
const light = { accent: '#2B674E', appearance: { theme: 'light', language: 'ro', reducedMotion: false } }
const dark = { appearance: { theme: 'dark', language: 'en' } }

function snapshot(revision, value) {
  return { revision, value: { ...value, days: [{ lessons: [{ subject: 'Algebra' }] }] } }
}

function read(storage) {
  let result
  readWearAppearance(storage, (value, revision) => { result = [value, revision] })
  return result
}

test('reads validated appearance and reuses it across shows without exposing mutable cache state', () => {
  let reads = 0
  const storage = { get(options) {
    assert.equal(options.key, key)
    reads++
    options.success(JSON.stringify({ revision: 2, ...light, scheduleEdit: true }))
  } }
  const result = read(storage)
  assert.deepEqual(result, [light, 2])
  result[0].appearance.theme = 'amoled'
  assert.deepEqual(read(storage), [light, 2])
  assert.equal(reads, 1)
})

test('storage failures, malformed and oversized records call back once with a cache miss', () => {
  const failures = [
    ({ fail }) => fail(),
    () => { throw new Error('storage unavailable') },
    ({ success, fail }) => { success(''); fail() },
    ({ success }) => success(JSON.stringify({ revision: 2, accent: 'red' })),
    ({ success }) => success(JSON.stringify({ revision: 2, appearance: { theme: 'dark', language: 'de' } })),
    ({ success }) => success(JSON.stringify({ revision: 2, appearance: { ...dark.appearance, reducedMotion: 1 } })),
    ({ success }) => success(JSON.stringify({ revision: 2, ...light, filler: 'x'.repeat(200) })),
    ({ success }) => success(JSON.stringify({ revision: 0, ...light }))
  ]
  failures.forEach(get => {
    const results = []
    readWearAppearance({ get }, value => results.push(value))
    assert.deepEqual(results, [null])
  })
})

test('repeated pending reads share native storage and an unsubscribed page receives no update', () => {
  let reads = 0
  let finish
  const storage = { get({ success }) { reads++; finish = success } }
  const cancel = readWearAppearance(storage, () => assert.fail('old page received an update'))
  cancel()
  let received
  readWearAppearance(storage, value => { received = value })
  finish(JSON.stringify({ revision: 2, ...light }))
  assert.deepEqual(received, light)
  assert.equal(reads, 1)
})

test('migration writes only appearance, deduplicates equal palettes and records an explicit reset', () => {
  const writes = []
  const storage = {
    get({ success }) { success('') },
    set({ key: storageKey, value, success }) {
      assert.equal(storageKey, key)
      writes.push(JSON.parse(value))
      success()
    }
  }
  rememberWearAppearance(storage, snapshot(1, {}))
  rememberWearAppearance(storage, snapshot(2, light))
  rememberWearAppearance(storage, snapshot(3, light))
  assert.deepEqual(read(storage), [light, 3])
  rememberWearAppearance(storage, snapshot(2, dark))
  rememberWearAppearance(storage, snapshot(4, {}))
  assert.deepEqual(writes, [{ revision: 2, ...light }, { revision: 4 }])
  assert.deepEqual(read(storage), [null, 4])
})

test('migration respects the saved revision and skips an equal palette after a process restart', () => {
  let writes = 0
  const storage = {
    get({ success }) { success(JSON.stringify({ revision: 4, ...dark })) },
    set() { writes++ }
  }
  rememberWearAppearance(storage, snapshot(3, light))
  assert.deepEqual(read(storage), [dark, 4])
  rememberWearAppearance(storage, snapshot(5, dark))
  assert.deepEqual(read(storage), [dark, 5])
  assert.equal(writes, 0)
})

test('serializes writes, coalesces newer revisions and ignores late callbacks from failed attempts', () => {
  let cacheRead
  const attempts = []
  const storage = { get(options) { cacheRead = options }, set(options) { attempts.push(options) } }
  rememberWearAppearance(storage, snapshot(4, light))
  rememberWearAppearance(storage, snapshot(3, dark))
  cacheRead.success('')
  assert.equal(attempts.length, 1)
  attempts[0].fail()
  rememberWearAppearance(storage, snapshot(4, light))
  attempts[0].success()
  rememberWearAppearance(storage, snapshot(6, dark))
  rememberWearAppearance(storage, snapshot(5, {}))
  assert.equal(attempts.length, 2)
  attempts[1].success()
  assert.deepEqual(attempts.map(attempt => JSON.parse(attempt.value)), [
    { revision: 4, ...light }, { revision: 4, ...light }, { revision: 6, ...dark }
  ])
  attempts[2].success()
  assert.deepEqual(read(storage), [dark, 6])
})

test('a failed migration read leaves the cache intact and a later verified snapshot can retry', () => {
  let gets = 0
  const writes = []
  const storage = {
    get({ fail, success }) { if (++gets === 1) fail(); else success('') },
    set({ value, success }) { writes.push(JSON.parse(value)); success() }
  }
  rememberWearAppearance(storage, snapshot(2, light))
  assert.equal(writes.length, 0)
  rememberWearAppearance(storage, snapshot(2, light))
  assert.deepEqual(writes, [{ revision: 2, ...light }])
})

test('receiver caches verified appearance only after saving and acknowledging the timetable', () => {
  const body = JSON.stringify({ date: '2026-12-05', timezone: 'Europe/Chisinau', ...light,
    days: Array.from({ length: 7 }, (_, index) => ({ date: '2026-12-' + String(5 + index).padStart(2, '0'), lessons: [] })) })
  const chunks = body.match(/[\s\S]{1,96}/g)
  const frames = chunks.map((payload, index) => JSON.stringify({
    schemaVersion: 1, messageType: 'SCHEDULE_PART', messageId: '11111111-2222-4333-8444-555555555555',
    revision: 3, payload, checksum: checksum(body), index, count: chunks.length
  }))
  const events = []
  let timetable
  const storage = {
    get({ success }) { success('') },
    set(options) {
      events.push(options.key)
      if (options.key === key) options.fail()
      else timetable = options
    }
  }
  const link = receiver(storage, () => events.push('ack'), null)
  frames.forEach(frame => link.packet(frame))
  timetable.fail()
  assert.deepEqual(events, ['lesson-dated-schedule-v1'])
  frames.forEach(frame => link.packet(frame))
  timetable.success()
  assert.deepEqual(events, ['lesson-dated-schedule-v1', 'lesson-dated-schedule-v1', 'ack', key])
})
