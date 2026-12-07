function createClockGesture(now = Date.now) {
  let last = 0
  let count = 0

  function reset() { last = 0; count = 0 }

  return {
    reset,
    swipe(direction) {
      if (direction !== 'up') {
        reset()
        return false
      }
      const time = now()
      if (time - last > 1200) reset()
      last = time
      if (++count !== 3) return false
      reset()
      return true
    }
  }
}

module.exports = { createClockGesture }
