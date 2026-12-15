const test = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { join } = require('node:path')
const vm = require('node:vm')
const { resolveWearTheme } = require('../src/common/wear-theme')

const source = readFileSync(join(__dirname, '../src/pages/chat/index.ux'), 'utf8')
const template = source.split('</template>')[0]
const locales = vm.runInNewContext(source.slice(source.indexOf('const LOCALES ='), source.indexOf('export default')) + '\nLOCALES')
const event = Object.freeze({ type: 'click' })
const calls = []
const context = vm.createContext({ event }, { codeGeneration: { strings: false, wasm: false } })
for (const method of ['retry', 'cancel', 'openModels', 'openKeyboard', 'openNineKey', 'openQwerty',
  'showStarters', 'insert', 'switchSymbols', 'switchLanguage', 'scrollQwerty', 'space', 'erase',
  'switchCase', 'showInputMethods']) {
  context[method] = (...args) => {
    assert.equal(args.pop(), event, method + ': forward the original event')
    calls.push([method, ...args])
  }
}

// Exercise only local template expressions. No transport, device data or installed SDK required.
function group(name) {
  const prefix = 'for="{{ ' + name + ' in '
  const at = template.indexOf(prefix)
  assert.ok(at >= 0 && at === template.lastIndexOf(prefix), name)
  const button = template.slice(template.lastIndexOf('<div ', at), template.indexOf('</div>', at))
  const [div, text] = button.split('<text ')
  const attr = (node, key) => node.match(new RegExp('\\b' + key + '="([^"]+)"'))[1]
  const expr = value => value.includes('{{') ? '(' + value.match(/\{\{([\s\S]*?)\}\}/)[1] + ')' : JSON.stringify(value)
  assert.equal(attr(div, 'tid'), 'id')
  const list = attr(div, 'for').slice(('{{ ' + name + ' in ').length, -2)
  const expressions = [expr(attr(div, 'class')), expr(attr(div, 'style')), expr(attr(text, 'class')),
    expr(attr(text, 'style')), expr(text.match(/>([\s\S]*?)<\/text>/)[1])]
  const program = new vm.Script('(' + list + ').map(' + name + ' => { (' + attr(div, 'onclick') +
    ')(event); return [' + name + '.id, ' + expressions.join(', ') + '] })')
  return (state, expected) => {
    Object.assign(context, state)
    calls.length = 0
    const rows = JSON.parse(JSON.stringify(program.runInContext(context)))
    assert.equal(new Set(rows.map(row => row[0])).size, rows.length, name + ': duplicate item key')
    assert.equal(rows.length, calls.length, name + ': one dispatch per button')
    assert.deepEqual(rows.map((row, i) => [...row, ...calls[i]]), expected, name)
  }
}

const methods = group('method')
const actions = group('action')
const operators = group('op')
const navigation = group('nav')
const controls = group('keycap')
for (const language of ['ru', 'ro', 'en']) {
  const labels = locales[language]
  const languageLabel = ({ ru: 'RO', ro: 'EN', en: 'RU' })[language]
  const themes = ['amoled', 'dark', 'light'].map(theme =>
    resolveWearTheme({ appearance: { language, theme }, accent: '#F38524' }))

  test(language + ': input choices and model/network actions preserve labels, order and gates', () => {
    for (const t of themes) {
      const state = { labels, theme: t }
      methods(state, [
        ['type', 'button', t.accent, 'label', t.accentText, labels.type, 'openKeyboard'],
        ['nineKey', 'button', t.tint, 'label', t.accent, labels.nineKey, 'openNineKey'],
        ['qwerty', 'button', t.tint, 'label', t.accent, labels.qwerty, 'openQwerty'],
        ['starters', 'button', t.tint, 'label', t.accent, labels.starters, 'showStarters']
      ])
      for (const utility of ['network', 'model']) {
        for (const retryable of [false, true]) for (const busy of [false, true]) for (const toolsAvailable of [false, true]) {
          const visible = []
          if (retryable) visible.push(['retry', 'button', t.raised, 'label', t.text, labels.retry, 'retry'])
          if (busy) visible.push(['cancel', 'button', t.raised, 'label', t.text, labels.cancel, 'cancel'])
          if (utility === 'model' && toolsAvailable && !busy) {
            visible.push(['modelsRefresh', 'button', t.raised, 'label', t.text, labels.modelsRefresh, 'openModels'])
          }
          actions({ ...state, utility, retryable, busy, toolsAvailable }, visible)
        }
      }
    }
  })

  test(language + ': each keyboard retains key count, order, colors, gestures and typed characters', () => {
    for (const t of themes) for (const keyboardMode of ['groups', 'dial', 'qwerty']) {
      for (const upper of [false, true]) for (const symbols of [false, true]) {
        const state = { labels, theme: t, languageLabel, keyboardMode, upper, symbols, eraseLabel: '<=' }
        const qwerty = keyboardMode === 'qwerty'
        const key = qwerty ? 'key qwerty-operator' : 'key'
        const toggle = symbols ? (qwerty ? labels.letters : languageLabel) : '123+'
        const row = [
          ['+', key, t.tint, 'keyLabel', t.accent, '+', 'insert', '+'],
          ['-', key, t.tint, 'keyLabel', t.accent, '-', 'insert', '-'],
          ['symbols', key, t.tint, 'label', t.accent, toggle, 'switchSymbols']
        ]
        if (qwerty) row.push(['language', key, t.tint, 'label', t.accent, languageLabel, 'switchLanguage'])
        operators(state, row)
        const bottom = []
        if (qwerty && !symbols) {
          navigation(state, [
            ['left', 'qwerty-nav', t.tint, 'keyLabel', t.accent, '‹', 'scrollQwerty', -1],
            ['space', 'qwerty-space', t.raised, 'label space-label', t.text, labels.space, 'space'],
            ['erase', 'qwerty-nav qwerty-delete', t.raised, 'keyLabel', t.text, '<=', 'erase'],
            ['right', 'qwerty-nav', t.tint, 'keyLabel', t.accent, '›', 'scrollQwerty', 1]
          ])
        } else {
          bottom.push(['space', 'key', t.raised, 'label space-label', t.text, labels.space, 'space'],
            ['erase', 'key', t.raised, 'keyLabel', t.text, '<=', 'erase'])
        }
        bottom.push(['?', 'key', t.raised, 'keyLabel', t.text, '?', 'insert', '?'])
        if (!qwerty) bottom.push(['language', 'key', t.tint, 'label', t.accent, languageLabel, 'switchLanguage'])
        bottom.push(['case', 'key', upper ? t.accent : t.tint, 'label', upper ? t.accentText : t.accent,
          upper ? 'ABC' : 'abc', 'switchCase'], ['input', 'key', t.tint, 'label', t.accent, labels.input, 'showInputMethods'])
        controls(state, bottom)
      }
    }
  })
}
