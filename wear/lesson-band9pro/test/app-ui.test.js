const test = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { join } = require('node:path')
const vm = require('node:vm')
const { wearApp } = require('./wear-app')
const { sharedInterconnect } = require('../src/common/interconnect-hub')

test('Study, Notes, Cards and Chat share helper code, not native page instances', () => {
  const app = wearApp()
  for (const name of ['study', 'notes', 'cards', 'chat']) {
    const ux = readFileSync(join(__dirname, '../src/pages', name, 'index.ux'), 'utf8')
    assert.doesNotMatch(ux, /\.\.\/\.\.\/common\/(?:wear-appearance|wear-theme|chat-keyboard|device-link|wear-study)['"]/)
    assert.match(ux, /^import \{ sharedInterconnect \} from '\.\.\/\.\.\/common\/interconnect-hub'$/m)
    assert.doesNotMatch(ux.split('export default')[0], /\$app\b/)
  }
  const ui = app.$def.wearUi()
  assert.equal(app.$def.wearUi(), ui)
  assert.deepEqual(Object.keys(ui).sort(), [
    'createStudyPhotoCache', 'keyboardTiles', 'newRequestId', 'nextLanguage', 'nineKeyRows',
    'openDeviceLink', 'qwertyRows', 'readWearAppearance', 'resolveWearTheme'
  ])
  for (const helper of Object.values(ui)) assert.equal(typeof helper, 'function')
  assert.notEqual(ui.createStudyPhotoCache({}), ui.createStudyPhotoCache({}))
  assert.ok(!app.$def.wearInterconnect)
  const first = ui.keyboardTiles('ro', false, false, '')
  first[0].value = 'edited'
  assert.equal(ui.keyboardTiles('ro', false, false, '')[0].value, 'aăâbcd')
  assert.equal(ui.resolveWearTheme(null).language, 'ru')
  assert.equal(ui.resolveWearTheme({ appearance: { language: 'ro', theme: 'light' } }).language, 'ro')
  assert.equal(ui.resolveWearTheme(null).mode, 'amoled')
})

test('read-only screen appearance bypasses the app writer map even without WeakMap', () => {
  let entries = 0
  class Registry extends Map {
    set(key, value) { entries++; return super.set(key, value) }
  }
  const isolated = { module: { exports: {} }, WeakMap: undefined, Map: Registry }
  vm.runInNewContext(readFileSync(join(__dirname, '../src/common/wear-appearance.js'), 'utf8'), isolated)
  const { readPageAppearance, readWearAppearance } = isolated.module.exports
  const requests = []
  const values = []
  const get = request => requests.push(request)
  const storage = { get }
  const receive = (value, revision) => values.push([value && value.appearance.language, revision])
  const cancel = readPageAppearance(storage, receive)
  cancel()
  cancel()
  readPageAppearance(storage, receive)
  assert.equal(requests.length, 2)
  requests[1].success(JSON.stringify({ revision: 7, appearance: { theme: 'dark', language: 'ro' } }))
  requests[0].success(JSON.stringify({ revision: 8, appearance: { theme: 'light', language: 'en' } }))
  requests[1].fail()
  assert.deepEqual(values, [['ro', 7]])
  readPageAppearance({ get }, receive)
  requests[2].fail()
  assert.deepEqual(values, [['ro', 7], [null, undefined]])
  assert.equal(entries, 0)
  readWearAppearance(storage, receive)
  assert.equal(entries, 1, 'the writer-compatible reader still owns its original cache')
  requests[3].success('')
})

test('a late Cards stop does not mute the next Chat prompt and no old listener reconnects', t => {
  const app = wearApp()
  const ui = app.$def.wearUi()
  const frames = []
  const replies = []
  const native = { send({ data }) { frames.push(data.requestId) } }
  const load = () => sharedInterconnect(() => ({ instance: () => native }), app)
  const previous = ui.openDeviceLink(load, () => replies.push('old reconnect'))
  const current = ui.openDeviceLink(load, () => replies.push('current reconnect'))
  t.after(() => { previous.stop(); current.stop() })
  previous.request('CARDS_NEXT', 'cards', {}, () => replies.push('cards'))
  current.request('LESSON_PROMPTS', 'prompt', {}, () => replies.push('prompt'))
  previous.stop()
  previous.stop()
  native.onopen()
  assert.deepEqual(frames, ['cards', 'prompt', 'prompt'])
  for (const [messageType, requestId] of [['CARDS_ITEM', 'cards'], ['LESSON_PROMPTS', 'prompt'], ['LESSON_PROMPTS', 'prompt']]) {
    native.onmessage({ data: JSON.stringify({ schemaVersion: 1, status: 'OK', messageType, requestId }) })
  }
  assert.deepEqual(replies, ['prompt'])
  current.stop()
  assert.ok(!app.$def.wearInterconnect)
  for (const key of ['onmessage', 'onopen', 'onclose', 'onerror']) assert.ok(!native[key], key)
})
