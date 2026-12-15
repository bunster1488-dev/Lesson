const test = require('node:test')
const assert = require('node:assert/strict')
const { createRequire } = require('node:module')
const { join } = require('node:path')
const { wearApp } = require('./wear-app')

test('shared schedule and chat factories open lazily and do not reuse another page storage wrapper', () => {
  const imports = []
  const local = createRequire(join(__dirname, '../src/app.ux'))
  const app = wearApp(id => { imports.push(id); return local(id) })
  assert.deepEqual(imports, [])
  const links = app.$def.wearLinks()
  assert.equal(app.$def.wearLinks(), links)
  assert.deepEqual(imports, ['./common/schedule-link'])
  const reads = []
  const load = () => { throw Error('empty queue should not attach') }
  const store = page => ({ get({ key, success }) { reads.push([page, key]); success('') } })
  const clock = links.openQueuedChat(load, store('clock'))
  clock.stop()
  const plan = links.openQueuedChat(load, store('plan'))
  plan.stop()
  assert.ok(imports.includes('./common/chat-link'))
  assert.deepEqual(reads, [['clock', 'lesson-wear-chat-v1'], ['plan', 'lesson-wear-chat-v1']])
})

test('page handoff serializes an outstanding chat write before reading through the next native wrapper', () => {
  const { sharedChatStore } = require('../src/common/chat-link')
  const events = []
  let saved, finish
  const first = sharedChatStore({
    set({ value, success }) {
      events.push('start write')
      finish = () => { saved = value; success() }
    }
  })
  const second = sharedChatStore({
    get({ success }) { events.push('read'); success(saved) }
  })
  first.write({ completed: ['q1'] }, ok => { assert.equal(ok, true); events.push('saved') })
  second.read((ok, value) => {
    assert.equal(ok, true)
    assert.deepEqual(JSON.parse(value), { completed: ['q1'] })
    events.push('done')
  })
  assert.deepEqual(events, ['start write'])
  finish()
  assert.deepEqual(events, ['start write', 'saved', 'read', 'done'])
})

test('a hidden reader releases an unanswered native get and late callbacks cannot finish the next task', () => {
  const { sharedChatStore } = require('../src/common/chat-link')
  const links = wearApp(createRequire(join(__dirname, '../src/app.ux'))).$def.wearLinks()
  const events = []
  let oldRead, newRead
  const load = () => { events.push('unexpected attach'); return null }
  const first = links.openQueuedChat(load, {
    get(request) { events.push('read clock'); oldRead = request },
    set() { events.push('unexpected write') }
  })
  first.stop()
  first.stop()
  const second = links.openQueuedChat(load, {
    get(request) { events.push('read plan'); newRead = request }
  })
  assert.deepEqual(events, ['read clock', 'read plan'])
  const writer = sharedChatStore({ set({ success }) { events.push('write'); success() } })
  writer.write({ completed: ['q1'] }, ok => events.push(ok ? 'saved' : 'failed'))
  oldRead.success('stale invalid snapshot')
  oldRead.fail()
  assert.deepEqual(events, ['read clock', 'read plan'])
  newRead.success('')
  newRead.fail()
  assert.deepEqual(events, ['read clock', 'read plan', 'write', 'saved'])
  second.stop()
})

test('stopping a read queued after a write cannot advance or cancel that write', () => {
  const { sharedChatStore } = require('../src/common/chat-link')
  const links = wearApp(createRequire(join(__dirname, '../src/app.ux'))).$def.wearLinks()
  const events = []
  let finish
  const load = () => { events.push('unexpected attach'); return null }
  const writer = sharedChatStore({ set({ success }) { events.push('write'); finish = success } })
  writer.write({ completed: ['q1'] }, ok => events.push(ok ? 'saved' : 'failed'))
  const queued = links.openQueuedChat(load, { get() { events.push('obsolete get') } })
  const next = links.openQueuedChat(load, { get({ success }) { events.push('read plan'); success('') } })
  queued.stop()
  assert.deepEqual(events, ['write'])
  finish()
  assert.deepEqual(events, ['write', 'saved', 'read plan'])
  next.stop()
})

test('a session stopped while saving a repaired snapshot lets the next reader see that write', () => {
  const links = wearApp().$def.wearLinks()
  const events = []
  let saved, finish
  const load = () => { events.push('unexpected attach'); return null }
  const first = links.openQueuedChat(load, {
    get({ success }) { success('invalid') },
    set({ value, success }) {
      events.push('repair')
      finish = () => { saved = value; events.push('committed'); success() }
    }
  })
  first.stop()
  const second = links.openQueuedChat(load, {
    get({ success }) { events.push('read'); success(saved) },
    set() { events.push('unexpected write') }
  })
  assert.deepEqual(events, ['repair'])
  finish()
  assert.deepEqual(events, ['repair', 'committed', 'read'])
  second.stop()
})

test('a stopped Chat cannot ACK early; another storage wrapper sees the commit and ACKs a replay only once', t => {
  const { createChatState } = require('../src/common/chat-link')
  const links = wearApp().$def.wearLinks()
  const sent = []
  const reads = []
  const key = 'lesson-wear-chat-v1'
  const phone = { send({ data }) { sent.push(data) } }
  let disk = ''
  let pause = false
  let finish
  let now = 1796490481524
  function screen(name) {
    const state = createChatState()
    const storage = {
      get(request) {
        if (request.key !== key) return request.success('')
        reads.push(name)
        request.success(disk)
      },
      set({ value, success }) {
        const save = () => { disk = value; success() }
        if (pause) finish = save
        else save()
      }
    }
    const chat = links.openChatLink(() => ({ instance: () => phone }), state, () => {}, {
      storage, now: () => now++, setTimer() {}, clearTimer() {}
    })
    t.after(() => chat.stop())
    return { chat, state }
  }
  function reply(id, kind, text) {
    phone.onmessage({ data: JSON.stringify({ schemaVersion: 1, messageType: 'CHAT_RESPONSE',
      messageId: 'CHAT_RESPONSE-' + id, requestId: id, selectionId: 17, timestamp: now,
      kind, text, moreOnPhone: false }) })
  }
  const first = screen('first')
  reply(sent[0].requestId, 'CONTEXT', 'Lesson готов')
  first.chat.request('EXPLAIN')
  const requestId = sent.find(frame => frame.action === 'EXPLAIN').requestId
  const acks = () => sent.filter(frame => frame.messageType === 'CHAT_ACK' && frame.requestId === requestId)
  pause = true
  reply(requestId, 'ANSWER', 'Saved once')
  first.chat.stop()
  assert.equal(phone.onmessage, null)
  const second = screen('second')
  assert.deepEqual(reads, ['first'])
  assert.equal(acks().length, 0)
  pause = false
  finish()
  assert.deepEqual(reads, ['first', 'second'])
  assert.equal(acks().length, 0)
  assert.equal(second.state.pending, null)
  assert.equal(second.state.history[0].id, requestId)
  reply(sent.findLast(frame => frame.action === 'OPEN').requestId, 'CONTEXT', 'Lesson готов')
  reply(requestId, 'ANSWER', 'Saved once')
  assert.equal(acks().length, 1)
  assert.equal(JSON.parse(disk).history.length, 1)
  assert.equal(sent.filter(frame => frame.action === 'EXPLAIN').length, 1)
})

const { sharedInterconnect } = require('../src/common/interconnect-hub')
const { checksum } = require('../src/common/schedule-link')

const shelf = '[]'
const packet = JSON.stringify({
  schemaVersion: 1, messageType: 'STUDY_PART', messageId: '11111111-2222-4333-8444-555555555556',
  revision: 19, index: 0, count: 1, checksum: checksum(shelf), payload: shelf
})

for (const shared of [true, false]) for (const before of [true, false]) for (const study of [false, true]) {
  const name = [shared ? 'hub wrappers' : 'same listener object', before ? 'hide then show' : 'show then hide',
    study ? 'Study to Study' : 'Study to Plan'].join(' / ')
  test(name, () => {
    const app = wearApp()
    const links = app.$def.wearLinks()
    const sent = []
    const writes = []
    const native = { send({ data, success }) { sent.push(data.messageType); if (success) success() } }
    const raw = () => ({ instance: () => native })
    const load = shared ? () => sharedInterconnect(raw, app) : raw
    const wrapper = owner => ({
      get({ key, success }) { success(key === 'lesson-link-enabled-v1' ? 'yes' : '') },
      set({ key, success }) { writes.push([owner, key]); success() }
    })
    const ready = () => sent.filter(type => type === 'STUDY_READY').length
    const old = links.openScheduleLink(wrapper('old'), load, () => {}, true)
    assert.equal(ready(), 1)
    if (before) old.stop()
    const next = links.openScheduleLink(wrapper('new'), load, () => {}, study)
    if (!before) old.stop()
    old.stop()
    const count = ready()
    const listeners = shared && app.$def.wearInterconnect ? app.$def.wearInterconnect.listeners.size : null
    if (native.onopen) native.onopen()
    const delta = ready() - count
    if (native.onmessage) native.onmessage({ data: packet })
    const acks = sent.filter(type => type === 'STUDY_ACK').length
    next.stop()
    const leaked = ['onmessage', 'onopen'].filter(key => native[key])
    assert.equal(acks, 1, 'the new receiver must survive the previous stop')
    assert.deepEqual(writes, [['new', 'lesson-study-shelf-v1']])
    assert.equal(delta, study ? 1 : 0, 'no hidden READY on reconnect')
    assert.equal(listeners, shared ? 1 : null, 'only the current wrapper is retained')
    assert.deepEqual(leaked, [], 'all page callbacks released')
    assert.ok(!app.$def.wearInterconnect)
  })
}
