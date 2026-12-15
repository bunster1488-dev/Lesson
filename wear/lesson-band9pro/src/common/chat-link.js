const { ACTIONS, MAX_QUESTION_LENGTH, createChatState, fitsUtf8, validQuestionDraft } = require('./chat-data')
const { openScheduleReceiver } = require('./schedule-link')

const MAX_BYTES = 800
const RETRIES = [950, 2750]
const WAIT_MS = 200000
const DISPLAY_MS = 120000
const OPEN = 'OPEN'
const CUSTOM = 'CUSTOM'
const MODEL_LIST = 'MODEL_LIST'
const MODEL_SELECT = 'MODEL_SELECT'
const NETWORK_HELP = 'NETWORK_HELP'
const REQUEST_ACTIONS = ACTIONS.concat(MODEL_LIST, NETWORK_HELP)
const KNOWN_ACTIONS = REQUEST_ACTIONS.concat('CURRENT_LESSON', 'NEXT_HOMEWORK', 'STUDY_PACK', 'PLAN_TODAY')
const REQUEST_MS = 24 * 60 * 60 * 1000
const MAX_QUEUE = 5
const MAX_HISTORY = 5
const MAX_SAVED_BYTES = 12288
const BACKOFF = [2500, 5000, 10000, 20000, 30000, 60000, 60000, 60000]
const CHAT_KEY = 'lesson-wear-chat-v1'
const TERMINAL = ['DISABLED', 'BUSY', 'CONTEXT_CHANGED', 'NEED_CONTEXT', 'NO_MODEL', 'CANCELLED', 'TIMEOUT', 'FAILED', 'INTERRUPTED']
const KINDS = ['ANSWER', 'CONTEXT', 'QUIZ', 'CARD', 'EVALUATION', 'SHARED', 'MODELS']
const requestId = /^[0-9]{13}-[a-f0-9]{16}$/
const sharedId = /^p-[a-f0-9-]{36}$/

function supportedLanguage(value) { return ['en', 'ru', 'ro'].includes(value) }

// Lesson 8.94 already sends these fixed, localized replies to an OPEN request.
// Read them only on the matched handshake. Chat messages never select the interface language.
function readyLanguage(text) {
  if (text === 'Lesson готов') return 'ru'
  if (text === 'Lesson este gata') return 'ro'
  if (text === 'Lesson is ready') return 'en'
  return null
}

function exactKeys(value, expected) {
  return Object.keys(value).length === expected.length && expected.every(key => Object.prototype.hasOwnProperty.call(value, key))
}

function shortText(value, limit) {
  return fitsUtf8(value, limit * 4) && value.length <= limit && value.trim().length > 0 &&
    !/[\u0000-\u001f\u007f-\u009f]/.test(value)
}

function validSourceUrl(value) {
  return typeof value === 'string' && value.length <= 250 &&
    /^https:\/\/[a-z0-9][a-z0-9.-]*(?::[0-9]{1,5})?(?:[/?#][!-~]*)?$/i.test(value) && !/[<>"\\]/.test(value)
}

function validThreadId(id) { return typeof id === 'string' && requestId.test(id) }

function correlationKey(id, threadId) {
  return threadId ? id + '/' + threadId : id
}

function validCorrelationKey(key) {
  if (typeof key !== 'string') return false
  const parts = key.split('/')
  if (parts.length === 1) return requestId.test(key) || sharedId.test(key)
  return parts.length === 2 && parts.every(validThreadId)
}

function decodeChatPacket(raw) {
  if (!fitsUtf8(raw, MAX_BYTES)) return null
  let value
  try { value = JSON.parse(raw) } catch (_) { return null }
  if (!value || typeof value !== 'object' || Array.isArray(value) || value.schemaVersion !== 1 ||
      !Number.isSafeInteger(value.selectionId) || value.selectionId <= 0 ||
      !Number.isSafeInteger(value.timestamp) || value.timestamp <= 0) return null
  const { messageType, messageId, requestId: id, selectionId, status, kind, threadId } = value
  const keys = ['schemaVersion', 'messageType', 'messageId', 'selectionId', 'timestamp']
  if (threadId !== undefined) {
    if (!validThreadId(threadId) || messageType === 'CHAT_CONTEXT' || kind === 'SHARED') return null
    keys.push('threadId')
  }
  if (messageType === 'CHAT_CONTEXT') {
    if (messageId !== messageType + '-' + selectionId || typeof value.enabled !== 'boolean' ||
        !exactKeys(value, keys.concat('enabled'))) return null
  } else if (messageType === 'CHAT_STATUS') {
    if (typeof id !== 'string' || !requestId.test(id) || messageId !== messageType + '-' + id + '-' + status ||
        !exactKeys(value, keys.concat('requestId', 'status')) || !TERMINAL.concat('QUEUED', 'RUNNING').includes(status)) return null
  } else if (messageType === 'CHAT_RESPONSE') {
    if (typeof id !== 'string' || !(kind === 'SHARED' ? sharedId : requestId).test(id) || messageId !== messageType + '-' + id ||
        !KINDS.includes(kind) || !shortText(value.text, 512) || typeof value.moreOnPhone !== 'boolean') return null
    const responseKeys = keys.concat('requestId', 'kind', 'text', 'moreOnPhone')
    if (value.bookToken !== undefined || value.bookPage !== undefined) {
      if (kind !== 'ANSWER' || typeof value.bookToken !== 'string' ||
          !/^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/.test(value.bookToken) ||
          !Number.isInteger(value.bookPage) || value.bookPage < 1) return null
      responseKeys.push('bookToken', 'bookPage')
    }
    if (value.sourceTitle !== undefined || value.sourceUrl !== undefined) {
      if (kind !== 'ANSWER' || !shortText(value.sourceTitle, 48) || !validSourceUrl(value.sourceUrl)) return null
      responseKeys.push('sourceTitle', 'sourceUrl')
    }
    if (kind === 'QUIZ' || kind === 'MODELS') {
      responseKeys.push('choices')
      if (!Array.isArray(value.choices) || value.choices.length < (kind === 'QUIZ' ? 2 : 1) || value.choices.length > 4 ||
          !value.choices.every(choice => shortText(choice, 32)) || new Set(value.choices).size !== value.choices.length) return null
    }
    if (kind === 'CARD') {
      responseKeys.push('cardBack')
      if (!shortText(value.cardBack, 120)) return null
    }
    if (!exactKeys(value, responseKeys)) return null
  } else return null

  const strings = /"(?:[^"\\]|\\.)*"/g
  const found = new Set()
  let token
  while ((token = strings.exec(raw))) {
    if (!/^\s*:/.test(raw.slice(strings.lastIndex))) continue
    const key = JSON.parse(token[0])
    if (found.has(key)) return null
    found.add(key)
  }
  return value
}

function nextId(now, random) {
  function half() { return Math.floor(random() * 0x100000000).toString(16).padStart(8, '0') }
  return String(now) + '-' + half() + half()
}

function outgoing(type, id, fields, now) {
  return { schemaVersion: 1, messageType: type, messageId: type + '-' + id, requestId: id, timestamp: now, ...fields }
}

function createChatStore(storage, channel = { queue: [], busy: false }) {
  const queue = channel.queue
  function flush() {
    if (channel.busy || !queue.length) return
    channel.busy = true
    queue.shift()(() => { channel.busy = false; flush() })
  }
  function enqueue(run, callback) {
    queue.push(next => {
      let done = false
      function finish(success, value) {
        if (done) return
        done = true
        try { callback(success, value) } finally { next() }
      }
      try { run(finish) } catch (_) { finish(false) }
    })
    flush()
  }
  return {
    read(callback) {
      // A hidden page may never receive its storage callback. Release only
      // this read: a prior write still owns its slot until it actually finishes.
      let release
      enqueue(done => {
        if (!callback) return done(false)
        release = done
        storage.get({ key: CHAT_KEY, default: '', success: raw => done(true, raw), fail: () => done(false) })
      }, (ok, value) => {
        release = null
        const notify = callback
        callback = null
        if (notify) notify(ok, value)
      })
      if (callback) return () => {
        callback = null
        if (release) release(false)
      }
    },
    write(snapshot, callback) {
      const value = JSON.stringify(snapshot)
      if (!fitsUtf8(value, MAX_SAVED_BYTES)) return callback(false)
      enqueue(done => storage.set({ key: CHAT_KEY, value, success: () => done(true), fail: () => done(false) }), callback)
    }
  }
}

// Serialize across page handoff, not across an obsolete native storage handle.
// Each operation still closes over the wrapper supplied by its own page.
const appChannel = { queue: [], busy: false }

function sharedChatStore(storage) {
  return createChatStore(storage, appChannel)
}

function openQueuedChat(loadInterconnect, storage) {
  return openChatLink(loadInterconnect, createChatState(), () => {}, {
    chatStore: sharedChatStore(storage), pendingOnly: true
  })
}

function validSelection(value) { return Number.isSafeInteger(value) && value > 0 }

function validChoice(value) { return Number.isInteger(value) && value >= 0 && value <= 3 }

function validPending(pending, now) {
  if (!pending || !validThreadId(pending.id) || typeof pending.cancel !== 'boolean' ||
      (pending.threadId !== undefined && !validThreadId(pending.threadId)) ||
      (pending.selection !== null && !validSelection(pending.selection))) return false
  const age = now - Number(pending.id.slice(0, 13))
  const { fields } = pending
  if (age < -300000 || age >= REQUEST_MS || !fields || typeof fields !== 'object') return false
  if (pending.type === 'CHAT_REQUEST') {
    if (fields.action === CUSTOM) {
      return !!pending.threadId && exactKeys(fields, ['action', 'text']) && validQuestionDraft(fields.text) &&
        fields.text.length > 0 && fields.text === fields.text.trim()
    }
    if (fields.action === MODEL_SELECT) {
      return pending.selection !== null && exactKeys(fields, ['action', 'listId', 'choice']) &&
        validThreadId(fields.listId) && validChoice(fields.choice)
    }
    return exactKeys(fields, ['action']) && KNOWN_ACTIONS.includes(fields.action)
  }
  return pending.type === 'QUIZ_ANSWER' && pending.selection !== null && exactKeys(fields, ['quizId', 'choice']) &&
    validThreadId(fields.quizId) && validChoice(fields.choice)
}

function freshReceipt(receipt, now, selection, threadId) {
  if (!receipt || !Number.isSafeInteger(receipt.receivedAt) || receipt.receivedAt > now ||
      now - receipt.receivedAt >= DISPLAY_MS || !receipt.frame) return false
  const frame = decodeChatPacket(JSON.stringify(receipt.frame))
  return !!frame && frame.selectionId === selection && (frame.threadId || null) === threadId && (frame.messageType === 'CHAT_RESPONSE' ||
    (frame.messageType === 'CHAT_STATUS' && TERMINAL.includes(frame.status)))
}

function snapshot(state, now) {
  const { selection, threadId, pending, waiting, history, receipt, sharedReceipt, completed, phoneLanguage } = state
  return {
    queueVersion: 2, selection, threadId, pending, waiting, history, completed, phoneLanguage,
    receipt: freshReceipt(receipt, now, selection, threadId) ? receipt : null,
    sharedReceipt: freshReceipt(sharedReceipt, now, selection, null) ? sharedReceipt : null
  }
}

function decodeSnapshot(raw, now) {
  const next = createChatState()
  if (!fitsUtf8(raw, MAX_SAVED_BYTES)) return next
  try {
    const stored = JSON.parse(raw)
    if (validSelection(stored.selection)) next.selection = stored.selection
    if (supportedLanguage(stored.phoneLanguage)) next.phoneLanguage = stored.phoneLanguage
    if (validThreadId(stored.threadId)) next.threadId = stored.threadId
    if (validPending(stored.pending, now) && (stored.queueVersion === 2 || (stored.pending.threadId || null) === next.threadId) &&
        (stored.pending.selection === null || stored.pending.selection === next.selection)) {
      next.pending = stored.pending
    }
    if (stored.queueVersion === 2 && Array.isArray(stored.waiting)) {
      const ids = new Set(next.pending ? [next.pending.id] : [])
      next.waiting = stored.waiting.slice(0, MAX_QUEUE - 1).filter(entry => {
        if (!validPending(entry, now) || !canQueue(entry.type, entry.fields) || entry.selection !== null ||
            entry.cancel || ids.has(entry.id)) return false
        ids.add(entry.id)
        return true
      })
    }
    if (stored.queueVersion === 2 && Array.isArray(stored.history)) {
      next.history = stored.history.slice(0, MAX_HISTORY).filter(entry => entry && validThreadId(entry.id) &&
        (entry.threadId === undefined || validThreadId(entry.threadId)) && Number.isSafeInteger(entry.finishedAt) &&
        (!entry.question || validQuestionDraft(entry.question)) &&
        (!entry.answer || shortText(entry.answer, 512)) && (!entry.sourceUrl || validSourceUrl(entry.sourceUrl)) && typeof entry.status === 'string' &&
        TERMINAL.concat('ANSWERED', 'EXPIRED').includes(entry.status))
    }
    const oldShared = stored.receipt && stored.receipt.frame && stored.receipt.frame.kind === 'SHARED'
    if (!oldShared && freshReceipt(stored.receipt, now, next.selection, next.threadId)) next.receipt = stored.receipt
    const sharedReceipt = stored.sharedReceipt || (oldShared ? stored.receipt : null)
    if (freshReceipt(sharedReceipt, now, next.selection, null) && sharedReceipt.frame.kind === 'SHARED') {
      next.sharedReceipt = sharedReceipt
    }
    if (Array.isArray(stored.completed)) {
      next.completed = stored.completed.filter(validCorrelationKey).slice(-16)
    }
  } catch (_) {}
  return next
}

function canQueue(type, fields) {
  return type === 'CHAT_REQUEST' && (fields.action === CUSTOM || ACTIONS.includes(fields.action))
}

function record(history, pending, now, status, frame = null) {
  if (!pending || !canQueue(pending.type, pending.fields)) return history
  const item = {
    id: pending.id, threadId: pending.threadId, question: pending.fields.text || '', action: pending.fields.action,
    attempts: pending.attempts || 0, deliveredAt: pending.deliveredAt || (frame ? now : null), finishedAt: now,
    status, answerId: frame && frame.messageType === 'CHAT_RESPONSE' ? frame.requestId : null,
    answer: frame && frame.messageType === 'CHAT_RESPONSE' ? frame.text : '',
    sourceUrl: frame && frame.sourceUrl || ''
  }
  return [item].concat(history.filter(entry => entry.id !== item.id)).slice(0, MAX_HISTORY)
}

function openChatLink(loadInterconnect, state, report, options = {}) {
  const now = options.now || Date.now
  const random = options.random || Math.random
  const setTimer = options.setTimer || setTimeout
  const clearTimer = options.clearTimer || clearTimeout
  const store = options.chatStore
  let cancelRead
  let connection
  let schedule
  let active = true
  let locked = false
  let confirmed = false
  let linkGeneration = 0
  let observedSelection = 0
  let blockedSelection = 0
  let refreshLanguageAfterPending = false
  let probe = null
  let retryCount = 0
  let timers = []
  let displayTimer
  let sharedTimer
  let expiryTimer
  const inbox = []

  function update() { if (active) report(state) }

  function clearAttempts() {
    timers.forEach(clearTimer)
    timers = []
  }

  function hideReply() {
    if (displayTimer !== undefined) clearTimer(displayTimer)
    displayTimer = undefined
    state.reply = null
  }

  function hideShared() {
    if (sharedTimer !== undefined) clearTimer(sharedTimer)
    sharedTimer = undefined
    state.shared = null
  }

  function hide() {
    hideReply()
    hideShared()
  }

  function canShow() {
    return confirmed && state.selection >= observedSelection && state.selection !== blockedSelection
  }

  function showReply() {
    hideReply()
    if (!canShow() || !freshReceipt(state.receipt, now(), state.selection, state.threadId)) return
    const { frame, receivedAt } = state.receipt
    if (frame.messageType === 'CHAT_STATUS') {
      if (!state.pending) state.status = frame.status
    } else state.reply = frame
    displayTimer = setTimer(() => {
      hideReply()
      update()
      if (!locked) commit({ receipt: null })
    }, Math.max(1, DISPLAY_MS - (now() - receivedAt)))
  }

  function showShared() {
    hideShared()
    if (!canShow() || !freshReceipt(state.sharedReceipt, now(), state.selection, null)) return
    const { frame, receivedAt } = state.sharedReceipt
    state.shared = frame
    sharedTimer = setTimer(() => {
      hideShared()
      update()
      if (!locked) commit({ sharedReceipt: null })
    }, Math.max(1, DISPLAY_MS - (now() - receivedAt)))
  }

  function showReceipts() {
    showReply()
    showShared()
  }

  function expirePending() {
    if (expiryTimer !== undefined) clearTimer(expiryTimer)
    expiryTimer = undefined
    const pending = state.pending
    if (!active || !pending) return
    const remaining = REQUEST_MS - (now() - Number(pending.id.slice(0, 13)))
    if (remaining > 0 && validPending(pending, now())) {
      expiryTimer = setTimer(expirePending, remaining)
    } else if (locked) {
      expiryTimer = setTimer(expirePending, 1000)
    } else {
      clearAttempts()
      commit({ pending: null, history: record(state.history, pending, now(), 'EXPIRED') }, () => {
        state.status = 'EXPIRED'
        promote()
      })
    }
  }

  function completeId(completed, key) {
    return completed.includes(key) ? completed : completed.concat(key).slice(-16)
  }

  function drain() {
    while (!locked && inbox.length) {
      const queued = inbox.shift()
      handleFrame(queued.frame, queued.generation)
    }
  }

  function commit(change, after = () => {}) {
    locked = true
    const next = snapshot({ ...state, ...change }, now())
    const done = success => {
      if (!active) return
      locked = false
      if (success) {
        Object.assign(state, next)
        after()
      } else {
        state.status = 'STORAGE_ERROR'
        if (state.ready) scheduleRetry()
        else if (retryCount < BACKOFF.length) timers.push(setTimer(open, BACKOFF[retryCount++]))
      }
      update()
      drain()
    }
    if (store) store.write(next, done)
    else done(true)
  }

  function send(type, id, selection, threadId, fields = {}) {
    if (!connection || !active) return
    const scoped = { ...fields }
    if (selection !== null) scoped.selectionId = selection
    if (threadId !== undefined) scoped.threadId = threadId
    const data = outgoing(type, id, scoped, Math.max(now(), Number(id.slice(0, 13)) || 0))
    if (!fitsUtf8(JSON.stringify(data), MAX_BYTES)) return
    try { connection.send({ data, success() {}, fail() {} }) } catch (_) {}
  }

  function acknowledge(frame) {
    send('CHAT_ACK', frame.requestId, frame.selectionId, frame.threadId)
  }

  function scheduleRetry() {
    clearAttempts()
    if (!active) return
    if (retryCount < BACKOFF.length) timers.push(setTimer(pump, BACKOFF[retryCount++]))
    else if (state.pending) timers.push(setTimer(pump, 300000))
  }

  function promote() {
    if (!active || locked || state.pending || !state.waiting.length) return false
    const [head, ...waiting] = state.waiting
    commit({ pending: head, waiting }, () => {
      retryCount = 0
      expirePending()
      if (state.pending && !locked) pump()
    })
    return true
  }

  function attach() {
    if (connection) return true
    try {
      const next = loadInterconnect().instance()
      if (!next || typeof next.send !== 'function') return false
      connection = next
      if (options.storage) schedule = openScheduleReceiver(options.storage, connection, options.scheduleSnapshot)
      connection.onmessage = receive
      connection.onopen = () => {
        linkGeneration++
        confirmed = false
        retryCount = 0
        pump()
      }
      connection.onclose = connection.onerror = () => {
        linkGeneration++
        confirmed = false
        hide()
        state.status = state.pending ? 'WAIT_PHONE' : 'NO_LINK'
        update()
        scheduleRetry()
      }
      return true
    } catch (_) {
      connection = null
      if (schedule) schedule.stop()
      schedule = null
      return false
    }
  }

  function pump() {
    if (!active || locked || !state.ready) return
    const pending = state.pending
    if (!pending && promote()) return
    if (pending && !validPending(pending, now())) return expirePending()
    if (probe && confirmed) {
      if (!pending) return
      // A context from this connection already confirms the phone's selection.
      // An unanswered OPEN should not block a pending user request.
      probe = null
      if (!options.pendingOnly && !state.phoneLanguage) refreshLanguageAfterPending = true
    }
    if (pending && pending.selection === null && confirmed) {
      if (pending.cancel) {
        return commit({ pending: null }, () => { state.status = 'CANCELLED'; expirePending() })
      }
      return commit({ pending: { ...pending, selection: state.selection } }, pump)
    }
    if (options.pendingOnly && !pending) return
    if (!pending && confirmed) return
    clearAttempts()
    if (!attach()) {
      state.status = pending ? 'WAIT_PHONE' : 'NO_LINK'
      update()
      scheduleRetry()
      return
    }
    const command = probe || (pending && pending.selection !== null ? pending :
      (probe = { id: nextId(now(), random), type: 'CHAT_REQUEST', selection: null, fields: { action: OPEN }, cancel: false }))
    if (command === pending) pending.attempts = (pending.attempts || 0) + 1
    state.status = command.cancel ? 'CANCELLING' : pending ? 'SENDING' : 'CONNECTING'
    function transmit() {
      if (!active || locked || (command !== state.pending && command !== probe)) return
      if (command.cancel) send('CHAT_CANCEL', command.id, command.selection, command.threadId)
      else send(command.type, command.id, command.selection, command.threadId, command.fields)
    }
    const afterWait = () => {
      confirmed = false
      state.status = state.pending ? 'WAIT_PHONE' : 'NO_LINK'
      if (command === state.pending) commit({ pending: command }, scheduleRetry)
      else { update(); scheduleRetry() }
    }
    transmit()
    if (!active || (command !== state.pending && command !== probe)) return
    RETRIES.forEach(delay => timers.push(setTimer(transmit, delay)))
    timers.push(setTimer(afterWait, 6500))
    update()
  }

  function receive(event) {
    if (!active) return
    const raw = event && event.data
    const frame = decodeChatPacket(raw)
    if (!frame) {
      if (schedule) schedule.packet(raw)
      return
    }
    const correlated = frame.messageType === 'CHAT_CONTEXT' || frame.kind === 'SHARED' ||
      matches(probe, frame) || matches(state.pending, frame)
    if (correlated && frame.selectionId >= Math.max(state.selection || 0, observedSelection)) {
      if (frame.selectionId > observedSelection) observedSelection = frame.selectionId
      if (frame.status === 'DISABLED' || (frame.messageType === 'CHAT_CONTEXT' && !frame.enabled)) {
        blockedSelection = frame.selectionId
      }
      if (frame.selectionId !== state.selection || frame.selectionId === blockedSelection) hide()
    }
    if (locked) {
      if (inbox.length < 32) inbox.push({ frame, generation: linkGeneration })
      return
    }
    handleFrame(frame, linkGeneration)
  }

  function matches(command, frame) {
    return command && command.id === frame.requestId && command.threadId === frame.threadId
  }

  function refreshLanguage() {
    if (!refreshLanguageAfterPending || state.pending || state.phoneLanguage) return false
    refreshLanguageAfterPending = false
    confirmed = false
    pump()
    return true
  }

  function handleFrame(frame, generation) {
    const wasConfirmed = confirmed
    const context = frame.messageType === 'CHAT_CONTEXT'
    const disabled = frame.status === 'DISABLED' || (context && !frame.enabled)
    const shared = frame.kind === 'SHARED'
    const final = frame.messageType === 'CHAT_RESPONSE' || TERMINAL.includes(frame.status)
    const opening = matches(probe, frame)
    const pending = state.pending
    const correlated = matches(pending, frame)
    const key = correlationKey(frame.requestId, frame.threadId)
    if (frame.selectionId < Math.max(state.selection || 0, observedSelection) ||
        (!context && !disabled && frame.selectionId === blockedSelection)) return
    if (!context && !shared && !opening && !correlated) {
      if (final && frame.selectionId === state.selection && state.completed.includes(key)) {
        acknowledge(frame)
      }
      return
    }
    if (frame.kind === 'MODELS' && (!correlated || pending.fields.action !== MODEL_LIST)) return
    const changed = state.selection !== frame.selectionId
    const retired = pending && pending.selection !== null && (pending.selection !== frame.selectionId || disabled)
    const completed = changed ? [] : state.completed
    if (changed || disabled) hide()

    if (context || retired) {
      if (retired || disabled) clearAttempts()
      if (disabled) probe = null
      return commit({
        selection: frame.selectionId,
        pending: retired ? null : pending,
        receipt: changed || disabled ? null : state.receipt,
        sharedReceipt: changed || disabled ? null : state.sharedReceipt,
        history: disabled || (changed && state.selection !== null) ? [] : state.history,
        completed: retired ? completeId(completed, correlationKey(pending.id, pending.threadId)) : completed
      }, () => {
        confirmed = !disabled && generation === linkGeneration
        retryCount = 0
        if (retired || disabled) state.status = disabled ? 'DISABLED' : 'CONTEXT_CHANGED'
        if (retired && correlated && final) acknowledge(frame)
        if (disabled) scheduleRetry()
        else if (retired && refreshLanguage()) return
        else if ((state.pending && (state.pending.selection === null || !wasConfirmed)) ||
            (!probe && state.waiting.length)) pump()
        else showReceipts()
        expirePending()
      })
    }

    if (!final) {
      if ((correlated && !pending.cancel) || opening) {
        const wasRunning = ['QUEUED', 'RUNNING'].includes(state.status)
        if (frame.status === 'RUNNING' || state.status !== 'RUNNING') state.status = frame.status
        if (!wasRunning) {
          clearAttempts()
          timers.push(setTimer(() => {
            confirmed = false
            state.status = state.pending ? 'WAIT_PHONE' : 'NO_LINK'
            update()
            scheduleRetry()
          }, WAIT_MS))
        }
        if (correlated && (!pending.deliveredAt || pending.deliveryStatus !== frame.status)) {
          commit({ pending: { ...pending, deliveredAt: pending.deliveredAt || now(), deliveryStatus: frame.status } })
        } else update()
      }
      return
    }
    if (completed.includes(key)) {
      acknowledge(frame)
      return
    }
    if (!shared) clearAttempts()
    const cancelled = correlated && pending.cancel && !disabled
    const language = opening && frame.kind === 'CONTEXT' ? readyLanguage(frame.text) : null
    let receipt = changed || disabled ? null : state.receipt
    let sharedReceipt = changed || disabled ? null : state.sharedReceipt
    if (!opening && !disabled) {
      if (shared) sharedReceipt = { frame, receivedAt: now() }
      else if (!cancelled || frame.status === 'CANCELLED') receipt = { frame, receivedAt: now() }
    }
    commit({
      selection: frame.selectionId,
      phoneLanguage: language || state.phoneLanguage,
      pending: correlated ? null : pending,
      history: correlated && !disabled ? record(changed && state.selection !== null ? [] : state.history, pending, now(),
        cancelled ? 'CANCELLED' : frame.status || 'ANSWERED', cancelled ? null : frame) : disabled || (changed && state.selection !== null) ? [] : state.history,
      receipt,
      sharedReceipt,
      completed: completeId(completed, key)
    }, () => {
      if (opening) probe = null
      confirmed = !disabled && generation === linkGeneration
      retryCount = 0
      if (!shared) state.status = cancelled ? 'CANCELLED' : (opening && !disabled ? '' : frame.status || '')
      showReceipts()
      acknowledge(frame)
      expirePending()
      if (disabled) scheduleRetry()
      else if (opening && state.pending) pump()
      else if (correlated && !refreshLanguage()) promote()
    })
  }

  function start(type, fields, queued = () => {}) {
    if (!active || locked || !state.ready) return
    const pending = { type, id: nextId(now(), random), fields, selection: null, cancel: false, attempts: 0 }
    if (state.threadId) pending.threadId = state.threadId
    if (state.pending) {
      if (!canQueue(type, fields)) return
      if (state.waiting.length >= MAX_QUEUE - 1) {
        state.status = 'QUEUE_FULL'
        update()
        return
      }
      return commit({ waiting: state.waiting.concat(pending) }, queued)
    }
    if (!probe) clearAttempts()
    hideReply()
    pending.selection = confirmed ? state.selection : null
    commit({ pending, receipt: null }, () => { queued(); retryCount = 0; expirePending(); pump() })
  }

  function switchThread(threadId, selected = () => {}) {
    if (!active || locked || !state.ready || state.pending || threadId === state.threadId) return
    commit({ threadId, receipt: null }, () => {
      hideReply()
      if (confirmed) state.status = ''
      selected()
    })
  }

  function open() {
    if (!active) return
    if (!store) {
      state.ready = true
      update()
      expirePending()
      pump()
      return
    }
    locked = true
    state.ready = false
    cancelRead = store.read((success, raw) => {
      cancelRead = null
      if (!active) return
      locked = false
      if (!success) {
        state.status = 'STORAGE_ERROR'
        update()
        if (retryCount < BACKOFF.length) timers.push(setTimer(open, BACKOFF[retryCount++]))
        return
      }
      const restored = decodeSnapshot(raw, now())
      refreshLanguageAfterPending = !options.pendingOnly && !restored.phoneLanguage &&
        !!restored.pending && restored.pending.selection !== null
      const next = snapshot(restored, now())
      const proceed = () => { state.ready = true; expirePending(); pump(); update() }
      if (raw && JSON.stringify(next) !== raw) commit(next, proceed)
      else {
        Object.assign(state, next)
        proceed()
      }
    })
  }

  hide()
  open()

  return {
    newThread(selected) { switchThread(nextId(now(), random), selected) },
    dailyThread() { switchThread(null) },
    request(action) {
      if (REQUEST_ACTIONS.includes(action)) start('CHAT_REQUEST', { action })
    },
    requestText(value, queued) {
      if (!state.threadId || !validQuestionDraft(value)) return
      const text = value.trim()
      if (text) start('CHAT_REQUEST', { action: CUSTOM, text }, queued)
    },
    askText(value, queued) {
      if (!validQuestionDraft(value)) return
      const text = value.trim()
      if (!text) return
      const submit = () => start('CHAT_REQUEST', { action: CUSTOM, text }, queued)
      if (state.threadId) submit()
      else switchThread(nextId(now(), random), submit)
    },
    selectModel(choice) {
      const list = state.reply
      if (confirmed && list && list.kind === 'MODELS' && validChoice(choice) && choice < list.choices.length) {
        start('CHAT_REQUEST', { action: MODEL_SELECT, listId: list.requestId, choice })
      }
    },
    answer(choice) {
      const quiz = state.reply
      if (quiz && quiz.kind === 'QUIZ' && validChoice(choice) && choice < quiz.choices.length) {
        start('QUIZ_ANSWER', { quizId: quiz.requestId, choice })
      }
    },
    retry() {
      if (locked) return
      retryCount = 0
      clearAttempts()
      if (!state.ready) open()
      else pump()
    },
    edit(id, text, saved) {
      if (locked || !validQuestionDraft(text) || !text.trim()) return
      const waiting = state.waiting
      if (waiting.some(entry => entry.id === id && entry.fields.action === CUSTOM)) {
        return commit({ waiting: waiting.map(entry => entry.id === id ? { ...entry, fields: { action: CUSTOM, text: text.trim() } } : entry) }, saved)
      }
      const head = state.pending
      if (head && head.id === id && head.fields.action === CUSTOM && head.selection === null &&
          !head.attempts && !head.deliveredAt) {
        commit({ pending: { ...head, fields: { action: CUSTOM, text: text.trim() } } }, () => { saved(); pump() })
      }
    },
    cancel(id) {
      if (locked) return
      if (id && state.waiting.some(entry => entry.id === id)) {
        const entry = state.waiting.find(item => item.id === id)
        return commit({ waiting: state.waiting.filter(item => item.id !== id),
          history: record(state.history, entry, now(), 'CANCELLED') })
      }
      const pending = state.pending
      if (!pending || (id && pending.id !== id)) return
      clearAttempts()
      if (pending.selection === null) {
        commit({ pending: null, history: record(state.history, pending, now(), 'CANCELLED') }, () => {
          state.status = 'CANCELLED'; expirePending(); pump()
        })
      } else {
        commit({ pending: { ...pending, cancel: true } }, pump)
      }
    },
    stop() {
      if (!active) return
      active = false
      hide()
      clearAttempts()
      if (expiryTimer !== undefined) clearTimer(expiryTimer)
      if (schedule) schedule.stop()
      if (connection) {
        for (const event of ['onmessage', 'onopen', 'onclose', 'onerror']) {
          try { connection[event] = null } catch (_) {}
        }
        connection = null
      }
      if (typeof cancelRead === 'function') cancelRead()
      cancelRead = null
    }
  }
}

module.exports = { ACTIONS, MAX_QUEUE, MAX_QUESTION_LENGTH, createChatState, createChatStore, decodeChatPacket,
  openChatLink, openQueuedChat, sharedChatStore, validQuestionDraft }
