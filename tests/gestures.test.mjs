import test from 'node:test'
import assert from 'node:assert/strict'
import { Touchpad } from '../app/src/main/assets/gestures.js'

function remote(speed = 1, hold = 310) {
  const packets = []
  const pad = new Touchpad((type, data = {}) => packets.push({ type, ...data }), () => {}, () => speed, hold)
  return { pad, packets }
}

test('finger jitter stays a click, swipes never click', () => {
  const { pad, packets } = remote()
  pad.down(1, 25, 30, 0)
  pad.move(1, 23, 32, 20)
  pad.up(1, 60)
  assert.deepEqual(packets.shift(), { type: 'move', x: -0.48, y: 0.48, preview: true })
  assert.deepEqual(packets, [{ type: 'tap' }])
  pad.down(1, 25, 30, 90)
  pad.move(1, 44, 44, 130)
  pad.up(1, 150)
  assert.deepEqual(packets.map(p => p.type), ['tap', 'move'])
})

test('speed controls gain while tiny adjustments stay precise', () => {
  function distance(dt, speed, steps) {
    const { pad, packets } = remote(speed)
    pad.down(1, 0, 0, 0)
    for (let i = 1; i <= steps; i++) pad.move(1, 100 * i / steps, 0, i * dt / steps)
    pad.up(1, dt)
    return packets.reduce((sum, packet) => sum + packet.x, 0)
  }
  const slow = distance(1200, 1, 20)
  const fast = distance(80, 1, 20)
  assert.ok(slow < 32 && fast > 140)
  assert.equal(distance(80, 1.5, 20).toFixed(3), (fast * 1.5).toFixed(3))
  assert.ok(Math.abs(distance(80, 1, 10) - fast) / fast < 0.1)
})

test('a two-finger tap sends back exactly once', () => {
  const { pad, packets } = remote()
  pad.down(1, 10, 10, 5)
  pad.down(2, 40, 10, 10)
  pad.up(1, 100)
  pad.up(2, 110)
  assert.deepEqual(packets, [{ type: 'key', key: 'back' }])
})

test('scroll locks to the dominant axis and ignores the last finger', () => {
  const { pad, packets } = remote()
  pad.down(1, 10, 10, 5)
  pad.down(2, 40, 10, 10)
  pad.move(1, 12, 30, 20)
  pad.move(2, 45, 30, 22)
  pad.up(2, 40)
  pad.move(1, 14, 34, 50)
  pad.up(1, 70)
  assert.deepEqual(packets.map(p => p.type), ['scroll', 'scroll', 'release'])
  assert.ok(packets.slice(0, 2).every(p => p.x === 0 && p.y > 0))
})

test('a hold starts a drag and cancellation always lifts the finger', async () => {
  const { pad, packets } = remote(1, 5)
  pad.down(1, 50, 50, 0)
  await new Promise(resolve => setTimeout(resolve, 16))
  pad.move(1, 55, 52, 20)
  pad.reset()
  pad.up(1, 22)
  assert.deepEqual(packets.map(p => p.type), ['drag', 'move', 'release'])
})

test('cancelling before the threshold cannot generate a ghost tap or hold', async () => {
  const { pad, packets } = remote(1, 5)
  pad.down(1, 20, 20, 0)
  pad.reset()
  await new Promise(resolve => setTimeout(resolve, 16))
  pad.up(1, 100)
  assert.deepEqual(packets, [])
})

test('precision motion produces a nonzero packet within 25 ms at 60 and 120 Hz', () => {
  for (const hz of [60, 120]) {
    const { pad, packets } = remote()
    pad.down(1, 0, 0, 0)
    for (let n = 1; n <= 25 * hz / 1000; ++n) {
      const t = 1000 * n / hz
      pad.move(1, 0.1 * t, 0, t)
    }
    pad.reset()
    assert.ok(packets.some(p => p.type === 'move' && p.x > 0 && p.preview), hz + ' Hz')
  }
})

test('cancel or adding a second finger clears any provisional offset', () => {
  for (const cancel of [true, false]) {
    const { pad, packets } = remote()
    pad.down(1, 0, 0, 0)
    pad.move(1, 2, 0, 15)
    if (!cancel) pad.down(2, 20, 0, 21)
    pad.reset()
    assert.deepEqual(packets, [
      { type: 'move', x: 0.48, y: 0, preview: true },
      { type: 'move', x: 0, y: 0, preview: true }
    ])
  }
})

test('small previews never accumulate into the committed swipe', () => {
  const { pad, packets } = remote()
  pad.down(1, 0, 0, 0)
  pad.move(1, 1, 0, 10)
  pad.move(1, 2, 0, 20)
  pad.move(1, 7, 0, 40)
  pad.up(1, 50)
  const direct = remote()
  direct.pad.down(1, 0, 0, 0)
  direct.pad.move(1, 7, 0, 40)
  direct.pad.up(1, 50)
  assert.deepEqual(packets.filter(packet => !packet.preview), direct.packets)
})

test('a short tap tolerates six CSS pixels of finger drift without moving the click target', () => {
  for (const distance of [4, 5, 6]) {
    const { pad, packets } = remote()
    pad.down(1, 100, 100, 0)
    pad.move(1, 100 + distance / 2, 100, 48)
    pad.move(1, 100 + distance, 100, 92)
    pad.up(1, 115)
    assert.deepEqual(packets.filter(p => !p.preview), [{ type: 'tap' }])
  }
})
