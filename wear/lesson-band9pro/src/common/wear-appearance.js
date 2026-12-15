const APPEARANCE_KEY = 'lesson-wear-appearance-v1'
const MAX_APPEARANCE_CHARS = 128
const storageStates = typeof WeakMap === 'function' ? new WeakMap() : new Map()

function scheduleColor(value, fallback = '#dce9f8') {
  return typeof value === 'string' && /^#[0-9a-f]{6}$/i.test(value) ? value : fallback
}

function validAppearance(value) {
  return value === undefined || !!(value && ['light', 'dark', 'amoled'].includes(value.theme) &&
    ['en', 'ru', 'ro'].includes(value.language) &&
    (value.reducedMotion === undefined || typeof value.reducedMotion === 'boolean'))
}

function appearanceFields(value) {
  if (!value || typeof value !== 'object' || Array.isArray(value) ||
      (value.accent !== undefined && !scheduleColor(value.accent, null)) ||
      !validAppearance(value.appearance)) return null
  const fields = {}
  if (value.accent !== undefined) fields.accent = value.accent
  if (value.appearance !== undefined) {
    const { theme, language, reducedMotion } = value.appearance
    fields.appearance = { theme, language }
    if (reducedMotion !== undefined) fields.appearance.reducedMotion = reducedMotion
  }
  return fields
}

function appearanceRecord(revision, source) {
  if (!Number.isSafeInteger(revision) || revision <= 0) return null
  const fields = appearanceFields(source)
  return fields && { revision, fields, signature: JSON.stringify(fields) }
}

function decodeAppearance(raw) {
  if (typeof raw !== 'string' || raw.length > MAX_APPEARANCE_CHARS) return null
  try {
    const value = JSON.parse(raw)
    return value && appearanceRecord(value.revision, value)
  } catch (_) { return null }
}

function appearanceState() {
  return { stored: undefined, latest: null, writing: false, readers: new Set(), reading: false }
}

function stateFor(storage) {
  if (!storage || typeof storage !== 'object') return null
  let state = storageStates.get(storage)
  if (!state) {
    state = appearanceState()
    storageStates.set(storage, state)
  }
  return state
}

function currentRecord(state) {
  return state.latest && (!state.stored || state.latest.revision >= state.stored.revision)
    ? state.latest : state.stored
}

function reportAppearance(state, callback) {
  const record = currentRecord(state)
  if (!record) { callback(null); return }
  callback(record.signature === '{}' ? null : appearanceFields(record.fields), record.revision)
}

function saveAppearance(storage, state) {
  const entry = state.latest
  if (!entry || state.writing || state.stored === undefined ||
      (state.stored && entry.revision < state.stored.revision) ||
      entry.signature === (state.stored ? state.stored.signature : '{}')) return
  state.writing = true
  let finished = false

  function finish(saved) {
    if (finished) return
    finished = true
    state.writing = false
    if (saved) state.stored = entry
    if (state.latest !== entry) saveAppearance(storage, state)
  }

  try {
    storage.set({ key: APPEARANCE_KEY, value: JSON.stringify({ revision: entry.revision, ...entry.fields }),
      success: () => finish(true), fail: () => finish(false) })
  } catch (_) { finish(false) }
}

function loadAppearance(storage, state) {
  if (state.reading) return
  state.reading = true
  let finished = false

  function finish(record) {
    if (finished) return
    finished = true
    state.reading = false
    state.stored = record
    const readers = state.readers
    state.readers = new Set()
    readers.forEach(report => report())
    readers.clear()
    saveAppearance(storage, state)
  }

  try {
    storage.get({ key: APPEARANCE_KEY, default: '', success: raw => finish(decodeAppearance(raw)),
      fail: () => finish(undefined) })
  } catch (_) { finish(undefined) }
}

function readWearAppearance(storage, callback) {
  return readAppearance(storage, callback, stateFor(storage))
}

// A screen reads a fresh disk snapshot. Its wrapper and callback must not
// enter the app-long writer registry, even on engines without WeakMap.
function readPageAppearance(storage, callback) {
  return readAppearance(storage, callback, storage && typeof storage === 'object' ? appearanceState() : null)
}

function readAppearance(storage, callback, state) {
  if (!state) { callback(null); return }
  if (state.stored !== undefined) { reportAppearance(state, callback); return }
  const readers = state.readers
  const report = () => reportAppearance(state, callback)
  readers.add(report)
  loadAppearance(storage, state)
  return () => readers.delete(report)
}

function rememberWearAppearance(storage, snapshot) {
  const state = stateFor(storage)
  const entry = snapshot && appearanceRecord(snapshot.revision, snapshot.value)
  if (!state || !entry) return
  const current = currentRecord(state)
  if (current && entry.revision < current.revision) return
  if (!current || entry.revision !== current.revision || entry.signature !== current.signature) {
    state.latest = entry
  }
  if (state.stored === undefined) loadAppearance(storage, state)
  else saveAppearance(storage, state)
}

module.exports = { readWearAppearance, readPageAppearance, rememberWearAppearance, scheduleColor, validAppearance }
