const test = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { join } = require('node:path')
const vm = require('node:vm')
const { resolveWearTheme } = require('../src/common/wear-theme')
const { keyboardTiles, nextLanguage } = require('../src/common/chat-keyboard')
const { decodeNotes, openWearNotes, validText } = require('../src/common/wear-notes')

const source = readFileSync(join(__dirname, '../src/pages/notes/index.ux'), 'utf8')
  .split('<script>')[1].split('</script>')[0].replace(/^import .*$/gm, '').replace('export default', 'globalThis.page =')
const original = { id: '12345678-1234-1234-1234-123456789abc', title: 'Biology', text: 'Old phone text',
  revision: 'a'.repeat(24), updatedAt: 1, createdAt: 1, deleted: false, status: 'saved', mutation: '' }
const newer = { ...original, text: 'New text on phone', revision: 'b'.repeat(24), updatedAt: 2 }

function fixture(t, failDraft = false) {
  let disk = JSON.stringify({ version: 1, notes: [original] })
  let defer = false
  let held
  const frames = []
  const channel = { send({ data }) { frames.push(data) } }
  const storage = {
    get({ success }) { success(disk) },
    set({ value, success, fail }) {
      if (failDraft && decodeNotes(value).some(item => item.status === 'draft')) { fail(); return }
      const write = () => { disk = value; success() }
      if (defer) { defer = false; held = write }
      else write()
    }
  }
  function open() {
    const context = {
      storage, resolveWearTheme, keyboardTiles, nextLanguage, openWearNotes, validText,
      readWearAppearance(_, receive) { receive(null) },
      sharedInterconnect() { return { instance: () => channel } },
      openQueuedChat() { return { stop() {} } },
      router: { back() { assert.fail('did not expect to leave Notes') } }
    }
    vm.runInNewContext(source, context)
    const page = Object.assign(context.page, context.page.private, { $app: { $def: { wearLinks: () => context, wearUi: () => context } } })
    page.onShow()
    t.after(() => page.onDestroy())
    return page
  }
  function receive(note) {
    const request = frames.at(-1)
    assert.equal(request.messageType, 'NOTE_LIST')
    channel.onmessage({ data: JSON.stringify({ schemaVersion: 1, messageType: 'NOTE_ITEM',
      requestId: request.requestId, status: 'OK', index: 0, count: note ? 1 : 0, note }) })
  }
  return { open, receive, pauseWrite() { defer = true }, release() { held() }, saved: () => decodeNotes(disk), writes: () => frames.filter(f => f.messageType === 'NOTE_UPDATE') }
}

test('reconnect keeps the edited copy local through restart; only an explicit copy uses a new ID', t => {
  const env = fixture(t)
  const page = env.open()
  page.open(original.id)
  page.edit()
  page.text = 'My revision'
  env.receive(newer)
  page.save() // Late tap from the previous editor.
  assert.equal(page.mode, 'detail')
  assert.equal(page.text, 'My revision')
  assert.equal(page.localDraft, true)
  const draft = env.saved().find(item => item.status === 'draft')
  assert.equal(draft.mutation, '')
  assert.notEqual(draft.id, original.id)
  assert.equal(env.saved().find(item => item.id === original.id).text, newer.text)
  page.onHide()
  const reopened = env.open()
  env.receive(newer)
  reopened.open(draft.id)
  assert.equal(reopened.text, 'My revision')
  assert.equal(env.writes().length, 0)
  reopened.copy()
  reopened.copy()
  assert.equal(env.writes().length, 1)
  const copy = env.writes()[0]
  assert.equal(copy.noteId, draft.id)
  assert.equal(copy.base, '')
  assert.equal(copy.deleted, false)
  assert.equal(copy.text, 'My revision')
})

test('deleted on the phone: Back exits the stale edit and an unfinished title survives locally', t => {
  const env = fixture(t)
  const page = env.open()
  page.open(original.id)
  page.edit()
  page.title = ''
  page.text = '  Черновик ț  '
  env.receive(null)
  page.save()
  page.onBackPress()
  assert.equal(page.mode, 'list')
  assert.equal(env.writes().length, 0)
  page.onHide()
  const reopened = env.open()
  env.receive(null)
  const [draft] = env.saved()
  assert.equal(draft.status, 'draft')
  reopened.open(draft.id)
  assert.equal(reopened.title, '')
  assert.equal(reopened.text, '  Черновик ț  ')
  reopened.copy()
  assert.equal(reopened.message, reopened.labels.invalid)
  reopened.edit()
  reopened.title = 'Local'
  reopened.save()
  assert.equal(env.saved()[0].title, 'Local')
  assert.equal(env.saved()[0].status, 'draft')
  assert.equal(env.writes().length, 0)
})

test('the first delete confirmation is invalid once the phone revision changes', t => {
  const env = fixture(t)
  const page = env.open()
  page.open(original.id)
  page.confirmRemove()
  env.receive(newer)
  page.remove()
  assert.equal(page.mode, 'detail')
  assert.equal(page.text, newer.text)
  assert.equal(env.writes().length, 0)
  page.confirmRemove()
  page.remove()
  assert.equal(env.writes().length, 1)
  assert.equal(env.writes()[0].base, newer.revision)
  assert.equal(env.writes()[0].deleted, true)
})

test('a removed note cannot be deleted again or reborn with a different ID', t => {
  const env = fixture(t)
  const page = env.open()
  page.open(original.id)
  page.confirmRemove()
  env.receive(null)
  page.remove()
  assert.equal(page.mode, 'list')
  page.notesLink.save(original.id, 'stale', 'text', () => assert.fail('unexpected insert'), { base: original.revision })
  assert.equal(page.message, page.labels.changed)
  assert.equal(env.saved().length, 0)
  assert.equal(env.writes().length, 0)
})

test('the store checks the expected revision even if a stale callback bypasses the page', t => {
  const env = fixture(t)
  const page = env.open()
  env.receive(newer)
  page.notesLink.save(original.id, 'stale', 'text', () => assert.fail('unexpected overwrite'), { base: original.revision })
  page.notesLink.remove(original.id, () => assert.fail('unexpected delete'), original.revision)
  assert.equal(env.saved()[0].text, newer.text)
  assert.equal(env.writes().length, 0)
  page.open(original.id)
  page.edit()
  page.text = 'Reviewed edit'
  page.save()
  assert.equal(env.writes()[0].base, newer.revision)
  assert.equal(env.writes()[0].text, 'Reviewed edit')
})

test('draft storage failure leaves a recoverable editor buffer, not an implicit send', t => {
  const env = fixture(t, true)
  const page = env.open()
  page.open(original.id)
  page.edit()
  page.text = 'Keep this'
  env.receive(newer)
  assert.equal(page.message, page.labels.error)
  page.back()
  page.resumeDraft()
  assert.equal(page.text, 'Keep this')
  assert.equal(page.localDraft, true)
  assert.equal(env.writes().length, 0)
})

test('draft recovery rejects an embedded phone revision, queued mutation, deletion or oversized input', () => {
  const draft = { ...original, status: 'draft', revision: '', title: '' }
  for (const fields of [{ revision: original.revision }, { mutation: '1760000000000-1234567890abcdef' },
    { deleted: true }, { text: 'W'.repeat(121) }, { status: 'saved' }]) {
    assert.equal(decodeNotes(JSON.stringify({ version: 1, notes: [{ ...draft, ...fields }] })).length, 0)
  }
})

test('a copy saved during the first NOTE_LIST flushes as soon as the complete list is checked', t => {
  const env = fixture(t)
  const page = env.open()
  page.open(original.id)
  page.edit()
  page.text = 'New copy'
  env.receive(newer)
  const draft = env.saved().find(item => item.status === 'draft')
  page.onHide()
  const reopened = env.open()
  reopened.open(draft.id)
  reopened.copy()
  const mutation = env.saved().find(item => item.id === draft.id).mutation
  assert.equal(env.writes().length, 0)
  env.receive(newer)
  assert.equal(env.writes().length, 1)
  assert.equal(env.writes()[0].requestId, mutation)
  assert.equal(env.writes()[0].noteId, draft.id)
  assert.equal(env.writes()[0].base, '')
  reopened.onHide()
  env.open()
  assert.equal(env.writes()[1].requestId, mutation, 'lost ACK must not allocate another ID')
})

test('a save racing NOTE_LIST does not transmit an unseen revision even if storage finishes last', t => {
  for (const delayed of [false, true]) {
    const env = fixture(t)
    const page = env.open()
    page.open(original.id)
    page.edit()
    page.text = 'My unsent edit'
    if (delayed) env.pauseWrite()
    page.save()
    env.receive(newer)
    if (delayed) env.release()
    assert.equal(env.writes().length, 0)
    const [conflict] = env.saved()
    assert.equal(conflict.text, 'My unsent edit')
    assert.equal(conflict.status, 'conflict')
    assert.equal(conflict.revision, original.revision)
  }
})
