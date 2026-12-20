// Distances are CSS pixels. Integrating by time keeps gain independent of refresh rate.
export class Touchpad {
  constructor(send, feedback, speed, holdMs = 310) {
    this.send = send
    this.feedback = feedback
    this.speed = speed
    this.holdMs = holdMs
    this.points = new Map()
    this.reset()
  }

  reset() {
    clearTimeout(this.timer)
    if (this.mode === 'scroll' || this.mode === 'drag') this.send('release')
    if (this.previewing) this.send('move', { x: 0, y: 0, preview: true })
    this.previewing = false
    this.mode = 'idle'
    this.points.clear()
  }

  center() {
    let x = 0, y = 0
    for (const p of this.points.values()) {
      x += p.x
      y += p.y
    }
    return { x: x / this.points.size, y: y / this.points.size }
  }

  down(id, x, y, t) {
    this.points.set(id, { x, y })
    clearTimeout(this.timer)
    if (this.points.size === 1) {
      this.mode = 'pending'
      this.last = { x, y }
      this.began = this.time = t
      this.velocity = 0
      this.timer = setTimeout(() => {
        if (this.mode !== 'pending') return
        this.previewing = false
        this.mode = 'drag'
        this.send('drag')
        this.feedback('drag')
      }, this.holdMs)
    } else if (this.points.size === 2 && this.mode !== 'drag') {
      if (this.previewing) this.send('move', { x: 0, y: 0, preview: true })
      this.previewing = false
      this.mode = 'two'
      this.last = this.center()
    } else {
      this.reset()
    }
  }

  move(id, x, y, t) {
    if (!this.points.has(id)) return
    this.points.set(id, { x, y })
    const p = this.center()
    let dx = p.x - this.last.x
    let dy = p.y - this.last.y
    const distance = Math.hypot(dx, dy)
    if (!distance && !this.previewing) return
    if (this.mode === 'pending' || this.mode === 'two') {
      const two = this.mode === 'two'
      // Brief taps can roll a few pixels under the finger. Keep the smaller
      // threshold for deliberate slow adjustments and preserve early previews.
      const tapSlop = t - this.began <= 150 ? 6 : 3.5
      const slop = two ? 4 : tapSlop
      if (distance <= slop) {
        // A small, reversible displacement keeps the pointer responsive while
        // the gesture could still be a tap. Offsets are relative to touch-down.
        if (!two && (distance >= 0.8 || this.previewing)) {
          const gain = 0.24 * this.speed()
          this.send('move', { x: dx * gain, y: dy * gain, preview: true })
          this.previewing = true
        }
        return
      }
      this.previewing = false
      this.mode = two ? 'scroll' : 'move'
      clearTimeout(this.timer)
      if (two) {
        const ratio = 1 - slop / distance
        dx *= ratio
        dy *= ratio
        this.axis = Math.abs(dx) > Math.abs(dy) ? 'x' : 'y'
      }
    }
    if (this.mode === 'scroll') {
      this.send('scroll', { x: this.axis === 'x' ? dx : 0, y: this.axis === 'y' ? dy : 0 })
    } else {
      const dt = Math.max(2, t - this.time)
      this.velocity += (distance / dt - this.velocity) * (1 - Math.exp(-dt / 25))
      const v = Math.min(1, this.velocity / 1.1)
      const gain = (0.24 + 2.12 * v * v * (3 - 2 * v)) * this.speed()
      this.send('move', { x: dx * gain, y: dy * gain })
    }
    this.last = p
    this.time = t
  }

  up(id, t) {
    if (!this.points.has(id)) return
    if (this.mode === 'pending') {
      this.previewing = false
      this.send('tap')
      this.feedback('tap')
    } else if (this.mode === 'two' && t - this.began < 340) {
      this.send('key', { key: 'back' })
      this.feedback('back')
    }
    // Ignore the remaining finger until the next gesture, including staggered lifts.
    this.reset()
  }
}
