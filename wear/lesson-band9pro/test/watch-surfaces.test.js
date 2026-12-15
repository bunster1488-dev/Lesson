const test = require('node:test')
const assert = require('node:assert/strict')
const { readFileSync } = require('node:fs')
const { join } = require('node:path')
const { resolveWearTheme, contrast } = require('../src/common/wear-theme')

const width = require('../src/manifest.json').config.designWidth
const height = width * 480 / 336

// Check declared logical dimensions, not rendered pixels. Firmware typography
// and the rounded screen still require a run on the actual Band 9 Pro.
function layout(page) {
  const source = readFileSync(join(__dirname, '../src/pages', page, 'index.ux'), 'utf8')
  const rules = {}
  for (const [, names, body] of source.split('<style>')[1].matchAll(/([.][\w-]+(?:,\s*[.][\w-]+)*)\s*\{([^}]+)\}/g)) {
    const fields = Object.fromEntries(body.trim().split(';').filter(Boolean).map(item => item.trim().split(/:\s*/)))
    for (const name of names.split(/,\s*/)) rules[name.slice(1)] = fields
  }
  const size = (name, property = 'height') => parseInt(rules[name][property], 10)
  const lines = name => size(name, 'lines') * size(name, 'line-height')
  const padding = name => {
    const parts = rules[name].padding.split(/\s+/).map(value => parseInt(value, 10))
    return parts[0] + (parts.length > 2 ? parts[2] : parts[0])
  }
  return { size, lines, padding }
}

test('clock keeps a two-line subject, room, progress, next class and count within the band viewport', () => {
  const { size, lines, padding } = layout('clock')
  const current = height - size('clock-heading') - padding('body') - size('actions') -
    size('next') - size('next', 'margin-top')
  const required = padding('current') + lines('phase') + lines('remaining') +
    size('lesson-progress') + size('lesson-progress', 'margin-top') +
    size('subject', 'margin-top') + lines('subject') + size('detail', 'margin-top') + lines('detail')
  assert.ok(current >= required)
  assert.ok(lines('next-label') + lines('next-title') + padding('next') <= size('next'))
  assert.ok(lines('label') + lines('alarm-count') <= size('button'))
  assert.ok(size('button') + padding('actions') <= size('actions'))
  assert.equal(width, 168)
  assert.equal(height, 240)
})

test('the timetable fits three complete rows; room and substitution are not squeezed beside time', () => {
  const { size, lines, padding } = layout('timetable')
  assert.equal(size('header') + size('lessons') + size('footer'), height)
  assert.equal(size('lessons'), 3 * size('lesson-item'))
  assert.ok(size('row') + padding('lesson-item') <= size('lesson-item'))
  const available = size('row') - padding('row') - size('row-meta')
  assert.ok(lines('subject') <= available)
  assert.ok(lines('with-caption') + lines('caption') <= available)
  assert.ok(size('step') >= 30 && size('button') >= 30)
  assert.ok(size('button') + padding('footer') <= size('footer'))
})

test('diagnostic code cells fit side by side; the scroll area stays separate from the actions', () => {
  const { size, padding } = layout('link')
  assert.equal(size('header') + size('footer') + 166, height)
  assert.equal(2 * size('code', 'width') + size('second', 'margin-left'), width - 20)
  assert.ok(size('button') + padding('footer') <= size('footer'))
  assert.equal(size('content', 'flex-grow'), 1)
})

test('watch locale fallback is always a supported label key, with the synced language taking priority', () => {
  for (const [locale, expected] of [['ro-MD', 'ro'], ['RO', 'ro'], ['en_US', 'en'], ['zh-CN', 'ru'],
    ['enough', 'ru'], [null, 'ru'], [{}, 'ru'], ['', 'ru']]) {
    assert.equal(resolveWearTheme(null, locale).language, expected)
    assert.equal(resolveWearTheme({ appearance: { language: 'en' } }, locale).language, 'en')
  }
})

test('all text and timer roles retain contrast on graphite, paper and AMOLED across sampled phone accents', () => {
  const levels = ['00', '33', '66', '99', 'cc', 'ff']
  for (const theme of ['amoled', 'dark', 'light']) {
    for (const r of levels) for (const g of levels) for (const b of levels) {
      const palette = resolveWearTheme({ appearance: { theme }, accent: '#' + r + g + b })
      for (const foreground of ['text', 'muted', 'accent']) {
        for (const background of ['background', 'surface', 'raised', 'tint']) {
          assert.ok(contrast(palette[foreground], palette[background]) >= 4.5,
            [theme, palette.accent, foreground, background].join(' '))
        }
      }
      assert.ok(contrast(palette.accent, palette.accentText) >= 4.5)
      assert.ok(contrast(palette.accent, palette.progressTrack) >= 3)
    }
  }
})
