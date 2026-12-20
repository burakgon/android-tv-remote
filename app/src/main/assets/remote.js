import { Touchpad } from './gestures.js'

const $ = selector => document.querySelector(selector)
const main = $('main'), pad = $('#pad'), entry = $('#entry'), sheet = $('dialog')
const storage = {
  get(key) { try { return localStorage.getItem(key) } catch { return null } },
  set(key, value) { try { localStorage.setItem(key, value) } catch { /* private browser */ } }
}
let credential = location.hash.slice(1) || storage.get('key')
if (location.hash) history.replaceState(null, '', location.pathname)
let socket, online = false, retry, retryDelay = 450, toastTimer, editor, keyboardEnabled
let device = storage.get('device') || 'Display'

function toast(text) {
  clearTimeout(toastTimer)
  $('#toast').textContent = text
  $('#toast').hidden = false
  toastTimer = setTimeout(() => { $('#toast').hidden = true }, 2300)
}

function send(type, values = {}) {
  if (!online || socket?.readyState !== WebSocket.OPEN) return false
  socket.send(JSON.stringify({ type, ...values }))
  return true
}

function pairing(message = '') {
  main.hidden = true
  $('#pair').hidden = false
  $('#status').textContent = message
  $('#pairButton').disabled = false
  $('#code').value = ''
}

function connect() {
  clearTimeout(retry)
  if (!credential) return pairing()
  if (document.hidden) return
  if (socket && socket.readyState < WebSocket.CLOSING) return
  const ws = socket = new WebSocket('ws://' + location.host + '/control')
  const timeout = setTimeout(() => { if (!online) ws.close() }, 8000)
  ws.onopen = () => ws.send(credential)
  ws.onmessage = event => {
    if (ws !== socket) return
    const state = JSON.parse(event.data)
    if (state.key) {
      clearTimeout(timeout)
      online = true
      retryDelay = 450
      credential = state.key
      device = state.name
      storage.set('key', credential)
      storage.set('device', device)
      main.classList.add('online')
      $('#name').textContent = device
      $('#pair').hidden = true
      main.hidden = false
      $('#code').value = ''
    }
    if ('editor' in state) {
      keyboardEnabled = state.keyboard
      setEditor(state.editor)
    }
  }
  ws.onclose = event => {
    clearTimeout(timeout)
    if (ws !== socket) return
    offline()
    if (event.code === 4001) {
      credential = ''
      storage.set('key', '')
      sheet.close()
      pairing('Check the current code on your display.')
    } else if (!document.hidden) {
      $('#status').textContent = 'Waiting for the display…'
      retry = setTimeout(connect, retryDelay)
      retryDelay = Math.min(5000, retryDelay * 1.7)
    }
  }
}

function offline() {
  online = false
  stopRepeat()
  endTouch()
  setEditor(null)
  main.classList.remove('online')
  $('#name').textContent = 'Reconnecting…'
}

function disconnect() {
  clearTimeout(retry)
  offline()
  socket?.close()
  socket = null
}

$('#link').onsubmit = event => {
  event.preventDefault()
  disconnect()
  credential = $('#code').value.trim()
  $('#pairButton').disabled = true
  $('#status').textContent = 'Connecting…'
  connect()
}

$('#unpair').onclick = () => {
  disconnect()
  storage.set('key', '')
  credential = ''
  sheet.close()
  pairing()
}
document.addEventListener('visibilitychange', () => document.hidden ? disconnect() : connect())
window.addEventListener('pagehide', disconnect)
window.addEventListener('pageshow', () => { if (credential) connect() })
window.addEventListener('online', connect)

const speed = $('#speed'), haptic = $('#haptic')
speed.value = storage.get('speed') || 100
speed.oninput = () => {
  $('#gain').textContent = speed.value + '%'
  storage.set('speed', speed.value)
}
speed.oninput()
haptic.checked = storage.get('haptics') !== 'off'
haptic.parentElement.hidden = !navigator.vibrate
haptic.onchange = () => storage.set('haptics', haptic.checked ? 'on' : 'off')
function pulse(ms = 9) { if (haptic.checked) navigator.vibrate?.(ms) }

$('#options').onclick = () => sheet.showModal()
$('#closeOptions').onclick = () => sheet.close()
sheet.onclick = e => { if (e.target === sheet && e.clientY < sheet.getBoundingClientRect().top) sheet.close() }

function mode(arrows) {
  endTouch()
  pad.hidden = arrows
  $('#dpad').hidden = !arrows
  $('#pointerMode').setAttribute('aria-pressed', !arrows)
  $('#keysMode').setAttribute('aria-pressed', arrows)
  storage.set('mode', arrows ? 'keys' : 'pad')
}
$('#pointerMode').onclick = () => mode(false)
$('#keysMode').onclick = () => mode(true)

// Coalesce only adjacent motion packets. Flush before button transitions so the
// display always clicks at the final position, even on high refresh rate phones.
let pending, frame, lastMotion = -Infinity
function flush() {
  cancelAnimationFrame(frame)
  if (pending) {
    send(pending.type, { x: pending.x, y: pending.y })
    lastMotion = performance.now()
    pending = null
  }
}
function transmit(type, data) {
  if (pending && pending.type !== type) flush()
  if (type === 'move' || type === 'scroll') {
    if (!pending) {
      pending = { type, x: 0, y: 0 }
      frame = requestAnimationFrame(flush)
    }
    pending.x += data.x
    pending.y += data.y
    // Don't add a frame of latency on initial movement or a slow renderer.
    if (performance.now() - lastMotion >= 14) flush()
  } else send(type, data)
}
const touch = new Touchpad(transmit, action => {
  pulse(action === 'drag' ? 20 : 10)
  if (action === 'drag') pad.classList.add('drag')
}, () => speed.value / 100)

function showFinger() {
  if (!touch.points.size) return
  const p = touch.center(), box = pad.getBoundingClientRect()
  $('#finger').style.transform = 'translate3d(' + (p.x - box.left) + 'px,' + (p.y - box.top) + 'px,0)'
}
function endTouch() {
  touch.reset()
  flush()
  pad.classList.remove('active', 'drag')
}
pad.onpointerdown = event => {
  if (event.button !== 0) return
  event.preventDefault()
  pad.setPointerCapture(event.pointerId)
  pad.classList.add('active')
  touch.down(event.pointerId, event.clientX, event.clientY, event.timeStamp)
  showFinger()
}
pad.onpointermove = event => {
  if (!touch.points.has(event.pointerId)) return
  const events = event.getCoalescedEvents?.()
  for (const e of events?.length ? events : [event]) {
    touch.move(e.pointerId, e.clientX, e.clientY, e.timeStamp)
  }
  showFinger()
}
pad.onpointerup = e => {
  if (!touch.points.has(e.pointerId)) return
  touch.up(e.pointerId, e.timeStamp)
  endTouch()
}
pad.onpointercancel = endTouch
pad.onlostpointercapture = e => { if (touch.points.has(e.pointerId)) endTouch() }
pad.oncontextmenu = e => e.preventDefault()
pad.onclick = e => { if (e.detail === 0) send('tap') }
let wheelEnd
pad.onwheel = e => {
  e.preventDefault()
  transmit('scroll', { x: -e.deltaX, y: -e.deltaY })
  clearTimeout(wheelEnd)
  wheelEnd = setTimeout(() => transmit('release'), 85)
}

let repeatDelay, repeatTimer
function stopRepeat() {
  clearTimeout(repeatDelay)
  clearInterval(repeatTimer)
}
function press(key) {
  flush()
  if (send('key', { key })) pulse()
  else toast('Waiting for the display…')
}
for (const button of document.querySelectorAll('[data-key]')) {
  const key = button.dataset.key
  if (button.hasAttribute('data-repeat')) {
    button.onpointerdown = event => {
      if (event.button !== 0) return
      stopRepeat()
      button.setPointerCapture(event.pointerId)
      press(key)
      repeatDelay = setTimeout(() => { repeatTimer = setInterval(() => press(key), 110) }, 340)
    }
    button.onpointerup = button.onpointercancel = button.onlostpointercapture = stopRepeat
    button.onclick = event => { if (event.detail === 0) press(key) }
  } else button.onclick = () => {
    if (sheet.open) sheet.close()
    press(key)
  }
}
window.addEventListener('blur', () => { stopRepeat(); endTouch() })
document.addEventListener('keydown', event => {
  if (sheet.open || main.hidden || event.target === entry) return
  if (event.target.closest('button') && ['Enter', ' '].includes(event.key)) return
  const key = { ArrowLeft: 'left', ArrowRight: 'right', ArrowDown: 'down', ArrowUp: 'up',
    Escape: 'back', Enter: 'ok', Home: 'home', ' ': 'play' }[event.key]
  if (key) {
    event.preventDefault()
    press(key)
  }
})

// Only newly typed text lives here. The display never sends a field's contents.
let sent = '', composing = false
function clearEntry() {
  entry.value = sent = ''
  composing = false
}
function setEditor(next) {
  if (editor?.id === next?.id) return
  editor = next
  clearEntry()
  $('#type').classList.toggle('active', !!editor)
  $('#typing').hidden = !editor
  if (!editor) return entry.blur()
  entry.type = ['password', 'pin'].includes(editor.mode) ? 'password' : 'text'
  entry.inputMode = ({ password: 'text', pin: 'numeric' })[editor.mode] || editor.mode
  entry.enterKeyHint = editor.action
  if (!sheet.open) entry.focus({ preventScroll: true })
}
$('#type').onclick = () => {
  if (!editor) return toast(keyboardEnabled ? 'Select a text field on your display.' : 'Enable Glide Keyboard on your display.')
  $('#typing').hidden = false
  entry.focus({ preventScroll: true })
}
$('#dismiss').onclick = () => {
  entry.blur()
  clearEntry()
  $('#typing').hidden = true
}
function edit(values) {
  if (editor) send('edit', { id: editor.id, ...values })
}
function commit() {
  if (composing || !editor) return
  const next = Array.from(entry.value), before = Array.from(sent)
  let start = 0
  while (start < before.length && before[start] === next[start]) start++
  const remove = before.length - start
  const text = next.slice(start).join('')
  if (remove || text) edit({ delete: remove, text })
  sent = entry.value
  if (next.length > 100) clearEntry()
}
entry.maxLength = 4096
entry.oncompositionstart = () => { composing = true }
entry.oncompositionend = () => { composing = false; commit() }
entry.oninput = commit
entry.onbeforeinput = e => {
  if (e.inputType === 'deleteContentBackward' && !entry.value && !composing) {
    e.preventDefault()
    edit({ delete: 1 })
  }
}
function enter() {
  if (composing) return
  commit()
  edit({ enter: true })
  clearEntry()
}
entry.onkeydown = e => {
  if (e.key === 'Enter' && !e.isComposing) { e.preventDefault(); enter() }
}
$('#submit').onpointerdown = e => e.preventDefault()
$('#submit').onclick = enter
function fitViewport() {
  if (!window.visualViewport) return
  main.style.setProperty('--vh', Math.round(visualViewport.height) + 'px')
}
window.visualViewport?.addEventListener('resize', fitViewport)
fitViewport()
mode(storage.get('mode') === 'keys')
if (credential) {
  main.hidden = false
  connect()
} else pairing()
