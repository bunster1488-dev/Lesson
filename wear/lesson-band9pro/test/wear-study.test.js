const test = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { join } = require('node:path')
const vm = require('node:vm')
const { createStudyPhotoCache, jpegThumbnail, validStudy } = require('../src/common/wear-study')
const { checksum, openScheduleLink } = require('../src/common/schedule-link')
const { resolveWearTheme } = require('../src/common/wear-theme')

// An opaque 16 x 12 baseline JPEG with a single scan.
const jpeg = '/9j/4AAQSkZJRgABAQAAAQABAAD/2wBDAAgGBgcGBQgHBwcJCQgKDBQNDAsLDBkSEw8UHRofHh0aHBwgJC4nICIsIxwcKDcpLDAxNDQ0Hyc5PTgyPC4zNDL/2wBDAQkJCQwLDBgNDRgyIRwhMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjIyMjL/wAARCAAMABADASIAAhEBAxEB/8QAFQABAQAAAAAAAAAAAAAAAAAAAAf/xAAUEAEAAAAAAAAAAAAAAAAAAAAA/8QAFQEBAQAAAAAAAAAAAAAAAAAABAb/xAAUEQEAAAAAAAAAAAAAAAAAAAAA/9oADAMBAAIRAxEAPwCHALkZ/9k='

function item(number, fields = {}) {
  return { id: `11111111-2222-4333-8444-${String(number).padStart(12, '0')}`, title: 'Résumé', text: 'Repeat', ...fields }
}

test('optional shelf reads old snapshots and rejects malformed or over-budget items', () => {
  assert.ok(validStudy(undefined))
  assert.ok(validStudy([]))
  assert.ok(validStudy([item(1), item(2, { text: '', image: jpeg })]))
  assert.equal(validStudy(null), false)
  assert.equal(validStudy([item(1), item(1)]), false)
  assert.equal(validStudy([item(1, { title: 'x'.repeat(41) })]), false)
  assert.equal(validStudy([item(1, { text: 'x'.repeat(401) })]), false)
  assert.equal(validStudy([item(1, { image: 'data:image/jpeg;base64,' + jpeg })]), false)
  assert.equal(validStudy([item(1, { path: 'local' })]), false)
  assert.equal(validStudy(Array.from({ length: 6 }, (_, i) => item(i))), false)

  const bytes = Buffer.from(jpeg, 'base64')
  const comment = Buffer.alloc(8500)
  comment[0] = 0xff
  comment[1] = 0xfe
  comment.writeUInt16BE(comment.length - 2, 2)
  const large = Buffer.concat([bytes.subarray(0, 2), comment, bytes.subarray(2)]).toString('base64')
  assert.ok(validStudy([item(1, { image: large })]))
  assert.equal(validStudy([item(1, { image: large }), item(2, { image: large })]), false)
})

test('image decoding verifies the complete JPEG and bounds before writing any file', () => {
  const bytes = Buffer.from(jpeg, 'base64')
  assert.deepEqual(Buffer.from(jpegThumbnail(jpeg)), bytes)
  const endMissing = bytes.subarray(0, -2).toString('base64')
  const trailing = Buffer.concat([bytes, Buffer.from('trailing')]).toString('base64')
  const oversized = Buffer.from(bytes)
  const sof = oversized.indexOf(Buffer.from([0xff, 0xc0]))
  oversized.writeUInt16BE(480, sof + 7)
  assert.ok(jpegThumbnail(oversized.toString('base64')))
  oversized.writeUInt16BE(481, sof + 7)
  for (const invalid of [endMissing, trailing, oversized.toString('base64'), jpeg.replace('9k=', '9l='), 'A'.repeat(14404)]) {
    assert.equal(jpegThumbnail(invalid), null)
  }
})

test('a full-size photo transfer survives a fresh offline shelf read', () => {
  const bytes = Buffer.from(jpeg, 'base64')
  const comment = Buffer.alloc(9800)
  comment.writeUInt16BE(0xfffe)
  comment.writeUInt16BE(comment.length - 2, 2)
  const photo = Buffer.concat([bytes.subarray(0, 2), comment, bytes.subarray(2)]).toString('base64')
  const shelf = [item(1, { image: photo })]
  const body = JSON.stringify(shelf)
  const chunks = body.match(/[\s\S]{1,96}/g)
  assert.ok(chunks.length > 134)

  const disk = new Map([['lesson-link-enabled-v1', 'yes']])
  const sent = []
  const storage = {
    get({ key, success }) { success(disk.get(key) || '') },
    set({ key, value, success }) { disk.set(key, value); success() }
  }
  const connection = { send({ data }) { sent.push(data) } }
  const online = openScheduleLink(storage, () => ({ instance: () => connection }), () => {}, true)
  const digest = checksum(body)
  chunks.forEach((payload, index) => connection.onmessage({ data: JSON.stringify({
    schemaVersion: 1, messageType: 'STUDY_PART', messageId: shelf[0].id, revision: 10,
    count: chunks.length, index, checksum: digest, payload
  }) }))
  assert.equal(sent.at(-1).messageType, 'STUDY_ACK')
  online.stop()

  disk.set('lesson-link-enabled-v1', 'no')
  let offlineShelf
  const offline = openScheduleLink(storage, () => assert.fail('unexpected link'),
    (_schedule, _enabled, _status, _ack, saved) => { offlineShelf = saved })
  assert.deepEqual(offlineShelf.value, shelf)
  offline.stop()
})

test('photo cache writes bounded local paths, drops obsolete callbacks and removes the preview', () => {
  const writes = []
  const deletes = []
  const cache = createStudyPhotoCache({
    delete({ uri, success }) { deletes.push(uri); success() },
    readArrayBuffer({ success }) { success() },
    writeArrayBuffer(options) { writes.push(options) }
  })
  const results = []
  cache.show(jpeg, uri => results.push(['old', uri]))
  cache.show(jpeg, uri => results.push(['new', uri]))
  assert.equal(writes.length, 1)
  writes[0].success()
  assert.equal(results.length, 0)
  assert.equal(writes.length, 2)
  const active = writes[1]
  assert.match(active.uri, /^internal:\/\/cache\/lesson-study-photo-[0-7]\.jpg$/)
  assert.deepEqual(Buffer.from(active.buffer), Buffer.from(jpeg, 'base64'))
  active.success()
  assert.deepEqual(results, [['new', active.uri]])
  cache.clear()
  assert.equal(deletes.at(-1), active.uri)
})

test('the Study page opens a persisted note and photo with the band link disabled', () => {
  const saved = { date: '2026-12-05', timezone: 'Europe/Chisinau', appearance: { theme: 'amoled', language: 'en' },
    days: Array.from({ length: 7 }, (_, i) => ({ date: '2026-12-' + String(i + 5).padStart(2, '0'), lessons: [] })),
    study: [item(1, { image: jpeg })] }
  const body = JSON.stringify(saved)
  const photoWrites = []
  const pageContext = {
    storage: {
      get({ key, success }) {
        success(key === 'lesson-dated-schedule-v1' ? JSON.stringify({ revision: 2, body, checksum: checksum(body) }) : '')
      }
    },
    file: {
      delete({ fail }) { fail('', 300) },
      readArrayBuffer({ fail }) { fail('', 301) },
      writeArrayBuffer({ uri, success }) { photoWrites.push(uri); success() }
    },
    openQueuedChat() { return { stop() {} } },
    openScheduleLink, createStudyPhotoCache, resolveWearTheme,
    sharedInterconnect() { assert.fail('unexpected link activation') },
    router: { back() {} }
  }
  const source = readFileSync(join(__dirname, '../src/pages/study/index.ux'), 'utf8')
  const script = source.split('<script>')[1].split('</script>')[0]
    .replace(/^import .*$/gm, '').replace('export default', 'globalThis.page =')
  vm.runInNewContext(script, pageContext)
  const page = Object.assign(pageContext.page, pageContext.page.private, { $app: { $def: { wearLinks: () => pageContext, wearUi: () => pageContext } } })
  page.onShow()
  assert.equal(page.syncState, 'off')
  assert.equal(page.labels.title, 'Notes')
  page.openNote(saved.study[0].id)
  assert.equal(page.noteText, 'Repeat')
  assert.deepEqual(photoWrites, [page.photoUri])
  assert.match(source, /class="photo-preview" if="\{\{ photoUri \}\}" onclick="openPhoto"/)
  assert.match(source, /class="screen" if="\{\{ !photoViewer \}\}"/)
  assert.match(source, /class="viewer-scroll" scroll-x="true" scroll-y="true"/)
  assert.match(source, /\.viewer-photo \{ object-fit: contain;/)
  const scrolls = []
  let measured
  page.$nextTick = callback => callback()
  page.$element = id => {
    assert.equal(id, 'photoPan')
    return {
      getBoundingClientRect({ success }) { measured = success },
      scrollTo({ left, top, behavior }) { scrolls.push([left, top, behavior]) }
    }
  }
  page.photoComplete({ width: 16, height: 12 })
  page.openPhoto()
  assert.equal(page.photoViewer, true)
  assert.deepEqual([page.photoWidth, page.photoHeight], [168, 126])
  measured({ width: 336, height: 382 })
  assert.equal(page.photoViewportHeight, 191)
  page.zoomPhoto(-1)
  assert.equal(page.photoZoom, 0)
  page.zoomPhoto(1)
  assert.deepEqual([page.photoWidth, page.photoHeight], [252, 189])
  assert.deepEqual(scrolls.at(-1), [42, 0, 'instant'])
  page.zoomPhoto(1)
  assert.deepEqual([page.photoWidth, page.photoHeight], [336, 252])
  assert.deepEqual(scrolls.at(-1), [84, 30, 'instant'])
  page.zoomPhoto(1)
  page.zoomPhoto(1)
  assert.deepEqual([page.photoZoom, page.photoWidth, page.photoHeight], [3, 504, 378])
  assert.equal(page.onBackPress(), true)
  measured({ width: 336, height: 420 })
  assert.equal(page.photoViewportHeight, 191)
  assert.equal(page.photoViewer, false)
  assert.equal(page.noteText, 'Repeat')
  assert.deepEqual(photoWrites, [page.photoUri])
  page.photoComplete({ width: 1, height: 2 })
  page.openPhoto()
  measured({ width: 336, height: 384 })
  assert.deepEqual([page.photoZoom, page.photoWidth, page.photoHeight], [0, 96, 192])
  page.zoomPhoto(1)
  assert.deepEqual([page.photoCanvasWidth, page.photoCanvasHeight], [168, 288])
  assert.deepEqual(scrolls.at(-1), [0, 48, 'instant'])
  page.onHide()
  assert.equal(page.photoViewer, false)
  assert.equal(page.photoUri, '')
})
