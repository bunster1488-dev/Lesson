const test = require('node:test')
const assert = require('node:assert/strict')
const { checksum, decodeSaved, scheduleColor } = require('../src/common/schedule-link')
const { contrast, resolveWearTheme } = require('../src/common/wear-theme')

test('phone orange survives timetable decoding and stays distinct from the lesson marker', () => {
  const days = Array.from({ length: 7 }, (_, day) => ({ date: '2026-12-0' + (day + 1), lessons: [] }))
  days[0].lessons.push({ number: 1, subject: 'Art', room: '', start: 480, end: 525, color: '#ffc78e' })
  // The phone sends its contrast-adjusted primary, not the raw light swatch or a subject color.
  for (const [mode, accent] of [['light', '#a34017'], ['dark', '#ffae7a'], ['amoled', '#ffae7a']]) {
    for (const language of ['ru', 'ro', 'en']) {
      const appearance = { theme: mode, language, reducedMotion: true }
      const body = JSON.stringify({ date: days[0].date, timezone: 'UTC', days, accent, appearance })
      const { value } = decodeSaved(JSON.stringify({ revision: 1, checksum: checksum(body), body }))
      const theme = resolveWearTheme(value)
      assert.equal(theme.accent, accent)
      assert.equal(theme.language, language)
      assert.equal(theme.mode, mode)
      assert.equal(theme.reducedMotion, true)
      assert.equal(scheduleColor(value.days[0].lessons[0].color, theme.accent), '#ffc78e')
      for (const key of ['surface', 'raised', 'tint', 'background', 'accentText']) {
        assert.ok(contrast(theme.accent, theme[key]) >= 4.5, mode + ' ' + key)
      }
      assert.ok(contrast(theme.accent, theme.progressTrack) >= 3)
    }
  }
})
