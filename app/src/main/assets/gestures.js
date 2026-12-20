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
      this.start = this.last = { x, y }
      this.began = this.time = t
      this.velocity = 0
      this.timer = setTimeout(() => {
        if (this.mode !== 'pending') return
        this.mode = 'drag'
        this.send('drag')
        this.feedback('drag')
      }, this.holdMs)
    } else if (this.points.size === 2 && this.mode !== 'drag') {
      this.mode = 'two'
      this.start = this.last = this.center()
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
    if (!distance) return
    if (this.mode === 'pending' || this.mode === 'two') {
      const two = this.mode === 'two'
      const slop = two ? 4 : 3.5
      if (Math.hypot(p.x - this.start.x, p.y - this.start.y) <= slop) return
      this.mode = two ? 'scroll' : 'move'
      clearTimeout(this.timer)
      // Ease out of the tap dead zone without a jump.
      const ratio = Math.max(0, 1 - slop / distance)
      dx *= ratio
      dy *= ratio
      if (two) this.axis = Math.abs(dx) > Math.abs(dy) ? 'x' : 'y'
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
