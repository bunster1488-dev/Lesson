const { scheduleColor } = require('./wear-appearance')

// Keep the three surface levels neutral; the phone owns the accent.
const PALETTES = {
  light: {
    background: '#F4F2ED', surface: '#FFFFFF', raised: '#E8E5DE', line: '#CCC9C0',
    text: '#19191B', muted: '#525256', defaultAccent: '#2B674E'
  },
  dark: {
    background: '#161719', surface: '#232427', raised: '#303236', line: '#4C4F54',
    text: '#F8F8F6', muted: '#C1C3C7', defaultAccent: '#A0DCC4'
  },
  amoled: {
    background: '#000000', surface: '#151618', raised: '#242629', line: '#404347',
    text: '#F8F8F6', muted: '#C1C3C7', defaultAccent: '#A0DCC4'
  }
}

function channels(color) {
  return [parseInt(color.slice(1, 3), 16), parseInt(color.slice(3, 5), 16), parseInt(color.slice(5, 7), 16)]
}

function mix(color, base, amount) {
  const target = channels(base)
  return '#' + channels(color).map((value, index) =>
    Math.round(value + (target[index] - value) * amount).toString(16).padStart(2, '0')).join('')
}

function luminance(color) {
  const [red, green, blue] = channels(color).map(channel => {
    const value = channel / 255
    return value <= 0.04045 ? value / 12.92 : Math.pow((value + 0.055) / 1.055, 2.4)
  })
  return 0.2126 * red + 0.7152 * green + 0.0722 * blue
}

function contrast(first, second) {
  const a = luminance(first)
  const b = luminance(second)
  return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05)
}

function resolveWearTheme(value, fallbackLanguage = 'ru') {
  const appearance = value && value.appearance
  const mode = appearance && ['light', 'dark', 'amoled'].includes(appearance.theme) ? appearance.theme : 'amoled'
  const palette = PALETTES[mode]
  // Firmware may report zh-CN or a region-qualified locale, not a label-table key.
  const locale = typeof fallbackLanguage === 'string' ? fallbackLanguage.split(/[-_]/)[0].toLowerCase() : ''
  const fallback = ['ru', 'ro', 'en'].includes(locale) ? locale : 'ru'
  const color = scheduleColor(value && value.accent, palette.defaultAccent)
  const contrastTarget = mode === 'light' ? '#000000' : '#FFFFFF'
  const tintMix = mode === 'light' ? 0.91 : 0.86
  let accent = color
  let tint = mix(accent, palette.surface, tintMix)
  for (let step = 1; step <= 10 && Math.min(contrast(accent, palette.raised), contrast(accent, tint)) < 4.5; step++) {
    accent = mix(color, contrastTarget, step / 10)
    tint = mix(accent, palette.surface, tintMix)
  }
  const accentText = contrast(accent, '#000000') >= contrast(accent, '#FFFFFF') ? '#000000' : '#FFFFFF'
  return {
    ...palette,
    mode,
    language: appearance && ['ru', 'ro', 'en'].includes(appearance.language) ? appearance.language : fallback,
    reducedMotion: !!(appearance && appearance.reducedMotion),
    accent, accentText, tint,
    progressTrack: contrast(accent, palette.line) >= 3 ? palette.line : tint
  }
}

const DAY_NAMES = {
  ru: ['Воскресенье', 'Понедельник', 'Вторник', 'Среда', 'Четверг', 'Пятница', 'Суббота'],
  ro: ['Duminică', 'Luni', 'Marți', 'Miercuri', 'Joi', 'Vineri', 'Sâmbătă'],
  en: ['Sunday', 'Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday']
}
const MONTH_NAMES = {
  ru: ['янв', 'фев', 'мар', 'апр', 'май', 'июн', 'июл', 'авг', 'сен', 'окт', 'ноя', 'дек'],
  ro: ['ian', 'feb', 'mar', 'apr', 'mai', 'iun', 'iul', 'aug', 'sept', 'oct', 'nov', 'dec'],
  en: ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']
}

function wearDayName(day, language) {
  return DAY_NAMES[language][day]
}

function wearDateLabel(date, language) {
  return wearDayName(date.getDay(), language) + ', ' + date.getDate() + ' ' + MONTH_NAMES[language][date.getMonth()]
}

function wearMinute(minute) {
  return String(Math.floor(minute / 60)).padStart(2, '0') + ':' + String(minute % 60).padStart(2, '0')
}

module.exports = { resolveWearTheme, wearDayName, wearDateLabel, wearMinute, contrast }
