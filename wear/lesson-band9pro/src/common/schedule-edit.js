// Same subject color choices as Android's SubjectColors, including the default reset.
const SUBJECT_COLORS = ['#E7E7E9', '#BCED8F', '#ABC5FF', '#FFC78E', '#D6B4FF', '#FFB3C1', '#91DFD2']

const utfText = value => {
  if (typeof value !== 'string' || value.trim() !== value || value.length < 1 || value.length > 40 ||
      /[\u0000-\u001f\u007f-\u009f\u2028\u2029]/.test(value)) return false
  try { encodeURIComponent(value); return true } catch (_) { return false }
}

function createEdit(snapshot, day, action, fields, id) {
  const extra = action === 'UPDATE_EXTRA' || action === 'DELETE_EXTRA'
  if (!snapshot || !day || !(extra ? canEditExtras(day) : day.editable) || !/^[a-f0-9]{8}$/.test(snapshot.checksum) ||
      !['ADD', 'UPDATE', 'DELETE', 'SWAP', 'MOVE', 'COLOR', 'UPDATE_EXTRA', 'DELETE_EXTRA'].includes(action)) return null
  if (action === 'DELETE_EXTRA' && !(snapshot.value && snapshot.value.extraDelete === true)) return null
  const output = { schemaVersion: 1, messageType: 'SCHEDULE_EDIT', messageId: id, checksum: snapshot.checksum,
    date: day.date, action }
  const eligible = row => !!row && day.lessons.some(lesson => {
    if (!extra) return !lesson.extra && lesson.editId === row
    const ref = extraEditRef(lesson)
    return ref && ref.id === row
  })
  if (action !== 'ADD') {
    if (!eligible(fields.row)) return null
    output.row = fields.row
  }
  if (action === 'SWAP' || action === 'MOVE') {
    if (!eligible(fields.other) || fields.other === fields.row) return null
    output.other = fields.other
  }
  if (action === 'COLOR') {
    if (!SUBJECT_COLORS.includes(fields.color)) return null
    output.color = fields.color
  }
  if (action === 'UPDATE' || action === 'ADD' || action === 'UPDATE_EXTRA') {
    if (!Number.isInteger(fields.start) || !Number.isInteger(fields.end) ||
        fields.start < 0 || fields.end > 1440 || fields.end <= fields.start) return null
    if (fields.subject !== undefined || action === 'ADD') {
      if (!utfText(fields.subject)) return null
      output.subject = fields.subject
    }
    output.start = fields.start
    output.end = fields.end
  }
  return output
}

function canEditExtras(day) {
  return !!(day && !day.closed && day.editLock !== 'closed' &&
    (day.extraEditable === true || (day.extraEditable === undefined && day.editable === true)))
}

function extraEditRef(lesson) {
  if (!lesson.extra) return null
  return lesson.extraEdit || (lesson.extraEditId ? { id: lesson.extraEditId, repeat: lesson.extraRepeat } : null)
}

function schoolPositions(lessons) {
  return lessons.filter(lesson => !lesson.extra).map((lesson, index) => ({ ...lesson, position: index + 1 }))
}

function editLock(day) {
  if (!day || day.editable) return ''
  return day.editLock || (day.closed ? 'closed' : day.changes && day.changes.length ? 'changes' : 'permission')
}

function suggestedTime(lessons) {
  // Use the first 45-minute gap from 08:00; prefer being clear of the visible extra classes too.
  let start = 480
  for (const lesson of lessons) {
    if (lesson.start >= start + 45) break
    start = Math.max(start, lesson.end)
  }
  return start + 45 <= 1440 ? { start, end: start + 45 } : { start: 480, end: 525 }
}

function newEditId() {
  return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, value => {
    const bits = Math.floor(Math.random() * 16)
    return (value === 'x' ? bits : (bits & 3) | 8).toString(16)
  })
}

function decodeEditResult(raw, id) {
  if (typeof raw !== 'string' || raw.length > 240) return null
  try {
    const data = JSON.parse(raw)
    if (!data || Object.keys(data).length !== 4 || data.schemaVersion !== 1 ||
        data.messageType !== 'SCHEDULE_EDIT_RESULT' || data.messageId !== id ||
        !['SAVED', 'STALE', 'DISABLED', 'CONFLICT', 'FAILED'].includes(data.status)) return null
    return data.status
  } catch (_) { return null }
}

module.exports = { SUBJECT_COLORS, createEdit, newEditId, decodeEditResult, schoolPositions, editLock, suggestedTime,
  canEditExtras, extraEditRef }
