const test = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { join } = require('node:path')
const vm = require('node:vm')
const { decodeLinkPacket } = require('../src/common/link-probe')

const template = readFileSync(join(__dirname, '../src/pages/link/index.ux'), 'utf8')
const script = template.split('<script>')[1].split('</script>')[0]
  .replace(/^import .*$/gm, '')
  .replace('export default', 'globalThis.page =')
const probe = readFileSync(join(__dirname, '../src/common/link-probe.js'), 'utf8')

function packet(messageType, messageId, text) {
  const result = { schemaVersion: 1, messageType, messageId }
  if (text !== undefined) result.payload = { text }
  return result
}

function loadLinkPage(value) {
  const timers = new Map()
  const loads = []
  const sends = []
  let nextTimer = 0
  let instanceCount = 0
  let closeCount = 0
  let readyState
  let diagnosis
  const connection = {
    getReadyState(options) { readyState = options },
    diagnosis(options) { diagnosis = options },
    send(options) { sends.push(options) }
  }
  const context = vm.createContext({
    module: { exports: {} },
    ...require('../src/common/wear-theme'),
    peekSavedSchedule() { return value && { value } },
    setTimeout(fn, delay) { timers.set(++nextTimer, { fn, delay }); return nextTimer },
    clearTimeout(id) { timers.delete(id) },
    router: { back() { closeCount++ } },
    require(name) {
      if (name === './interconnect-code') return require('../src/common/interconnect-code')
      loads.push(name)
      return { instance() { instanceCount++; return connection } }
    }
  })
  vm.runInContext(probe, context)
  context.runLinkProbe = context.module.exports.runLinkProbe
  vm.runInContext(script, context)
  const page = Object.assign(context.page, context.page.private, { $app: { $def: { wearLinks: () => context } } })
  const deliver = data => connection.onmessage({ data: JSON.stringify(data) })
  return { page, connection, timers, loads, sends, deliver,
    get instanceCount() { return instanceCount }, get closeCount() { return closeCount },
    get readyState() { return readyState }, get diagnosis() { return diagnosis } }
}

test('wire packets require exact keys, a version, an ASCII ID and bounded UTF-8', () => {
  const raw = JSON.stringify(packet('PING', 'AB-123_4'))
  assert.deepEqual(decodeLinkPacket(raw), packet('PING', 'AB-123_4'))
  assert.ok(decodeLinkPacket(' '.repeat(1024 - raw.length) + raw))
  assert.equal(decodeLinkPacket(' '.repeat(1025 - raw.length) + raw), null)
  assert.ok(decodeLinkPacket(JSON.stringify(packet('TEXT', 'id', '📚'.repeat(30)))))
  assert.equal(decodeLinkPacket(JSON.stringify(packet('TEXT', 'id', '📚'.repeat(30) + 'A'))), null)
  const escaped = 'строка "текст": \\ \n'
  assert.equal(decodeLinkPacket(JSON.stringify(packet('TEXT', 'id', escaped))).payload.text, escaped)
  const malformed = [
    '[', null, raw.replace('1', '"1"'), raw.replace('PING', 'ping'),
    JSON.stringify(packet('PING', 'bad\n')), JSON.stringify(packet('PING', 'x'.repeat(65))),
    JSON.stringify(packet('PING', 'id', 'unexpected')), JSON.stringify(packet('TEXT', 'id')),
    JSON.stringify(packet('TEXT', 'id', '\ud800')), JSON.stringify(packet('TEXT', 'id', 2)),
    raw.replace('"schemaVersion":1', '"schemaVersion":1,"schemaVersion":1'),
    '{"schemaVersion":1,"messageType":"TEXT","messageId":"id","payload":{"text":"a","te\\u0078t":"b"}}'
  ]
  for (const input of malformed) assert.equal(decodeLinkPacket(input), null)
})

test('manual start waits for the visible rendered diagnostics page', () => {
  const link = loadLinkPage()
  const { page, loads, timers, sends } = link
  page.onShow()
  page.startLink()
  assert.equal(loads.length, 0)
  assert.equal(timers.size, 0)
  page.onReady()
  assert.equal(loads.length, 0)
  page.onHide()
  page.startLink()
  assert.equal(loads.length, 0)
  page.onShow()
  page.startLink()
  page.startLink()
  assert.deepEqual(loads, ['@system.interconnect'])
  assert.equal(link.instanceCount, 1)
  assert.equal([...timers.values()][0].delay, 60000)
  assert.equal(link.diagnosis.timeout, 5000)
  assert.equal(sends.length, 0)
})

test('an unavailable readiness indication still lets PING and TEXT round-trip', () => {
  const link = loadLinkPage()
  const { page, connection, deliver, sends } = link
  page.onReady()
  page.onShow()
  page.startLink()
  link.readyState.fail('private vendor text', 1006)
  link.diagnosis.success({ status: 1001, data: 'private vendor text' })
  assert.equal(page.ready, 'XMS 1006')
  assert.equal(page.diagnosis, 'Тест 1001')
  assert.equal(page.active, true)
  connection.onmessage({ data: 'bad json' })
  deliver(packet('TEXT', 'premature', 'discard'))
  deliver(packet('READY', 'ignore'))
  assert.equal(sends.length, 0)

  deliver(packet('PING', 'check-1234567890'))
  assert.equal(page.probeId, '34567890')
  sends[0].success()
  assert.equal(page.pong, 'PONG отправлен')
  deliver(packet('PING', 'other-ping'))
  deliver(packet('TEXT', 'other-ping', 'discard'))
  assert.equal(sends.length, 1)
  deliver(packet('TEXT', 'check-1234567890', 'altered text'))
  assert.equal(sends.length, 1)
  assert.equal(page.status, 'Ожидание TEXT')
  deliver(packet('TEXT', 'check-1234567890', 'Lesson link test'))
  sends[1].success()
  assert.equal(page.status, 'TEXT принят')
  assert.equal(page.preview, 'Lesson link test')
  assert.equal(page.ack, 'ACK отправлен')
  deliver(packet('TEXT', 'check-1234567890', 'altered retry'))
  assert.equal(sends.length, 2)
  deliver(packet('TEXT', 'check-1234567890', 'Lesson link test'))
  assert.equal(page.preview, 'Lesson link test')
  sends[2].fail('private vendor text', 204)
  assert.equal(page.ack, 'ACK отправлен')
  deliver(packet('TEXT', 'text-2', 'private text'))
  deliver(packet('PING', 'check-1234567890'))
  assert.deepEqual(sends.map(send => JSON.stringify(send.data)), [
    JSON.stringify(packet('PONG', 'check-1234567890')), JSON.stringify(packet('ACK', 'check-1234567890')),
    JSON.stringify(packet('ACK', 'check-1234567890')), JSON.stringify(packet('PONG', 'check-1234567890'))
  ])
})

test('timeout, disconnect, and leaving detach handlers and make old callbacks inert', () => {
  const link = loadLinkPage()
  const { page, connection, timers, deliver, sends } = link
  page.onReady()
  page.onShow()
  page.startLink()
  deliver(packet('PING', 'old-ping'))
  const oldMessage = connection.onmessage
  const oldReady = link.readyState
  const oldTimeout = [...timers.values()][0].fn
  oldTimeout()
  assert.equal(page.status, 'Время вышло')
  assert.equal(page.active, false)
  assert.equal(timers.size, 0)
  for (const name of ['onmessage', 'onopen', 'onclose', 'onerror']) assert.equal(connection[name], null)

  page.startLink()
  oldTimeout()
  oldReady.success({ status: 1 })
  oldMessage({ data: JSON.stringify(packet('PING', 'old-callback')) })
  sends[0].success()
  deliver(packet('PING', 'old-ping'))
  assert.equal(page.ready, 'XMS —')
  assert.equal(page.status, 'Ожидание PING')
  assert.equal(sends.length, 1)

  connection.onclose({ code: 1006, data: 'private vendor text' })
  assert.equal(page.status, 'Разрыв связи 1006')
  assert.equal(connection.onmessage, null)
  assert.equal(timers.size, 0)

  page.startLink()
  page.onHide()
  assert.equal(connection.onmessage, null)
  assert.equal(page.active, false)
  page.onShow()
  assert.equal(link.instanceCount, 3)
  page.startLink()
  deliver(packet('PING', 'fresh'))
  deliver(packet('TEXT', 'old-ping', 'discard'))
  assert.equal(page.status, 'Ожидание TEXT')
  deliver(packet('TEXT', 'fresh', 'other sensitive text'))
  assert.equal(page.status, 'Ожидание TEXT')
  assert.equal(page.preview, '')
  deliver(packet('TEXT', 'fresh', 'Lesson link test'))
  assert.equal(page.status, 'TEXT принят')
  page.back()
  assert.equal(link.closeCount, 1)
  assert.equal(connection.onmessage, null)
  page.onDestroy()
  assert.equal(timers.size, 0)
})

test('PONG retries one failed send and reports a bounded code from the final callback', () => {
  const { page, timers, deliver, sends } = loadLinkPage()
  page.onReady()
  page.onShow()
  page.startLink()
  deliver(packet('PING', 'retry-ping'))
  sends[0].fail({ code: 1006, data: 'private vendor detail' })
  const retry = [...timers].find(([, timer]) => timer.delay === 350)
  assert.ok(retry)
  deliver(packet('PING', 'retry-ping'))
  assert.equal(sends.length, 1)
  timers.delete(retry[0])
  retry[1].fn()
  assert.equal(sends.length, 2)
  assert.equal(JSON.stringify(sends[0].data), JSON.stringify(sends[1].data))
  sends[1].fail({ code: '204', data: 'private vendor detail' })
  assert.equal(page.pong, 'PONG · код 204')
  assert.equal(timers.size, 1)
  page.stopLink()
  assert.equal(timers.size, 0)
})

test('the diagnostics screen displays the saved language, theme and exact codes without auto-start', () => {
  for (const [language, title, waiting, sent, accepted, error, disconnected] of [
    ['ru', 'Проверка связи', 'Ожидание PING', 'PONG отправлен', 'TEXT принят', 'ACK · код 204', 'Разрыв связи 1006'],
    ['ro', 'Test conexiune', 'Se așteaptă PING', 'PONG trimis', 'TEXT primit', 'ACK · cod 204', 'Deconectat 1006'],
    ['en', 'Connection test', 'Waiting for PING', 'PONG sent', 'TEXT received', 'ACK · code 204', 'Disconnected 1006']
  ]) {
    const link = loadLinkPage({ appearance: { language, theme: 'light' }, accent: '#20543B' })
    const { page, loads, deliver, sends, connection } = link
    page.onReady()
    page.onShow()
    assert.equal(page.theme.mode, 'light')
    assert.equal(page.theme.accent, '#20543B')
    assert.equal(page.labels.title, title)
    assert.deepEqual(loads, [])
    page.startLink()
    assert.equal(page.statusText, waiting)
    link.diagnosis.success({ status: 1001 })
    assert.equal(page.diagnosisText, language === 'ru' ? 'Тест 1001' : 'Test 1001')
    deliver(packet('PING', 'band-12345678'))
    sends[0].success()
    assert.equal(page.pongText, sent)
    assert.equal(page.probeId, '12345678')
    deliver(packet('TEXT', 'band-12345678', 'Lesson link test'))
    sends[1].fail({ code: 204, data: 'vendor detail' })
    assert.equal(page.statusText, accepted)
    assert.equal(page.ackText, error)
    assert.equal(page.preview, 'Lesson link test')
    connection.onclose({ code: 1006 })
    assert.equal(page.statusText, disconnected)
    assert.equal(page.active, false)
  }
})
