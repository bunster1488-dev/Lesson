const test = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { join } = require('node:path')
const vm = require('node:vm')
const { config } = require('../src/manifest.json')
const { resolveWearTheme } = require('../src/common/wear-theme')
const { actionMatchesAlert } = require('../src/common/wear-alerts')
const { keyboardTiles, nextLanguage } = require('../src/common/chat-keyboard')

const pages = ['alerts', 'cards', 'study']

// Exercise the actual page scripts with local links; this is not an XMS or firmware render test.
function load(name, overrides = {}) {
  const source = readFileSync(join(__dirname, '../src/pages', name, 'index.ux'), 'utf8')
  const script = source.split('<script>')[1].split('</script>')[0]
    .replace(/^import .*$/gm, '').replace('export default', 'globalThis.page =')
  const routes = []
  const context = {
    resolveWearTheme, actionMatchesAlert, keyboardTiles, nextLanguage, storage: {}, file: {},
    configuration: { getLocale: () => ({ language: 'zh-CN' }) },
    createStudyPhotoCache() { return { clear() {} } },
    openQueuedChat() { return { stop() {} } },
    wearOutbox() { return {} },
    openWearRetry() { return { stop() {} } },
    readWearAppearance(_, report) { report(null) },
    router: { push(value) { routes.push(value.params ? value.params.kind : value.uri) }, back() { routes.push('back') } },
    ...overrides
  }
  vm.runInNewContext(script, context, { filename: name + '/index.ux' })
  const page = Object.assign(context.page, context.page.private, { $app: { $def: { wearLinks: () => context, wearUi: () => context } } })
  const labels = vm.runInNewContext('LABELS', context)
  const rules = {}
  for (const [, selectors, body] of source.split('<style>')[1].matchAll(/(\.[\w-]+(?:,\s*\.[\w-]+)*)\s*\{([^}]+)\}/g)) {
    const values = Object.fromEntries(body.split(';').filter(s => s.trim()).map(s => s.trim().split(/:\s*/)))
    for (const selector of selectors.split(/,\s*/)) Object.assign(rules[selector.slice(1)] ||= {}, values)
  }
  return { page, labels, routes, rules, template: source.split('</template>')[0] }
}

test('tools reserve a 148×166 scroll viewport between fixed title and controls', () => {
  const width = config.designWidth
  const height = width * 480 / 336
  for (const name of pages) {
    const { rules, template } = load(name)
    const outer = name === 'study' ? rules.screen : rules.page
    assert.equal(width - 2 * parseFloat(outer.padding.split(' ')[1]), 148)
    assert.equal(height - parseFloat(rules.header.height) - parseFloat(rules.footer.height), 166)
    assert.equal(rules.header['flex-shrink'], '0')
    assert.equal(rules.footer['flex-shrink'], '0')
    assert.equal(rules.viewport['flex-grow'], '1')
    assert.equal(rules.content.height, '100%')
    assert.match(template, /class="viewport">\s*<scroll class="content" scroll-y="true"[\s\S]*<\/scroll>\s*<\/div>\s*<div class="footer">\s*<div [^>]*onclick="back"/)
    assert.equal(parseFloat(rules.button.height) + 2 * parseFloat(rules.footer.padding), parseFloat(rules.footer.height))
    assert.ok(parseFloat(rules.button.height) >= 30)
    assert.equal(rules.label.width, '100%')
    assert.equal(rules.label.lines, '1')
    assert.equal(rules.label['text-overflow'], 'ellipsis')
    assert.ok(parseFloat(rules.label['line-height']) <= parseFloat(rules.button.height))
    assert.equal(rules.body.lines, undefined, 'full text must be scrollable')
    if (rules.preview) assert.equal(rules.preview['text-overflow'], 'ellipsis')
    if (rules.rating) assert.equal(2 * parseFloat(rules.rating.width) + 4, 148)
  }
  const { rules } = load('study')
  assert.equal(2 * parseFloat(rules.half.width) + 4, 148)
  assert.equal(2 * parseFloat(rules.zoom.width) + parseFloat(rules.half.width) + 8, 148)
  assert.equal(height - parseFloat(rules['viewer-actions'].height), load('study').page.photoViewportHeight)
  const { rules: keyboard } = load('alerts')
  assert.equal(Math.floor(100 / parseFloat(keyboard.key.width)), 3)
  assert.equal(Math.floor(100 / parseFloat(keyboard.symbol.width)), 4)
  assert.ok(parseFloat(keyboard.key.height) >= 28)
  const prompt = parseFloat(keyboard.meta['line-height']) * Number(keyboard.prompt.lines) +
    parseFloat(keyboard.prompt['margin-bottom'])
  const answer = parseFloat(keyboard.input['line-height']) + 2 * parseFloat(keyboard.input.padding) +
    parseFloat(keyboard.input['margin-bottom'])
  const letterRows = 3 * (parseFloat(keyboard.key.height) + parseFloat(keyboard.key['margin-bottom']))
  assert.ok(prompt + answer + letterRows <= 166, 'the question, answer and grouped keyboard fit together')
})

test('Back has a measurable first layout both alone and beside the optional action', () => {
  // Vela can keep a 100% label at zero width after its flex parent expands.
  for (const name of ['alerts', 'cards']) {
    const { rules } = load(name)
    const action = name === 'alerts' ? rules.primary : rules.create
    const inner = config.designWidth - 2 * parseFloat(rules.page.padding.split(' ')[1])
    const back = { ...rules.button, ...rules.back }
    assert.equal(back.width, '100%', name)
    assert.equal(back['flex-shrink'], '1', name)
    assert.equal(inner - parseFloat(action.width) - parseFloat(action['margin-left']), 72, name)
  }
})

test('every tap and displayed translation is defined in Russian, Romanian and English', () => {
  for (const name of pages) {
    const { page, labels, template } = load(name)
    for (const [, action] of template.matchAll(/onclick="(\w+)/g)) assert.equal(typeof page[action], 'function', action)
    for (const lang of ['ru', 'ro', 'en']) {
      for (const [, key] of template.matchAll(/\blabels\.(\w+)/g)) assert.ok(labels[lang][key], name + '/' + lang + '/' + key)
      if (name === 'study') assert.ok(labels[lang].openingPhoto && labels[lang].photoFailed)
      else assert.equal((labels[lang].rates || labels[lang].ratings).length, 4)
    }
  }
})

function alertScreen() {
  let report
  const actions = []
  const { page, routes } = load('alerts', {
    openWearAlerts(_storage, _load, listener) {
      report = listener
      return { action(...args) { actions.push(args) }, stop() {} }
    }
  })
  page.onShow()
  const alarm = { id: 'alarm', time: 1810000000000, occurrenceId: 'ring', title: 'Урок', requireCorrect: true,
    card: { id: '3', expectedReviews: '1', front: 'x + 1 = 0', back: '-1', fitsAnswer: true } }
  const reminder = { id: 'memo', title: 'Домой', time: alarm.time + 100, triggered: true, actionable: true, repeating: true }
  const state = { actions: [], alarms: [alarm], reminders: [reminder] }
  report(state, true, true, '')
  return { page, report, actions, alarm, reminder, state, routes }
}

test('live alerts precede future alarms; queued actions cannot be sent twice or confirmed after a state change', () => {
  const { page, report, actions, alarm, reminder, state, routes } = alertScreen()
  const upcoming = { id: 'later', upcoming: true, time: alarm.time + 10, title: 'М'.repeat(45) }
  state.alarms.unshift(upcoming)
  report(state, true, true, '')
  assert.equal(page.items[0].key, 'ring')
  assert.equal(page.items[2].title, upcoming.title)
  page.open('later')
  page.snooze()
  page.dismiss()
  assert.equal(page.confirm, '')
  assert.equal(actions.length, 0)
  page.open(page.items[1].key)
  page.disableRepeat()
  report({ ...state, reminders: [{ ...reminder, repeating: false }] }, true, true, '')
  assert.equal(page.confirm, '')
  page.dismiss()
  page.back()
  assert.equal(page.current.id, reminder.id)
  assert.equal(actions.length, 0)
  page.dismiss()
  page.confirmAction()
  assert.equal(actions[0][0], 'REMINDER_COMPLETE')
  state.actions = [{ fields: { reminderId: reminder.id, occurrence: reminder.time } }]
  report(state, true, false, 'offline')
  assert.ok(page.pending && page.current.queued)
  page.snooze()
  page.dismiss()
  page.disableRepeat()
  assert.equal(actions.length, 1)
  report({ actions: [], reminders: [], alarms: [] }, true, false, 'disabled')
  assert.equal(page.current, null)
  assert.equal(page.message, page.labels.disabled)
  page.add()
  page.back()
  page.createAlarm()
  page.createReminder()
  assert.deepEqual(routes, ['ALARM_CREATE', 'REMINDER_CREATE'])
})

test('alarm review waits for the typed answer, supports all keyboards, and retains only the current draft', () => {
  const { page, alarm, report, state, actions } = alertScreen()
  page.open('ring')
  page.reveal()
  assert.equal(page.revealed, false)
  page.editAnswer()
  for (const letter of ['ё', 'ș', 'w']) {
    const group = page.keys.find(tile => tile.value.includes(letter))
    page.type(group.value)
    page.type(group.value) // A second tap from the now-hidden group must not insert all its letters.
    assert.ok(page.keys.some(tile => tile.value === letter))
    page.type(letter)
    page.type(letter)
    assert.equal(page.group, '')
    page.changeLanguage()
  }
  assert.equal(page.draft, 'ёșw')
  page.back()
  assert.equal(page.answer, '')
  page.editAnswer()
  page.space()
  page.saveAnswer()
  page.reveal()
  assert.equal(page.revealed, false)
  page.editAnswer()
  page.toggleSymbols()
  assert.ok(['+', '-', '0', '9'].every(char => page.keys.some(key => key.value === char)))
  page.type('-')
  page.type('1')
  page.saveAnswer()
  page.reveal()
  page.grade('GOOD')
  assert.equal(actions[0][0], 'FLASHCARD_REVIEW')
  assert.equal(actions[0][3], '-1')
  report(state, true, true, 'incorrect')
  assert.equal(page.revealed, false)
  page.editAnswer()
  page.toggleSymbols()
  for (let i = 0; i < 100; i++) page.type('1')
  assert.equal(page.draft.length, 60)
  page.erase()
  assert.equal(page.draft.length, 59)
  report({ ...state, alarms: [{ ...alarm, card: { ...alarm.card, expectedReviews: '2', fitsAnswer: false } }] }, true, true, '')
  page.editAnswer()
  page.reveal()
  assert.ok(!page.editing && !page.draft && !page.answer && !page.revealed && !page.symbols)
})

test('LessCards handles unsupported firmware locales, interrupted grading and late replies', () => {
  const requests = []
  const { page, routes } = load('cards', {
    newRequestId: () => String(requests.length + 1),
    openDeviceLink() {
      return { request(type, id, fields, done) { requests.push({ type, id, fields, done }); return true }, stop() {} }
    }
  })
  page.onShow()
  assert.equal(page.theme.language, 'ru')
  page.applyTheme({ appearance: { language: 'ro', theme: 'light', reducedMotion: true } }, 'zh-CN')
  assert.equal(page.ratings[3].label, 'Ușor')
  const card = { id: '9', reviews: '0', front: 'A'.repeat(60), back: 'Б'.repeat(60) }
  requests[0].done({ status: 'OK', card })
  page.reveal()
  page.rate('EASY')
  page.rate('HARD')
  assert.equal(requests.length, 2)
  page.onHide()
  page.onShow()
  assert.equal(requests[2].id, requests[1].id)
  assert.equal(requests[2].fields.rating, 'EASY')
  requests[1].done({ status: 'OK' })
  assert.equal(page.busy, true)
  requests[2].done(null)
  assert.equal(page.statusKey, 'unconfirmed')
  page.reload()
  assert.equal(requests[3].id, requests[1].id)
  requests[3].done({ status: 'SHARING_OFF' })
  assert.equal(page.statusKey, 'sharing')
  assert.equal(page.pending, null)
  page.reload()
  requests[4].done({ status: 'OK', card: { ...card, id: 9 } })
  assert.equal(page.statusKey, 'failure')
  assert.equal(page.card, null)
  page.createCard()
  assert.deepEqual(routes, ['CARD_CREATE'])
  page.onDestroy()
})

test('Study can retry a failed photo and Back returns through viewer, note, shelf and clock', () => {
  let report
  let writes = 0
  const { page, routes } = load('study', {
    createStudyPhotoCache() {
      return { clear() {}, show(_image, done) { done(++writes === 1 ? '' : 'internal://cache/preview.jpg') } }
    },
    openScheduleLink(_storage, _load, listener) { report = listener; return { stop() {}, enable() {} } }
  })
  page.onInit()
  page.onShow()
  report(null, true, 'failed', null, null)
  assert.equal(page.emptyLabel, page.labels.syncFailed)
  report(null, true, 'waiting', null, null)
  assert.equal(page.emptyLabel, page.labels.awaiting)
  const note = { id: 'one', title: 'W'.repeat(40), text: 'Ț'.repeat(400), image: 'thumbnail' }
  report({ value: { appearance: { language: 'en' } } }, false, 'off', null, { value: [note] })
  page.openNote('one')
  assert.equal(page.noteText, note.text)
  assert.equal(page.photoStatus, 'photoFailed')
  page.retryPhoto()
  assert.equal(writes, 2)
  page.$nextTick = callback => callback()
  page.$element = () => null
  page.openPhoto()
  report(null, true, 'saved', null, { value: [{ ...note, text: 'Updated' }] })
  assert.equal(page.noteText, 'Updated')
  assert.equal(writes, 2)
  assert.equal(page.onBackPress(), true)
  assert.equal(page.photoViewer, false)
  assert.ok(page.selectedId)
  assert.equal(page.onBackPress(), true)
  assert.equal(page.selectedId, '')
  page.openCards()
  page.openNotes()
  page.back()
  assert.deepEqual(routes, ['pages/cards', 'pages/notes', 'back'])
  page.onHide()
  report(null, false, 'off', null, { value: [] })
  assert.equal(page.syncState, 'saved')
})
