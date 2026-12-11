const { sharedInterconnect } = require('./interconnect-hub')
const { openScheduleLink } = require('./schedule-link')
const { openQueuedChat } = require('./chat-link')
const { openWearAlerts } = require('./wear-alerts')

function openClockPhone(storage, loadNative, reportSchedule, reportAlarms, vibrate, app) {
  const load = () => sharedInterconnect(loadNative, app)
  let active = true
  let schedule
  let chat
  let alerts

  const session = {
    stop() {
      if (!active) return
      active = false
      if (schedule) schedule.stop()
      if (chat) chat.stop()
      if (alerts) alerts.stop()
    }
  }
  try {
    schedule = openScheduleLink(storage, load, snapshot => {
      if (active) reportSchedule(snapshot)
    }, false, undefined, true)
    chat = openQueuedChat(load, storage)
    alerts = openWearAlerts(storage, load, (state, _ready, connected) => {
      if (active) reportAlarms(connected ? state.alarms.filter(item => item.occurrenceId).length : 0)
    }, vibrate, 25000)
  } catch (_) {
    session.stop()
  }
  return session
}

module.exports = { openClockPhone }
