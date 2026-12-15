const test = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const vm = require('node:vm')
const { join } = require('node:path')
const wearTheme = require('../src/common/wear-theme')
const wearAppearance = require('../src/common/wear-appearance')
const schedule = require('../src/common/schedule')
const { checksum, openScheduleLink, readSavedSchedule, scheduleColor } = require('../src/common/schedule-link')
const scheduleEditing = require('../src/common/schedule-edit')
const { ACTIONS, createChatState, validQuestionDraft } = require('../src/common/chat-link')
const { keyboardTiles, nextLanguage, nineKeyRows, qwertyRows } = require('../src/common/chat-keyboard')

function loadScheduleWithoutFlatMap() {
  const source = readFileSync(join(__dirname, '../src/common/schedule.js'), 'utf8')
  const context = { module: { exports: {} } }
  vm.runInNewContext('Array.prototype.flatMap = undefined;\n' + source, context)
  return context.module.exports
}

function atNoon(day) {
  return class extends Date { constructor(value = day + 'T12:00:00') { super(value) } }
}

function loadPage(name, overrides = {}) {
  const source = readFileSync(new URL('../src/pages/' + name + '/index.ux', 'file://' + __filename), 'utf8')
  const script = source.split('<script>')[1].split('</script>')[0]
    .replace(/^import .*$/gm, '')
    .replace('export default', 'globalThis.page =')
  const context = {
    ...loadScheduleWithoutFlatMap(),
    ...wearTheme,
    ...wearAppearance,
    ...require('../src/common/clock-gesture'),
    ...scheduleEditing,
    unchangedEdit: require('../src/common/wear-outbox').unchangedEdit,
    qwertyRows,
    keyboardTiles,
    nextLanguage,
    storage: { get({ fail }) { if (fail) fail() } },
    openQueuedChat() { return { stop() {} } },
    sharedInterconnect(load) { return load() },
    openScheduleLink(_storage, _load, _report, _requestStudy, onCachedSchedule) {
      if (onCachedSchedule) onCachedSchedule(null)
      return { stop() {}, enable() {} }
    },
    scheduleColor,
    peekSavedSchedule() { return null },
    rememberSchedule() {},
    readSavedSchedule(_storage, callback) { callback(null, true) },
    require() { throw new Error('Unexpected module load') },
    router: { push() {}, back() {} },
    setTimeout: () => 1,
    clearTimeout() {},
    ...overrides
  }
  if (name === 'clock') {
    const load = context.require
    context.require = module => {
      if (module === '../../common/wear-retry') return { watchWearPlan() { return null } }
      if (module === '@system.storage') return context.storage
      if (module === '@system.router') return context.router
      return load(module)
    }
  }
  if (name === 'timetable') {
    const load = context.require
    context.require = module => {
      if (module === '../../common/interconnect-hub') return { sharedInterconnect: context.sharedInterconnect }
      if (module === '../../common/wear-retry') return { watchWearPlan() { return null } }
      return load(module)
    }
  }
  vm.runInNewContext(script, context)
  return Object.assign(context.page, context.page.private, { $app: { $def: { wearLinks: () => context, wearUi: () => context } } })
}

test('turning off reminder repeats needs a second tap and back cancels confirmation', () => {
  const page = loadPage('alerts')
  const actions = []
  const current = { id: 'reminder-id', actionable: true, repeating: true }
  page.current = current
  page.alerts = { action(type, item) { actions.push([type, item]) } }
  page.disableRepeat()
  assert.deepEqual(actions, [])
  page.back()
  page.disableRepeat()
  assert.deepEqual(actions, [])
  page.disableRepeat()
  assert.deepEqual(actions, [['REMINDER_DISABLE', current]])
  assert.equal(page.confirm, '')
  page.current = { ...current, repeating: false }
  page.disableRepeat()
  assert.equal(page.confirm, '')
})

test('the watch composes a custom question from a localized editable starter', () => {
  let requested
  let completed
  const page = loadPage('chat', {
    ACTIONS, createChatState, validQuestionDraft, keyboardTiles, nextLanguage, nineKeyRows,
    sharedChatStore() { return {} },
    configuration: { getLocale: () => ({ language: 'ru-RU' }) }
  })
  page.onInit()
  page.link = {
    newThread(onSelected) { onSelected() },
    askText(text, onQueued) { requested = text; completed = onQueued }
  }
  assert.equal(page.labels.newChat, 'Новый чат')
  page.newChat()
  assert.equal(page.editor, 'method')
  page.showStarters()
  page.useStarter(page.starters[0].value)
  assert.equal(page.draft, 'Что такое ')
  page.key('лмнопр')
  page.key('м')
  page.key('лмнопр')
  page.key('о')
  page.key('лмнопр')
  page.key('р')
  page.key('абвгде')
  page.key('е')
  page.switchSymbols()
  page.key('?')
  page.review()
  assert.equal(page.editor, 'review')
  page.sendQuestion()
  assert.equal(requested, 'Что такое море?')
  assert.equal(page.draft, requested)
  completed()
  assert.equal(page.editor, '')
  assert.equal(page.draft, '')
})

test('large-key groups cover English, Romanian and Russian including accented letters', () => {
  for (const [language, alphabet] of [
    ['en', 'abcdefghijklmnopqrstuvwxyz'],
    ['ro', 'aăâbcdefghiîjklmnopqrsștțuvwxyz'],
    ['ru', 'абвгдеёжзийклмнопрстуфхцчшщъыьэюя']
  ]) {
    const groups = keyboardTiles(language, false, false, '')
    assert.equal(groups.length, 6)
    const letters = groups.flatMap(({ value }) => keyboardTiles(language, false, true, value))
    assert.equal(letters.map(key => key.value).join(''), alphabet.toUpperCase())
  }
  assert.equal(nextLanguage('en'), 'ru')
  assert.equal(nextLanguage('ru'), 'ro')
  assert.equal(nextLanguage('ro'), 'en')
})

test('math operators stay visible on the nine-key layout and a formula reaches review intact', () => {
  let sent
  const page = loadPage('chat', {
    ACTIONS, createChatState, validQuestionDraft, keyboardTiles, nextLanguage, nineKeyRows,
    sharedChatStore() { return {} },
  })
  const template = readFileSync(join(__dirname, '../src/pages/chat/index.ux'), 'utf8').split('</template>')[0]
  assert.match(template, /op in \[\{ id: '\+' \}, \{ id: '-' \}, \{ id: 'symbols' \}[\s\S]*insert\(op\.id, evt\)[\s\S]*123\+[\s\S]*dialRows/)
  page.onInit()
  page.openNineKey()
  page.dialKey('2')
  page.dialLetter('2')
  page.insert('+')
  page.switchSymbols()
  for (const value of ['3', '=', '(', '*', '/', '^', '?']) {
    assert.ok(page.keyTiles.some(key => key.value === value && key.label === value))
  }
  page.key('3')
  page.insert('-')
  page.key('1')
  page.key('=')
  page.key('?')
  page.back()
  assert.equal(page.symbols, false)
  assert.equal(page.keyboardMode, 'dial')
  page.review()
  assert.equal(page.trimmedDraft, '2+3-1=?')
  assert.equal(page.editor, 'review')
  page.link = { askText(text) { sent = text } }
  page.sendQuestion()
  assert.equal(sent, '2+3-1=?')
})

test('every question offers input methods and switching preserves text with an ASCII delete label', () => {
  const page = loadPage('chat', {
    ACTIONS, createChatState, validQuestionDraft, keyboardTiles, nextLanguage, nineKeyRows,
    sharedChatStore() { return {} },
  })
  page.onInit()
  page.compose()
  assert.equal(page.editor, 'method')
  page.openNineKey()
  page.setDraft('2+3')
  page.showInputMethods()
  assert.equal(page.editor, 'method')
  page.back()
  assert.equal(page.editor, 'keys')
  assert.equal(page.keyboardMode, 'dial')
  page.showInputMethods()
  page.openKeyboard()
  assert.equal(page.keyboardMode, 'groups')
  assert.equal(page.draft, '2+3')
  assert.equal(page.eraseLabel, '<=')
  page.erase()
  assert.equal(page.draft, '2+')
})

function languageChat(overrides = {}) {
  let start
  const page = loadPage('chat', {
    ACTIONS, createChatState, validQuestionDraft, nineKeyRows,
    sharedChatStore() { return {} },
    setTimeout(fn, delay) { if (delay === 600) start = fn; return 1 },
    openChatLink() { return { stop() {} } },
    openDeviceLink() { return { request() {}, stop() {} } },
    newRequestId() { return 'test' },
    ...overrides
  })
  page.onInit()
  page.onShow()
  start()
  return page
}

test('chat startup uses the same empty-profile language as Clock even on en-US firmware', () => {
  const clock = loadPage('clock')
  assert.equal(clock.theme.language, 'ru')
  for (const language of ['en-US', 'ro-MD', 'ru-RU', 'zh-CN', undefined]) {
    const page = languageChat({ configuration: { getLocale: () => ({ language }) } })
    assert.equal(page.uiLanguage, clock.theme.language, language)
    assert.equal(page.theme.language, clock.theme.language)
    assert.equal(page.labels.title, 'ИИ-чат')
    assert.equal(page.languageLabel, 'RU')
    page.onDestroy()
  }
})

test('chat startup honors stored appearance, newer snapshots and phone UI without changing a manual keyboard', () => {
  const titles = { ru: 'ИИ-чат', ro: 'Chat IA', en: 'AI Chat' }
  for (const language of Object.keys(titles)) {
    let onSnapshot
    const cached = { revision: 4, appearance: { language, theme: 'amoled', reducedMotion: true } }
    const page = languageChat({
      storage: { get({ key, success }) { if (key === 'lesson-wear-appearance-v1') success(JSON.stringify(cached)) } },
      readSavedSchedule(_, done) {
        done({ revision: 3, value: { appearance: { language: nextLanguage(language), theme: 'light' } } })
      },
      openChatLink(load, state, render, options) {
        onSnapshot = options.scheduleSnapshot
        return { stop() {} }
      }
    })
    assert.equal(page.labels.title, titles[language])
    assert.equal(page.theme.mode, 'amoled')
    assert.equal(page.theme.reducedMotion, true)
    page.openComposer()
    page.setDraft('aș 2+3')
    page.switchLanguage()
    const chosen = page.language
    const newer = nextLanguage(chosen)
    onSnapshot({ revision: 5, value: { appearance: { language: newer, theme: 'dark' } } })
    assert.equal(page.labels.title, titles[newer])
    page.render({ ...createChatState(), phoneLanguage: language })
    assert.equal(page.labels.title, titles[language])
    assert.equal(page.language, chosen)
    assert.equal(page.draft, 'aș 2+3')
    page.onHide()
    onSnapshot({ revision: 6, value: { appearance: { language: newer, theme: 'light' } } })
    assert.equal(page.labels.title, titles[language])
  }
})

test('chat startup ignores late cached preferences after a phone reply or page hide', () => {
  let resolve
  let saved
  let stopped = 0
  const page = languageChat({
    readWearAppearance(_, callback) { resolve = callback; return () => stopped++ },
    readSavedSchedule(_, callback) { saved = callback }
  })
  page.render({ ...createChatState(), phoneLanguage: 'ro' })
  resolve({ appearance: { language: 'en', theme: 'light' } }, 7)
  saved({ revision: 8, value: { appearance: { language: 'ru', theme: 'dark' } } })
  assert.equal(page.uiLanguage, 'ro')
  assert.equal(page.theme.mode, 'dark')
  page.onHide()
  page.onDestroy()
  assert.equal(stopped, 1)
  resolve({ appearance: { language: 'en', theme: 'light' } }, 9)
  assert.equal(page.theme.mode, 'dark')
})

test('the chat menu and its starters follow the phone, independently of a manual keyboard layout', () => {
  const page = loadPage('chat', {
    ACTIONS, createChatState, validQuestionDraft, keyboardTiles, nextLanguage, nineKeyRows,
    sharedChatStore() { return {} },
    configuration: { getLocale: () => ({ language: 'zh-CN' }) }
  })
  page.onInit()
  assert.equal(page.labels.newChat, 'Новый чат')
  page.render({ ...createChatState(), phoneLanguage: 'ru' })
  assert.equal(page.labels.starters, 'Начать с подсказки')
  assert.equal(page.starters[0].value, 'Что такое')
  assert.equal(page.commands[0].label, 'Объяснить')
  assert.equal(page.language, 'ru')
  page.switchLanguage()
  page.render({ ...createChatState(), phoneLanguage: 'en' })
  assert.equal(page.labels.starters, 'Start with a prompt')
  assert.equal(page.language, 'ro')
})

test('the nine-key mode opens the letter chooser over the selected row and can dismiss it', () => {
  const page = loadPage('chat', {
    ACTIONS, createChatState, validQuestionDraft, keyboardTiles, nextLanguage, nineKeyRows,
    sharedChatStore() { return {} },
    configuration: { getLocale: () => ({ language: 'ro-RO' }) }
  })
  page.onInit()
  page.render({ ...createChatState(), phoneLanguage: 'ro' })
  page.openNineKey()
  assert.equal(page.keyboardMode, 'dial')
  assert.deepEqual(page.dialRows.map(row => row.keys.map(key => key.number).join('')), ['123', '456', '789'])
  page.dialKey('2')
  assert.equal(page.dialRows[0].choices.map(choice => choice.value).join(''), 'abcăâ2')
  assert.equal(page.dialRows[0].chooserClass, 'dialOptions dialCenter')
  page.back()
  assert.equal(page.editor, 'keys')
  assert.equal(page.dialRows.every(row => row.choices.length === 0), true)
  page.dialKey('7')
  assert.equal(page.dialRows[2].chooserClass, 'dialOptions dialLeft')
  page.dialLetter('ș')
  page.dialKey('8')
  page.dialLetter('ț')
  assert.equal(page.draft, 'șț')
  page.showInputMethods()
  page.openKeyboard()
  assert.equal(page.keyboardMode, 'groups')
  assert.equal(page.draft, 'șț')
})

test('the manifest opens the clock directly and keeps its destinations registered', () => {
  const manifest = JSON.parse(readFileSync(join(__dirname, '../src/manifest.json'), 'utf8'))
  const source = readFileSync(join(__dirname, '../src/pages/clock/index.ux'), 'utf8')
  assert.equal(manifest.router.entry, 'pages/clock')
  assert.equal(manifest.router.pages['pages/index'], undefined)
  assert.deepEqual(manifest.router.pages['pages/clock'], { component: 'index' })
  assert.deepEqual(manifest.router.pages['pages/link'], { component: 'index' })
  assert.deepEqual(manifest.router.pages['pages/chat'], { component: 'index' })
  assert.deepEqual(manifest.router.pages['pages/study'], { component: 'index' })
  assert.equal(manifest.features.filter(feature => feature.name === 'system.interconnect').length, 1)
  const application = readFileSync(join(__dirname, '../src/app.ux'), 'utf8')
  assert.doesNotMatch(application, /interconnect|link-probe/)
  assert.doesNotMatch(source, /^import .*?(@system\.|clock-phone)/m)
  assert.doesNotMatch(source, /phone-control|togglePhoneLink|phoneLabel/)
  const template = source.split('</template>')[0]
  const actions = template.split('<div class="actions"')[1].match(/onclick="[^"]+"/g)
  assert.deepEqual(actions, ['onclick="openTimetable"', 'onclick="openStudy"', 'onclick="openAlerts"'])
  assert.match(template, /class="screen"[^>]+@swipe="handleClockSwipe"/)
  assert.match(template, /class="clock"[^>]+onlongpress="openChat"/)
  assert.doesNotMatch(template, /<scroll\b/)
  let destination
  const page = loadPage('clock', { router: { push({ uri }) { destination = uri } } })
  page.onShow()
  assert.match(page.clockLabel, /^\d\d:\d\d$/)
  page.applyAppearance(null, 0)
  page.openTimetable()
  assert.equal(destination, 'pages/timetable')
  page.onShow()
  page.openStudy()
  assert.equal(destination, 'pages/study')
  page.onShow()
  page.handleClockSwipe({ direction: 'up' })
  page.handleClockSwipe({ direction: 'up' })
  assert.equal(destination, 'pages/study')
  page.handleClockSwipe({ direction: 'up' })
  assert.equal(destination, 'pages/chat')
  page.onHide()
  assert.equal(page.timer, null)
})

test('clock renders before automatic sync, cancels a hidden start, and reconnects on return', () => {
  const timers = new Map()
  let reportAlarms
  let starts = 0
  let stops = 0
  const page = loadPage('clock', {
    require(name) {
      assert.equal(name, '../../common/clock-phone')
      return {
        openClockPhone(_storage, _native, _schedule, alarms) {
          starts++
          reportAlarms = alarms
          reportAlarms(2)
          return { stop() { stops++ } }
        }
      }
    },
    setTimeout(callback, delay) { timers.set(delay, callback); return delay },
    clearTimeout(delay) { timers.delete(delay) }
  })
  function runTimer(delay) {
    const run = timers.get(delay)
    timers.delete(delay)
    run()
  }
  page.onShow()
  assert.match(page.clockLabel, /^\d\d:\d\d$/)
  page.onHide()
  assert.equal(timers.has(800), false)
  page.onShow()
  runTimer(140)
  runTimer(1200)
  assert.equal(timers.has(0), false)
  assert.equal(starts, 0)
  runTimer(800)
  assert.equal(page.alarmCount, 2)
  page.onHide()
  reportAlarms(9)
  assert.equal(stops, 1)
  assert.equal(page.alarmCount, 0)
  page.onShow()
  runTimer(800)
  assert.equal(starts, 2)
  page.onDestroy()
  assert.equal(timers.has(800), false)
})

test('the clock uses a solid black header and preserves the synced palette on the countdown and controls', () => {
  const source = readFileSync(join(__dirname, '../src/pages/clock/index.ux'), 'utf8')
  const template = source.split('</template>')[0]
  assert.match(template, /<div class="clock-heading">\s*<div class="clock-row">/)
  assert.match(template, /<text class="date">[^<]*<\/text>\s*<text class="clock" onlongpress="openChat">/)
  assert.match(template, /class="body"[^>]*background-color: \{\{ theme.background \}\}/)
  assert.doesNotMatch(template, /onclick="openChat"|labels\.ai/)
  assert.match(source, /\.clock-heading \{[^}]*width: 100%[^}]*background-color: #000000/)
  assert.match(source, /\.clock-row \{[^}]*flex-direction: column/)
  assert.match(source, /\.clock \{[^}]*font-size: 26px[^}]*text-align: center/)
  const [, headerBackground] = source.match(/\.clock-heading \{[^}]*background-color: (#[A-F0-9]{6});/)
  const [, dateColor] = source.match(/\.date \{[^}]*color: (#[A-F0-9]{6});/)
  const [, clockColor] = source.match(/\.clock \{[^}]*color: (#[A-F0-9]{6});/)
  assert.equal(clockColor, '#FFFFFF')
  assert.equal(dateColor, '#C4C4C4')
  assert.ok(wearTheme.contrast(clockColor, headerBackground) >= 7)
  assert.ok(wearTheme.contrast(dateColor, headerBackground) >= 7)
  assert.match(source, /\.remaining \{[^}]*font-size: 35px/)
  assert.match(template, /remainingLabel\.length > 5 \? 'remaining remaining-long' : 'remaining'/)
  assert.match(template, /if="\{\{ remainingLabel \}\}"[^>]*>\{\{ remainingLabel \}\}<\/text>[\s\S]*class="subject"/)
  assert.match(template, /remainingLabel \? 'phase' : 'phase phase-idle'/)
  assert.match(template, /class="current[^>]*background-color: \{\{ theme.surface \}\}/)
  assert.match(template, /remaining'\s*\}\}"[^>]*color: \{\{ theme.accent \}\}/)
  assert.match(template, /class="button timetable[^>]*background-color: \{\{ theme.accent \}\}/)
  for (const reveal of ['lesson-reveal', 'actions-reveal']) {
    assert.ok(template.includes("theme.reducedMotion ? '' : '" + reveal + "'"))
  }
  for (const item of ['next', 'timetable', 'study', 'alerts']) {
    assert.ok(template.includes("theme.reducedMotion || pressedControl !== '" + item + "' ? '' : 'pressed'"))
  }
  const navigated = []
  const page = loadPage('clock', {
    router: { push({ uri }) { navigated.push(uri) } }
  })
  page.onShow()
  page.applyAppearance(null, 0)
  assert.equal(page.theme.accent, '#A0DCC4')
  assert.ok(wearTheme.contrast(page.theme.accent, page.theme.tint) >= 4.5)
  assert.ok(wearTheme.contrast(page.theme.accentText, page.theme.accent) >= 4.5)
  page.pressControl('timetable')
  assert.equal(page.pressedControl, 'timetable')
  page.handleClockSwipe({ direction: 'up' })
  assert.equal(page.pressedControl, '')
  page.pressControl('timetable')
  page.openTimetable()
  assert.equal(page.pressedControl, '')
  page.openTimetable()
  assert.deepEqual(navigated, ['pages/timetable'])
})

test('the next card shows the synced room and the clock formats long countdowns', () => {
  const date = '2026-12-04'
  class FakeDate extends Date { static now() { return new Date(2026, 11, 4, 7).getTime() } }
  const source = readFileSync(join(__dirname, '../src/pages/clock/index.ux'), 'utf8')
  assert.match(source, /class="next[^>]*onclick="openTimetable"/)
  const page = loadPage('clock', { Date: FakeDate })
  page.onShow()
  page.applySchedule({ revision: 10, value: {
    appearance: { theme: 'light', language: 'ro', reducedMotion: true },
    days: [{ date, lessons: [{ start: 510, end: 555, subject: 'Matematică', number: 1, room: '12' }] }]
  } })
  assert.equal(page.nextMeta, 'Urmează · Sala 12')
  assert.equal(page.nextTime, '08:30')
  assert.equal(page.remainingLabel, '01:30:00')
  assert.equal(page.theme.reducedMotion, true)
  page.applySchedule({ revision: 11, value: { days: [
    { date, lessons: [{ start: 510, end: 555, subject: 'Matematică', number: 1 }] }
  ] } })
  assert.equal(page.nextMeta, 'Далее')
  page.renderClock(new Date(2026, 11, 4, 8, 31))
  assert.equal(page.clockLabel, '08:31')
  assert.equal(page.remainingLabel, '44:00')
  assert.equal(page.subjectLabel, 'Matematică')
  page.renderClock(new Date(2026, 11, 4, 9, 15))
  assert.equal(page.remainingLabel, '')
  assert.equal(page.phaseLabel, 'Уроки закончились')
})

test('right swipe exits the clock during startup and handles a duplicate native back only once', () => {
  let exits = 0
  const page = loadPage('clock')
  page.$app = { exit() { exits++ } }
  page.onShow()
  assert.equal(page.appearanceReady, false)
  page.handleClockSwipe({ direction: 'left' })
  assert.equal(exits, 0)
  page.handleClockSwipe({ direction: 'right' })
  assert.equal(exits, 1)
  assert.equal(page.active, false)
  assert.equal(page.timer, null)
  assert.equal(page.cacheTimer, null)
  assert.equal(page.onBackPress(), true)
  assert.equal(exits, 1)
})

test('native back exits the app from the root clock and ignores duplicate events', () => {
  let returns = 0
  const page = loadPage('clock')
  page.onShow()
  assert.equal(page.onBackPress(), false)
  assert.equal(page.active, true)
  page.$app = { exit() { returns++ } }
  assert.equal(page.onBackPress(), true)
  page.handleClockSwipe({ direction: 'right' })
  assert.equal(returns, 1)
  page.onHide()
  page.onShow()
  assert.equal(page.onBackPress(), true)
  assert.equal(returns, 2)
})

test('LessCards reveals a phone card and retries a score with the same request ID', () => {
  const requests = []
  let sequence = 0
  const page = loadPage('cards', {
    newRequestId() { return String(++sequence) },
    openDeviceLink() {
      return { request(type, id, fields, respond) { requests.push({ type, id, fields, respond }); return true }, stop() {} }
    }
  })
  page.onShow()
  assert.equal(requests[0].type, 'CARDS_NEXT')
  requests[0].respond({ status: 'OK', card: { id: '41', reviews: '2', front: 'Nor', back: 'Cloud' } })
  page.rate('GOOD')
  assert.equal(requests.length, 1)
  page.reveal()
  page.rate('GOOD')
  assert.equal(requests[1].type, 'CARDS_REVIEW')
  assert.equal(requests[1].fields.cardId, '41')
  assert.equal(requests[1].fields.expectedReviews, '2')
  requests[1].respond(null)
  page.reload()
  assert.equal(requests[2].id, requests[1].id)
  requests[2].respond({ status: 'CONFLICT', card: { id: '42', reviews: '0', front: 'Râu', back: 'River' } })
  assert.equal(page.card.id, '42')
  assert.equal(page.revealed, false)
  page.reload()
  requests[3].respond({ status: 'OK' })
  assert.equal(page.card, null)
  assert.equal(page.statusKey, 'empty')
  assert.equal(page.status, 'На сегодня карточек нет.')
  page.onHide()
})

test('the clock counts seconds and consumes saved lessons in read-only mode', () => {
  let now = new Date(2026, 11, 4, 11, 0, 0).getTime()
  class FakeDate extends Date { static now() { return now } }
  let read
  const lessons = JSON.stringify({ 5: [{ day: 5, subject: 'География', start: 620, end: 666 }] })
  const page = loadPage('clock', {
    Date: FakeDate,
    readSavedSchedule,
    storage: { get({ key, success }) { success(key === 'lesson-edited-week-v1' ? lessons : '') } },
    setTimeout(callback, delay) { if (delay === 140) read = callback; return 1 }
  })
  page.onShow()
  assert.equal(page.clockLabel, '11:00')
  assert.equal(page.remainingLabel, '')
  now += 1000
  page.tick()
  assert.equal(page.subjectLabel, '')
  read()
  assert.equal(page.subjectLabel, 'География')
  assert.equal(page.remainingLabel, '05:59')
  now += 1000
  page.tick()
  assert.equal(page.remainingLabel, '05:58')
})

test('the cold clock waits for the dated copy without showing a fallback class, next row or progress', () => {
  let now = new Date(2026, 11, 28, 9, 5).getTime()
  let read, respond
  const page = loadPage('clock', {
    Date: class extends Date { static now() { return now } },
    readSavedSchedule,
    storage: { get({ key, success }) {
      if (key === 'lesson-dated-schedule-v1') respond = success
      else success('')
    } },
    setTimeout(callback, delay) { if (delay === 140) read = callback; return 1 }
  })
  page.onShow()
  assert.equal(page.clockLabel, '09:05')
  assert.equal(page.subjectLabel, '')
  assert.equal(page.nextLabel, '')
  assert.equal(page.remainingLabel, '')
  assert.equal(page.showProgress, false)
  assert.equal(page.phaseLabel, 'Загрузка…')
  read()
  page.applyAppearance({ appearance: { language: 'ro', theme: 'dark' } }, 7)
  assert.equal(page.phaseLabel, 'Se încarcă…')
  page.applyAppearance({ appearance: { language: 'en', theme: 'dark' } }, 8)
  assert.equal(page.phaseLabel, 'Loading…')
  now += 61000
  page.tick()
  assert.equal(page.clockLabel, '09:06')
  assert.equal(page.phaseLabel, 'Read failed')
  page.applyAppearance({ appearance: { language: 'ro', theme: 'dark' } }, 9)
  assert.equal(page.phaseLabel, 'Citire eșuată')
  assert.equal(page.subjectLabel, '')
  const body = JSON.stringify({ date: '2026-12-24', timezone: 'Europe/Chisinau',
    days: Array.from({ length: 7 }, (_, i) => ({ date: '2026-12-' + (24 + i), closed: i > 0, lessons: [] })) })
  respond(JSON.stringify({ revision: 8, body, checksum: checksum(body) }))
  assert.equal(page.phaseLabel, page.labels.closed)
  assert.equal(page.subjectLabel, '')
  assert.equal(page.remainingLabel, '')
  page.onHide()
})

test('an unreadable dated copy is not permission to substitute the offline school week', () => {
  for (const outcome of ['failed', 'corrupt', 'local-failed', 'local-stalled']) {
    let now = new Date(2027, 0, 11, 9, 5).getTime()
    let read
    const reads = []
    const page = loadPage('clock', {
      Date: class extends Date { static now() { return now } },
      readSavedSchedule,
      storage: { get({ key, success, fail }) {
        reads.push(key)
        if (key === 'lesson-edited-week-v1') {
          if (outcome === 'local-failed') fail()
          return
        }
        if (key !== 'lesson-dated-schedule-v1' || outcome.startsWith('local-')) success('')
        else if (outcome === 'failed') fail()
        else success('bad cache')
      } },
      setTimeout(callback, delay) { if (delay === 140) read = callback; return 1 }
    })
    page.onShow()
    read()
    now += 2000
    page.tick()
    assert.equal(reads.includes('lesson-edited-week-v1'), outcome.startsWith('local-'))
    assert.equal(page.phaseLabel, 'Сбой чтения')
    assert.equal(page.subjectLabel, '')
    assert.equal(page.remainingLabel, '')
    assert.equal(page.showProgress, false)
    page.onHide()
  }
})

test('first launch shows the clock immediately and uses the old snapshot for the body theme', () => {
  const date = '2026-12-04'
  class FakeDate extends Date { static now() { return new Date(2026, 11, 4, 11).getTime() } }
  const value = {
    date, timezone: 'UTC', accent: '#AE3F7B', appearance: { theme: 'light', language: 'ro', reducedMotion: true },
    days: Array.from({ length: 7 }, (_, i) => ({
      date: new Date(Date.parse(date) + i * 86400000).toISOString().slice(0, 10), lessons: []
    }))
  }
  const body = JSON.stringify(value)
  const saved = JSON.stringify({ revision: 2, checksum: checksum(body), body })
  const reads = []
  let cached
  const page = loadPage('clock', {
    Date: FakeDate,
    readSavedSchedule,
    storage: {
      get(request) { reads.push(request) },
      set({ key, value, success }) { writes.set(key, value); success() }
    },
    setTimeout(callback, delay) {
      if (delay === 140) cached = callback
      return 1
    }
  })
  const writes = new Map()
  page.onShow()
  assert.equal(page.clockLabel, '11:00')
  assert.equal(page.appearanceReady, false)
  const source = readFileSync(join(__dirname, '../src/pages/clock/index.ux'), 'utf8').split('</template>')[0]
  assert.match(source, /<div class="clock-row">/)
  assert.doesNotMatch(source, /class="body"[^>]*if=/)
  assert.deepEqual(reads, [])
  assert.equal(page.appearanceReady, false)
  cached()
  assert.deepEqual(reads.map(read => read.key), ['lesson-wear-appearance-v1', 'lesson-dated-schedule-v1'])
  reads[0].success('')
  reads[1].success(saved)
  assert.equal(page.appearanceReady, true)
  assert.equal(reads.filter(read => read.key === 'lesson-dated-schedule-v1').length, 1)
  assert.ok(writes.has('lesson-wear-appearance-v1'))
  assert.equal(page.theme.accent, wearTheme.resolveWearTheme(value).accent)
  assert.equal(page.theme.reducedMotion, true)
  assert.equal(page.labels.timetable, 'Orar')
  assert.match(page.dateLabel, /^Vineri/)
  page.onHide()
  page.onShow()
  cached()
  assert.equal(page.labels.timetable, 'Orar')
  reads.findLast(read => read.key === 'lesson-dated-schedule-v1').success('corrupt cache')
  assert.equal(page.theme.accent, wearTheme.resolveWearTheme(value).accent)
})

test('the cold clock paints the time before reading the saved phone appearance', () => {
  const phone = {
    accent: '#F2856F',
    appearance: { theme: 'dark', language: 'en', reducedMotion: true }
  }
  const disk = new Map()
  wearAppearance.rememberWearAppearance({
    get({ key, success }) { success(disk.get(key) ?? '') },
    set({ key, value, success }) { disk.set(key, value); success() }
  }, { value: phone, revision: 9 })
  const reads = []
  let readCache
  const page = loadPage('clock', {
    storage: { get({ key, success }) { reads.push(key); success(disk.get(key) ?? '') } },
    setTimeout(callback, delay) { if (delay === 140) readCache = callback; return 1 }
  })
  page.onShow()
  assert.match(page.clockLabel, /^\d\d:\d\d$/)
  assert.deepEqual(reads, [])
  readCache()
  assert.deepEqual(reads, ['lesson-wear-appearance-v1', 'lesson-edited-week-v1'])
  assert.equal(page.appearanceReady, true)
  assert.equal(page.theme.background, wearTheme.resolveWearTheme(phone).background)
  assert.equal(page.theme.accent, wearTheme.resolveWearTheme(phone).accent)
  assert.equal(page.labels.timetable, 'Timetable')
  assert.equal(page.appearanceTimer, null)
  page.applySchedule({ revision: 8, value: {
    days: [], accent: '#334455', appearance: { theme: 'light', language: 'ru' }
  } })
  assert.equal(page.theme.accent, wearTheme.resolveWearTheme(phone).accent)
})

test('timetable shows seven days and links to diagnostics without loading XMS or writing', () => {
  const saved = JSON.stringify({ 5: [{ day: 5, subject: 'Мой предмет', start: 620, end: 665 }] })
  const source = readFileSync(join(__dirname, '../src/pages/timetable/index.ux'), 'utf8')
  const actions = source.split('</template>')[0].match(/onclick="[^"]+"/g)
  assert.deepEqual(actions, ['onclick="previousDay"', 'onclick="nextDay"', 'onclick="dismissEdit"',
    'onclick="back"', 'onclick="addLesson"', 'onclick="openLink"'])
  let destination
  const page = loadPage('timetable', {
    storage: { get({ success }) { success(saved) }, set() { throw new Error('Read-only view wrote data') } },
    router: { push({ uri }) { destination = uri } }
  })
  page.onInit()
  page.setDay(1)
  assert.equal(page.rows.length, 7)
  page.previousDay()
  assert.equal(page.dayLabel, 'Воскресенье')
  assert.equal(page.rows.length, 0)
  page.previousDay()
  assert.equal(page.dayLabel, 'Суббота')
  page.previousDay()
  assert.equal(page.rows[0].subject, 'Мой предмет')
  assert.equal(page.rows[0].caption, '')
  assert.equal(page.rows[0].time, '10:20–11:05')
  page.openLink()
  assert.equal(destination, 'pages/link')
})

test('timetable day arrows and a startup timeout cannot expose a template while the dated copy is unknown', () => {
  let answer, deadline
  const page = loadPage('timetable', {
    Date: atNoon('2027-01-11'),
    configuration: { getLocale: () => ({ language: 'ro-MD' }) },
    readSavedSchedule(_, done) { answer = done },
    setTimeout(callback, delay) { if (delay === 1200) deadline = callback; return 1 }
  })
  page.onInit()
  page.onShow()
  page.nextDay()
  assert.equal(page.rows.length, 0)
  assert.equal(page.emptyText, 'Se încarcă…')
  page.previousDay()
  deadline()
  assert.equal(page.ready, true)
  assert.equal(page.emptyText, 'Citire eșuată')
  assert.equal(page.editable, false)
  page.nextDay()
  assert.equal(page.rows.length, 0)
  page.onHide()
  page.onShow()
  assert.equal(page.rows.length, 0)
  answer({ revision: 8, value: { days: [{ date: '2027-01-11', closed: true, lessons: [] }] } })
  assert.equal(page.selectedDate, '2027-01-11')
  assert.equal(page.emptyText, page.labels.closed)
  assert.equal(page.rows.length, 0)
  page.onDestroy()
})

test('a timetable storage error does not authorize a fallback week, even after another day is selected', () => {
  for (const outcome of ['failed', 'corrupt', 'local-failed']) {
    const reads = []
    const page = loadPage('timetable', {
      Date: atNoon('2027-01-11'),
      configuration: { getLocale: () => ({ language: 'en-US' }) },
      readSavedSchedule,
      storage: { get({ key, success, fail }) {
        reads.push(key)
        if (key === 'lesson-edited-week-v1' || outcome === 'failed') fail()
        else success(outcome === 'corrupt' ? 'bad cache' : '')
      } }
    })
    page.onInit()
    assert.equal(page.rows.length, 0)
    assert.equal(page.emptyText, 'Read failed')
    assert.equal(reads.includes('lesson-edited-week-v1'), outcome === 'local-failed')
    page.nextDay()
    assert.equal(page.rows.length, 0)
    assert.equal(page.editable, false)
    page.onDestroy()
  }
})

test('a slow local week can recover from timeout but cannot replace a newer phone timetable', () => {
  for (const phoneWins of [false, true]) {
    let deadline, local
    const page = loadPage('timetable', {
      Date: atNoon('2027-01-11'),
      readSavedSchedule,
      storage: { get({ key, success }) {
        if (key === 'lesson-dated-schedule-v1') success('')
        else local = success
      } },
      setTimeout(callback, delay) { if (delay === 1200) deadline = callback; return 1 }
    })
    page.onInit()
    deadline()
    assert.equal(page.rows.length, 0)
    assert.equal(page.emptyText, 'Сбой чтения')
    if (phoneWins) page.applySnapshot({ revision: 9, value: {
      days: [{ date: '2027-01-11', closed: true, lessons: [] }]
    } })
    local(JSON.stringify({ 1: [{ day: 1, subject: 'Астрономия', start: 540, end: 585 }] }))
    if (phoneWins) {
      assert.equal(page.rows.length, 0)
      assert.equal(page.emptyText, page.labels.closed)
    } else {
      assert.equal(page.rows.length, 1)
      assert.equal(page.rows[0].subject, 'Астрономия')
    }
    page.onDestroy()
  }
})

test('timetable first renders the locally saved editable day and palette before starting XMS', () => {
  const now = new Date(2026, 11, 7, 10)
  const date = '2026-12-07'
  const value = {
    date, timezone: 'UTC', accent: '#2B674E', appearance: { theme: 'light', language: 'ro' },
    scheduleEdit: true,
    days: Array.from({ length: 7 }, (_, day) => ({
      date: '2026-12-' + String(day + 7).padStart(2, '0'),
      editable: true,
      lessons: day ? [] : [{ number: 1, subject: 'Matematică', room: '12', start: 480, end: 525, editId: '28', repeat: 'WEEKLY' }]
    }))
  }
  const body = JSON.stringify(value)
  const timers = new Map()
  let disk
  let xmsStarts = 0
  const page = loadPage('timetable', {
    Date: class extends Date { constructor(value = now.getTime()) { super(value) } },
    readSavedSchedule: require('../src/common/schedule-link').readSavedSchedule,
    storage: { get({ key, success }) { assert.equal(key, 'lesson-dated-schedule-v1'); disk = success } },
    setTimeout(callback, delay) { timers.set(delay, callback); return delay },
    clearTimeout(delay) { timers.delete(delay) },
    openScheduleLink() { xmsStarts++; return { stop() {} } }
  })
  page.onInit()
  page.onShow()
  assert.equal(page.ready, false)
  assert.equal(page.rows.length, 0)
  assert.equal(xmsStarts, 0)
  disk(JSON.stringify({ revision: 2, checksum: checksum(body), body }))
  assert.equal(page.ready, true)
  assert.equal(page.theme.mode, 'light')
  assert.equal(page.labels.add, '+ Lecție')
  assert.equal(page.editable, true)
  assert.equal(page.selectedDate, date)
  assert.equal(page.rows[0].subject, 'Matematică')
  assert.equal(timers.has(1200), false)
  assert.equal(xmsStarts, 0)
  timers.get(300)()
  assert.equal(xmsStarts, 1)
})

for (const synced of [false, true]) for (const manual of [false, true]) for (const wake of [false, true]) {
  const mode = [synced ? 'snapshot' : 'fallback', manual ? 'manual' : 'today', wake ? 'return' : 'midnight']
  test('timetable rollover: ' + mode.join(' / '), () => {
    let now = new Date(2026, 11, 8, 9, 5).getTime()
    const days = Array.from({ length: 7 }, (_, i) => ({
      date: '2026-12-' + String(i + 7).padStart(2, '0'), lessons: []
    }))
    const timers = new Map()
    const page = loadPage('timetable', {
      Date: class extends Date { constructor(value = now) { super(value) } },
      storage: { get({ success }) { success('') } },
      readSavedSchedule(_, done) {
        done(synced ? { revision: 28, value: { days, appearance: { language: 'ro' } } } : null, !synced)
      },
      setTimeout(fn) { timers.set(fn, fn); return fn },
      clearTimeout(id) { timers.delete(id) }
    })
    page.onInit()
    page.onShow()
    if (manual) page.previousDay()
    const before = page.dayLabel
    assert.equal(page.day, manual ? 1 : 2)
    if (wake) {
      page.onHide()
      now = new Date(2026, 11, 9, 9, 5).getTime()
      page.onShow()
    } else {
      now = new Date(2026, 11, 9, 0, 0, 0, 100).getTime()
      const tick = timers.get(page.midnight)
      timers.delete(page.midnight)
      tick()
    }
    assert.equal(page.dayLabel, manual ? before : synced ? 'Miercuri' : 'Среда')
    assert.equal(page.day, manual ? 1 : 3)
    assert.equal(page.browsed, manual)
    if (synced) assert.equal(page.selectedDate, manual ? '2026-12-07' : '2026-12-09')
    else assert.ok(page.rows[0].rowKey.startsWith(page.day + ':'))
    page.onDestroy()
    assert.equal(timers.size, 0)
  })
}

test('timetable delegates vertical scrolling to the native list and leaves system back available', () => {
  const source = readFileSync(join(__dirname, '../src/pages/timetable/index.ux'), 'utf8')
  const template = source.split('</template>')[0]
  assert.match(template, /class="timetable" style=/)
  assert.doesNotMatch(template, /class="timetable"[^>]*if=|syncLabel|enableSync/)
  assert.doesNotMatch(template, /@swipe|onswipe|ontouchmove/)
  assert.doesNotMatch(source, /onBackPress/)
  assert.match(template, /class="header"[^>]*background-color: \{\{ theme.background \}\}[\s\S]*<\/div>\s*<list/)
  assert.match(template, /<list id="lessonScroll" class="lessons" bounces="false">\s*<list-item type="pending"[^>]*if="\{\{ planState \}\}"[\s\S]*?<list-item type="review"[^>]*if="\{\{ reviewable \}\}" onclick="dismissEdit"[\s\S]*?<list-item type="lesson" class="lesson-item" for="\{\{ rows \}\}" tid="rowKey" onlongpress="editLesson\(\$item.rowKey\)"/)
  assert.match(template, /<list-item type="edit-note"[\s\S]*<\/list>\s*<div class="footer"[^>]*background-color: \{\{ theme.background \}\}/)
  const [, headerHeight] = source.match(/\.header \{ width: 100%; height: (\d+)px;/)
  const [, viewportHeight] = source.match(/\.lessons \{ width: 100%; height: (\d+)px;/)
  const [, footerHeight] = source.match(/\.footer \{ width: 100%; height: (\d+)px;/)
  assert.ok(Number(viewportHeight) >= 140)
  assert.equal(Number(headerHeight) + Number(viewportHeight) + Number(footerHeight), 240)
})

test('all lesson rows stay in the selected day list and arrow buttons reset its position', () => {
  const lessons = Array.from({ length: 8 }, (_, index) => ({
    number: index + 1, subject: 'Subject ' + (index + 1), start: 480 + 50 * index, end: 525 + 50 * index
  }))
  const days = [
    { date: '2026-12-06', lessons: [] },
    { date: '2026-12-07', lessons },
    { date: '2026-12-08', lessons: [{ number: 1, subject: 'Art', start: 540, end: 585 }] }
  ]
  let returns = 0
  const resets = []
  const page = loadPage('timetable', { router: { back() { returns++ } } })
  page.$element = id => ({ scrollTo({ index }) { resets.push([id, index]) } })
  page.applySnapshot({ revision: 1, value: { days } })
  page.setDay(2)
  assert.equal(page.selectedDate, '2026-12-07')
  assert.equal(page.rows.length, 8)
  assert.equal(page.rows[7].subject, 'Subject 8')
  assert.equal(resets.length, 0)
  assert.equal(page.handleDaySwipe, undefined)
  assert.equal(page.onBackPress, undefined)
  page.nextDay()
  assert.equal(page.rows[0].subject, 'Art')
  page.nextDay()
  assert.equal(page.selectedDate, '2026-12-06')
  page.previousDay()
  assert.equal(page.selectedDate, '2026-12-08')
  assert.deepEqual(resets, Array.from({ length: 3 }, () => ['lessonScroll', 0]))
  assert.equal(returns, 0)
  page.back()
  assert.equal(returns, 1)
})

test('timetable starts automatic sync, keeps received rows and yields the listener before diagnostics', () => {
  const events = []
  let start
  let report
  const page = loadPage('timetable', { Date: atNoon('2026-12-05'),
    setTimeout(callback) { start = callback; return 1 },
    openScheduleLink(_storage, _interconnect, listener, _study, _cached, automatic) {
      assert.equal(automatic, true)
      report = listener
      return { stop() { events.push('stop') }, enable() {} }
    },
    router: { push({ uri }) { events.push(uri) } }
  })
  page.onShow()
  start()
  report(null, false, 'off')
  report(null, true, 'waiting')
  const snapshot = { value: { accent: '#278A65', days: [{ date: '2026-12-05', lessons: [
    { number: 1, extra: true, subject: 'Продвинутая робототехника и проектирование', room: '101', start: 900, end: 945, approxStart: true }
  ] }] } }
  report(snapshot, true, 'saved')
  assert.equal(page.rows[0].subject, 'Продвинутая робототехника и проектирование')
  assert.equal(page.rows[0].caption, 'Каб. 101 · Доп. урок')
  assert.equal(page.rows[0].time, '≈15:00–15:45')
  assert.equal(page.rows[0].color, page.theme.accent)
  const rows = page.rows
  report(snapshot, true, 'saved', { state: 'failed', code: 107 })
  report(snapshot, true, 'saved', { state: 'sent' })
  assert.equal(page.rows, rows)
  page.openLink()
  assert.deepEqual(events, ['stop', 'pages/link'])
})

test('closing the clock cancels deferred reads and prevents stale timer updates', () => {
  let deferred
  let reads = 0
  const page = loadPage('clock', {
    storage: { get() { reads++; throw new Error('Unavailable') } },
    setTimeout(callback, delay) { if (delay === 140) deferred = callback; return 1 }
  })
  page.onShow()
  assert.match(page.clockLabel, /^\d\d:\d\d$/)
  assert.doesNotThrow(deferred)
  page.onShow()
  page.onHide()
  const closedReads = reads
  deferred()
  assert.equal(reads, closedReads)
})

test('the clock becomes usable if native storage leaves a startup read unanswered', () => {
  const timers = new Map()
  const page = loadPage('clock', {
    storage: { get() {} },
    setTimeout(callback, delay) { timers.set(delay, callback); return delay },
    clearTimeout(delay) { timers.delete(delay) }
  })
  page.onShow()
  assert.equal(page.appearanceReady, false)
  timers.get(1200)()
  assert.equal(page.appearanceReady, true)
  assert.match(page.clockLabel, /^\d\d:\d\d$/)
  assert.equal(page.appearanceTimer, null)
})

test('the root clock stays usable if storage cannot be loaded', () => {
  const timers = new Map()
  const page = loadPage('clock', {
    storage: null,
    setTimeout(callback, delay) { timers.set(delay, callback); return delay },
    clearTimeout(delay) { timers.delete(delay) }
  })
  page.onShow()
  assert.match(page.clockLabel, /^\d\d:\d\d$/)
  assert.notEqual(page.dateLabel, '')
  timers.get(140)()
  timers.get(1200)()
  assert.equal(page.appearanceReady, true)
  assert.equal(page.phoneLink, null)
})

test('a palette callback from a previous show cannot update the reopened clock', () => {
  const callbacks = []
  let readCache
  const page = loadPage('clock', {
    setTimeout(callback, delay) { if (delay === 140) readCache = callback; return 1 },
    readWearAppearance(_storage, callback) {
      callbacks.push(callback)
      return () => {}
    }
  })
  page.onShow()
  readCache()
  page.onHide()
  page.onShow()
  readCache()
  callbacks[0]({ accent: '#188055' }, 8)
  assert.equal(page.appearanceReady, false)
  callbacks[1]({ accent: '#F2856F' }, 9)
  assert.equal(page.appearanceReady, true)
  assert.equal(page.appearanceRevision, 9)
  assert.equal(page.theme.accent, wearTheme.resolveWearTheme({ accent: '#F2856F' }).accent)
})

test('progress bar follows the current lesson and break and clears outside either interval', () => {
  let now = new Date(2026, 11, 4, 10, 42, 30).getTime()
  class FakeDate extends Date { static now() { return now } }
  let read
  const page = loadPage('clock', {
    Date: FakeDate,
    readSavedSchedule,
    storage: { get({ success }) { success('') } },
    setTimeout(callback, delay) { if (delay === 140) read = callback; return 1 }
  })
  page.onShow()
  read() // Both records are absent; the offline weekly timetable now applies.
  assert.equal(page.showProgress, true)
  assert.equal(page.progressPercent, 50)
  assert.equal(page.remainingLabel, '22:30')
  now = new Date(2026, 11, 4, 11, 10).getTime()
  page.tick()
  assert.equal(page.showProgress, true)
  assert.equal(page.progressPercent, 50)
  assert.equal(page.remainingLabel, '05:00')
  now = new Date(2026, 11, 4, 8, 0).getTime()
  page.tick()
  assert.equal(page.showProgress, false)
  assert.equal(page.progressPercent, 0)
})

test('native progress advances with each second and resets at lesson and break boundaries', () => {
  const source = readFileSync(join(__dirname, '../src/pages/clock/index.ux'), 'utf8')
  assert.match(source, /<progress class="lesson-progress"[^>]*type="horizontal"\s+percent="\{\{ progressPercent \}\}"/)
  assert.match(source, /\.lesson-progress \{[^}]*stroke-width: 3px/)
  assert.doesNotMatch(source, /transition-property:\s*width/)
  const date = '2026-12-04'
  const time = (hours, minutes, seconds = 0) => new Date(2026, 11, 4, hours, minutes, seconds).getTime()
  let now = time(9, 14, 58)
  class FakeDate extends Date { static now() { return now } }
  const page = loadPage('clock', { Date: FakeDate })
  const snapshot = {
    appearance: { theme: 'amoled', language: 'ru', reducedMotion: false },
    days: [{ date, lessons: [
      { start: 510, end: 555, subject: 'Математика' },
      { start: 555, end: 600, subject: 'Биология' },
      { start: 610, end: 650, subject: 'Румынский' }
    ] }]
  }
  page.onShow()
  page.applySchedule({ revision: 1, value: snapshot })
  const tick = (value, expected) => {
    now = value
    page.tick()
    assert.ok(Math.abs(page.progressPercent - expected) < 1e-7)
  }
  tick(time(9, 14, 59), 100 * 2699 / 2700)
  tick(time(9, 15), 0)
  assert.equal(page.subjectLabel, 'Биология')
  tick(time(9, 15, 1), 100 / 2700)
  tick(time(9, 15, 2), 200 / 2700)
  tick(time(9, 15), 0)
  tick(time(9, 59, 59), 100 * 2699 / 2700)
  tick(time(10, 0), 0)
  assert.equal(page.phaseLabel, 'Перемена')
  tick(time(10, 0, 1), 100 / 600)
  tick(time(10, 5), 50)
  page.onHide()
  page.onShow()
  assert.equal(page.progressPercent, 50)
  tick(time(10, 10), 0)
  tick(time(10, 10, 1), 100 / 2400)
})

test('the clock resolves the dated day and phase once over 601 consecutive displays', () => {
  const start = new Date(2026, 11, 4, 8, 30).getTime()
  let now = start
  class FakeDate extends Date { static now() { return now } }
  const counts = { datedDay: 0, phase: 0, dateLabel: 0, nextTime: 0 }
  const page = loadPage('clock', {
    Date: FakeDate,
    dateKey(value) { counts.datedDay++; return schedule.dateKey(value) },
    getLessonPhase(...args) { counts.phase++; return schedule.getLessonPhase(...args) },
    wearDateLabel(...args) { counts.dateLabel++; return wearTheme.wearDateLabel(...args) },
    wearMinute(...args) { counts.nextTime++; return wearTheme.wearMinute(...args) }
  })
  page.onShow()
  for (const key of Object.keys(counts)) counts[key] = 0
  page.applySchedule({ revision: 1, value: {
    appearance: { theme: 'dark', language: 'en' },
    days: [{ date: '2026-12-04', lessons: [
      { number: 1, subject: 'Current class', start: 510, end: 555, room: '12' },
      { number: 2, subject: 'Next class', start: 565, end: 610, room: '4' }
    ] }]
  } })
  for (let second = 1; second <= 600; second++) {
    now = start + second * 1000
    page.tick()
    const remaining = 45 * 60 - second
    assert.equal(page.remainingLabel, Math.floor(remaining / 60) + ':' + String(remaining % 60).padStart(2, '0'))
    assert.ok(Math.abs(page.progressPercent - 100 * second / (45 * 60)) < 1e-7)
  }
  assert.deepEqual(counts, { datedDay: 1, phase: 1, dateLabel: 1, nextTime: 1 })
  assert.equal(page.clockLabel, '08:40')
  assert.equal(page.nextMeta, 'Next · Room 4')
  assert.equal(page.lessonsLabel, 'Class 1 of 2 · Room 12')
})

test('the cached clock agrees with per-second resolution through overlaps, breaks and the end of class', () => {
  const start = new Date(2026, 11, 4, 7, 59, 59).getTime()
  let now = start
  class FakeDate extends Date { static now() { return now } }
  const lessons = [
    { number: 1, subject: 'First', start: 480, end: 482 },
    { number: 2, subject: 'Same start', start: 480, end: 481 },
    { number: 3, subject: 'Overlap', start: 481, end: 484, extra: true, room: '12' },
    { number: 4, subject: 'Short overlap', start: 481, end: 482 },
    { number: 5, subject: 'Last', start: 486, end: 487, room: '4' }
  ]
  const page = loadPage('clock', { Date: FakeDate })
  page.onShow()
  page.applySchedule({ revision: 1, value: {
    appearance: { theme: 'dark', language: 'en', reducedMotion: true },
    days: [{ date: '2026-12-04', lessons }]
  } })
  for (let second = 0; second <= 422; second++) {
    now = start + second * 1000
    page.tick()
    const expected = schedule.getLessonState(lessons, new Date(now))
    assert.equal(page.subjectLabel, expected.lesson?.subject || '')
    assert.equal(page.nextLabel, expected.next?.subject || '')
    assert.equal(Math.floor(page.progressPercent), expected.progress)
    const remaining = expected.remainingSeconds
    assert.equal(page.remainingLabel, remaining === 0 ? '' :
      String(Math.floor(remaining / 60)).padStart(2, '0') + ':' + String(remaining % 60).padStart(2, '0'))
    if (second === 121) assert.equal(page.lessonsLabel, 'Extra class · Room 12')
    if (second === 241) {
      assert.equal(page.phaseLabel, 'Break')
      assert.equal(page.progressPercent, 50)
    }
  }
  assert.equal(page.phaseLabel, 'Classes finished')
})

test('the clock refreshes a changed revision, a skipped interval, a reopened page and a local date change', () => {
  const start = new Date(2026, 11, 4, 8, 29, 50).getTime()
  let now = start
  class FakeDate extends Date { static now() { return now } }
  const days = [
    { date: '2026-12-04', lessons: [{ number: 1, start: 510, end: 555, subject: 'First' }] },
    { date: '2026-12-05', lessons: [], closed: true }
  ]
  const page = loadPage('clock', { Date: FakeDate })
  page.onShow()
  page.applySchedule({ revision: 1, value: { days } })
  assert.equal(page.remainingLabel, '00:10')
  now = start + 25_000
  page.tick()
  assert.equal(page.subjectLabel, 'First')
  assert.equal(page.remainingLabel, '44:45')
  const revised = [{ ...days[0], lessons: [{ ...days[0].lessons[0], subject: 'Updated', room: '12' }] }, days[1]]
  page.applySchedule({ revision: 2, value: { days: revised } })
  assert.equal(page.subjectLabel, 'Updated')
  assert.match(page.lessonsLabel, /12$/)
  now = start + 9_000
  page.tick()
  assert.equal(page.subjectLabel, '')
  assert.equal(page.remainingLabel, '00:01')
  now += 2000
  page.onHide()
  page.onShow()
  assert.equal(page.subjectLabel, 'Updated')
  // Represent crossing the date line while elapsed time and wall-clock hour stay continuous.
  const shifted = new Date(2026, 11, 5, 8, 30, 2)
  shifted.getTime = () => now + 1000
  page.renderClock(shifted)
  assert.match(page.dateLabel, /^Суббота/)
  assert.equal(page.phaseLabel, 'Сегодня занятий нет')
  assert.equal(page.remainingLabel, '')
  assert.equal(page.showProgress, false)
})

test('watch palettes retain legible text and accent across phone appearance choices', () => {
  for (const mode of ['light', 'dark', 'amoled']) {
    for (const accent of ['#000000', '#FFFFFF', '#278A65', '#FFEA2B', '#EE00BB']) {
      const theme = wearTheme.resolveWearTheme({ accent, appearance: { theme: mode, language: 'en', reducedMotion: true } })
      assert.equal(theme.mode, mode)
      assert.equal(theme.language, 'en')
      assert.equal(theme.reducedMotion, true)
      assert.ok(wearTheme.contrast(theme.text, theme.surface) >= 4.5)
      assert.ok(wearTheme.contrast(theme.muted, theme.surface) >= 4.5)
      assert.ok(wearTheme.contrast(theme.accent, theme.tint) >= 4.5)
      assert.ok(wearTheme.contrast(theme.muted, theme.tint) >= 4.5)
      assert.ok(wearTheme.contrast(theme.accent, theme.surface) >= 4.5)
      assert.ok(wearTheme.contrast(theme.accent, theme.raised) >= 4.5)
      assert.ok(wearTheme.contrast(theme.accent, theme.progressTrack) >= 3)
      assert.ok(wearTheme.contrast(theme.accentText, theme.accent) >= 4.5)
    }
  }
  assert.equal(wearTheme.resolveWearTheme(null).background, '#000000')
})

test('timetable exposes dated changes and only routes editable days and rows', () => {
  const template = readFileSync(join(__dirname, '../src/pages/timetable/index.ux'), 'utf8').split('</template>')[0]
  assert.match(template, /<list-item type="lesson" [^>]*tid="rowKey"[^>]*onlongpress="editLesson\(\$item\.rowKey\)"/)
  assert.doesNotMatch(template, /onclick="editLesson/)
  const routes = []
  const page = loadPage('timetable', { Date: atNoon('2026-12-05'), router: { push(value) { routes.push(JSON.stringify(value)) } } })
  page.onInit()
  page.addLesson()
  page.editLesson('619')
  assert.equal(routes.length, 0)
  page.snapshot = { value: { days: [
    { date: '2026-12-05', closed: true, changes: [{ kind: 'cancelled', from: 1, to: 3 }], lessons: [] },
    { date: '2026-12-06', editable: true, lessons: [
      { number: 1, subject: 'Logic', start: 620, end: 665, editId: '619' },
      { number: 2, subject: 'Lab', start: 700, end: 750, extra: true }
    ] }
  ] } }
  page.setDay(1)
  assert.equal(page.closed, true)
  assert.match(page.editNote, /отменены/)
  assert.equal(page.changes[0].label, 'Отмена · 1–3')
  page.setDay(2)
  assert.equal(page.closed, false)
  assert.match(page.editNote, /Удерживайте урок/)
  assert.equal(page.rows[1].editId, '')
  page.editLesson(page.rows[1].rowKey)
  page.editLesson('2026-12-05:lesson:619')
  assert.equal(routes.length, 0)
  page.editLesson(page.rows[0].rowKey)
  page.addLesson()
  assert.deepEqual(routes.map(value => JSON.parse(value)), [
    { uri: 'pages/edit', params: { date: '2026-12-06', row: '619' } },
    { uri: 'pages/edit', params: { date: '2026-12-06', row: '' } }
  ])
})

test('the band editor selects real numbered slots and previews or cancels the move', () => {
  const lessons = [
    { editId: '1', repeat: 'WEEKLY', subject: 'History', start: 480, end: 520 },
    { extra: true, subject: 'Music', start: 525, end: 550 },
    { editId: '2', repeat: 'WEEKLY', subject: 'Science', start: 560, end: 600 },
    { editId: '3', repeat: 'WEEK_A', subject: 'Art', start: 610, end: 650 }
  ]
  const date = '2026-12-05'
  const snapshot = { checksum: '12345678', value: { days: [{ date, editable: true, lessons }] } }
  const page = loadPage('edit', { Date: atNoon(date),
    readSavedSchedule(_storage, callback) { callback(snapshot) }
  })
  page.date = date
  page.row = '1'
  page.onShow()
  assert.equal(page.view, 'menu')
  page.showPositions()
  assert.equal(page.choices.length, 2)
  assert.equal(page.choices[1].slot, '№3 · 10:10–10:50')
  page.move('3')
  assert.equal(page.view, 'confirm')
  assert.equal(page.confirmationLabel, '№1 → №3 · 10:10–10:50')
  assert.equal(page.confirmation.action, 'MOVE')
  assert.equal(page.confirmation.other, '3')
  page.back()
  assert.equal(page.view, 'positions')
  assert.equal(page.confirmation, null)
  page.back()
  page.startDetails()
  page.showTime('start')
  page.plus()
  page.applyTime()
  page.review()
  assert.equal(page.confirmation.start, 485)
  assert.equal(page.confirmation.subject, undefined)
  page.back()
  page.showName()
  page.erase()
  page.applyName()
  page.review()
  assert.equal(page.confirmation.subject, 'Histor')
})

test('a long hold opens only eligible extra classes on a school-protected day and explains unavailable rows', () => {
  const routes = []
  const date = '2026-12-05'
  const day = { date, editLock: 'changes', extraEditable: true, lessons: [
    { number: 1, subject: 'Algebra', start: 480, end: 525 },
    { number: 2, subject: 'Music', start: 580, end: 630, extra: true, extraEdit: { id: '19', repeat: 'ONCE' } },
    { number: 3, subject: 'Robotics', start: 640, end: 680, extra: true }
  ] }
  const snapshot = { checksum: '12345678', value: { scheduleEdit: true, days: [day] } }
  const timetable = loadPage('timetable', { Date: atNoon(date), router: { push(value) { routes.push(JSON.stringify(value)) } } })
  timetable.snapshot = snapshot
  timetable.setDay(1)
  assert.equal(timetable.editable, false)
  assert.match(timetable.editNote, /замены/)
  assert.match(timetable.editNote, /Удерживайте допзанятие/)
  timetable.addLesson()
  timetable.editLesson(timetable.rows[0].rowKey)
  timetable.editLesson(timetable.rows[2].rowKey)
  assert.equal(routes.length, 0)
  assert.match(timetable.holdFeedback, /Обновите расписание/)
  timetable.editLesson(timetable.rows[1].rowKey)
  const params = JSON.parse(routes[0]).params
  assert.deepEqual(params, { date, row: '19', kind: 'extra' })
  const editor = loadPage('edit', { Date: atNoon(date), readSavedSchedule(_storage, callback) { callback(snapshot) } })
  Object.assign(editor, params)
  editor.onShow()
  assert.equal(editor.view, 'menu')
  editor.remove()
  assert.match(editor.feedback, /Обновите Lesson/)
  editor.startDetails()
  editor.review()
  assert.equal(editor.confirmation, null)
  assert.equal(editor.feedback, editor.labels.unchanged)
  editor.showTime('end')
  editor.plus()
  editor.applyTime()
  editor.review()
  assert.equal(editor.confirmation.action, 'UPDATE_EXTRA')
  assert.equal(editor.confirmation.end, 635)
  assert.equal(editor.repeatLabel, 'Разовое допзанятие.')

  timetable.snapshot = { value: { scheduleEdit: true, days: [{ ...day, closed: true, editLock: 'closed',
    extraEditable: undefined, lessons: [day.lessons[2]] }] } }
  timetable.setDay(1)
  timetable.editLesson(timetable.rows[0].rowKey)
  assert.equal(routes.length, 1)
  assert.match(timetable.holdFeedback, /закрытую дату/)
})

test('the band previews the shared subject scope for color changes and reset', () => {
  const date = '2026-12-05'
  const lesson = { editId: '1', repeat: 'WEEKLY', subject: 'History', start: 480, end: 520, color: '#bced8f' }
  const snapshot = { checksum: '12345678', value: { days: [{ date, editable: true, lessons: [lesson] }] } }
  const page = loadPage('edit', { Date: atNoon(date), readSavedSchedule(_storage, callback) { callback(snapshot) } })
  page.date = date
  page.row = '1'
  page.onShow()
  page.showColors()
  assert.equal(page.palette.find(item => item.current).color, '#BCED8F')
  assert.match(page.labels.colorScope, /во всех уроках/)
  page.chooseColor('#BCED8F')
  assert.equal(page.confirmation, null)
  assert.equal(page.feedback, page.labels.unchanged)
  page.chooseColor(page.palette[0].color)
  assert.equal(page.view, 'confirm')
  assert.equal(page.confirmation.action, 'COLOR')
  assert.equal(page.confirmation.color, '#E7E7E9')
  assert.match(page.repeatLabel, /во всех уроках/)
  page.back()
  assert.equal(page.view, 'colors')
})


test('chat, utility and editor scroll inside the viewport above the themed footer', () => {
  const source = readFileSync(join(__dirname, '../src/pages/chat/index.ux'), 'utf8')
  const template = source.split('</template>')[0]
  const viewportStart = template.indexOf('<div class="viewport">')
  const footerStart = template.indexOf('<div class="footer-divider"')
  assert.ok(viewportStart >= 0 && footerStart > viewportStart)
  const viewport = template.slice(viewportStart, footerStart)
  assert.deepEqual(
    Array.from(viewport.matchAll(/<scroll class="content" scroll-y="true" if="\{\{ (.*?) \}\}">/g), match => match[1]),
    ["!editor && !utility", "!editor && utility && utility !== 'queue' && utility !== 'bookView'", "!editor && utility === 'queue'", "editor"]
  )
  assert.equal(Array.from(viewport.matchAll(/<div class="scroll-end"><\/div>\s*<\/scroll>/g)).length, 4)
  const footer = template.slice(footerStart)
  assert.match(footer, /class="footer" style="background-color: \{\{ theme\.background \}\}"/)
  assert.match(footer, /onclick="back"[\s\S]+onclick="review"[\s\S]+onclick="sendQuestion"/)
  assert.match(source, /\.viewport \{[^}]*height: 0px;[^}]*flex-grow: 1;/)
  assert.match(source, /\.content \{[^}]*height: 100%;/)
  assert.match(source, /\.footer \{[^}]*height: \d+px;[^}]*flex-shrink: 0;/)
  assert.match(viewport, /scroll-y="true" scroll-x="true" if="\{\{ utility === 'bookView' \}\}"/)
})

test('a cited textbook page is assembled in order and the viewer can be closed', () => {
  const chunks = []
  let added
  let cleared = 0
  const page = loadPage('chat', {
    ACTIONS, createChatState, validQuestionDraft, file: {},
    sharedChatStore() { return {} },
    newRequestId() { return 'request' },
    openDeviceLink() {
      return { request(type, id, fields, done) { chunks.push({ type, id, fields, done }); return true }, stop() {} }
    },
    createStudyPhotoCache() {
      return { show(data, done) { added = data; done('internal://cache/book.jpg') }, clear() { cleared++ } }
    }
  })
  page.studyLink = {}
  page.bookToken = 'a2d5fb91-46d7-414c-9658-238909137fe4'
  page.showBookPage()
  assert.equal(chunks[0].type, 'LESSON_PAGE')
  assert.equal(chunks[0].fields.offset, 0)
  chunks[0].done({ status: 'OK', offset: 0, total: 604, data: 'A'.repeat(600) })
  assert.equal(chunks[1].fields.offset, 600)
  chunks[1].done({ status: 'OK', offset: 600, total: 604, data: 'YQ==' })
  assert.equal(added.length, 604)
  assert.equal(page.photoUri, 'internal://cache/book.jpg')
  page.back()
  assert.equal(page.photoUri, '')
  assert.equal(cleared, 1)
})

test('the watch creation form keeps the original request ID during a retry', () => {
  const requests = []
  let id = 0
  let returned = 0
  const page = loadPage('create', {
    frameBytes: value => Buffer.byteLength(value),
    newRequestId() { return String(++id) },
    openDeviceLink() {
      return { request(type, id, fields, done) { requests.push({ type, id, fields, done }); return true }, stop() {} }
    },
    router: { back() { returned++ } }
  })
  page.kind = 'CARD_CREATE'
  page.deck = 'Биология'
  page.front = 'Что такое хитин?'
  page.backText = 'Полисахарид'
  page.onShow()
  page.confirm()
  requests[0].done(null)
  page.confirm()
  assert.equal(requests[0].id, requests[1].id)
  assert.equal(requests[1].fields.deck, 'Биология')
  assert.equal(returned, 0)
  requests[1].done({ status: 'OK' })
  assert.equal(returned, 1)
})

test('scrollable QWERTY preserves standard rows, large key targets and the draft across all three alphabets', () => {
  const expected = {
    en: ['qwertyuiop', 'asdfghjkl', 'zxcvbnm'],
    ru: ['йцукенгшщзхъё', 'фывапролджэ', 'ячсмитьбю'],
    ro: ['qwertyuiopăî', 'asdfghjklșț', 'zxcvbnmâ']
  }
  const rowText = row => row.keys.map(key => key.value).join('')
  for (const [language, rows] of Object.entries(expected)) {
    assert.deepEqual(qwertyRows(language, false).map(rowText), rows)
    assert.deepEqual(qwertyRows(language, true).map(rowText), rows.map(row => row.toUpperCase()))
  }
  const source = readFileSync(join(__dirname, '../src/pages/chat/index.ux'), 'utf8')
  const [, width, height, gap] = source.match(/\.qwerty-key \{ width: (\d+)px; height: (\d+)px; margin-right: (\d+)px;/)
  assert.ok(Number(height) >= 26)
  assert.ok(Number(width) >= 30)
  assert.equal(Math.floor((168 - 20 + Number(gap)) / (Number(width) + Number(gap))), 4)
  assert.ok(Math.floor((144 - 20 + Number(gap)) / (Number(width) + Number(gap))) >= 3)
  assert.match(source, /id="qwertyKeyboard" class="qwerty-scroll" scroll-x="true"/)
  assert.match(source, /method in \[[^\]]*id: 'qwerty'[\s\S]*case 'qwerty': return openQwerty\(evt\)/)
  const moves = []
  const page = loadPage('chat', {
    ACTIONS, createChatState, validQuestionDraft, keyboardTiles, nextLanguage, nineKeyRows,
    sharedChatStore() { return {} },
    configuration: { getLocale: () => ({ language: 'en' }) }
  })
  page.$element = name => {
    assert.equal(name, 'qwertyKeyboard')
    return { scrollBy({ left, behavior }) { moves.push([left, behavior]) } }
  }
  page.onInit()
  page.render({ ...createChatState(), phoneLanguage: 'en' })
  page.openComposer()
  page.openQwerty()
  assert.equal(page.layoutRows.map(rowText).join('|'), expected.en.join('|'))
  assert.equal(page.qwertyWidth, 350)
  page.insert('q')
  page.switchLanguage()
  assert.equal(page.languageLabel, 'RU')
  assert.equal(page.layoutRows[0].keys[0].value, 'й')
  page.insert('й')
  page.switchLanguage()
  assert.equal(page.languageLabel, 'RO')
  page.insert('ț')
  page.scrollQwerty(1)
  page.theme = { ...page.theme, reducedMotion: true }
  page.scrollQwerty(-1)
  assert.deepEqual(moves, [[105, 'smooth'], [-105, 'instant']])
  page.insert('+')
  page.switchSymbols()
  page.key('2')
  page.back()
  assert.equal(page.editor, 'keys')
  assert.equal(page.keyboardMode, 'qwerty')
  assert.equal(page.symbols, false)
  page.erase()
  assert.equal(page.draft, 'qйț+')
  page.showInputMethods()
  page.openNineKey()
  assert.equal(page.draft, 'qйț+')
})

test('chat routes model choices separately from quiz choices and requests internet settings explicitly', () => {
  const source = readFileSync(join(__dirname, '../src/pages/chat/index.ux'), 'utf8')
  assert.match(source, /class="button command utility-button"[^>]+onclick="openModels"/)
  assert.match(source, /class="button command utility-button"[^>]+onclick="openNetworkHelp"/)
  assert.match(source, /\.utility-button \{ height: 32px; \}/)
  const page = loadPage('chat', {
    ACTIONS, createChatState, validQuestionDraft, keyboardTiles, nextLanguage, nineKeyRows,
    sharedChatStore() { return {} },
    configuration: { getLocale: () => ({ language: 'ru' }) }
  })
  const actions = []
  page.onInit()
  page.link = { request(action) { actions.push(action) }, selectModel(choice) { actions.push(choice) } }
  page.render({ ...createChatState(), ready: true, status: 'DISABLED' })
  page.openModels()
  assert.equal(actions.length, 0)
  page.render({ ...createChatState(), ready: true })
  page.openModels()
  assert.equal(page.utility, 'model')
  assert.equal(page.labels.model, 'Модель')
  page.render({ ...createChatState(), ready: true, reply: {
    requestId: 'model-list', kind: 'MODELS', text: 'Выберите модель', choices: ['Local', 'Cloud']
  } })
  assert.equal(page.choices.length, 0)
  assert.equal(page.modelChoices[1].label, 'Cloud')
  page.chooseModel(1)
  page.back()
  assert.equal(page.utility, '')
  page.openNetworkHelp()
  assert.equal(page.utility, 'network')
  assert.deepEqual(actions, ['MODEL_LIST', 1, 'NETWORK_HELP'])
  for (const [language, settings, button, continuation] of [
    ['ru', 'Настройки интернета', 'Интернет', 'Дальше'],
    ['ro', 'Setări internet', 'Internet', 'Continuă'],
    ['en', 'Internet settings', 'Internet', 'Continue']
  ]) {
    page.applyInterfaceLanguage(language)
    assert.equal(page.labels.network, settings)
    assert.equal(page.labels.networkAction, button)
    assert.equal(page.commands.find(command => command.action === 'CONTINUE').label, continuation)
  }
})

test('cached and repeated sync updates keep the chosen timetable day and rows in place', () => {
  const now = new Date(2026, 11, 7, 10)
  const days = [
    { date: '2026-12-06', lessons: [] },
    { date: '2026-12-07', lessons: [{ number: 1, subject: 'Algebra', start: 480, end: 525 }] },
    { date: '2026-12-08', lessons: [{ number: 1, subject: 'Art', start: 540, end: 585 }] }
  ]
  const snapshot = { revision: 1, checksum: '12345678', value: { days } }
  let explicitScrolls = 0
  const page = loadPage('timetable', {
    Date: class extends Date { constructor(value = now.getTime()) { super(value) } },
    peekSavedSchedule() { return snapshot }
  })
  page.$element = () => ({ scrollTo({ index }) { assert.equal(index, 0); explicitScrolls++ } })
  page.onInit()
  assert.equal(page.selectedDate, '2026-12-07')
  page.nextDay()
  const rows = page.rows
  page.applySnapshot({ revision: 2, checksum: '12345679', value: { days: JSON.parse(JSON.stringify(days.slice(1))) } })
  assert.equal(page.selectedDate, '2026-12-08')
  assert.equal(page.rows[0].subject, 'Art')
  assert.equal(explicitScrolls, 1)
  const updated = page.rows
  assert.equal(updated[0].rowKey, rows[0].rowKey)
  page.applySnapshot({ revision: 3, checksum: '12345680', value: { days: days.slice(1) } })
  assert.equal(page.rows, updated)
  assert.equal(explicitScrolls, 1)
})

test('extra-class removal confirms the recurring scope and sends only its extra reference', () => {
  const date = '2026-12-07'
  const snapshot = { checksum: '12345678', value: { extraDelete: true, days: [{
    date, editable: true, lessons: [
      { editId: '4', subject: 'Art', start: 480, end: 525 },
      { extra: true, extraEdit: { id: '4', repeat: 'WEEKLY' }, subject: 'Piano', start: 900, end: 945 }
    ]
  }] } }
  const editor = loadPage('edit', { Date: atNoon(date), readSavedSchedule(_storage, callback) { callback(snapshot) } })
  Object.assign(editor, { date, row: '4', kind: 'extra' })
  editor.onShow()
  editor.remove()
  assert.equal(editor.confirmation.action, 'DELETE_EXTRA')
  assert.equal(editor.confirmation.row, '4')
  assert.match(editor.confirmationLabel, /всю серию/)
  assert.equal(editor.confirmation.start, undefined)
})

test('opening a route is debounced without stopping the live clock before native hide', () => {
  let pushed = 0
  let now = Date.now()
  const page = loadPage('clock', {
    Date: class extends Date { static now() { return now } },
    router: { push() { pushed++ } }
  })
  page.onShow()
  assert.equal(page.appearanceReady, false)
  page.openTimetable()
  page.openTimetable()
  assert.equal(pushed, 1)
  assert.equal(page.active, true)
  assert.notEqual(page.timer, null)
  now += 300
  page.openTimetable()
  assert.equal(pushed, 2)
  page.onHide()
  assert.equal(page.timer, null)
})
