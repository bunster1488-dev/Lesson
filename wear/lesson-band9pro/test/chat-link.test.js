const test = require('node:test')
const assert = require('node:assert/strict')
const { ACTIONS, createChatState, createChatStore, decodeChatPacket, openChatLink, validQuestionDraft } = require('../src/common/chat-link')
const { checksum } = require('../src/common/schedule-link')

const now = 1796490481524
const requestId = now + '-ab123456cd234567'
const selection = now - 50

function frame(type, id = requestId, data = {}) {
  const suffix = data.status ? '-' + data.status : ''
  return { schemaVersion: 1, messageType: type, messageId: type + '-' + id + suffix, requestId: id,
    timestamp: now, selectionId: selection, ...data }
}

function sample(state = createChatState(), options = {}) {
  const sent = []
  const timers = new Map()
  let time = now
  const channel = { send({ data }) { sent.push(data) } }
  const read = (type, id, data) => channel.onmessage({ data: JSON.stringify(frame(type, id, data)) })
  function select(next, enabled = true) {
    channel.onmessage({ data: JSON.stringify({
      schemaVersion: 1, messageType: 'CHAT_CONTEXT', messageId: 'CHAT_CONTEXT-' + next,
      timestamp: now, selectionId: next, enabled
    }) })
  }
  const handle = openChatLink(() => ({ instance: () => channel }), state, () => {}, {
    now: () => time++, random: () => 0.25, setTimer(cb, ms) { timers.set(ms, cb); return ms },
    clearTimer(id) { timers.delete(id) }, ...options
  })
  return { channel, handle, state, sent, timers, read, select }
}

test('rejects malformed envelopes, oversized Unicode, hidden quiz keys and duplicate JSON keys', () => {
  const quiz = frame('CHAT_RESPONSE', requestId, { text: 'Вопрос', kind: 'QUIZ', choices: ['А', 'Б'], moreOnPhone: false })
  assert.deepEqual(decodeChatPacket(JSON.stringify(quiz)), quiz)
  assert.equal(decodeChatPacket(JSON.stringify({ ...quiz, schemaVersion: 2 })), null)
  assert.equal(decodeChatPacket(JSON.stringify({ ...quiz, selectionId: undefined })), null)
  assert.equal(decodeChatPacket(JSON.stringify({ ...quiz, correctIndex: 0 })), null)
  assert.equal(decodeChatPacket(JSON.stringify({ ...quiz, choices: ['А', 'А'] })), null)
  assert.equal(decodeChatPacket(JSON.stringify({ ...quiz, text: '🧮'.repeat(200) })), null)
  assert.equal(decodeChatPacket(JSON.stringify(quiz).replace('"text":', '"text":"duplicate","text":')), null)
})

const paragraph = (text = 'A short explanation', kind = 'ANSWER') => ({ text, kind, moreOnPhone: false })

function confirm(client, next = selection) {
  const id = client.sent.findLast(packet => packet.action === 'OPEN').requestId
  client.read('CHAT_RESPONSE', id, { ...paragraph('Generic handshake', 'CONTEXT'), selectionId: next })
  return id
}

test('a matching localized phone handshake updates and saves the UI language', () => {
  const disk = memoryStorage()
  const first = sample(createChatState(), { chatStore: createChatStore(disk.native) })
  const openId = first.sent[0].requestId
  first.read('CHAT_RESPONSE', requestId, paragraph('Lesson готов', 'CONTEXT'))
  assert.equal(first.state.phoneLanguage, null)
  first.read('CHAT_RESPONSE', openId, paragraph('Lesson готов', 'CONTEXT'))
  assert.equal(first.state.phoneLanguage, 'ru')
  assert.equal(first.state.reply, null)
  first.handle.request('EXPLAIN')
  const question = first.sent.at(-1).requestId
  first.read('CHAT_RESPONSE', question, paragraph('Lesson este gata'))
  assert.equal(first.state.phoneLanguage, 'ru')
  first.handle.stop()
  let restartTime = now + 10000
  const reopened = sample(createChatState(), { chatStore: createChatStore(disk.native), now: () => restartTime++ })
  assert.equal(reopened.state.phoneLanguage, 'ru')
  reopened.read('CHAT_RESPONSE', reopened.sent[0].requestId, paragraph('Lesson este gata', 'CONTEXT'))
  assert.equal(reopened.state.phoneLanguage, 'ro')
})

test('resolving a scoped request restored without a language still fetches the phone locale', () => {
  const queued = { type: 'CHAT_REQUEST', id: requestId, selection, fields: { action: 'EXPLAIN' }, cancel: false }
  const disk = memoryStorage(JSON.stringify({ selection, pending: queued, completed: [] }))
  const client = sample(createChatState(), { chatStore: createChatStore(disk.native) })
  assert.equal(client.sent[0].action, 'EXPLAIN')
  client.read('CHAT_RESPONSE', requestId, paragraph('Finished older request'))
  assert.equal(client.state.reply.text, 'Finished older request')
  const probe = client.sent.findLast(packet => packet.action === 'OPEN')
  assert.ok(probe)
  client.read('CHAT_RESPONSE', probe.requestId, paragraph('Lesson готов', 'CONTEXT'))
  assert.equal(client.state.phoneLanguage, 'ru')
})

test('automatically handshakes without showing OPEN or its response, then correlates answers and ACKs', () => {
  const client = sample()
  const { read, sent, state, timers, handle } = client
  const id = sent[0].requestId
  assert.match(id, /^\d{13}-[a-f0-9]{16}$/)
  assert.equal(sent[0].action, 'OPEN')
  assert.equal(sent[0].selectionId, undefined)
  assert.equal(ACTIONS.includes('OPEN'), false)
  timers.get(950)()
  assert.equal(sent[1].requestId, id)
  read('CHAT_RESPONSE', requestId, paragraph('Wrong ID'))
  assert.equal(state.reply, null)
  confirm(client)
  assert.equal(state.reply, null)
  handle.request('EXPLAIN')
  const command = sent.at(-1)
  read('CHAT_STATUS', command.requestId, { status: 'RUNNING' })
  read('CHAT_STATUS', command.requestId, { status: 'QUEUED' })
  assert.equal(state.status, 'RUNNING')
  assert.equal(timers.has(950), false)
  read('CHAT_RESPONSE', command.requestId, paragraph('Shown'))
  read('CHAT_RESPONSE', command.requestId, paragraph('Late duplicate'))
  assert.equal(state.reply.text, 'Shown')
  assert.deepEqual(sent.slice(-2).map(packet => [packet.messageType, packet.requestId, packet.selectionId]),
    [['CHAT_ACK', command.requestId, selection], ['CHAT_ACK', command.requestId, selection]])
  handle.stop()
  assert.equal(timers.size, 0)
})

test('a confirmed phone context releases a queued question even when the OPEN reply was lost', () => {
  const disk = memoryStorage()
  const client = sample(createChatState(), { chatStore: createChatStore(disk.native) })
  const opening = client.sent[0]
  client.handle.askText('Explain this formula.')
  const queued = disk.saved().pending
  assert.equal(queued.selection, null)
  assert.equal(client.sent.some(frame => frame.action === 'CUSTOM'), false)
  client.select(selection)
  const sent = client.sent.find(frame => frame.action === 'CUSTOM')
  assert.equal(sent.requestId, queued.id)
  assert.equal(sent.threadId, queued.threadId)
  assert.equal(sent.selectionId, selection)
  client.read('CHAT_RESPONSE', opening.requestId, paragraph('Lesson готов', 'CONTEXT'))
  assert.equal(client.state.pending.id, queued.id)
  client.read('CHAT_RESPONSE', sent.requestId, { ...paragraph('A real response would be displayed here.'), threadId: sent.threadId })
  assert.equal(client.state.pending, null)
  client.handle.stop()
})

test('a question typed after unsolicited phone confirmation skips an unanswered OPEN', () => {
  const client = sample()
  client.select(selection)
  client.handle.request('EXPLAIN')
  assert.equal(client.sent.at(-1).action, 'EXPLAIN')
  assert.equal(client.sent.at(-1).selectionId, selection)
  client.handle.stop()
})

test('resumes a pending user request across page reopen and cancels the original ID', () => {
  const first = sample()
  confirm(first)
  first.handle.request('EXPLAIN')
  const id = first.sent.at(-1).requestId
  first.handle.stop()
  assert.equal(first.channel.onmessage, null)
  const reopened = sample(first.state)
  assert.equal(reopened.sent[0].requestId, id)
  reopened.channel.onclose()
  assert.equal(reopened.state.status, 'WAIT_PHONE')
  reopened.channel.onopen()
  assert.equal(reopened.sent.at(-1).requestId, id)
  reopened.handle.cancel()
  assert.equal(reopened.sent.at(-1).messageType, 'CHAT_CANCEL')
  assert.equal(reopened.sent.at(-1).requestId, id)
  reopened.read('CHAT_STATUS', id, { status: 'CANCELLED' })
  assert.equal(reopened.state.pending, null)
  assert.equal(reopened.state.status, 'CANCELLED')
  assert.equal(reopened.sent.at(-1).messageType, 'CHAT_ACK')
})

test('grades only the current quiz choice and accepts a distinct shared response', () => {
  const client = sample()
  const { read, sent, state, handle } = client
  confirm(client)
  handle.request('QUIZ')
  const id = sent.at(-1).requestId
  read('CHAT_RESPONSE', id, { text: '2 + 2?', kind: 'QUIZ', choices: ['3', '4'], moreOnPhone: false })
  handle.answer(2)
  assert.equal(state.pending, null)
  handle.answer(1)
  const answer = sent.at(-1)
  assert.equal(answer.messageType, 'QUIZ_ANSWER')
  assert.equal(answer.quizId, id)
  assert.notEqual(answer.requestId, id)
  assert.equal(answer.choice, 1)
  assert.equal(answer.selectionId, selection)
  read('CHAT_RESPONSE', answer.requestId, paragraph('Correct.', 'EVALUATION'))
  const shareId = 'p-12345678-abcd-1234-abcd-1234567890ab'
  read('CHAT_RESPONSE', shareId, { text: 'Shared text', kind: 'SHARED', moreOnPhone: true })
  assert.equal(state.shared.text, 'Shared text')
  assert.equal(sent.at(-1).requestId, shareId)
})

test('routes timetable frames through the active chat listener and ACKs only after storage', () => {
  const writes = []
  const storage = {
    get({ key, success, fail }) { if (key === 'lesson-link-enabled-v1') success('yes'); else fail() },
    set(options) { writes.push(options) }
  }
  const { channel, sent, state } = sample(createChatState(), { storage })
  const date = '2026-12-05'
  const days = Array.from({ length: 7 }, (_, i) => ({ date: '2026-12-' + String(5 + i).padStart(2, '0'), lessons: [] }))
  const body = JSON.stringify({ date, timezone: 'Europe/Chisinau', days })
  const parts = body.match(/.{1,96}/g)
  const scheduleId = 'abcd1234-abcd-1234-abcd-012345678901'
  parts.forEach((payload, index) => channel.onmessage({ data: JSON.stringify({
    schemaVersion: 1, messageType: 'SCHEDULE_PART', messageId: scheduleId, revision: now,
    checksum: checksum(body), index, count: parts.length, payload
  }) }))
  assert.equal(writes.length, 1)
  assert.equal(sent.some(packet => packet.messageType === 'SCHEDULE_ACK'), false)
  writes[0].success()
  assert.equal(sent.at(-1).messageType, 'SCHEDULE_ACK')
  assert.equal(sent.at(-1).messageId, scheduleId)
  assert.equal(state.reply, null)
})

test('selection change retires a pending request and drops old and uncorrelated replies', () => {
  const client = sample()
  const { read, state, sent, timers, handle, select } = client
  confirm(client)
  handle.request('EXPLAIN')
  const oldId = sent.at(-1).requestId
  const response = paragraph('Old reply')
  read('CHAT_RESPONSE', oldId, response)
  assert.equal(state.reply.text, 'Old reply')
  handle.request('EXPLAIN')
  const active = sent.at(-1)
  assert.equal(active.selectionId, selection)
  read('CHAT_STATUS', active.requestId, { status: 'RUNNING' })
  read('CHAT_RESPONSE', requestId, { ...response, selectionId: selection + 3 })
  assert.equal(state.pending.id, active.requestId)
  assert.equal(state.selection, selection)
  select(selection + 1)
  assert.equal(state.reply, null)
  assert.equal(state.pending, null)
  assert.equal(timers.size, 0)
  assert.equal(state.status, 'CONTEXT_CHANGED')
  const before = sent.length
  read('CHAT_RESPONSE', active.requestId, response)
  read('CHAT_RESPONSE', oldId, response)
  read('CHAT_RESPONSE', 'p-12345678-abcd-1234-abcd-1234567890ab', { ...response, kind: 'SHARED' })
  select(selection)
  assert.equal(state.reply, null)
  assert.equal(state.shared, null)
  assert.equal(sent.length, before)
  handle.request('EXPLAIN')
  assert.equal(sent.at(-1).selectionId, selection + 1)
  assert.notEqual(sent.at(-1).requestId, active.requestId)
})

test('a scoped rejection updates selection and acknowledges the correlated terminal retry', () => {
  const { read, state, sent, handle } = sample()
  read('CHAT_STATUS', sent[0].requestId, { status: 'NEED_CONTEXT' })
  handle.request('EXPLAIN')
  const id = sent.at(-1).requestId
  const rejection = { status: 'CONTEXT_CHANGED', selectionId: selection + 1 }
  read('CHAT_STATUS', id, rejection)
  read('CHAT_STATUS', id, rejection)
  assert.equal(state.pending, null)
  assert.equal(state.selection, selection + 1)
  assert.deepEqual(sent.slice(-2).map(packet => [packet.messageType, packet.requestId, packet.selectionId]),
    [['CHAT_ACK', id, selection + 1], ['CHAT_ACK', id, selection + 1]])
})

test('disconnect and page reopen discard displayed text and start with a fresh OPEN', () => {
  const first = sample()
  confirm(first)
  first.handle.request('EXPLAIN')
  const prior = first.sent.at(-1).requestId
  first.read('CHAT_RESPONSE', prior, paragraph('Old'))
  first.channel.onclose()
  assert.equal(first.state.reply, null)
  first.handle.stop()
  const reopened = sample(first.state, { now: () => now + 25 })
  assert.equal(reopened.sent[0].action, 'OPEN')
  assert.equal(reopened.sent[0].selectionId, undefined)
  assert.notEqual(reopened.sent[0].requestId, prior)
})

test('a timetable transfer that overlaps chat storage initialization stays intact', () => {
  const reads = []
  const writes = []
  const storage = { get(options) { reads.push(options) }, set(options) { writes.push(options) } }
  const { channel, sent } = sample(createChatState(), { storage })
  const days = Array.from({ length: 7 }, (_, i) => ({ date: '2026-12-' + String(5 + i).padStart(2, '0'), lessons: [] }))
  const body = JSON.stringify({ date: '2026-12-05', timezone: 'Europe/Chisinau', days })
  const parts = body.match(/.{1,96}/g)
  const messageId = 'abcd1234-abcd-1234-abcd-012345678901'
  const frames = parts.map((payload, index) => ({ data: JSON.stringify({
    schemaVersion: 1, messageType: 'SCHEDULE_PART', messageId, revision: now,
    checksum: checksum(body), index, count: parts.length, payload
  }) }))
  channel.onmessage(frames[0])
  reads[0].success('yes')
  frames.slice(1).forEach(channel.onmessage)
  assert.equal(writes.length, 0)
  reads[1].fail()
  assert.equal(writes.length, 1)
  assert.equal(sent.some(packet => packet.messageType === 'SCHEDULE_ACK'), false)
  writes[0].success()
  assert.equal(sent.at(-1).messageId, messageId)
})

test('invalidation before its correlated terminal status retains a retry ACK tombstone', () => {
  const { select, read, sent, state, handle } = sample()
  read('CHAT_STATUS', sent[0].requestId, { status: 'NEED_CONTEXT' })
  handle.request('EXPLAIN')
  const id = sent.at(-1).requestId
  select(selection + 1)
  assert.equal(state.pending, null)
  const rejection = { status: 'CONTEXT_CHANGED', selectionId: selection + 1 }
  read('CHAT_STATUS', id, rejection)
  read('CHAT_STATUS', id, rejection)
  assert.deepEqual(sent.slice(-2).map(packet => [packet.messageType, packet.requestId, packet.selectionId]),
    [['CHAT_ACK', id, selection + 1], ['CHAT_ACK', id, selection + 1]])
})

test('disabling erases the displayed result and the privacy timer does not renew on a replay', () => {
  const client = sample()
  const { select, read, sent, state, timers, handle } = client
  const response = paragraph('Private')
  confirm(client)
  handle.request('EXPLAIN')
  const first = sent.at(-1).requestId
  read('CHAT_RESPONSE', first, response)
  assert.equal(state.reply.text, 'Private')
  select(selection + 1, false)
  assert.equal(state.reply, null)
  assert.equal(state.status, 'DISABLED')
  read('CHAT_RESPONSE', first, response)
  assert.equal(state.reply, null)
  select(selection + 2)
  handle.request('EXPLAIN')
  const second = sent.at(-1).requestId
  const newResponse = { ...response, selectionId: selection + 2 }
  read('CHAT_RESPONSE', second, newResponse)
  assert.equal(state.reply.text, 'Private')
  const displayDelay = [...timers.keys()].find(delay => delay > 119000 && delay <= 120000)
  const expire = timers.get(displayDelay)
  read('CHAT_RESPONSE', second, newResponse)
  assert.equal(timers.get(displayDelay), expire)
  expire()
  assert.equal(state.reply, null)
  assert.equal(state.shared, null)
})

function memoryStorage(initial, delayed = false) {
  let saved = initial || ''
  const writes = []
  const native = {
    get({ success }) { success(saved) },
    set({ value, success, fail }) {
      const entry = { value, fail, save() { saved = value; success() } }
      writes.push(entry)
      if (!delayed) entry.save()
    }
  }
  return { native, writes, saved: () => JSON.parse(saved) }
}

test('a cold restart restores a queued command and binds its original ID after automatic setup', () => {
  const disk = memoryStorage()
  const first = sample(createChatState(), { chatStore: createChatStore(disk.native) })
  first.handle.request('EXPLAIN')
  assert.equal(first.sent.every(packet => packet.action === 'OPEN'), true)
  const queued = disk.saved().pending
  assert.equal(queued.selection, null)
  first.timers.get(6500)()
  assert.equal(first.state.status, 'WAIT_PHONE')
  assert.equal(typeof first.timers.get(2500), 'function')
  first.handle.stop()
  let restartTime = now + 9000
  const second = sample(createChatState(), { chatStore: createChatStore(disk.native), now: () => restartTime++ })
  second.read('CHAT_STATUS', second.sent[0].requestId, { status: 'DISABLED' })
  assert.equal(second.state.pending.id, queued.id)
  second.channel.onopen()
  confirm(second, selection + 1)
  assert.equal(second.sent.at(-1).action, 'EXPLAIN')
  assert.equal(second.sent.at(-1).requestId, queued.id)
  assert.equal(disk.saved().pending.selection, selection + 1)
  second.handle.stop()
  const third = sample(createChatState(), { chatStore: createChatStore(disk.native), now: () => now + 15000 })
  assert.equal(third.sent[0].requestId, queued.id)
  assert.equal(third.sent[0].selectionId, selection + 1)
})

test('failed persistence never transmits a new command and a terminal answer waits for a durable ACK checkpoint', () => {
  const disk = memoryStorage('', true)
  const first = sample(createChatState(), { chatStore: createChatStore(disk.native) })
  confirm(first)
  disk.writes.at(-1).save()
  first.handle.request('EXPLAIN')
  assert.notEqual(first.sent.at(-1).action, 'EXPLAIN')
  disk.writes.at(-1).fail()
  assert.equal(first.state.status, 'STORAGE_ERROR')
  first.handle.request('EXPLAIN')
  assert.notEqual(first.sent.at(-1).action, 'EXPLAIN')
  disk.writes.at(-1).save()
  const id = first.sent.at(-1).requestId
  first.read('CHAT_RESPONSE', id, paragraph('Stored answer'))
  assert.equal(first.state.reply, null)
  assert.notEqual(first.sent.at(-1).messageType, 'CHAT_ACK')
  disk.writes.at(-1).save()
  assert.equal(disk.saved().receipt.frame.requestId, id)
  assert.equal(disk.saved().pending, null)
  assert.equal(first.sent.at(-1).messageType, 'CHAT_ACK')
  first.handle.stop()
  const second = sample(createChatState(), { chatStore: createChatStore(disk.native), now: () => now + 1000 })
  assert.equal(second.state.reply, null)
  confirm(second)
  disk.writes.at(-1).save()
  assert.equal(second.state.reply.text, 'Stored answer')
})

test('an expired queue and answer are erased before another send', () => {
  const disk = memoryStorage()
  const first = sample(createChatState(), { chatStore: createChatStore(disk.native) })
  confirm(first)
  first.handle.request('EXPLAIN')
  const id = disk.saved().pending.id
  first.handle.stop()
  const second = sample(createChatState(), { chatStore: createChatStore(disk.native), now: () => now + 86401000 })
  assert.equal(second.sent[0].action, 'OPEN')
  assert.notEqual(second.sent[0].requestId, id)
  assert.equal(disk.saved().pending, null)
})

test('a queued request remains pending when a terminal answer cannot be written', () => {
  const disk = memoryStorage('', true)
  const client = sample(createChatState(), { chatStore: createChatStore(disk.native) })
  confirm(client)
  disk.writes.at(-1).save()
  client.handle.request('EXPLAIN')
  disk.writes.at(-1).save()
  const request = client.sent.at(-1)
  client.read('CHAT_RESPONSE', request.requestId, paragraph())
  disk.writes.at(-1).fail()
  assert.equal(client.state.pending.id, request.requestId)
  assert.equal(client.state.reply, null)
  assert.notEqual(client.sent.at(-1).messageType, 'CHAT_ACK')
})

test('receiver readiness resumes a pinned request without repeating it for an idle rebind announcement', () => {
  const disk = memoryStorage()
  const first = sample(createChatState(), { chatStore: createChatStore(disk.native) })
  confirm(first)
  first.handle.request('EXPLAIN')
  const id = first.sent.at(-1).requestId
  first.handle.stop()

  const resume = sample(createChatState(), { chatStore: createChatStore(disk.native), pendingOnly: true })
  assert.equal(resume.sent[0].requestId, id)
  resume.timers.get(6500)()
  assert.equal(resume.state.status, 'WAIT_PHONE')
  resume.select(selection)
  assert.equal(resume.sent.at(-1).requestId, id)
  const afterReadiness = resume.sent.length
  resume.select(selection)
  assert.equal(resume.sent.length, afterReadiness)
})

test('a disabled context announcement does not release a saved command', () => {
  const client = sample()
  client.handle.request('EXPLAIN')
  client.select(selection, false)
  assert.equal(client.sent.some(packet => packet.action === 'EXPLAIN'), false)
  assert.equal(client.state.status, 'DISABLED')
  assert.equal(client.state.pending.selection, null)
  client.handle.stop()
})

test('clock and timetable pending-only startup leaves the chat channel idle when the queue is empty', () => {
  const disk = memoryStorage()
  const idle = sample(createChatState(), { chatStore: createChatStore(disk.native), pendingOnly: true })
  assert.deepEqual(idle.sent, [])
  assert.equal(idle.channel.onmessage, undefined)
})

test('a question from the daily screen starts a scoped chat without a separate setup step', () => {
  const client = sample()
  confirm(client)
  client.handle.askText('Расскажи про § 2,11')
  assert.match(client.state.threadId, /^\d{13}-[a-f0-9]{16}$/)
  assert.equal(client.sent.at(-1).threadId, client.state.threadId)
  assert.equal(client.sent.at(-1).text, 'Расскажи про § 2,11')
})

test('only the originating request and thread can update the chat or receive an ACK', () => {
  const client = sample()
  const { handle, state, read, sent } = client
  confirm(client)
  handle.newThread()
  const threadId = state.threadId
  assert.match(threadId, /^\d{13}-[a-f0-9]{16}$/)
  handle.requestText('   Где находится Chișinău?   ')
  const first = sent.at(-1)
  assert.equal(first.action, 'CUSTOM')
  assert.equal(first.text, 'Где находится Chișinău?')
  assert.equal(first.threadId, threadId)
  handle.newThread()
  handle.dailyThread()
  assert.equal(state.threadId, threadId)
  assert.equal(state.pending.id, first.requestId)

  const otherThread = now + '-0123456789abcdef'
  read('CHAT_STATUS', first.requestId, { status: 'DISABLED', selectionId: selection + 1, threadId: otherThread })
  read('CHAT_RESPONSE', first.requestId, paragraph('Thread field missing'))
  assert.equal(state.selection, selection)
  assert.equal(state.pending.id, first.requestId)
  assert.equal(state.reply, null)
  assert.equal(sent.at(-1), first)

  const answer = { ...paragraph('Correct thread'), threadId }
  read('CHAT_RESPONSE', first.requestId, answer)
  assert.equal(state.reply.text, answer.text)
  assert.equal(sent.at(-1).threadId, threadId)
  assert.equal(sent.at(-1).requestId, first.requestId)

  handle.newThread()
  assert.notEqual(state.threadId, threadId)
  assert.equal(state.reply, null)
  handle.request('EXPLAIN')
  const second = sent.at(-1)
  assert.notEqual(second.threadId, first.threadId)
  read('CHAT_RESPONSE', first.requestId, { ...answer, threadId: second.threadId })
  assert.equal(sent.at(-1), second)
  read('CHAT_RESPONSE', first.requestId, answer)
  assert.equal(sent.at(-1).messageType, 'CHAT_ACK')
  assert.equal(sent.at(-1).threadId, first.threadId)
  assert.equal(state.reply, null)
  assert.equal(state.pending.id, second.requestId)

  read('CHAT_RESPONSE', second.requestId, { ...paragraph('Second chat'), threadId: second.threadId })
  handle.dailyThread()
  handle.request('CONTINUE')
  assert.equal(state.threadId, null)
  assert.equal(sent.at(-1).threadId, undefined)
})

test('a cold restart preserves both scoped IDs through send, cancel and durable acknowledgement', () => {
  const disk = memoryStorage()
  const first = sample(createChatState(), { chatStore: createChatStore(disk.native) })
  first.handle.newThread()
  first.handle.requestText('Ce este accelerația?')
  const { threadId, pending } = disk.saved()
  assert.equal(pending.threadId, threadId)
  assert.equal(pending.selection, null)
  first.handle.stop()

  const second = sample(createChatState(), { chatStore: createChatStore(disk.native),
    pendingOnly: true, now: () => now + 9000 })
  assert.equal(second.sent[0].threadId, undefined)
  confirm(second)
  const command = second.sent.at(-1)
  assert.equal(command.requestId, pending.id)
  assert.equal(command.threadId, threadId)
  assert.equal(command.text, pending.fields.text)
  second.channel.onclose()
  second.channel.onopen()
  assert.deepEqual(second.sent.at(-1), command)
  second.handle.cancel()
  const cancel = second.sent.at(-1)
  assert.deepEqual([cancel.messageType, cancel.requestId, cancel.threadId], ['CHAT_CANCEL', pending.id, threadId])

  second.read('CHAT_STATUS', pending.id, { status: 'CANCELLED' })
  assert.equal(disk.saved().pending.id, pending.id)
  second.read('CHAT_STATUS', pending.id, { status: 'CANCELLED', threadId })
  assert.equal(disk.saved().pending, null)
  const ack = second.sent.at(-1)
  assert.deepEqual([ack.messageType, ack.requestId, ack.threadId], ['CHAT_ACK', pending.id, threadId])
})

test('quiz answers stay in the originating thread and phone shares cannot replace its turn', () => {
  const client = sample()
  const { handle, sent, state, read } = client
  confirm(client)
  handle.newThread()
  handle.request('QUIZ')
  const quiz = sent.at(-1)
  const result = { text: '2 + 2?', kind: 'QUIZ', choices: ['3', '4'], moreOnPhone: false, threadId: quiz.threadId }
  read('CHAT_RESPONSE', quiz.requestId, result)
  const shareId = 'p-12345678-abcd-1234-abcd-1234567890ab'
  read('CHAT_RESPONSE', shareId, paragraph('Shared text', 'SHARED'))
  assert.equal(sent.at(-1).requestId, shareId)
  assert.equal(sent.at(-1).threadId, undefined)
  assert.equal(state.shared.text, 'Shared text')
  assert.equal(state.reply.requestId, quiz.requestId)
  handle.answer(1)
  const answer = sent.at(-1)
  assert.deepEqual([answer.messageType, answer.quizId, answer.threadId], ['QUIZ_ANSWER', quiz.requestId, quiz.threadId])
})

test('a result that crosses local cancellation can be acknowledged without being displayed', () => {
  const client = sample()
  const { handle, state, sent, read } = client
  confirm(client)
  handle.newThread()
  handle.requestText('Test cancellation')
  const command = sent.at(-1)
  handle.cancel()
  const result = { ...paragraph('Completed on phone'), threadId: command.threadId }
  read('CHAT_RESPONSE', command.requestId, result)
  read('CHAT_RESPONSE', command.requestId, result)
  assert.equal(state.pending, null)
  assert.equal(state.status, 'CANCELLED')
  assert.equal(state.reply, null)
  for (const ack of sent.slice(-2)) {
    assert.deepEqual([ack.messageType, ack.requestId, ack.threadId], ['CHAT_ACK', command.requestId, command.threadId])
  }
})

test('scoped packets and custom question drafts enforce ID, Unicode and length limits', () => {
  const threadId = now + '-0123456789abcdef'
  const answer = frame('CHAT_RESPONSE', requestId, { ...paragraph(), threadId })
  assert.deepEqual(decodeChatPacket(JSON.stringify(answer)), answer)
  for (const invalid of [null, 1, '', '00', threadId.toUpperCase()]) {
    assert.equal(decodeChatPacket(JSON.stringify({ ...answer, threadId: invalid })), null)
  }
  for (const invalid of ['\r\n', '\t', '\u0085', '\u2028', '\u2029', '\ud800', 'a'.repeat(121), '🙂'.repeat(61)]) {
    assert.equal(validQuestionDraft(invalid), false)
  }
  assert.equal(validQuestionDraft('漢'.repeat(120)), true)
  const client = sample()
  const { handle, state, sent } = client
  confirm(client)
  handle.requestText('An unscoped prompt')
  assert.equal(state.pending, null)
  handle.newThread()
  handle.requestText('  ')
  handle.requestText('a\nb')
  assert.equal(state.pending, null)
  handle.requestText('漢'.repeat(120))
  assert.equal(sent.at(-1).action, 'CUSTOM')
  assert.ok(Buffer.byteLength(JSON.stringify(sent.at(-1)), 'utf8') <= 800)
})

test('a stored pending custom question with mismatched scope or invalid text is erased', () => {
  const threadId = now + '-0123456789abcdef'
  const previous = { selection, threadId, receipt: null, completed: [],
    pending: { type: 'CHAT_REQUEST', id: requestId, fields: { action: 'CUSTOM', text: 'Question?' },
      selection, cancel: false, threadId }
  }
  const invalidStates = [
    { ...previous, threadId: requestId },
    { ...previous, pending: { ...previous.pending, fields: { action: 'CUSTOM', text: 'Invalid\rtext' } } }
  ]
  for (const saved of invalidStates) {
    const disk = memoryStorage(JSON.stringify(saved))
    const client = sample(createChatState(), { chatStore: createChatStore(disk.native) })
    assert.equal(client.state.pending, null)
    assert.equal(disk.saved().pending, null)
    assert.equal(client.sent[0].action, 'OPEN')
  }
})


test('validates model rosters with one to four existing-size labels', () => {
  const list = frame('CHAT_RESPONSE', requestId, { ...paragraph('Select a model', 'MODELS'), choices: ['On device'] })
  assert.deepEqual(decodeChatPacket(JSON.stringify(list)), list)
  for (const choices of [[], ['duplicate', 'duplicate'], ['x'.repeat(33)], ['1', '2', '3', '4', '5']]) {
    assert.equal(decodeChatPacket(JSON.stringify({ ...list, choices })), null)
  }
})

test('selects a model from the correlated roster using its original list ID and active thread', () => {
  const client = sample()
  const { handle, sent, read, state } = client
  confirm(client)
  handle.newThread()
  handle.request('EXPLAIN')
  const question = sent.at(-1)
  read('CHAT_RESPONSE', question.requestId, { ...paragraph('Wrong envelope', 'MODELS'), choices: ['Local'], threadId: question.threadId })
  assert.equal(state.reply, null)
  assert.equal(state.pending.id, question.requestId)
  read('CHAT_RESPONSE', question.requestId, { ...paragraph('Normal reply'), threadId: question.threadId })
  handle.request('MODEL_LIST')
  const request = sent.at(-1)
  assert.equal(request.action, 'MODEL_LIST')
  assert.equal(request.threadId, question.threadId)
  const data = { ...paragraph('Select a model', 'MODELS'), choices: ['Local', 'Cloud'], threadId: request.threadId }
  read('CHAT_RESPONSE', request.requestId, { ...data, threadId: undefined })
  assert.equal(state.reply, null)
  read('CHAT_RESPONSE', request.requestId, data)
  assert.equal(state.reply.kind, 'MODELS')
  const count = sent.length
  handle.selectModel(2)
  handle.answer(0)
  assert.equal(sent.length, count)
  handle.selectModel(1)
  const selection = sent.at(-1)
  assert.equal(selection.messageType, 'CHAT_REQUEST')
  assert.equal(selection.action, 'MODEL_SELECT')
  assert.equal(selection.threadId, request.threadId)
  assert.equal(selection.listId, request.requestId)
  assert.equal(selection.choice, 1)
  assert.notEqual(selection.requestId, request.requestId)
  read('CHAT_RESPONSE', selection.requestId, { ...paragraph('Cloud selected'), threadId: selection.threadId })
  assert.equal(state.reply.text, 'Cloud selected')
  handle.request('NETWORK_HELP')
  assert.equal(sent.at(-1).action, 'NETWORK_HELP')
  assert.equal(sent.at(-1).threadId, selection.threadId)
})

test('a pending model selection survives reopening with the same correlation and choice', () => {
  const disk = memoryStorage()
  const first = sample(createChatState(), { chatStore: createChatStore(disk.native) })
  confirm(first)
  first.handle.request('MODEL_LIST')
  const list = first.sent.at(-1)
  first.read('CHAT_RESPONSE', list.requestId, { ...paragraph('Choose', 'MODELS'), choices: ['Local'] })
  first.handle.selectModel(0)
  const sent = first.sent.at(-1)
  assert.equal(sent.action, 'MODEL_SELECT')
  first.handle.stop()
  const second = sample(createChatState(), { chatStore: createChatStore(disk.native) })
  assert.equal(second.sent[0].requestId, sent.requestId)
  assert.equal(second.sent[0].listId, sent.listId)
  assert.equal(second.sent[0].choice, sent.choice)
  second.read('CHAT_RESPONSE', sent.requestId, paragraph('Local selected'))
  assert.equal(second.state.reply.text, 'Local selected')
})

test('an offline FIFO survives restart, allows editing and cancelling, and keeps answered history', () => {
  const disk = memoryStorage()
  const first = sample(createChatState(), { chatStore: createChatStore(disk.native) })
  first.handle.newThread(() => {})
  first.handle.requestText('First question?')
  first.handle.requestText('Second question?')
  first.handle.requestText('Third question?')
  const firstId = first.state.pending.id
  const [secondId, thirdId] = first.state.waiting.map(entry => entry.id)
  const threadId = first.state.threadId
  first.handle.edit(secondId, 'Edited question?', () => {})
  first.handle.cancel(thirdId)
  first.handle.stop()

  const restored = sample(createChatState(), { chatStore: createChatStore(disk.native), now: () => now + 9000 })
  confirm(restored)
  assert.deepEqual(restored.sent.filter(packet => packet.action === 'CUSTOM').map(packet => packet.requestId), [firstId])
  restored.read('CHAT_STATUS', firstId, { status: 'QUEUED', threadId })
  assert.ok(disk.saved().pending.deliveredAt)
  restored.read('CHAT_RESPONSE', firstId, { ...paragraph('First answer'), threadId })
  assert.equal(restored.sent.findLast(packet => packet.action === 'CUSTOM').requestId, secondId)
  assert.equal(restored.sent.findLast(packet => packet.action === 'CUSTOM').text, 'Edited question?')
  restored.read('CHAT_RESPONSE', firstId, { ...paragraph('First answer'), threadId })
  restored.read('CHAT_RESPONSE', secondId, { ...paragraph('Second answer'), threadId })
  assert.equal(restored.state.pending, null)
  assert.deepEqual(disk.saved().history.map(item => [item.id, item.status, item.answer]), [
    [secondId, 'ANSWERED', 'Second answer'], [firstId, 'ANSWERED', 'First answer'], [thirdId, 'CANCELLED', '']
  ])
})
