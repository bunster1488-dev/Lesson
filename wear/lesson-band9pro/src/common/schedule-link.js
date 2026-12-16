const { readXmsCode } = require('./interconnect-code')
const { MAX_SHELF_CHARS, validStudy } = require('./wear-study')
const { rememberWearAppearance, scheduleColor, validAppearance } = require('./wear-appearance')

const SNAPSHOT_KEY = 'lesson-dated-schedule-v1'
const STUDY_KEY = 'lesson-study-shelf-v1'
const ENABLE_KEY = 'lesson-link-enabled-v1'
const MAX_CHARS = 24576
const MAX_LESSONS_PER_DAY = 74
const MAX_PARTS = 260
const CHUNK_CHARS = 96
// The sender can leave one character unused to avoid splitting a surrogate pair.
const STUDY_MAX_PARTS = Math.ceil(MAX_SHELF_CHARS / (CHUNK_CHARS - 1))
const MAX_ENVELOPE_CHARS = MAX_CHARS * 2 + MAX_SHELF_CHARS + 100
const ACK_TIMEOUT_MS = 5000
const PART_IDLE_MS = 60_000
// WearScheduleWorker includes setup and ACK in its own 65 s deadline. This
// local bound only prevents throwing out a still-progressing week at 60 s.
const SCHEDULE_WINDOW_MS = 65_000
let scheduleSlot
let lastAck

function optionalColor(value) {
  return value === undefined || scheduleColor(value, null) !== null
}

function optionalFlag(value) {
  return value === undefined || typeof value === 'boolean'
}

function validChanges(changes) {
  return changes === undefined || Array.isArray(changes) && changes.length <= 30 && changes.every(change =>
    change && ['replacement', 'room', 'cancelled', 'home'].includes(change.kind) &&
    Number.isInteger(change.from) && Number.isInteger(change.to) &&
    change.from >= 1 && change.from <= change.to && change.to <= 30 &&
    (change.kind === 'cancelled' || change.from === change.to))
}

function validEditFields(lesson, day) {
  if (lesson.extraEdit !== undefined) {
    const ref = lesson.extraEdit
    return day.extraEditable === true && lesson.extra === true && lesson.editId === undefined &&
      lesson.repeat === undefined && lesson.extraEditId === undefined && lesson.extraRepeat === undefined &&
      ref && Object.keys(ref).length === 2 && validExtraRef(ref.id, ref.repeat)
  }
  if (lesson.extraEditId !== undefined) {
    return !!day.editable && lesson.extra === true && lesson.editId === undefined && lesson.repeat === undefined &&
      validExtraRef(lesson.extraEditId, lesson.extraRepeat)
  }
  if (lesson.extraRepeat !== undefined) return false
  if (lesson.editId === undefined) return lesson.repeat === undefined
  return !!day.editable && !lesson.extra && typeof lesson.editId === 'string' && /^[1-9][0-9]{0,18}$/.test(lesson.editId) &&
    ['WEEKLY', 'WEEK_A', 'WEEK_B'].includes(lesson.repeat)
}

function validExtraRef(id, repeat) {
  return typeof id === 'string' && /^[1-9][0-9]{0,18}$/.test(id) && ['ONCE', 'WEEKLY', 'FORTNIGHTLY'].includes(repeat)
}

function checksum(text) {
  let hash = 0x811c9dc5
  for (let i = 0; i < text.length; i++) hash = Math.imul(hash ^ text.charCodeAt(i), 0x01000193)
  return (hash >>> 0).toString(16).padStart(8, '0')
}

function nextDay(date, offset) {
  if (typeof date !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(date)) return ''
  const ms = Date.parse(date + 'T00:00:00Z')
  if (!Number.isFinite(ms) || new Date(ms).toISOString().slice(0, 10) !== date) return ''
  return new Date(ms + offset * 86400000).toISOString().slice(0, 10)
}

function document(body) {
  if (typeof body !== 'string' || body.length > MAX_CHARS) return null
  let value
  try { value = JSON.parse(body) } catch (_) { return null }
  if (!value || !nextDay(value.date, 0) || typeof value.timezone !== 'string' ||
      !/^[A-Za-z0-9_+/:.-]{1,80}$/.test(value.timezone) || !optionalColor(value.accent) ||
      !validAppearance(value.appearance) || !validStudy(value.study) || !optionalFlag(value.scheduleEdit) || !optionalFlag(value.extraDelete) ||
      !Array.isArray(value.days) || value.days.length !== 7) return null
  for (let i = 0; i < 7; i++) {
    const day = value.days[i]
    if (!day || day.date !== nextDay(value.date, i) || !Array.isArray(day.lessons) ||
        day.lessons.length > MAX_LESSONS_PER_DAY || !optionalFlag(day.closed) || !validChanges(day.changes) ||
        !optionalFlag(day.editable) || !optionalFlag(day.extraEditable) ||
        (day.editLock !== undefined && !['closed', 'bells', 'changes'].includes(day.editLock)) ||
        (day.extraEditable && (day.closed || !['bells', 'changes'].includes(day.editLock) || value.scheduleEdit === false)) ||
        (day.editable && (day.closed || day.editLock || value.scheduleEdit === false))) return null
    let prev = -1
    for (let j = 0; j < day.lessons.length; j++) {
      const lesson = day.lessons[j]
      if (!lesson || lesson.number !== j + 1 || !Number.isInteger(lesson.start) ||
          !Number.isInteger(lesson.end) || lesson.start < 0 || lesson.start < prev ||
          lesson.end <= lesson.start || lesson.end > 1440 ||
          typeof lesson.subject !== 'string' || !lesson.subject.trim() || lesson.subject.length > 40 ||
          typeof lesson.room !== 'string' || lesson.room.length > 16 ||
          !optionalColor(lesson.color) || !optionalFlag(lesson.extra) || !validEditFields(lesson, day) ||
          (lesson.change !== undefined && !['replacement', 'room'].includes(lesson.change)) ||
          !optionalFlag(lesson.approxStart) || !optionalFlag(lesson.approxEnd)) return null
      prev = lesson.start
    }
  }
  return value
}

function decodeSaved(raw) {
  if (typeof raw !== 'string' || raw.length > MAX_ENVELOPE_CHARS) return null
  try {
    const saved = JSON.parse(raw)
    if (!saved || !Number.isSafeInteger(saved.revision) || saved.revision <= 0 ||
        typeof saved.body !== 'string' || saved.body.length > MAX_CHARS || checksum(saved.body) !== saved.checksum) return null
    const value = document(saved.body)
    if (value && value.study === undefined && saved.cachedStudy !== undefined && validStudy(saved.cachedStudy)) {
      value.study = saved.cachedStudy
    }
    return value ? { ...saved, value } : null
  } catch (_) { return null }
}

let scheduleCache
const scheduleReads = new Map()
const SCHEDULE_READ_DEADLINE_MS = 900

function peekSavedSchedule(app) {
  const local = scheduleCache && scheduleCache.snapshot
  const shared = app && app.$def && app.$def.wearScheduleSnapshot
  return shared && (!local || shared.revision >= local.revision) ? shared : local || null
}

function rememberSchedule(app, snapshot) {
  const scope = app && app.$def
  if (!scope || !snapshot) return
  const current = scope.wearScheduleSnapshot
  if (!current || snapshot.revision >= current.revision) scope.wearScheduleSnapshot = snapshot
}

// A slow Vela storage read may still be valid after the UI deadline. Only
// visible read-only consumers opt in; transport still initializes exactly once.
function readSavedSchedule(storage, callback, onLateSnapshot) {
  if (scheduleCache && scheduleCache.storage === storage) {
    callback(scheduleCache.snapshot, false)
    return
  }
  const active = scheduleReads.get(storage)
  const waiter = { callback, onLateSnapshot }
  if (active) {
    active.push(waiter)
    return
  }
  const callbacks = [waiter]
  scheduleReads.set(storage, callbacks)
  let late = null
  let releaseLate = null
  const timer = setTimeout(() => {
    if (scheduleReads.get(storage) !== callbacks) return
    scheduleReads.delete(storage)
    late = callbacks.map(item => item.onLateSnapshot).filter(handler => typeof handler === 'function')
    if (late.length) releaseLate = setTimeout(() => { late = null }, 3000)
    report(null, false)
  }, SCHEDULE_READ_DEADLINE_MS)
  function report(snapshot, missing) {
    callbacks.splice(0).forEach(item => {
      try { item.callback(snapshot, missing) } catch (_) {}
    })
  }
  function finish(raw) {
    if (scheduleReads.get(storage) !== callbacks) {
      if (!late) return
      const listeners = late
      clearTimeout(releaseLate)
      late = null
      const snapshot = decodeSaved(raw)
      if (!snapshot) return
      const cached = scheduleCache && scheduleCache.snapshot
      // A late disk read cannot move any newer in-memory schedule backwards.
      if (!cached || (scheduleCache.storage === storage && cached.revision < snapshot.revision)) {
        scheduleCache = { storage, snapshot }
      }
      const latest = scheduleCache && scheduleCache.storage === storage ? scheduleCache.snapshot : snapshot
      listeners.forEach(listener => { try { listener(latest) } catch (_) {} })
      return
    }
    scheduleReads.delete(storage)
    clearTimeout(timer)
    const snapshot = decodeSaved(raw)
    if (snapshot && (!scheduleCache || scheduleCache.storage !== storage ||
        scheduleCache.snapshot.revision <= snapshot.revision)) {
      scheduleCache = { storage, snapshot }
    }
    const latest = scheduleCache && scheduleCache.storage === storage ? scheduleCache.snapshot : null
    report(latest, !latest && raw === '')
  }
  try {
    storage.get({ key: SNAPSHOT_KEY, default: '', success: finish, fail: () => finish(null) })
  } catch (_) { finish(null) }
}

const SCHEDULE = { part: 'SCHEDULE_PART', ack: 'SCHEDULE_ACK', key: SNAPSHOT_KEY,
  maxChars: MAX_CHARS, maxParts: MAX_PARTS, parse: document }
const STUDY = { part: 'STUDY_PART', ack: 'STUDY_ACK', key: STUDY_KEY,
  maxChars: MAX_SHELF_CHARS, maxParts: STUDY_MAX_PARTS, parse: studyDocument }

function studyDocument(body) {
  try {
    const shelf = JSON.parse(body)
    return Array.isArray(shelf) && validStudy(shelf) ? shelf : null
  } catch (_) { return null }
}

function decodeSavedStudy(raw) {
  if (typeof raw !== 'string' || raw.length > MAX_SHELF_CHARS * 2 + 150) return null
  try {
    const saved = JSON.parse(raw)
    if (!saved || !Number.isSafeInteger(saved.revision) || saved.revision <= 0 ||
        typeof saved.body !== 'string' || saved.body.length > MAX_SHELF_CHARS || checksum(saved.body) !== saved.checksum) return null
    const value = studyDocument(saved.body)
    return value ? { ...saved, value } : null
  } catch (_) { return null }
}

function readSavedStudy(storage, callback) {
  try {
    storage.get({ key: STUDY_KEY, success: raw => callback(decodeSavedStudy(raw)), fail: () => callback(null) })
  } catch (_) { callback(null) }
}

function decodePart(raw, protocol = SCHEDULE) {
  if (typeof raw !== 'string' || raw.length > 800) return null
  let part
  try { part = JSON.parse(raw) } catch (_) { return null }
  return part && part.schemaVersion === 1 && part.messageType === protocol.part &&
    typeof part.messageId === 'string' && /^[0-9a-f-]{36}$/.test(part.messageId) &&
    Number.isSafeInteger(part.revision) && part.revision > 0 &&
    Number.isInteger(part.count) && part.count >= 1 && part.count <= protocol.maxParts &&
    Number.isInteger(part.index) && part.index >= 0 && part.index < part.count &&
    typeof part.checksum === 'string' && /^[0-9a-f]{8}$/.test(part.checksum) &&
    typeof part.payload === 'string' && part.payload.length >= 1 && part.payload.length <= CHUNK_CHARS ? part : null
}

function receiver(storage, acknowledge, saved, now = Date.now, protocol = SCHEDULE) {
  let pending = null
  let cleanup = null
  let writing = false
  let active = true

  function discard() {
    if (cleanup !== null) clearTimeout(cleanup)
    cleanup = null
    pending = null
  }

  function ack(part) {
    if (active) acknowledge({ schemaVersion: 1, messageType: protocol.ack, messageId: part.messageId,
      revision: part.revision, checksum: part.checksum }, saved)
  }

  return {
    stop() { active = false; discard() },
    packet(raw) {
      if (!active || writing) return
      const part = decodePart(raw, protocol)
      if (!part || (saved && part.revision < saved.revision)) return
      if (saved && part.revision === saved.revision) {
        if (part.checksum === saved.checksum && part.index === part.count - 1) ack(part)
        return
      }
      const stamp = now()
      if (pending && (stamp < pending.progress ||
          (protocol === SCHEDULE
            ? stamp - pending.progress > PART_IDLE_MS || stamp - pending.started >= SCHEDULE_WINDOW_MS
            : stamp - pending.started > PART_IDLE_MS))) discard()
      if (!pending || pending.id !== part.messageId) {
        if (part.index !== 0 || (pending && pending.revision > part.revision)) return
        discard()
        pending = { id: part.messageId, revision: part.revision, checksum: part.checksum, started: stamp, progress: stamp,
          parts: new Array(part.count), seen: 0, total: 0 }
        if (protocol === SCHEDULE && part.count > 1) {
          const assembly = pending
          cleanup = setTimeout(() => { if (pending === assembly) discard() }, SCHEDULE_WINDOW_MS)
        }
      }
      if (pending.revision !== part.revision || pending.checksum !== part.checksum || pending.parts.length !== part.count) return
      const existing = pending.parts[part.index]
      if (existing !== undefined) {
        if (existing !== part.payload) discard()
        return
      }
      pending.progress = stamp
      pending.parts[part.index] = part.payload
      pending.total += part.payload.length
      pending.seen++
      if (pending.total > protocol.maxChars) { discard(); return }
      if (pending.seen !== part.count) return
      const body = pending.parts.join('')
      discard()
      if (checksum(body) !== part.checksum) return
      const value = protocol.parse(body)
      if (!value) return
      writing = true
      const next = { revision: part.revision, checksum: part.checksum, body }
      if (protocol === SCHEDULE && value.study === undefined && saved && saved.value.study !== undefined) {
        next.cachedStudy = saved.value.study
        value.study = next.cachedStudy
      }
      const serialized = JSON.stringify(next)
      try {
        storage.set({
          key: protocol.key, value: serialized,
          success() {
            const snapshot = { ...next, value }
            if (protocol === SCHEDULE) {
              scheduleCache = { storage, snapshot }
            }
            saved = snapshot
            writing = false
            try {
              ack(part)
            } finally {
              if (protocol === SCHEDULE) rememberWearAppearance(storage, snapshot)
            }
          },
          fail() { writing = false }
        })
      } catch (_) { writing = false }
    }
  }
}

function openScheduleLink(storage, loadInterconnect, report, requestStudy = false, onCachedSchedule = () => {}, automatic = false) {
  let active = true
  let slot
  let enabled = false
  let enabling = false
  let attachRetry = null
  let retried = false
  let saved = null
  let shelf = null
  let ackAttempt
  let ackTimer

  function render(state) {
    if (!active) return
    const ack = saved && lastAck && saved.revision === lastAck.revision && saved.checksum === lastAck.checksum
      ? lastAck.result : null
    report(saved, enabled, state, ack, shelf)
  }

  function clearAckTimer() {
    if (ackTimer !== undefined) clearTimeout(ackTimer)
    ackTimer = undefined
  }

  function retireAck() {
    clearAckTimer()
    if (ackAttempt && ackAttempt.result.state === 'pending') ackAttempt.result = { state: 'unreported' }
  }

  function acknowledge(data, snapshot, connection) {
    if (!active || scheduleSlot !== slot) return
    saved = snapshot
    retireAck()
    const attempt = { revision: data.revision, checksum: data.checksum, result: { state: 'pending' } }
    ackAttempt = attempt
    lastAck = attempt
    let sendReturned = false

    function finish(state, code) {
      if (!active || scheduleSlot !== slot || ackAttempt !== attempt || attempt.result.state !== 'pending') return
      clearAckTimer()
      attempt.result = code === undefined ? { state } : { state, code }
      if (sendReturned) render('saved')
    }

    try {
      connection.send({
        data,
        success: () => finish('sent'),
        fail: (detail, code) => finish('failed', readXmsCode(detail, code))
      })
    } catch (_) {
      finish('threw')
    }
    sendReturned = true
    if (attempt.result.state === 'pending') ackTimer = setTimeout(() => finish('unreported'), ACK_TIMEOUT_MS)
    render('saved')
  }

  function attach() {
    if (!active || !enabled || slot) return
    let channel
    let shelfChannel
    try {
      const connection = loadInterconnect().instance()
      if (!connection || typeof connection.send !== 'function') throw new Error()
      channel = receiver(storage, (data, snapshot) => acknowledge(data, snapshot, connection), saved)
      shelfChannel = receiver(storage, (data, snapshot) => {
        if (!active || scheduleSlot !== slot) return
        shelf = snapshot
        sendObject(connection, data)
        render(saved ? 'saved' : 'waiting')
      }, shelf, Date.now, STUDY)
      const onMessage = event => {
        if (!active || scheduleSlot !== slot) return
        const raw = event && event.data
        if (decodePart(raw, STUDY)) shelfChannel.packet(raw)
        else channel.packet(raw)
      }
      const onOpen = () => { if (active && scheduleSlot === slot) sendStudyReady(connection) }
      connection.onmessage = onMessage
      if (requestStudy) connection.onopen = onOpen
      slot = { connection, channel, shelfChannel, onMessage, onOpen }
      scheduleSlot = slot
      render(saved ? 'saved' : 'waiting')
      if (requestStudy) sendStudyReady(connection)
    } catch (_) {
      if (channel) channel.stop()
      if (shelfChannel) shelfChannel.stop()
      render('failed')
      if (automatic && !retried && active) {
        retried = true
        attachRetry = setTimeout(() => { attachRetry = null; attach() }, 2000)
      }
    }
  }

  function readFlag() {
    try {
      storage.get({ key: ENABLE_KEY, default: '',
        success(raw) {
          if (!active || enabling || enabled) return
          enabled = raw === 'yes'
          if (enabled) attach()
          else if (automatic) enable()
          else render('off')
        },
        fail() { if (!enabling && !enabled) render('failed') }
      })
    } catch (_) { render('failed') }
  }
  function enable() {
    if (!active || enabling) return
    if (enabled) { attach(); return }
    enabling = true
    render('loading')
    function failed() { enabling = false; render('failed') }
    try {
      storage.set({ key: ENABLE_KEY, value: 'yes',
        success() {
          enabling = false
          if (active) { enabled = true; attach() }
        },
        fail: failed
      })
    } catch (_) { failed() }
  }

  readSavedSchedule(storage, snapshot => {
    if (!active) return
    saved = snapshot
    onCachedSchedule(saved)
    readSavedStudy(storage, snapshot => {
      if (!active) return
      shelf = snapshot
      readFlag()
    })
  })
  return {
    enable,
    stop() {
      active = false
      if (attachRetry !== null) clearTimeout(attachRetry)
      retireAck()
      if (slot) {
        slot.channel.stop()
        slot.shelfChannel.stop()
        // A new page may already be listening through another hub wrapper or
        // the same native object. Remove our own handlers, never its replacements.
        const { connection, onMessage, onOpen } = slot
        try { if (connection.onmessage === onMessage) connection.onmessage = null } catch (_) {}
        try { if (requestStudy && connection.onopen === onOpen) connection.onopen = null } catch (_) {}
        if (scheduleSlot === slot) scheduleSlot = null
      }
    }
  }
}

function sendObject(connection, data) {
  try { connection.send({ data, success() {}, fail() {} }) } catch (_) {}
}

function sendStudyReady(connection) {
  sendObject(connection, { schemaVersion: 1, messageType: 'STUDY_READY' })
}

function openScheduleReceiver(storage, connection, report = () => {}) {
  let active = true
  const timetable = { channel: null, queued: [], protocol: SCHEDULE }
  const shelf = { channel: null, queued: [], protocol: STUDY }
  function open(lane, saved) {
    if (!active || !lane.queued) return
    lane.channel = receiver(storage, (data, snapshot) => {
      sendObject(connection, data)
      if (lane === timetable) report(snapshot)
    }, saved, Date.now, lane.protocol)
    const frames = lane.queued
    lane.queued = null
    if (lane === timetable && saved) report(saved)
    frames.forEach(frame => lane.channel.packet(frame))
  }
  function disabled() { timetable.queued = null; shelf.queued = null }
  try {
    storage.get({ key: ENABLE_KEY, default: '',
      success(enabled) {
        if (!active) return
        if (enabled !== 'yes') { disabled(); return }
        readSavedSchedule(storage, saved => open(timetable, saved))
        readSavedStudy(storage, saved => open(shelf, saved))
      },
      fail: disabled
    })
  } catch (_) { disabled() }
  return {
    packet(raw) {
      const lane = decodePart(raw, STUDY) ? shelf : timetable
      if (lane.channel) lane.channel.packet(raw)
      else if (lane.queued && lane.queued.length < lane.protocol.maxParts && decodePart(raw, lane.protocol)) lane.queued.push(raw)
    },
    stop() {
      active = false
      disabled()
      if (timetable.channel) timetable.channel.stop()
      if (shelf.channel) shelf.channel.stop()
    }
  }
}

module.exports = { checksum, decodeSaved, decodeSavedStudy, readSavedSchedule, peekSavedSchedule, rememberSchedule, receiver,
  openScheduleLink, openScheduleReceiver, scheduleColor }
