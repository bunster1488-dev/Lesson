const test = require('node:test')
const assert = require('node:assert/strict')
const { createClockGesture } = require('../src/common/clock-gesture')

test('three up swipes open the chat, with resets for interruption or other gestures', () => {
  let now = 0
  const gesture = createClockGesture(() => now)
  function swipe(direction = 'up') {
    now += 340
    return gesture.swipe(direction)
  }
  assert.equal(swipe(), false)
  assert.equal(swipe(), false)
  assert.equal(swipe('down'), false)
  assert.equal(swipe(), false)
  now += 1500
  assert.equal(swipe(), false)
  assert.equal(swipe(), false)
  assert.equal(swipe(), true)
  assert.equal(swipe(), false)
  gesture.reset()
  assert.equal(swipe(), false)
  assert.equal(swipe('right'), false)
  assert.equal(swipe('left'), false)
  assert.equal(swipe(), false)
  assert.equal(swipe(), false)
  assert.equal(gesture.swipe(undefined), false)
  assert.equal(swipe(), false)
})
