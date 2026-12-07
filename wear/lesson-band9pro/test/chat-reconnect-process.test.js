const assert = require('node:assert/strict')
const { spawnSync } = require('node:child_process')
const { mkdtempSync, readFileSync, renameSync, rmSync, writeFileSync } = require('node:fs')
const { tmpdir } = require('node:os')
const { join } = require('node:path')
const test = require('node:test')
const { createChatState, createChatStore, openChatLink, openQueuedChat } = require('../src/common/chat-link')
const { sharedInterconnect } = require('../src/common/interconnect-hub')

const sourceUrl = 'https://example.org/biology'

function bandHost(path) {
  let online = false
  let dropFirstAck = false
  const sent = []
  const attempts = []
  const saved = () => JSON.parse(readFileSync(path, 'utf8'))
  const storage = {
    get({ default: fallback, success, fail }) {
      try { success(readFileSync(path, 'utf8')) } catch (error) { if (error.code === 'ENOENT') success(fallback); else fail() }
    },
    set({ value, success, fail }) {
      try { writeFileSync(path + '.next', value); renameSync(path + '.next', path) } catch (_) { return fail() }
      success()
    }
  }
  const channel = {
    send({ data, success, fail }) {
      attempts.push(data)
      if (!online) return fail()
      if (data.messageType === 'CHAT_ACK') {
        const key = data.threadId ? data.requestId + '/' + data.threadId : data.requestId
        assert.ok(saved().completed.includes(key), 'the matching answer must be persisted before ACK')
        if (dropFirstAck) { dropFirstAck = false; return fail() }
      }
      sent.push(data)
      success()
    }
  }
  return {
    sent, attempts, storage, saved, load: () => sharedInterconnect(() => ({ instance: () => channel })),
    connect() { online = true; channel.onopen() },
    disconnect() { online = false; channel.onclose() },
    dropAck() { dropFirstAck = true },
    phone(command, selectionId, fields) {
      const messageType = fields.status ? 'CHAT_STATUS' : 'CHAT_RESPONSE'
      const messageId = messageType + '-' + command.requestId + (fields.status ? '-' + fields.status : '')
      channel.onmessage({ data: JSON.stringify({ schemaVersion: 1, messageType, messageId,
        requestId: command.requestId, timestamp: Date.now(), selectionId, threadId: command.threadId, ...fields }) })
    }
  }
}

const answer = { kind: 'ANSWER', text: 'Cell division produces new cells.', moreOnPhone: false,
  sourceTitle: 'Biology reference', sourceUrl }
const custom = frames => frames.filter(frame => frame.action === 'CUSTOM')
const ack = frames => frames.filter(frame => frame.messageType === 'CHAT_ACK')

const phases = {
  queue(path) {
    const env = bandHost(path)
    const state = createChatState()
    const chat = openChatLink(env.load, state, () => {}, { chatStore: createChatStore(env.storage) })
    try {
      chat.newThread()
      chat.requestText('Search the web for cell division.')
      chat.requestText('What is a nucleus?')
      assert.equal(env.sent.length, 0)
      assert.equal(env.saved().pending.selection, null)
      assert.equal(env.saved().waiting.length, 1)
      assert.notEqual(env.saved().pending.id, env.saved().waiting[0].id)
    } finally { chat.stop() }
  },
  admit(path) {
    const env = bandHost(path)
    const before = env.saved()
    const chat = openQueuedChat(env.load, env.storage)
    try {
      assert.equal(env.sent.length, 0)
      env.connect()
      const handshake = env.sent[0]
      assert.equal(handshake.action, 'OPEN')
      const selection = Date.now() - 100
      env.phone(handshake, selection, { kind: 'CONTEXT', text: 'Lesson is ready', moreOnPhone: false })
      const [request] = custom(env.sent)
      assert.equal(request.requestId, before.pending.id)
      assert.equal(request.threadId, before.threadId)
      env.phone(request, selection, { status: 'QUEUED' })
      env.phone(request, selection, { status: 'RUNNING' })
      env.disconnect()
      assert.equal(env.saved().pending.deliveryStatus, 'RUNNING')
      assert.ok(env.saved().pending.deliveredAt)
      assert.equal(env.saved().pending.id, before.pending.id)
      assert.equal(env.saved().waiting[0].id, before.waiting[0].id)
    } finally { chat.stop() }
  },
  result(path) {
    const env = bandHost(path)
    const before = env.saved()
    const chat = openQueuedChat(env.load, env.storage)
    try {
      env.connect()
      const [request] = custom(env.sent)
      assert.equal(request.requestId, before.pending.id)
      assert.equal(request.selectionId, before.selection)
      assert.equal(request.threadId, before.threadId)
      assert.equal(env.sent.some(frame => frame.action === 'OPEN'), false)
      env.phone(request, before.selection, { ...answer, threadId: '1796490481524-bb123456cd234567' })
      assert.equal(env.saved().history.length, 0)
      env.dropAck()
      env.phone(request, before.selection, answer)
      assert.equal(ack(env.sent).length, 0)
      assert.equal(ack(env.attempts)[0].requestId, before.pending.id)
      assert.equal(env.saved().history[0].sourceUrl, sourceUrl)
      assert.equal(env.saved().pending.id, before.waiting[0].id)
      assert.deepEqual(custom(env.sent).map(frame => frame.requestId), [before.pending.id, before.waiting[0].id])
    } finally { chat.stop() }
  },
  replay(path) {
    const env = bandHost(path)
    const before = env.saved()
    const chat = openQueuedChat(env.load, env.storage)
    try {
      env.connect()
      const [request] = custom(env.sent)
      assert.equal(request.requestId, before.pending.id)
      const answered = before.history[0]
      env.phone({ requestId: answered.id, threadId: answered.threadId }, before.selection, answer)
      assert.equal(ack(env.sent)[0].requestId, answered.id)
      assert.deepEqual(env.saved().history, before.history)
      env.phone(request, before.selection, { kind: 'ANSWER', text: 'A nucleus contains DNA.', moreOnPhone: false })
      assert.deepEqual(ack(env.sent).map(frame => frame.requestId), [answered.id, before.pending.id])
      assert.equal(env.saved().pending, null)
      assert.deepEqual(env.saved().history.map(item => [item.id, item.status]),
        [[before.pending.id, 'ANSWERED'], [answered.id, 'ANSWERED']])
    } finally { chat.stop() }
  }
}

const [phase, path] = process.argv.slice(2)
if (phase) {
  phases[phase](path)
} else {
  test('offline Chat and normal page startup retain the exact XMS queue and ACK across Node processes', () => {
    const dir = mkdtempSync(join(tmpdir(), 'lesson-wear-chat-'))
    try {
      for (const step of Object.keys(phases)) {
        const child = spawnSync(process.execPath, [__filename, step, join(dir, 'stored-chat')], { encoding: 'utf8', timeout: 3000 })
        assert.equal(child.status, 0, `${step}: ${child.error || child.stderr || child.stdout}`)
      }
    } finally { rmSync(dir, { recursive: true, force: true }) }
  })
}
