const test = require('node:test')
const assert = require('node:assert/strict')
const { sharedInterconnect } = require('../src/common/interconnect-hub')

test('a queued chat and a timetable page share one native connection and detach independently', () => {
  let instances = 0
  const sent = []
  const native = { send(options) { sent.push(options.data) } }
  const load = () => ({ instance() { instances++; return native } })
  const schedule = sharedInterconnect(load).instance()
  const chat = sharedInterconnect(load).instance()
  const scheduleFrames = []
  const chatFrames = []
  schedule.onmessage = event => scheduleFrames.push(event.data)
  chat.onmessage = event => { chatFrames.push(event.data); throw new Error('A listener may fail') }
  native.onmessage({ data: 'frame-1' })
  assert.equal(instances, 1)
  assert.deepEqual(chatFrames, ['frame-1'])
  assert.deepEqual(scheduleFrames, ['frame-1'])
  chat.onmessage = null
  native.onmessage({ data: 'frame-2' })
  schedule.send({ data: 'ack' })
  assert.deepEqual(chatFrames, ['frame-1'])
  assert.deepEqual(scheduleFrames, ['frame-1', 'frame-2'])
  assert.deepEqual(sent, ['ack'])
  schedule.onmessage = null
  assert.equal(native.onmessage, null)
  const reopened = sharedInterconnect(load).instance()
  assert.equal(instances, 2)
  reopened.onmessage = () => {}
  reopened.onmessage = null
})
