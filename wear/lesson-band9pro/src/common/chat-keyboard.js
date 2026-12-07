const LANGUAGES = ['en', 'ru', 'ro']
const LETTERS = {
  en: ['abcd', 'efgh', 'ijkl', 'mnop', 'qrstu', 'vwxyz'],
  ru: ['абвгде', 'ёжзийк', 'лмнопр', 'стуфхц', 'чшщъыь', 'эюя'],
  ro: ['aăâbcd', 'efgh', 'iîjkl', 'mnop', 'qrsștț', 'uvwxyz']
}
const SYMBOLS = "1234567890=*/^%()[]{}.,?!:;\"'<>"
const DIAL_LETTERS = {
  en: ['abc', 'def', 'ghi', 'jkl', 'mno', 'pqrs', 'tuv', 'wxyz'],
  ru: ['абвг', 'деёжз', 'ийкл', 'мноп', 'рсту', 'фхцч', 'шщъы', 'ьэюя'],
  ro: ['abcăâ', 'def', 'ghiî', 'jkl', 'mno', 'pqrsș', 'tuvț', 'wxyz']
}
const QWERTY_ROWS = {
  en: ['qwertyuiop', 'asdfghjkl', 'zxcvbnm'],
  ru: ['йцукенгшщзхъё', 'фывапролджэ', 'ячсмитьбю'],
  ro: ['qwertyuiopăî', 'asdfghjklșț', 'zxcvbnmâ']
}
const QWERTY_OFFSETS = [0, 10, 20]
const DIAL_ALIGNMENT = ['dialLeft', 'dialCenter', 'dialRight']

function keyboardTiles(language, symbols, upper, group) {
  if (symbols) return Array.from(SYMBOLS, value => ({ value, label: value }))
  const groups = LETTERS[language]
  const values = group ? Array.from(group) : groups
  return values.map(value => {
    const display = upper ? value.toUpperCase() : value
    return { value: group ? display : value,
      label: group ? display : display[0] + '–' + display[display.length - 1] }
  })
}

function nextLanguage(language) {
  return LANGUAGES[(LANGUAGES.indexOf(language) + 1) % LANGUAGES.length]
}

function nineKeyRows(language, upper, active) {
  const groups = (upper ? DIAL_LETTERS[language].map(letters => letters.toUpperCase()) : DIAL_LETTERS[language])
  const keys = ['.,?!', ...groups].map((letters, index) => ({ number: String(index + 1), letters }))
  return [0, 3, 6].map(start => {
    const row = keys.slice(start, start + 3)
    const column = row.findIndex(key => key.number === active)
    if (column < 0) return { index: start, keys: row, choices: [], chooserClass: 'dialOptions' }
    const choices = Array.from(row[column].letters + active).map(value => ({ value }))
    return { index: start, keys: row, choices, chooserClass: 'dialOptions ' + DIAL_ALIGNMENT[column] }
  })
}

function qwertyRows(language, upper) {
  return QWERTY_ROWS[language].map((letters, index) => ({
    index, offset: QWERTY_OFFSETS[index],
    keys: Array.from(upper ? letters.toUpperCase() : letters, value => ({ value }))
  }))
}

module.exports = { keyboardTiles, nextLanguage, nineKeyRows, qwertyRows }
