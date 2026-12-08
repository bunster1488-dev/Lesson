const EVENTS = ['onmessage', 'onopen', 'onclose', 'onerror']
let hub

// A Vela page may receive both timetable and chat frames through the same native listener.
function sharedInterconnect(load) {
  return {
    instance() {
      if (!hub) {
        const native = load().instance()
        if (!native || typeof native.send !== 'function') return null
        hub = { native, listeners: new Set() }
      }
      const owner = hub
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
            if (hub !== owner) return
            if (owner.listeners.size === 0) {
              for (const event of EVENTS) owner.native[event] = null
              hub = null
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
