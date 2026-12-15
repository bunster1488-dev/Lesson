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

function validNote(entry, draft = false) {
  return entry && noteId.test(entry.id) && validText(entry.title, 40, 120) && validText(entry.text, 120, 360) &&
    (draft || (entry.title.trim() && entry.text.trim())) &&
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
      const draft = entry && entry.status === 'draft'
      if (!validNote(entry, draft) || ids.has(entry.id) || typeof entry.deleted !== 'boolean' ||
          (draft && (entry.deleted || entry.mutation || entry.revision)) ||
          typeof entry.mutation !== 'string' || (entry.mutation && !requestId.test(entry.mutation)) ||
          !['saved', 'pending', 'conflict', 'full', 'draft'].includes(entry.status)) return false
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
  let deferredList = null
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
      if (deferredList && !saving) {
        const remote = deferredList
        deferredList = null
        if (success) mergeList(remote)
        else busy = false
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
      const remote = received.filter((note, i) => received.findIndex(item => item.id === note.id) === i)
      if (remote.length !== received.length || remote.length !== reply.count) { busy = false; return later() }
      mergeList(remote)
    })) { busy = false; later() }
  }

  function mergeList(remote) {
    // A local save can finish either side of the last NOTE_ITEM. Keep the request
    // lane busy until that write settles, then check its base before flushing.
    if (saving) { deferredList = remote; return }
    busy = false
    const local = notes.filter(note => note.status !== 'saved' || !note.revision).map(note => {
      if (note.status !== 'pending') return note
      const phone = remote.find(item => item.id === note.id)
      const stale = phone ? !note.revision || phone.revision !== note.revision : !!note.revision
      return stale ? { ...note, status: 'conflict' } : note
    })
    const merged = local.concat(remote.filter(note => !local.some(item => item.id === note.id))
      .map(note => ({ ...note, deleted: false, status: 'saved', mutation: '' }))).slice(0, MAX_ITEMS)
    const finish = () => {
      if (notes.some(note => note.status === 'pending')) sync()
      else later(true)
    }
    if (JSON.stringify(merged) !== JSON.stringify(notes)) persist(merged, finish)
    else finish()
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
    save(id, title, text, done, options = {}) {
      if (!ready || saving) return
      const found = notes.find(note => note.id === id)
      // Never silently turn a stale edit into an insert or adopt a newer phone revision.
      if (id && (!found || (options.base !== undefined && options.base !== found.revision))) return show('changed')
      const draft = !!options.draft
      if ((draft && found && found.status !== 'draft') ||
          (found && found.status === 'draft' && !draft && !options.copy)) return show('changed')
      if (!draft) {
        title = title.trim()
        text = text.trim()
        if (!title || !text) return show('invalid')
      }
      if (!validText(title, 40, 120) || !validText(text, 120, 360)) return show('invalid')
      if (!found && notes.length >= MAX_ITEMS) return show('full')
      if (found && found.status === 'pending' && busy) return show('pending')
      const now = Date.now()
      const note = { id: found ? found.id : newNoteId(), title, text, revision: found ? found.revision : '',
        createdAt: found ? found.createdAt : now, updatedAt: now, deleted: false,
        mutation: draft ? '' : newRequestId(), status: draft ? 'draft' : 'pending' }
      const next = found ? notes.map(item => item.id === id ? note : item) : [note].concat(notes)
      persist(next, () => { done(note); if (!draft) sync() })
    },
    remove(id, done, base) {
      if (!ready || saving) return
      const found = notes.find(note => note.id === id)
      if (!found || (base !== undefined && base !== found.revision)) return show('changed')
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
