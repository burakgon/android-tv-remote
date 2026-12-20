// Integration check for Android's cross-app touch policy. Glide's own test
// field cannot detect a cursor surface blocking taps on other apps.
//
// On a test display, find the center of an inactive search field on the
// Display settings page. Reopen Glide and forward port 8765 with ADB.
// Pass the current pairing code in GLIDE_TEST_CODE, then run
// node tests/android-tap.mjs <x> <y> <longer-screen-side-in-pixels>
// Use Node 26+ with WebSocket headers. The test opens Settings and taps once.
import assert from 'node:assert/strict'
import { execFileSync } from 'node:child_process'
import { setTimeout as sleep } from 'node:timers/promises'

const [x, y, size] = process.argv.slice(2).map(Number)
assert.ok(x > 0 && y > 0 && x < size && y < size && Number.isFinite(size))
assert.ok(process.env.GLIDE_TEST_CODE, 'Provide a pairing code in GLIDE_TEST_CODE')
const port = Number(process.env.GLIDE_TEST_PORT || 8765)
const origin = 'http://127.0.0.1:' + port
const socket = new WebSocket('ws://127.0.0.1:' + port + '/control', { headers: { Origin: origin } })
const adb = (...args) => execFileSync('adb', ['shell', ...args], { encoding: 'utf8' })
const send = message => socket.send(JSON.stringify(message))
let ready = false
let editing = false
socket.onopen = () => socket.send(process.env.GLIDE_TEST_CODE)
socket.onmessage = event => {
  const state = JSON.parse(event.data)
  if ('editor' in state) {
    ready = true
    editing = !!state.editor
  }
}

try {
  for (let i = 0; i < 50 && !ready; i++) await sleep(100)
  assert.ok(ready, 'Check the pairing code and ADB port forward')
  adb('am', 'start', '-W', '-a', 'android.settings.DISPLAY_SETTINGS')
  await sleep(1000)
  const foreground = adb('dumpsys activity activities | grep topResumedActivity | head -1')
  assert.match(foreground, /com\.android\.settings\//)
  assert.ok(!editing, 'The field must start unfocused')
  send({ type: 'move', x: -500, y: -500 })
  send({ type: 'move', x: 390 * x / size, y: 390 * y / size })
  await sleep(200)
  send({ type: 'tap' })
  for (let i = 0; i < 40 && !editing; i++) await sleep(50)
  assert.ok(editing, 'Settings did not focus the field. Check the coordinates and InputDispatcher logs.')
  console.log('PASS: the remote tap focused a field in Android Settings')
  send({ type: 'key', key: 'back' })
  await sleep(300)
} finally {
  socket.close()
}
