const { frameBytes, newNoteId, newRequestId, openDeviceLink } = require('./device-link')

const KEY = 'lesson-wear-notes-v1'
const MAX_ITEMS = 10
const MAX_BYTES = 8192
const requestId = /^[0-9]{13}-[a-f0-9]{16}$/
const noteId = /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/
const revision = /^[a-f0-9]{24}$/

function validText(text, max, bytes) {
  return typeof text === 'string' && text.length <= max && frameBytes(text) <= bytes &&
    !/[\u0000-\u001f\u007f-\u009f]/.test(text)
}

function validNote(entry) {
  return entry && noteId.test(entry.id) && validText(entry.title, 40, 120) && entry.title.trim() &&
    validText(entry.text, 120, 360) && entry.text.trim() &&
    Number.isSafeInteger(entry.createdAt) && entry.createdAt >= 0 && Number.isSafeInteger(entry.updatedAt) &&
    entry.updatedAt >= 0 && typeof entry.revision === 'string' && (!entry.revision || revision.test(entry.revision))
}

function decodeNotes(raw) {
  if (typeof raw !== 'string' || raw.length > MAX_BYTES) return []
  try {
    const saved = JSON.parse(raw)
    if (saved.version !== 1 || !Array.isArray(saved.notes)) return []
    const ids = new Set()
    return saved.notes.slice(0, MAX_ITEMS).filter(entry => {
      if (!validNote(entry) || ids.has(entry.id) || typeof entry.deleted !== 'boolean' ||
          typeof entry.mutation !== 'string' || (entry.mutation && !requestId.test(entry.mutation)) ||
          !['saved', 'pending', 'conflict', 'full'].includes(entry.status)) return false
      ids.add(entry.id)
      return true
    })
  } catch (_) { return [] }
}

function openWearNotes(storage, load, report) {
  let notes = []
  let active = true
  let ready = false
  let saving = false
  let busy = false
  let timer
  let pause = 4000
  const link = openDeviceLink(load, sync)
  const show = error => { if (active) report(notes.filter(note => !note.deleted || note.status === 'conflict'), ready, error || '') }

  function persist(next, done) {
    if (!active || saving) return
    const value = JSON.stringify({ version: 1, notes: next })
    if (frameBytes(value) > MAX_BYTES) return show('full')
    saving = true
    function finish(success) {
      saving = false
      if (!active) return
      if (success) {
        notes = next
        show()
        if (done) done()
      } else {
        show('error')
        later()
      }
    }
    try { storage.set({ key: KEY, value, success: () => finish(true), fail: () => finish(false) }) }
    catch (_) { finish(false) }
  }

  function later(reset = false) {
    clearTimeout(timer)
    if (reset) pause = 4000
    timer = setTimeout(sync, reset ? 45000 : pause)
    if (!reset) pause = Math.min(60000, pause * 2)
  }

  function pull(index, received) {
    if (!link.request('NOTE_LIST', newRequestId(), { index }, reply => {
      if (!reply || reply.status !== 'OK' || reply.index !== index || !Number.isInteger(reply.count) ||
          reply.count < 0 || reply.count > 5 || (index < reply.count && !validNote(reply.note))) {
        busy = false
        return later()
      }
      if (index < reply.count) received.push(reply.note)
      if (index + 1 < reply.count) return pull(index + 1, received)
      busy = false
      if (saving) return later()
      const remote = received.filter((note, i) => received.findIndex(item => item.id === note.id) === i)
      if (remote.length !== received.length) return later()
      const local = notes.filter(note => note.status !== 'saved' || !note.revision)
      const merged = local.concat(remote.filter(note => !local.some(item => item.id === note.id))
        .map(note => ({ ...note, deleted: false, status: 'saved', mutation: '' }))).slice(0, MAX_ITEMS)
      if (JSON.stringify(merged) !== JSON.stringify(notes)) persist(merged, () => later(true))
      else later(true)
    })) { busy = false; later() }
  }

  function sync() {
    if (!ready || !active || saving || busy) return
    clearTimeout(timer)
    busy = true
    const entry = notes.find(note => note.status === 'pending')
    if (!entry) return pull(0, [])
    const fields = { noteId: entry.id, base: entry.revision, deleted: entry.deleted,
      title: entry.deleted ? '' : entry.title, text: entry.deleted ? '' : entry.text }
    if (!link.request('NOTE_UPDATE', entry.mutation, fields, reply => {
      busy = false
      if (!reply || saving) return later()
      const updated = notes.find(note => note.id === entry.id)
      if (!updated || updated.mutation !== entry.mutation) return sync()
      if (reply.status === 'OK') {
        if (!entry.deleted && !revision.test(reply.revision)) return later()
        const next = entry.deleted ? notes.filter(note => note.id !== entry.id) : notes.map(note => note.id === entry.id
          ? { ...note, revision: reply.revision, status: 'saved', mutation: '' } : note)
        return persist(next, sync)
      }
      if (reply.status === 'CONFLICT' || reply.status === 'FULL') {
        return persist(notes.map(note => note.id === entry.id
          ? { ...note, status: reply.status === 'CONFLICT' ? 'conflict' : 'full' } : note), sync)
      }
      later()
    })) { busy = false; later() }
  }

  try {
    storage.get({ key: KEY, default: '', success: raw => {
      if (!active) return
      notes = decodeNotes(raw)
      ready = true
      show()
      sync()
    }, fail: () => show('error') })
  } catch (_) { show('error') }

  return {
    save(id, title, text, done) {
      if (!ready || saving) return
      title = title.trim()
      text = text.trim()
      if (!title || !text || !validText(title, 40, 120) || !validText(text, 120, 360)) return show('invalid')
      const found = notes.find(note => note.id === id)
      if (!found && notes.length >= MAX_ITEMS) return show('full')
      if (found && found.status === 'pending' && busy) return show('pending')
      const now = Date.now()
      const note = { id: found ? found.id : newNoteId(), title, text, revision: found ? found.revision : '',
        createdAt: found ? found.createdAt : now, updatedAt: now, deleted: false, mutation: newRequestId(), status: 'pending' }
      const next = found ? notes.map(item => item.id === id ? note : item) : [note].concat(notes)
      persist(next, () => { done(); sync() })
    },
    remove(id, done) {
      if (!ready || saving) return
      const found = notes.find(note => note.id === id)
      if (!found) return
      if (found.status === 'pending' && busy) return show('pending')
      const next = found.revision && found.status !== 'conflict' ? notes.map(note => note.id === id
        ? { ...note, deleted: true, status: 'pending', mutation: newRequestId() } : note)
        : notes.filter(note => note.id !== id)
      persist(next, () => { done(); sync() })
    },
    stop() { active = false; clearTimeout(timer); link.stop() }
  }
}

module.exports = { decodeNotes, openWearNotes, validText }
