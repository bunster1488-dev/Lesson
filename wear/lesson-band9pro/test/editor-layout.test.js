const test = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { join } = require('node:path')
const vm = require('node:vm')
const { config } = require('../src/manifest.json')
const { resolveWearTheme } = require('../src/common/wear-theme')
const { validQuestionDraft, createChatState } = require('../src/common/chat-link')
const { validText } = require('../src/common/wear-notes')
const keyboard = require('../src/common/chat-keyboard')

function read(name) {
  const ux = readFileSync(join(__dirname, '../src/pages', name, 'index.ux'), 'utf8')
  const template = ux.split('</template>')[0]
  const style = ux.split('<style>')[1].split('</style>')[0]
  const script = ux.split('<script>')[1].split('</script>')[0]
    .replace(/^import .*$/gm, '').replace('export default', 'globalThis.page =')
  const context = {
    ...keyboard, resolveWearTheme, validQuestionDraft, validText, createChatState,
    storage: {}, sharedChatStore() { return {} }
  }
  vm.runInNewContext(script, context, { filename: name + '/index.ux' })
  const labels = vm.runInNewContext(({ chat: 'LOCALES', notes: 'LABELS' })[name] || 'words', context)
  function rule(selector) {
    const match = style.match(new RegExp('\\.' + selector + '\\s*\\{([^}]+)\\}'))
    assert.ok(match, name + ': .' + selector)
    return Object.fromEntries(match[1].split(';').filter(value => value.trim()).map(value => value.trim().split(/:\s*/)))
  }
  const page = Object.assign(context.page, context.page.public, context.page.private, { $app: { $def: { wearUi: () => context } } })
  return { name, page, labels, template, style, rule }
}

const screens = ['chat', 'notes', 'create', 'edit'].map(read)
const [chat, notes, create, edit] = screens
const height = 240
const px = value => Number(value.replace(/px$/, ''))
const viewportHeight = screen => height - px(screen.rule('header')['min-height']) -
  px(screen.rule('footer').height) - (screen === chat ? px(screen.rule('footer-divider').height) : 0)

test('the four editor pages reserve a finite scroll between the heading and reachable footer', () => {
  assert.equal(config.designWidth, 168)
  for (const screen of screens) {
    const { name, template, style, rule } = screen
    assert.equal(rule('screen').padding, '0 10px', name)
    assert.equal(rule('header')['flex-shrink'], '0', name)
    assert.equal(rule('heading')['text-align'], 'center', name)
    assert.equal(rule('viewport')['flex-grow'], '1', name)
    assert.equal(rule('viewport').height, '0px', name)
    assert.equal(rule('content').height, '100%', name)
    assert.equal(rule('footer')['flex-shrink'], '0', name)
    assert.equal(viewportHeight(screen), 166, name)
    assert.match(template, /class="viewport">[\s\S]+<scroll class="content" scroll-y="true"[\s\S]+<\/scroll>\s*<\/div>[\s\S]*class="footer"[\s\S]*onclick="back"/)
    assert.doesNotMatch(style, /box-shadow|animation:|transition:|filter:|#[\da-f]{6}/i, name)
  }
})

test('every visible action and static label resolves in Russian, Romanian and English', () => {
  for (const { name, template, page, labels } of screens) {
    for (const [, method] of template.matchAll(/onclick="(\w+)/g)) {
      assert.equal(typeof page[method], 'function', name + ': ' + method)
    }
    for (const [, key] of template.matchAll(/\blabels\.(\w+)/g)) {
      for (const language of ['ru', 'ro', 'en']) {
        assert.ok(labels[language][key], name + ': ' + language + '.' + key)
      }
    }
  }
})

test('grouped letters, symbols and all time digits fit their key rows', () => {
  for (const { name, rule } of screens) {
    const keys = rule('key')
    const symbols = rule(name === 'chat' ? 'symbolKey' : 'symbol')
    assert.equal(Math.floor(100 / parseFloat(keys.width)), 3, name)
    assert.equal(Math.floor(100 / parseFloat(symbols.width)), 4, name)
    assert.ok(px(keys.height) >= 28, name)
  }
  const key = create.rule('key')
  const time = create.rule('time')
  const clockHeight = px(time['line-height']) + 2 * px(time.padding) + px(time['margin-bottom'])
  assert.ok(clockHeight + 4 * (px(key.height) + px(key['margin-bottom'])) <= viewportHeight(create))
  assert.ok(parseFloat(key.width) + parseFloat(create.rule('number-erase').width) <= 100)
  assert.ok(parseFloat(notes.rule('modifier').width) * 5 <= 100)
})

test('chat fits an unzoomed page and preserves the entire question behind its live tail preview', () => {
  const { page, template } = chat
  const size = template.match(/photoZoom \? '(\d+)px' : '(\d+)px'.*photoZoom \? '(\d+)px' : '(\d+)px'/)
  assert.equal(Number(size[2]), config.designWidth - 20)
  assert.equal(Number(size[4]), viewportHeight(chat))
  assert.equal(Number(size[1]), 2 * Number(size[2]))
  assert.equal(Number(size[3]), 2 * Number(size[4]))
  const question = 'Ce înseamnă această formulă? Объясни её по шагам.'
  page.setDraft(question)
  assert.ok(page.preview.startsWith('…') && page.preview.endsWith('шагам.'))
  page.review()
  assert.equal(page.editor, 'review')
  assert.equal(page.trimmedDraft, question)
  assert.doesNotMatch(chat.rule('answer')['text-overflow'] || '', /ellipsis/)
})

test('create uses a readable erase key for text and time without wrapping the modifier row', () => {
  const { page, template, labels, rule } = read('create')
  const eraseKeys = [...template.matchAll(/<div class="key ([\w-]+)"[^>]*onclick="erase"[^>]*>\s*<text[^>]*>([^<]*)<\/text>/g)]
  assert.equal(eraseKeys.length, 2)
  assert.deepEqual(eraseKeys.map(key => key[2]), ['{{ labels.eraseKey }}', '{{ labels.eraseKey }}'])
  assert.deepEqual([labels.ru.eraseKey, labels.ro.eraseKey, labels.en.eraseKey], ['Стереть', 'Șterge', 'Erase'])
  const keyWidth = name => (config.designWidth - 20) * parseFloat(rule(name).width) / 100
  const modifier = keyWidth('modifier')
  assert.equal((template.match(/class="key modifier"/g) || []).length, 3)
  assert.ok(modifier >= 28)
  assert.ok(eraseKeys.every(key => keyWidth(key[1]) >= 54))
  assert.ok(3 * modifier + keyWidth('text-erase') <= config.designWidth - 20)

  page.kind = 'ALARM_CREATE'
  page.title = 'Урок'
  page.edit('title')
  page.type(page.keys[0].value)
  assert.ok(page.group)
  page.erase()
  assert.equal(page.group, '')
  assert.equal(page.buffer, 'Урок')
  page.erase()
  assert.equal(page.buffer, 'Уро')
  assert.equal(page.title, 'Урок')
})

test('the clock input shows four slots without putting punctuation into saved digits', () => {
  const { page } = create
  page.time = '0930'
  page.edit('time')
  assert.equal(page.clockInput, '09:30')
  page.erase()
  assert.equal(page.clockInput, '09:3_')
  page.type('5')
  assert.equal(page.clockInput, '09:35')
  assert.equal(page.time, '0930')
  page.confirm()
  assert.equal(page.time, '0935')
  assert.equal(page.fields.find(item => item.key === 'time').value, '09:35')
})

test('notes can clear an empty search, edit long text and back out of deletion', () => {
  const { page } = notes
  const text = 'А'.repeat(100) + ' final'
  page.notes = [{ id: 'one', title: 'Lecție', text, status: 'saved' }]
  page.query = 'no match'
  page.filterNotes()
  assert.equal(page.visibleNotes.length, 0)
  page.clearSearch()
  assert.equal(page.visibleNotes.length, 1)
  page.open('one')
  page.edit()
  page.field('text')
  assert.equal(page.preview, text)
  page.back()
  page.confirmRemove()
  assert.equal(page.mode, 'remove')
  page.back()
  assert.equal(page.mode, 'detail')
  assert.equal(page.text, text)
})

test('the lesson palette gives names a full row and keeps the confirmation inside the scroll', () => {
  assert.equal(edit.rule('color-choice').width, '100%')
  assert.equal(edit.rule('color-name')['min-width'], '0px')
  assert.match(edit.template, /view === 'confirm'[\s\S]*confirmationTitle[\s\S]*confirmationLabel[\s\S]*repeatLabel[\s\S]*onclick="send"[\s\S]*<\/scroll>/)
})
