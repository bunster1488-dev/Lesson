const { sharedInterconnect } = require('./interconnect-hub')
const { openScheduleLink } = require('./schedule-link')
const { openQueuedChat } = require('./chat-link')
const { openWearAlerts } = require('./wear-alerts')

const READY_TIMEOUT_MS = 4000

function openClockPhone(storage, loadNative, reportSchedule, reportConnection, reportAlarms, vibrate) {
  const load = () => sharedInterconnect(loadNative)
  let active = true
  let connection
  let enableTimer
  let schedule
  let chat
  let alerts
  const readyTimer = setTimeout(() => status(false), READY_TIMEOUT_MS)
  function status(connected) {
    clearTimeout(readyTimer)
    if (active) reportConnection(connected)
  }
  try {
    connection = load().instance()
    if (!connection) throw new Error('Unavailable')
    connection.onopen = () => status(true)
    connection.onclose = connection.onerror = () => status(false)
    connection.getReadyState({
      success: value => status(value && value.status === 1),
      fail: () => status(false)
    })
  } catch (_) {
    status(false)
  }

  const session = {
    stop() {
      if (!active) return
      active = false
      clearTimeout(readyTimer)
      clearTimeout(enableTimer)
      if (schedule) schedule.stop()
      if (chat) chat.stop()
      if (alerts) alerts.stop()
      if (connection) {
        connection.onopen = null
        connection.onclose = null
        connection.onerror = null
      }
    }
  }
  try {
    schedule = openScheduleLink(storage, load, (snapshot, _enabled, state) => {
      if (!active) return
      reportSchedule(snapshot)
      if (state === 'off' && enableTimer === undefined) {
        enableTimer = setTimeout(() => { if (active) schedule.enable() }, 0)
      }
    })
    chat = openQueuedChat(load, storage)
    alerts = openWearAlerts(storage, load, (state, _ready, connected) => {
      if (active) reportAlarms(connected ? state.alarms.filter(item => item.occurrenceId).length : 0)
    }, vibrate, 25000)
  } catch (_) {
    session.stop()
    reportConnection(false)
  }
  return session
}

module.exports = { openClockPhone }
