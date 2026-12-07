const test = require('node:test')
const assert = require('node:assert/strict')
const { SUBJECT_COLORS, createEdit, decodeEditResult, newEditId, suggestedTime } = require('../src/common/schedule-edit')

test('validates adds and destructive operations against the selected received revision', () => {
  const snapshot = { checksum: '12345678' }
  const day = { editable: true, date: '2026-12-05', lessons: [{ editId: '7' }, { editId: '11' }, {}] }
  const id = newEditId()
  const add = createEdit(snapshot, day, 'ADD', { subject: 'Алгебра', start: 480, end: 525 }, id)
  assert.deepEqual(add, { schemaVersion: 1, messageType: 'SCHEDULE_EDIT', messageId: id, checksum: '12345678',
    date: '2026-12-05', action: 'ADD', subject: 'Алгебра', start: 480, end: 525 })
  assert.equal(createEdit(snapshot, day, 'ADD', { subject: 'Ф', start: 501, end: 500 }, id), null)
  assert.equal(createEdit(snapshot, day, 'DELETE', { row: '8' }, id), null)
  assert.equal(createEdit(snapshot, { ...day, editable: false }, 'DELETE', { row: '7' }, id), null)
  assert.equal(createEdit(snapshot, day, 'SWAP', { row: '7', other: '11' }, id).other, '11')
  assert.equal(createEdit(snapshot, day, 'SWAP', { row: '7', other: '7' }, id), null)
  assert.equal(createEdit(snapshot, day, 'MOVE', { row: '7', other: '11' }, id).other, '11')
  assert.equal(createEdit(snapshot, day, 'MOVE', { row: '7', other: '12' }, id), null)
  const reply = JSON.stringify({ schemaVersion: 1, messageType: 'SCHEDULE_EDIT_RESULT', messageId: id, status: 'SAVED' })
  assert.equal(decodeEditResult(reply, id), 'SAVED')
  assert.equal(decodeEditResult(reply, newEditId()), null)
})

test('suggests an unoccupied time for a new lesson', () => {
  assert.deepEqual(suggestedTime([]), { start: 480, end: 525 })
  assert.deepEqual(suggestedTime([
    { start: 480, end: 525 }, { start: 540, end: 570 }, { start: 635, end: 680 }
  ]), { start: 570, end: 615 })
})

test('updates only an editable extra class even when a school lesson has the same ID', () => {
  const snapshot = { checksum: '12345678' }
  const day = { editable: true, date: '2026-12-05', lessons: [
    { editId: '7' }, { editId: '10' }, { extra: true, extraEditId: '7' }, { extra: true }
  ] }
  const id = newEditId()
  const fields = { row: '7', start: 960, end: 1010 }
  const request = createEdit(snapshot, day, 'UPDATE_EXTRA', fields, id)
  assert.equal(request.action, 'UPDATE_EXTRA')
  assert.equal(request.row, '7')
  assert.equal(request.start, 960)
  assert.ok(!('subject' in request))
  assert.equal(createEdit(snapshot, day, 'UPDATE_EXTRA', { ...fields, row: '10' }, id), null)
  assert.equal(createEdit(snapshot, { ...day, editable: false }, 'UPDATE_EXTRA', fields, id), null)
  const protectedDay = { ...day, editable: false, extraEditable: true, editLock: 'bells',
    lessons: [{}, { extra: true, extraEdit: { id: '7', repeat: 'FORTNIGHTLY' } }] }
  assert.equal(createEdit(snapshot, protectedDay, 'UPDATE_EXTRA', fields, id).row, '7')
  assert.equal(createEdit(snapshot, protectedDay, 'UPDATE', fields, id), null)
  assert.equal(createEdit(snapshot, { ...protectedDay, closed: true }, 'UPDATE_EXTRA', fields, id), null)
})

test('subject color packets use only the palette and an eligible row from the snapshot', () => {
  const snapshot = { checksum: '12345678' }
  const day = { editable: true, date: '2026-12-05', lessons: [{ editId: '7' }] }
  const id = newEditId()
  const reset = SUBJECT_COLORS[0]
  assert.equal(reset, '#E7E7E9')
  assert.equal(createEdit(snapshot, day, 'COLOR', { row: '7', color: reset }, id).color, reset)
  assert.equal(createEdit(snapshot, day, 'COLOR', { row: '7', color: '#000000' }, id), null)
  assert.equal(createEdit(snapshot, day, 'COLOR', { row: '8', color: reset }, id), null)
  assert.equal(createEdit(snapshot, { ...day, editable: false }, 'COLOR', { row: '7', color: reset }, id), null)
})
