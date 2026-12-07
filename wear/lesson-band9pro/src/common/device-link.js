const MAX_FRAME_BYTES = 800
const RESPONSE_TYPES = {
  NOTE_LIST: 'NOTE_ITEM', NOTE_UPDATE: 'NOTE_ACK',
  STATE_SYNC: 'STATE_SYNC', ALARM_SNOOZE: 'ALARM_ACK', ALARM_DISMISS: 'ALARM_ACK',
  FLASHCARD_REVIEW: 'REVIEW_ACK', REMINDER_COMPLETE: 'REMINDER_ACK', REMINDER_SNOOZE: 'REMINDER_ACK',
  REMINDER_DISABLE: 'REMINDER_ACK', CARDS_NEXT: 'CARDS_ITEM', CARDS_REVIEW: 'CARDS_ITEM',
  ALARM_CREATE: 'CREATE_ACK', REMINDER_CREATE: 'CREATE_ACK', CARD_CREATE: 'CREATE_ACK',
  LESSON_PROMPTS: 'LESSON_PROMPTS', LESSON_PAGE: 'LESSON_PAGE'
}
const STATUSES = ['OK', 'SHARING_OFF', 'CONFLICT', 'INVALID', 'ERROR', 'FULL', 'UNAVAILABLE', 'ACCESS_REQUIRED']

function frameBytes(raw) {
  try { return encodeURIComponent(raw).replace(/%[\dA-F]{2}/g, '_').length } catch (_) { return Infinity }
}

function randomHex(length) {
  let value = ''
  while (value.length < length) value += Math.floor(Math.random() * 0x100000000).toString(16).padStart(8, '0')
  return value.slice(0, length)
}

function newRequestId() { return Date.now() + '-' + randomHex(16) }
function newNoteId() { return [8, 4, 4, 4, 12].map(randomHex).join('-') }

function openDeviceLink(load, reconnect) {
  let active = true
  let channel
  let request
  function send() {
    if (!active || !request) return
    try {
      channel = channel || load().instance()
      if (!channel) return
      channel.onmessage = receive
      channel.onopen = () => { if (request) send(); else reconnect() }
      channel.send({ data: request.frame, success() {}, fail() {} })
    } catch (_) {}
  }
  function receive(event) {
    if (!request || !event || typeof event.data !== 'string' || frameBytes(event.data) > MAX_FRAME_BYTES) return
    let parsed
    try { parsed = JSON.parse(event.data) } catch (_) { return }
    if (!parsed || parsed.schemaVersion !== 1 || parsed.requestId !== request.frame.requestId ||
        parsed.messageType !== request.type || !STATUSES.includes(parsed.status)) return
    finish(parsed)
  }
  function finish(reply) {
    const current = request
    request = null
    if (!current) return
    for (const timer of current.timers) clearTimeout(timer)
    if (active) current.done(reply)
  }
  return {
    request(type, id, fields, done, deadline = 4500) {
      if (!active || request || !RESPONSE_TYPES[type]) return false
      const frame = { schemaVersion: 1, messageType: type, requestId: id, ...fields }
      if (frameBytes(JSON.stringify(frame)) > MAX_FRAME_BYTES) return false
      request = { frame, type: RESPONSE_TYPES[type], done, timers: [setTimeout(send, 1300), setTimeout(() => finish(null), deadline)] }
      send()
      return true
    },
    stop() {
      active = false
      finish(null)
      if (channel) { channel.onmessage = null; channel.onopen = null }
      channel = null
    }
  }
}

module.exports = { frameBytes, newNoteId, newRequestId, openDeviceLink }
