const { decodeEditResult } = require('./schedule-edit')
const { frameBytes, newRequestId } = require('./device-link')
const { alarmTime, editPreview, savedEditSettled, wearOutbox } = require('./wear-outbox')

const MAX_WRITE_RETRIES = 3

// Foreground sessions only. A listener is acquired only when there is work,
// and the original IDs survive a dropped ACK, navigation or a process restart.
function openWearRetry(box, load, snapshot, report, kinds = ['edit', 'alarm']) {
  let active = true
  let current
  let channel
  let timer = null
  const writeRetries = { edit: 0, alarm: 0 }
  let initial = true
  let sentEdit
  let sentAlarm
  let probe
  let verifiedAlarm
  let writingAlarm = false
  function close() {
    if (timer !== null) clearTimeout(timer)
    timer = null
    disconnect()
  }
  function disconnect() {
    if (channel) {
      channel.onmessage = null
      channel.onopen = null
      channel.onclose = null
      channel = null
    }
  }
  function held(kind) {
    return box.hasOutcome(kind, current[kind])
  }
  function retryWrites() {
    for (const kind of kinds) {
      if (!active || !current) return
      // A refresh while storage.set is still in flight is not a retry.
      if (box.hasOutcome(kind, current[kind], true) && writeRetries[kind] < MAX_WRITE_RETRIES) {
        writeRetries[kind]++
        box.storeOutcome(kind, current[kind], undefined, refresh)
      }
    }
  }
  function receive(event) {
    if (!active || !event || !current) return
    const raw = event.data
    if (sentEdit && sentEdit === current.edit) {
      const result = decodeEditResult(raw, sentEdit.frame.messageId)
      if (result && result !== 'FAILED') {
        const edit = sentEdit
        sentEdit = null
        box.storeOutcome('edit', edit, result, refresh)
        return
      }
    }
    if ((!probe && !sentAlarm) || typeof raw !== 'string' || frameBytes(raw) > 800) return
    let reply
    try { reply = JSON.parse(raw) } catch (_) { return }
    if (!reply || reply.schemaVersion !== 1) return
    if (probe && reply.messageType === 'STATE_SYNC' && reply.requestId === probe.id) {
      const item = probe.item
      probe = null
      if (item !== current.alarm) return
      if (reply.status === 'SHARING_OFF') return box.storeOutcome('alarm', item, 'SHARING_OFF', refresh)
      if (reply.status !== 'OK' || reply.kind !== 'ALARM' || reply.index !== 0 ||
          !Number.isInteger(reply.count) || reply.count < 0 || reply.count > 5) return
      if (reply.alarmEditVersion !== 1) { report(current, 'upgrade'); return }
      // A replay after a lost ACK must retain the original occurrence/revision:
      // Android, not an arbitrary item in this probe, authoritatively deduplicates.
      verifiedAlarm = item.id
      send()
      return
    }
    if (!sentAlarm || sentAlarm !== current.alarm ||
        reply.messageType !== (sentAlarm.target ? 'ALARM_UPDATE_ACK' : 'CREATE_ACK') ||
        reply.requestId !== sentAlarm.id ||
        !['OK', 'ACCESS_REQUIRED', 'INVALID', 'SHARING_OFF', 'CONFLICT'].includes(reply.status)) return
    const item = sentAlarm
    sentAlarm = null
    box.storeOutcome('alarm', item, reply.status === 'OK' ? null : reply.status, refresh)
  }
  function send() {
    if (!active || !channel || !current) return
    const { edit, alarm } = current
    if (kinds.includes('edit') && edit && !held('edit') && edit !== sentEdit && edit.state === 'QUEUED' &&
        editPreview(snapshot(), edit)) {
      sentEdit = edit
      try { channel.send({ data: JSON.stringify(edit.frame), fail() {} }) } catch (_) {}
    }
    if (!active || !channel || !kinds.includes('alarm') || !alarm || current.alarm !== alarm ||
        held('alarm') || alarm === sentAlarm || alarmTime(alarm.when) <= Date.now()) return
    if (!['QUEUED', 'SENT'].includes(alarm.state)) return
    if (alarm.target && verifiedAlarm !== alarm.id) {
      if (probe && probe.item === alarm) return
      probe = { id: newRequestId(), item: alarm }
      const data = { schemaVersion: 1, messageType: 'STATE_SYNC', requestId: probe.id, kind: 'ALARM', index: 0 }
      try { channel.send({ data, fail() {} }) } catch (_) {}
      return
    }
    if (alarm.state === 'QUEUED' && !writingAlarm) {
      // Freeze the exact payload before the very first send. Once delivery is
      // ambiguous, editing it under the same ID would silently lose that edit.
      writingAlarm = true
      box.transition('alarm', alarm, 'SENT', status => {
        writingAlarm = false
        if (status === 'ok') send()
      })
    } else if (alarm.state === 'SENT') {
      sentAlarm = alarm
      const data = alarm.target ? {
        schemaVersion: 1, messageType: 'ALARM_UPDATE', requestId: alarm.id,
        alarmId: alarm.target.alarmId, baseRevision: alarm.target.baseRevision,
        editOccurrenceId: alarm.target.editOccurrenceId, when: alarm.when
      } : { schemaVersion: 1, messageType: 'ALARM_CREATE', requestId: alarm.id, title: alarm.title, when: alarm.when }
      try { channel.send({ data, fail() {} }) } catch (_) {}
    }
  }
  function refresh() {
    if (!active || !current) return
    const { edit, alarm } = current
    for (const kind of kinds) if (!held(kind)) writeRetries[kind] = 0
    const base = kinds.includes('edit') && edit && !held('edit') && snapshot()
    const syncAlarm = kinds.includes('alarm') && alarm && !held('alarm') && ['QUEUED', 'SENT'].includes(alarm.state)
    if (base && savedEditSettled(base, edit)) {
      return box.storeOutcome('edit', edit, null, refresh)
    }
    // Wait for a lagging local cache. Never replay onto a newer revision, even
    // if the phone has changed the week back to its original contents.
    if (base && base.revision >= edit.revision && edit.state === 'QUEUED' && sentEdit !== edit && !editPreview(base, edit)) {
      return box.storeOutcome('edit', edit, 'STALE', refresh)
    }
    if (syncAlarm && alarmTime(alarm.when) <= Date.now()) {
      return box.storeOutcome('alarm', alarm, 'EXPIRED', refresh)
    }
    const write = kinds.some(kind => held(kind) && writeRetries[kind] < MAX_WRITE_RETRIES)
    const transfer = (base && edit.state === 'QUEUED') || syncAlarm
    if (!write && !transfer) return close()
    if (timer === null) timer = setTimeout(() => {
      timer = null
      sentEdit = sentAlarm = probe = verifiedAlarm = null
      retryWrites()
      refresh()
    }, 20000)
    if (!transfer) return disconnect()
    try {
      channel = channel || load().instance()
      if (!channel) return
      channel.onopen = () => { probe = verifiedAlarm = null; send() }
      channel.onclose = () => { sentEdit = sentAlarm = probe = verifiedAlarm = null }
      channel.onmessage = receive
      channel.getReadyState({ success: result => { if (result && result.status === 1) send() }, fail() {} })
    } catch (_) {}
  }
  const off = box.subscribe(state => {
    current = state
    report(state)
    if (initial && state) { initial = false; retryWrites() }
    refresh()
  })
  return {
    refresh() { retryWrites(); refresh() },
    stop() { active = false; off(); close() }
  }
}

// Keep local rendering separate from the delayed phone connection. Neither a
// preview nor its revision is ever persisted to, or ACKed as, a phone snapshot.
function watchWearPlan(storage, app, snapshot, render) {
  const box = wearOutbox(storage, app)
  let retry
  let state
  function refresh() {
    const edit = state && state.edit
    const preview = editPreview(snapshot(), edit)
    render(preview, edit ? edit.state : '', edit ? edit.frame.date : '', !!(state && state.alarm))
  }
  const off = box.subscribe(value => { state = value; refresh() })
  return {
    refresh() { refresh(); if (retry) retry.refresh() },
    connect(load) { if (!retry) retry = openWearRetry(box, load, snapshot, () => {}) },
    dismiss(done) {
      const edit = state && state.edit
      if (edit && ['STALE', 'DISABLED', 'CONFLICT'].includes(edit.state)) box.transition('edit', edit, null, done)
    },
    stop() { off(); if (retry) retry.stop() }
  }
}

module.exports = { openWearRetry, watchWearPlan }
