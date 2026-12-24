// Integration check for pointer lag. A phone can send more moves per second than
// the display draws frames. If Glide does not keep up, the pointer falls further
// behind for as long as the finger keeps moving.
//
// On a test display, forward port 8765 with ADB, then run
// node tests/android-lag.mjs
// Use Node 26+ with WebSocket headers. The test only moves the pointer.
import assert from 'node:assert/strict'
import { setTimeout as sleep } from 'node:timers/promises'

const port = Number(process.env.GLIDE_TEST_PORT || 8765)
const origin = 'http://127.0.0.1:' + port
const socket = new WebSocket('ws://127.0.0.1:' + port + '/control', { headers: { Origin: origin } })
await new Promise((resolve, reject) => {
  socket.onmessage = resolve
  socket.onerror = () => reject(new Error('Check the ADB port forward'))
})

const rate = 120, seconds = 2
const start = performance.now()
for (let i = 1; i <= rate * seconds; i++) {
  const angle = i / rate * Math.PI
  socket.send(JSON.stringify({ type: 'move', x: 2 * Math.cos(angle), y: 2 * Math.sin(angle) }))
  await sleep(Math.max(0, start + i * 1000 / rate - performance.now()))
}
// Glide hangs up on a message it cannot read, but only once it has handled every
// move before it. A normal close would be answered ahead of the waiting moves.
const last = performance.now()
const closed = new Promise(resolve => { socket.onclose = resolve })
socket.send('end')
await closed
const behind = Math.round(performance.now() - last)
assert.ok(behind < 250, `The pointer was ${behind} ms behind after ${seconds} s of movement`)
console.log(`PASS: the pointer was at most ${behind} ms behind after ${seconds} s of movement`)
