const { scheduleColor } = require('./schedule-link')

const PALETTES = {
  light: {
    background: '#F5F4F0', surface: '#FFFFFF', raised: '#E9E8E2', line: '#D6D7D0',
    text: '#151A17', muted: '#505A53', defaultAccent: '#2B674E'
  },
  dark: {
    background: '#151A1D', surface: '#20282C', raised: '#2A353A', line: '#424F55',
    text: '#F3F6F4', muted: '#BAC6C0', defaultAccent: '#A0DCC4'
  },
  amoled: {
    background: '#000000', surface: '#111816', raised: '#1B2621', line: '#34463E',
    text: '#F3F6F4', muted: '#B4C3BA', defaultAccent: '#A0DCC4'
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
    language: appearance && ['ru', 'ro', 'en'].includes(appearance.language) ? appearance.language : fallbackLanguage,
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
