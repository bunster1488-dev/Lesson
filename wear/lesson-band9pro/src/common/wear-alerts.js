const { frameBytes, newRequestId, openDeviceLink } = require('./device-link')

const KEY = 'lesson-wear-alerts-v1'
const GUID = /^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/
const REQUEST = /^[0-9]{13}-[a-f0-9]{16}$/
const DIGITS = /^(?:0|[1-9][0-9]{0,18})$/
const RATINGS = ['AGAIN', 'HARD', 'GOOD', 'EASY']
const ACTIONS = ['ALARM_SNOOZE', 'ALARM_DISMISS', 'FLASHCARD_REVIEW']
const REMINDER_ACTIONS = ['REMINDER_COMPLETE', 'REMINDER_SNOOZE', 'REMINDER_DISABLE']

function validReminderOccurrence(value) {
  return Number.isSafeInteger(value) && value >= 946684800000 && value <= 7289654400000
}

function validItem(item, kind) {
  if (!item || !GUID.test(item.id) || typeof item.title !== 'string' || item.title.length > 45 ||
      typeof item.text !== 'string' || item.text.length > 120 || !Number.isSafeInteger(item.time) || item.time <= 0) return false
  if (kind === 'REMINDER') return typeof item.triggered === 'boolean' &&
    (item.repeating === undefined || typeof item.repeating === 'boolean') && (item.actionable === undefined ||
    (typeof item.actionable === 'boolean' && (!item.actionable || (item.triggered && validReminderOccurrence(item.time)))))
  if (item.upcoming) return !item.occurrenceId && !item.card
  return GUID.test(item.occurrenceId) && ['NORMAL', 'CARDS', 'REMINDER'].includes(item.mode) &&
    typeof item.vibrate === 'boolean' && (!item.card || (DIGITS.test(item.card.id) && DIGITS.test(item.card.expectedReviews) &&
      typeof item.card.front === 'string' && item.card.front.length <= 42 &&
      typeof item.card.back === 'string' && item.card.back.length <= 42))
}

function validAction(action) {
  if (!action || !REQUEST.test(action.id) || !action.fields) return false
  if (REMINDER_ACTIONS.includes(action.type)) {
    return GUID.test(action.fields.reminderId) && validReminderOccurrence(action.fields.occurrence)
  }
  return ACTIONS.includes(action.type) && GUID.test(action.fields.alarmId) && GUID.test(action.fields.occurrenceId) &&
    (action.type !== 'FLASHCARD_REVIEW' || (DIGITS.test(action.fields.cardId) &&
      DIGITS.test(action.fields.expectedReviews) && RATINGS.includes(action.fields.rating) && (action.fields.answer === undefined ||
        (typeof action.fields.answer === 'string' && action.fields.answer.length <= 60))))
}

function actionMatchesAlert(action, item, kind) {
  const fields = action.fields
  return kind === 'REMINDER'
    ? fields.reminderId === item.id && fields.occurrence === item.time
    : fields.alarmId === item.id && fields.occurrenceId === item.occurrenceId
}

function decodeAlerts(raw) {
  const empty = { alarms: [], reminders: [], actions: [], seen: [] }
  if (typeof raw !== 'string' || frameBytes(raw) > 12288) return empty
  try {
    const saved = JSON.parse(raw)
    if (saved.version !== 1 || !Array.isArray(saved.alarms) || !Array.isArray(saved.reminders) ||
        !Array.isArray(saved.actions) || !Array.isArray(saved.seen)) return empty
    return {
      alarms: saved.alarms.slice(0, 5).filter(item => validItem(item, 'ALARM')),
      reminders: saved.reminders.slice(0, 5).filter(item => validItem(item, 'REMINDER')),
      actions: saved.actions.slice(0, 8).filter(validAction),
      seen: saved.seen.slice(0, 30).filter(id => GUID.test(id))
    }
  } catch (_) { return empty }
}

function withoutSharedAlerts(state) {
  return { ...state, alarms: [], reminders: [], actions: [] }
}

function openWearAlerts(storage, load, report, vibrate, interval = 15000) {
  let active = true
  let ready = false
  let busy = false
  let saving = false
  let connected = false
  let clearingRevoked = false
  let timer
  let state = decodeAlerts('')
  const link = openDeviceLink(load, sync)
  const render = status => {
    if (active) report(clearingRevoked ? withoutSharedAlerts(state) : state, ready, connected, status || '')
  }

  function later(delay = interval) {
    clearTimeout(timer)
    timer = setTimeout(sync, delay)
  }

  function save(next, done, message = '') {
    if (!active || saving) return
    saving = true
    function finish(success) {
      saving = false
      if (!active) return
      if (success) { state = next; render(message); done() }
      else { render('error'); later() }
    }
    try {
      storage.set({ key: KEY, value: JSON.stringify({ version: 1, ...next }),
        success: () => finish(true), fail: () => finish(false) })
    } catch (_) { finish(false) }
  }

  function pull(kind, index, collected, final) {
    if (!link.request('STATE_SYNC', newRequestId(), { kind, index }, reply => {
      if (!reply || reply.status !== 'OK' || reply.kind !== kind || reply.index !== index ||
          !Number.isInteger(reply.count) || reply.count < 0 || reply.count > 5) return final(null, reply && reply.status)
      if (reply.item) {
        if (!validItem(reply.item, kind)) return final(null)
        if (kind === 'ALARM' && reply.item.upcoming) {
          const item = { ...reply.item }
          delete item.alarmEditVersion
          if (reply.alarmEditVersion === 1) item.alarmEditVersion = 1
          collected.push(item)
        } else collected.push(reply.item)
      }
      if (index + 1 < reply.count) return pull(kind, index + 1, collected, final)
      const keys = collected.map(item => kind === 'ALARM' ? item.occurrenceId || item.id : item.id)
      if (new Set(keys).size !== keys.length) return final(null)
      final(collected)
    })) final(null)
  }

  function sharingDisabled() {
    connected = false
    busy = false
    clearingRevoked = true
    render('disabled')
    if (saving) return later(500)
    if (state.alarms.length || state.reminders.length || state.actions.length) {
      return save(withoutSharedAlerts(state), () => {
        clearingRevoked = false
        later(45000)
      }, 'disabled')
    }
    clearingRevoked = false
    later(45000)
  }

  function refresh() {
    pull('ALARM', 0, [], (alarms, error) => {
      if (!alarms) {
        if (error === 'SHARING_OFF') return sharingDisabled()
        connected = false
        busy = false
        render('offline')
        return later()
      }
      pull('REMINDER', 0, [], (reminders, error) => {
        if (error === 'SHARING_OFF') return sharingDisabled()
        connected = true
        busy = false
        if (saving) return later(500)
        const unseen = alarms.filter(item => item.occurrenceId && !state.seen.includes(item.occurrenceId))
        const next = { ...state, alarms, reminders: reminders || state.reminders,
          seen: unseen.map(item => item.occurrenceId).concat(state.seen).slice(0, 30) }
        // An action persisted while STATE_SYNC held the link should not wait for the next poll.
        const resume = () => reminders && state.actions.length ? sync() : later()
        if (JSON.stringify(next) === JSON.stringify(state)) { render(); return resume() }
        save(next, () => {
          if (unseen.some(item => item.vibrate)) vibrate()
          resume()
        })
      })
    })
  }

  function sync() {
    if (!active || !ready || busy || saving) return
    clearTimeout(timer)
    if (clearingRevoked) return sharingDisabled()
    busy = true
    const action = state.actions[0]
    if (!action) return refresh()
    if (!link.request(action.type, action.id, action.fields, reply => {
      busy = false
      if (reply && reply.status === 'SHARING_OFF') return sharingDisabled()
      if (saving) return later(500)
      if (!reply || !['OK', 'UNAVAILABLE', 'INVALID'].includes(reply.status)) {
        connected = false
        render('offline')
        return later()
      }
      save({ ...state, actions: state.actions.filter(item => item.id !== action.id) }, sync,
        reply.status === 'UNAVAILABLE' ? 'expired' : reply.status === 'INVALID' ? 'incorrect' : '')
    })) { busy = false; later() }
  }

  try {
    storage.get({ key: KEY, default: '', success: raw => {
      if (!active) return
      state = decodeAlerts(raw)
      ready = true
      render()
      sync()
    }, fail: () => render('error') })
  } catch (_) { render('error') }

  return {
    action(type, item, rating, answer) {
      if (!ready || saving || clearingRevoked) return
      const kind = REMINDER_ACTIONS.includes(type) ? 'REMINDER' : 'ALARM'
      if (!validItem(item, kind) || (kind === 'REMINDER' ? !item.actionable : !item.occurrenceId)) return
      if (type === 'REMINDER_DISABLE' && !item.repeating) return
      const fields = kind === 'REMINDER' ? { reminderId: item.id, occurrence: item.time }
        : { alarmId: item.id, occurrenceId: item.occurrenceId }
      if (type === 'FLASHCARD_REVIEW' && item.card) {
        fields.cardId = item.card.id
        fields.expectedReviews = item.card.expectedReviews
        fields.rating = rating
        if (answer) fields.answer = answer
      }
      const action = { type, fields, id: newRequestId() }
      if (!validAction(action) || state.actions.some(previous => actionMatchesAlert(previous, item, kind))) return
      if (state.actions.length >= 8) return render('full')
      save({ ...state, actions: state.actions.concat(action) }, sync)
    },
    stop() { active = false; clearTimeout(timer); link.stop() }
  }
}

// Reopen the persisted item rather than trusting page parameters for the alarm
// revision or time. Legacy snapshots have no alarmEditVersion and stay read-only.
function readAlarmForEdit(storage, id, done) {
  try {
    storage.get({ key: KEY, default: '', success(raw) {
      const item = decodeAlerts(raw).alarms.find(entry => entry.id === id && entry.alarmEditVersion === 1)
      done(item || null)
    }, fail() { done(null) } })
  } catch (_) { done(null) }
}

module.exports = { actionMatchesAlert, decodeAlerts, openWearAlerts, readAlarmForEdit }
