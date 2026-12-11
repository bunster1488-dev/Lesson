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

test('pages share a live wrapper and acquire a fresh wrapper after the last listener is removed', () => {
  const fs = require('node:fs')
  const vm = require('node:vm')
  const source = fs.readFileSync(require.resolve('../src/common/interconnect-hub'), 'utf8')
  const first = { module: { exports: {} } }
  const second = { module: { exports: {} } }
  vm.runInNewContext(source, first)
  vm.runInNewContext(source, second)
  const app = { $def: {} }
  const wrappers = []
  let nativeInstances = 0
  const load = () => ({ instance() {
    nativeInstances++
    const wrapper = { send() {} }
    wrappers.push(wrapper)
    return wrapper
  } })
  const clock = first.module.exports.sharedInterconnect(load, app).instance()
  const received = []
  clock.onmessage = event => received.push(event.data)
  const active = second.module.exports.sharedInterconnect(load, app).instance()
  active.onmessage = event => received.push('shared ' + event.data)
  wrappers[0].onmessage({ data: 'clock' })
  assert.equal(nativeInstances, 1)
  clock.onmessage = null
  active.onmessage = null
  assert.equal(wrappers[0].onmessage, null)
  const timetable = second.module.exports.sharedInterconnect(load, app).instance()
  timetable.onmessage = event => received.push(event.data)
  wrappers[1].onmessage({ data: 'timetable' })
  timetable.onmessage = null
  assert.equal(nativeInstances, 2)
  assert.deepEqual(received, ['clock', 'shared clock', 'timetable'])
})
