const { readXmsCode } = require('./interconnect-code')

const MAX_PACKET_BYTES = 1024
const MAX_TEXT_BYTES = 120
const SESSION_MS = 60000
const DIAGNOSIS_MS = 5000
const PONG_RETRY_MS = 350
const TEST_TEXT = 'Lesson link test'
const recentIds = []

function fitsUtf8(value, maxBytes) {
  if (typeof value !== 'string' || value.length > maxBytes) return false
  try {
    return encodeURIComponent(value).replace(/%[\dA-F]{2}/g, '_').length <= maxBytes
  } catch (_) {
    return false
  }
}

function decodeLinkPacket(raw) {
  if (!fitsUtf8(raw, MAX_PACKET_BYTES)) return null
  let packet
  try { packet = JSON.parse(raw) } catch (_) { return null }
  if (!packet || packet.schemaVersion !== 1) return null
  const { messageId, messageType, payload } = packet
  if (typeof messageId !== 'string' || !messageId.length || messageId.length > 64 || /[^A-Za-z0-9_-]/.test(messageId)) return null
  if (messageType === 'TEXT') {
    if (Object.keys(packet).length !== 4 || !payload || Object.keys(payload).length !== 1 ||
        !fitsUtf8(payload.text, MAX_TEXT_BYTES)) return null
  } else if (Object.keys(packet).length !== 3 || !['PING', 'PONG', 'ACK', 'READY'].includes(messageType)) {
    return null
  }

  // JSON.parse keeps the last value of a duplicate key. The wire format uses unique keys.
  const strings = /"(?:[^"\\]|\\.)*"/g
  const keys = new Set()
  let token
  while ((token = strings.exec(raw))) {
    if (!/^\s*:/.test(raw.slice(strings.lastIndex))) continue
    const key = JSON.parse(token[0])
    if (keys.has(key)) return null
    keys.add(key)
  }
  return packet
}

function remember(id) {
  recentIds.push(id)
  if (recentIds.length > 32) recentIds.shift()
}

function codeLabel(label, code) {
  return label + (Number.isInteger(code) && code >= 0 && code <= 9999999 ? ' ' + code : ' —')
}

function replyFailure(type, thrown, code) {
  if (thrown) return type + ' · сбой XMS'
  return code === undefined ? type + ' · ошибка XMS' : type + ' · код ' + code
}

function runLinkProbe(loadInterconnect, report) {
  let active = true
  let connection
  let timer
  let pongRetryTimer
  let pongRetried = false
  let pingId
  let textReceived = false
  let pongSent = false
  let ackSent = false

  function update(fields) {
    if (active) report(fields)
  }

  function stop(status) {
    if (!active) return
    active = false
    if (timer !== undefined) clearTimeout(timer)
    if (pongRetryTimer !== undefined) clearTimeout(pongRetryTimer)
    if (connection) {
      for (const event of ['onmessage', 'onopen', 'onclose', 'onerror']) {
        try { connection[event] = null } catch (_) {}
      }
      connection = null
    }
    report({ active: false, status })
  }

  function send(messageType, messageId, success, fail) {
    let settled = false
    function rejected(thrown, code) {
      if (!active || settled) return
      settled = true
      if (messageType === 'PONG' && !pongSent && !pongRetried) {
        pongRetried = true
        pongRetryTimer = setTimeout(() => {
          pongRetryTimer = undefined
          if (active && !pongSent) send(messageType, messageId, success, fail)
        }, PONG_RETRY_MS)
        return
      }
      fail(replyFailure(messageType, thrown, code))
    }

    try {
      connection.send({
        data: { schemaVersion: 1, messageType, messageId },
        success() {
          if (!active || settled) return
          settled = true
          success()
        },
        fail: (detail, code) => rejected(false, readXmsCode(detail, code))
      })
    } catch (_) {
      rejected(true)
    }
  }

  function receive(event) {
    if (!active) return
    const packet = decodeLinkPacket(event && event.data)
    if (!packet) return
    const { messageType, messageId } = packet
    if (messageType === 'PING') {
      if (!pingId) {
        if (recentIds.includes(messageId)) return
        remember(messageId)
        pingId = messageId
        update({ status: 'Ожидание TEXT', probeId: messageId.slice(-8), pong: 'PONG…' })
      }
      if (pingId !== messageId || pongRetryTimer !== undefined) return
      send('PONG', messageId, () => {
        if (pongSent) return
        pongSent = true
        update({ pong: 'PONG отправлен' })
      }, label => {
        if (!pongSent) update({ pong: label })
      })
    }
    if (messageType === 'TEXT' && messageId === pingId && packet.payload.text === TEST_TEXT) {
      if (!textReceived) {
        textReceived = true
        update({ status: 'TEXT принят', preview: TEST_TEXT, ack: 'ACK…' })
      }
      send('ACK', messageId, () => {
        if (ackSent) return
        ackSent = true
        update({ ack: 'ACK отправлен' })
      }, label => {
        if (!ackSent) update({ ack: label })
      })
    }
  }

  function check(method, label, field, options = {}) {
    if (!active || typeof connection[method] !== 'function') return
    try {
      connection[method]({
        ...options,
        success: result => update({ [field]: codeLabel(label, readXmsCode(result && result.status)) }),
        fail: (detail, code) => update({ [field]: codeLabel(label, readXmsCode(detail, code)) })
      })
    } catch (_) {
      update({ [field]: codeLabel(label) })
    }
  }

  report({ active: true, status: 'Ожидание PING', ready: 'XMS —', diagnosis: 'Тест —', probeId: '', pong: '', preview: '', ack: '' })
  try {
    connection = loadInterconnect().instance()
    if (!connection || typeof connection.send !== 'function') throw new Error()
    timer = setTimeout(() => stop('Время вышло'), SESSION_MS)
    connection.onmessage = receive
    connection.onopen = () => update({ ready: 'XMS 1' })
    connection.onerror = event => update({ ready: codeLabel('XMS', readXmsCode(event)) })
    connection.onclose = event => stop(codeLabel('Разрыв связи', readXmsCode(event)))
    check('getReadyState', 'XMS', 'ready')
    check('diagnosis', 'Тест', 'diagnosis', { timeout: DIAGNOSIS_MS })
  } catch (_) {
    stop('XMS недоступен')
  }
  return () => stop('Проверка завершена')
}

module.exports = { decodeLinkPacket, runLinkProbe }
