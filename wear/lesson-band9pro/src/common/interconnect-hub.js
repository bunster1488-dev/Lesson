const EVENTS = ['onmessage', 'onopen', 'onclose', 'onerror']
const fallback = {}

// A Vela page may receive both timetable and chat frames through the same native listener.
function sharedInterconnect(load, app) {
  // The app definition is shared even when the SDK bundles each page separately.
  const scope = app && app.$def || fallback
  return {
    instance() {
      if (!scope.wearInterconnect) {
        const native = load().instance()
        if (!native || typeof native.send !== 'function') return null
        scope.wearInterconnect = { native, listeners: new Set() }
      }
      const owner = scope.wearInterconnect
      const listener = {
        send(options) { return owner.native.send(options) },
        getReadyState(options) { return owner.native.getReadyState(options) }
      }
      const callbacks = {}
      for (const name of EVENTS) {
        Object.defineProperty(listener, name, {
          get() { return callbacks[name] || null },
          set(callback) {
            callbacks[name] = callback
            if (EVENTS.some(event => typeof callbacks[event] === 'function')) {
              owner.listeners.add(callbacks)
            } else {
              owner.listeners.delete(callbacks)
            }
            if (scope.wearInterconnect !== owner) return
            if (owner.listeners.size === 0) {
              for (const event of EVENTS) owner.native[event] = null
              // The native wrapper can outlive the page that created it. Reacquire
              // it after a complete handoff instead of sending through that wrapper.
              scope.wearInterconnect = null
              return
            }
            owner.native[name] = typeof callback === 'function' || [...owner.listeners].some(ls => typeof ls[name] === 'function')
              ? event => {
                for (const ls of [...owner.listeners]) {
                  if (typeof ls[name] === 'function') {
                    try { ls[name](event) } catch (_) {}
                  }
                }
              } : null
          }
        })
      }
      return listener
    }
  }
}

module.exports = { sharedInterconnect }
