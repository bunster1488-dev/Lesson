// Two independent, bounded slots: a schedule checksum cannot safely be rebased,
// and Android derives an alarm's UUID from its immutable creation request ID.
const { createEdit, extraEditRef } = require('./schedule-edit')
const { frameBytes, newRequestId } = require('./device-link')

const KEY = 'lesson-wear-outbox-v1'
const UUID = /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/
const REQUEST = /^[0-9]{13}-[a-f0-9]{16}$/
const empty = () => ({ version: 1, edit: null, alarm: null })

function alarmTime(when) {
  if (typeof when !== 'string' || !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}$/.test(when)) return NaN
  const [y, m, d, h, min] = when.split(/[-T:]/).map(Number)
  const date = new Date(y, m - 1, d, h, min)
  // Reject impossible dates and missing DST hours instead of silently rolling over.
  return y >= 2000 && y <= 2200 && date.getFullYear() === y && date.getMonth() === m - 1 &&
    date.getDate() === d && date.getHours() === h && date.getMinutes() === min ? date.getTime() : NaN
}

function validTarget(target) {
  return !!(target && typeof target.alarmId === 'string' && UUID.test(target.alarmId) &&
    typeof target.editOccurrenceId === 'string' && UUID.test(target.editOccurrenceId) &&
    typeof target.baseRevision === 'string' && /^[1-9][0-9]{0,18}$/.test(target.baseRevision) &&
    (target.baseRevision.length < 19 || target.baseRevision < '9223372036854775807'))
}

function alarmTarget(item) {
  if (!item || item.alarmEditVersion !== 1 || item.upcoming !== true || item.occurrenceId || item.card || (item.mode && item.mode !== 'NORMAL') ||
      !Number.isSafeInteger(item.time) || item.time <= Date.now() || !Number.isFinite(alarmTime(item.when))) return null
  const target = { alarmId: item.id, baseRevision: item.baseRevision, editOccurrenceId: item.editOccurrenceId }
  return validTarget(target) ? target : null
}

function validAlarm(item) {
  return item && typeof item.id === 'string' && REQUEST.test(item.id) && typeof item.title === 'string' && item.title.trim().length > 0 &&
    (item.target === undefined || validTarget(item.target)) && item.title.length <= (item.target ? 45 : 40) && !/[\u0000-\u001f\u007f-\u009f]/.test(item.title) &&
    frameBytes(item.title) <= 180 && Number.isFinite(alarmTime(item.when)) &&
    ['QUEUED', 'SENT', 'INVALID', 'SHARING_OFF', 'ACCESS_REQUIRED', 'EXPIRED', 'CONFLICT'].includes(item.state)
}

function decodeOutbox(raw) {
  if (raw === '') return empty()
  if (typeof raw !== 'string' || raw.length > 2048) return null
  try {
    const data = JSON.parse(raw)
    const { edit, alarm } = data
    if (data.version !== 1 || (alarm !== null && !validAlarm(alarm))) return null
    if (edit !== null && (!edit || !Number.isSafeInteger(edit.revision) || edit.revision <= 0 ||
        !['QUEUED', 'SAVED', 'STALE', 'CONFLICT', 'DISABLED'].includes(edit.state) ||
        !edit.frame || !UUID.test(edit.frame.messageId) || !/^[a-f0-9]{8}$/.test(edit.frame.checksum) ||
        !/^\d{4}-\d{2}-\d{2}$/.test(edit.frame.date) || frameBytes(JSON.stringify(edit.frame)) > 800)) return null
    return { version: 1, edit, alarm }
  } catch (_) { return null }
}

// All pages share one writer, even when the toolkit bundles scripts separately.
// Report only committed writes. A failed read must never become an empty queue.
function wearOutbox(storage, app) {
  const scope = app && app.$def
  if (scope && scope.wearOutbox) return scope.wearOutbox
  let current
  const listeners = new Set()
  const writes = []
  // Keep an accepted outcome attached to the exact committed item across
  // foreground pages. It is not a durable receipt until storage.set succeeds.
  const outcomes = { edit: null, alarm: null }
  function report() {
    for (const kind of ['edit', 'alarm']) {
      if (outcomes[kind] && outcomes[kind].item !== current[kind]) outcomes[kind] = null
    }
    for (const listener of [...listeners]) listener(current)
  }
  function load() {
    const finish = raw => {
      current = decodeOutbox(raw)
      if (!current && scope) scope.wearOutbox = null
      report()
    }
    try { storage.get({ key: KEY, default: '', success: finish, fail: () => finish(null) }) }
    catch (_) { finish(null) }
  }
  function next() {
    if (!writes.length) return
    const { change, done } = writes[0]
    const updated = change(current)
    let finished = false
    function finish(result) {
      if (finished) return
      finished = true
      try {
        if (result === 'ok') { current = updated; report() }
        done(result)
      } finally {
        writes.shift()
        next()
      }
    }
    if (typeof updated === 'string') return finish(updated)
    const value = JSON.stringify(updated)
    if (!decodeOutbox(value)) return finish('invalid')
    try { storage.set({ key: KEY, value, success: () => finish('ok'), fail: () => finish('error') }) }
    catch (error) { if (finished) throw error; finish('error') }
  }
  function write(change, done = () => {}) {
    if (!current) return done('error')
    writes.push({ change, done })
    if (writes.length === 1) next()
  }
  const box = {
    subscribe(callback) {
      listeners.add(callback)
      if (current !== undefined) callback(current)
      return () => listeners.delete(callback)
    },
    whenReady(callback) {
      if (current !== undefined) return callback(current)
      function once(state) { listeners.delete(once); callback(state) }
      listeners.add(once)
    },
    saveEdit(snapshot, frame, done) {
      write(state => {
        if (state.edit) return 'occupied'
        const edit = { frame, revision: snapshot.revision, state: 'QUEUED' }
        const projection = projectEdit(snapshot, edit)
        if (!projection) return 'conflict'
        if (projection.unchanged) return 'unchanged'
        return { ...state, edit }
      }, done)
    },
    saveAlarm(previous, fields, done) {
      write(state => {
        const old = state.alarm
        if (old !== previous || (old && old.state !== 'QUEUED')) return 'occupied'
        if (!(alarmTime(fields.when) > Date.now())) return 'invalid'
        const alarm = { title: fields.title, when: fields.when, id: old ? old.id : newRequestId(), state: 'QUEUED' }
        if (fields.target) alarm.target = fields.target
        if (old && JSON.stringify(old.target) !== JSON.stringify(alarm.target)) return 'occupied'
        return { ...state, alarm }
      }, done)
    },
    hasOutcome(kind, item, failedOnly = false) {
      const pending = outcomes[kind]
      return !!pending && pending.item === item && (!failedOnly || !pending.writing)
    },
    // Undefined retries a previous outcome. Null is a successful removal.
    storeOutcome(kind, item, status, onFailure) {
      if (!item || !current || current[kind] !== item) return
      if (status !== undefined) {
        if (outcomes[kind]) return
        outcomes[kind] = { item, status }
      }
      const pending = outcomes[kind]
      if (!pending || pending.writing || pending.item !== item) return
      pending.writing = true
      box.transition(kind, item, pending.status, result => {
        pending.writing = false
        if (result === 'error' && outcomes[kind] === pending) onFailure()
      })
    },
    // Compare the exact committed entry, not just its ID. A late ACK or a
    // hidden page must not overwrite a new draft or another session's result.
    transition(kind, expected, status, done) {
      write(state => {
        if (!expected || state[kind] !== expected) return 'changed'
        const item = status ? { ...expected, state: status } : null
        return { ...state, [kind]: item }
      }, done)
    }
  }
  if (scope) scope.wearOutbox = box
  load()
  return box
}

// Android reuses the revision if the exported week is unchanged. Only compare
// fields that the operation sets; a missing color is not proof of the default.
function unchangedEdit(lesson, frame) {
  if (!lesson) return false
  if (frame.action === 'COLOR') return typeof lesson.color === 'string' && lesson.color.toUpperCase() === frame.color
  return (frame.action === 'UPDATE' || frame.action === 'UPDATE_EXTRA') &&
    lesson.start === frame.start && lesson.end === frame.end &&
    (frame.subject === undefined || lesson.subject === frame.subject)
}

// Reconstruct the exact wire record against the confirmed snapshot, including
// old extraEditId handles. Never grant edit permission to a legacy read-only day.
function projectEdit(snapshot, edit) {
  if (!snapshot || !edit || snapshot.revision !== edit.revision || !['QUEUED', 'SAVED'].includes(edit.state)) return null
  const f = edit.frame
  if (!f || f.checksum !== snapshot.checksum || !UUID.test(f.messageId) || snapshot.value.scheduleEdit === false) return null
  const day = snapshot.value.days.find(item => item.date === f.date)
  if (!day || day.closed) return null
  const checked = createEdit(snapshot, day, f.action, f, f.messageId)
  if (!checked || Object.keys(f).length !== Object.keys(checked).length ||
      Object.keys(checked).some(key => checked[key] !== f[key])) return null
  const rows = day.lessons.slice()
  const extra = f.action === 'UPDATE_EXTRA' || f.action === 'DELETE_EXTRA'
  const target = rows.findIndex(row => {
    const ref = extra ? extraEditRef(row) : null
    return extra ? ref && ref.id === f.row : !row.extra && row.editId === f.row
  })
  const lesson = f.action === 'ADD' ? null : rows[target]
  if (unchangedEdit(lesson, f)) return { day, unchanged: true }
  if (f.action === 'DELETE' || f.action === 'DELETE_EXTRA') rows.splice(target, 1)
  else if (f.action === 'COLOR') rows[target] = { ...lesson, color: f.color }
  else if (f.action === 'SWAP' || f.action === 'MOVE') {
    const school = rows.filter(row => !row.extra && row.editId)
    const order = school.slice()
    const from = school.indexOf(lesson)
    const to = school.findIndex(row => row.editId === f.other)
    if (f.action === 'SWAP') {
      if (school[from].repeat !== school[to].repeat) return null
      order[from] = school[to]
      order[to] = lesson
    } else {
      order.splice(from, 1)
      order.splice(to, 0, lesson)
    }
    let i = 0
    rows.forEach((row, index) => {
      if (!row.extra && row.editId) rows[index] = { ...order[i++], start: row.start, end: row.end }
    })
  } else {
    if (!extra && rows.some(row => row !== lesson && !row.extra && row.start < f.end && row.end > f.start)) return null
    const replacement = { ...(lesson || { room: '' }), start: f.start, end: f.end,
      subject: f.subject || lesson.subject }
    if (lesson && f.subject && f.subject !== lesson.subject) delete replacement.color
    if (f.action === 'ADD') {
      if (rows.length >= 74) return null
      rows.push(replacement)
    } else rows[target] = replacement
  }
  rows.sort((a, b) => a.start - b.start || Number(!!a.extra) - Number(!!b.extra))
  return { day: { ...day, lessons: rows.map((row, index) => ({ ...row, number: index + 1 })) } }
}

function editPreview(snapshot, edit) {
  const projection = projectEdit(snapshot, edit)
  return projection && projection.day
}

function savedEditSettled(snapshot, edit) {
  if (edit.state !== 'SAVED') return false
  if (snapshot.revision > edit.revision) return true
  const projection = projectEdit(snapshot, edit)
  return !!(projection && projection.unchanged)
}

module.exports = { wearOutbox, decodeOutbox, editPreview, savedEditSettled, unchangedEdit, alarmTime, alarmTarget }
