package com.zed.tactics

import android.content.Context
import android.graphics.*
import android.view.*
import kotlin.math.*

class GameView(c: Context) : SurfaceView(c), Runnable, SurfaceHolder.Callback {
    @Volatile var paused = false
    @Volatile private var running = false
    private var thread: Thread? = null
    private var world = World()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private var camX = 1200f
    private var camY = 800f
    private var zoom = 1f
    private var sel: Unit2? = world.squad[0]
    private var aiming = false
    private val u get() = height / 100f
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var dragged = false

    private val pinch = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            zoom = (zoom * d.scaleFactor).coerceIn(.5f, 2.5f)
            return true
        }
    })

    init {
        holder.addCallback(this)
    }

    override fun surfaceCreated(h: SurfaceHolder) {
        running = true
        thread = Thread(this).also { it.start() }
    }

    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, ht: Int) {}
    override fun surfaceDestroyed(h: SurfaceHolder) {
        running = false
        thread?.join()
    }

    private fun over() = world.missionState != 0

    override fun run() {
        var last = System.nanoTime()
        while (running) {
            val now = System.nanoTime()
            val dt = min(.05f, (now - last) / 1e9f)
            last = now
            val cv = holder.lockHardwareCanvas() ?: continue
            try {
                synchronized(this) {
                    if (!paused && !over()) world.update(dt)
                    render(cv)
                }
            } finally {
                holder.unlockCanvasAndPost(cv)
            }
        }
    }

    private fun box(c: Canvas, l: Float, t: Float, w: Float, h: Float, color: Int) {
        p.style = Paint.Style.FILL
        p.color = color
        c.drawRect(l, t, l + w, t + h, p)
    }

    private fun dot(c: Canvas, x: Float, y: Float, rad: Float, color: Int, line: Boolean = false) {
        p.style = if (line) Paint.Style.STROKE else Paint.Style.FILL
        p.strokeWidth = 3f
        p.color = color
        c.drawCircle(x, y, rad, p)
    }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float = 3f, color: Int = Color.WHITE) {
        p.style = Paint.Style.FILL
        p.color = color
        p.textSize = size * u
        c.drawText(s, x, y, p)
    }

    private fun render(c: Canvas) {
        val w = world
        val s = zoom * height / 800f
        c.drawColor(Color.BLACK)
        c.save()
        val j = if (w.shake > 0) (Math.random().toFloat() - .5f) * w.shake else 0f
        c.translate(width / 2f + j, height / 2f + j)
        c.scale(s, s)
        c.translate(-camX, -camY)

        // Asphalt & sidewalks
        box(c, 0f, 0f, W, H, 0xFF3A3B3D.toInt())
        for (b in w.buildings) {
            box(c, b.left - 25, b.top - 25, b.width() + 50, b.height() + 50, 0xFF67686A.toInt())
        }
        // Road lane markings
        for (i in 0..3) {
            var y = 0f
            while (y < H) {
                box(c, 25f + i * 600 + 560, y, 6f, 30f, 0xFFB9A64A.toInt())
                y += 70
            }
        }

        // Blood & crater decals
        r.set(0f, 0f, W, H)
        c.drawBitmap(w.decals, null, r, p)

        // Marked Helipad
        dot(c, w.padX, w.padY, 90f, 0x441B5E20)
        dot(c, w.padX, w.padY, 90f, Color.WHITE, true)
        p.style = Paint.Style.FILL
        p.color = 0xAAFFFFFF.toInt()
        p.textSize = 68f
        c.drawText("H", w.padX - 24f, w.padY + 24f, p)

        // Destructible parked cars
        for (i in w.cars.indices) {
            val car = w.cars[i]
            if (w.carDead[i]) {
                box(c, car.left, car.top, car.width(), car.height(), 0xFF23201E.toInt())
            } else {
                val carColor = if (i % 3 == 0) 0xFF4A5A70.toInt() else if (i % 3 == 1) 0xFF70433A.toInt() else 0xFF566B58.toInt()
                box(c, car.left, car.top, car.width(), car.height(), carColor)
                box(c, car.left + 8, car.top + 5, car.width() - 16, car.height() - 10, 0xFF2B3238.toInt())
            }
        }

        // Trees
        for (i in 0..9) dot(c, 40f + i * 250, 1060f, 24f, 0xFF23421F.toInt())

        // Buildings with rooftop AC units / rubble
        for (i in w.buildings.indices) {
            val b = w.buildings[i]
            if (w.ruined[i]) {
                for (k in 0..30) {
                    box(c, b.left + (k * 97) % b.width(), b.top + (k * 61) % b.height(), 26f, 18f, 0xFF55504A.toInt())
                }
            } else {
                box(c, b.left, b.top, b.width(), b.height(), 0xFF52433C.toInt())
                box(c, b.left + 14, b.top + 14, b.width() - 28, b.height() - 28, 0xFF6B5A50.toInt())
                // Rooftop AC units
                box(c, b.left + 40, b.top + 40, 38f, 38f, 0xFF8C8680.toInt())
                box(c, b.left + 90, b.top + 40, 28f, 28f, 0xFF7A7570.toInt())
                box(c, b.right - 85, b.bottom - 75, 46f, 34f, 0xFF8C8680.toInt())
            }
        }

        // Zombies (0 = Walker, 1 = Runner, 2 = Brute)
        for (i in 0 until MAX_Z) if (w.zhp[i] > 0) {
            when (w.ztype[i]) {
                1 -> dot(c, w.zx[i], w.zy[i], 7f, 0xFFFFB74D.toInt())  // Runner
                2 -> dot(c, w.zx[i], w.zy[i], 13f, 0xFF8E24AA.toInt()) // Brute
                else -> dot(c, w.zx[i], w.zy[i], 8f, 0xFF7E9B57.toInt()) // Walker
            }
        }

        // Civilians
        for (v in w.civs) if (v.active) dot(c, v.x, v.y, 10f, Color.WHITE)

        // Soldiers
        for (m in w.squad) if (m.active) {
            dot(c, m.x, m.y, 12f, m.color)
            if (m === sel) {
                dot(c, m.x, m.y, 20f, Color.CYAN, true)
                dot(c, m.x, m.y, m.gun.range, 0x6000FFFF, true)
            }
        }

        // APC with rotating turret
        val a = w.apc
        if (a.hp > 0) {
            c.save()
            c.translate(a.x, a.y)
            c.rotate(Math.toDegrees(w.apcAngle.toDouble()).toFloat())
            box(c, -32f, -20f, 64f, 40f, 0xFF4B5D32.toInt())
            dot(c, 0f, 0f, 13f, 0xFF2D3A1D.toInt())
            box(c, 0f, -4f, 42f, 8f, 0xFF1F2815.toInt())
            c.restore()
            if (a === sel) dot(c, a.x, a.y, 46f, Color.GREEN, true)
        }

        // Tracers
        p.color = 0xFFFFE28A.toInt()
        p.strokeWidth = 2.5f
        c.drawLines(w.shots, 0, w.shotN, p)

        // Missile reticle
        if (w.strike > 0) {
            dot(c, w.strikeX, w.strikeY, 40 + w.strike * 80, Color.RED, true)
            dot(c, w.strikeX, w.strikeY, 8f, Color.RED)
        }

        // Explosion
        if (w.boom > 0) {
            dot(c, w.boomX, w.boomY, w.boomR * (1 - w.boom), 0xCCFF7A00.toInt())
            dot(c, w.boomX, w.boomY, w.boomR * .4f * w.boom * 2, Color.YELLOW)
        }

        // Extraction Helicopter with shadow & dual rotor blur
        if (w.heli) {
            val y = w.padY + max(0f, 4 - w.heliT) * 120
            dot(c, w.padX + 18, y + 18, 52f, 0x55000000)
            box(c, w.padX - 50, y - 18, 100f, 36f, 0xFF2F3B2F.toInt())
            val g = w.heliT * 24f
            p.color = Color.LTGRAY
            p.strokeWidth = 7f
            c.drawLine(w.padX - cos(g) * 82, y - sin(g) * 82, w.padX + cos(g) * 82, y + sin(g) * 82, p)
            c.drawLine(w.padX - cos(g + 1.57f) * 82, y - sin(g + 1.57f) * 82, w.padX + cos(g + 1.57f) * 82, y + sin(g + 1.57f) * 82, p)
        }

        c.restore()
        hud(c)
    }

    private fun hud(c: Canvas) {
        val w = world
        val vw = width.toFloat()
        val vh = height.toFloat()

        // Top Bar
        box(c, 0f, 0f, vw, 9 * u, 0xDD15181A.toInt())
        text(c, if (paused) "▶" else "II", 3 * u, 6.5f * u, 5f)
        text(c, "☠ ${w.kills} / ${w.zhp.count { it > 0 }} left", 12 * u, 6 * u)
        text(
            c,
            "Squad ${w.squad.count { it.active }}  Civ ${w.civs.count { it.active }}  Out ${w.squad.count { it.out } + w.civs.count { it.out }}",
            vw * .38f, 6 * u
        )
        val t = w.time.toInt()
        text(c, "%02d:%02d".format(t / 60, t % 60), vw - 42 * u, 6 * u)
        text(c, "ABORT", vw - 30 * u, 6 * u, 3f, Color.RED)

        // Radar
        val rx = vw - 10 * u
        val ry = 11 * u
        dot(c, rx, ry, 9 * u, 0xCC0C2A14.toInt())
        dot(c, rx, ry, 9 * u, Color.GREEN, true)
        val k = 14 * u / W
        for (i in 0 until MAX_Z) if (w.zhp[i] > 0) {
            val zCol = if (w.ztype[i] == 2) Color.MAGENTA else Color.RED
            box(c, rx + (w.zx[i] - W / 2) * k, ry + (w.zy[i] - H / 2) * k, 3f, 3f, zCol)
        }
        for (m in w.squad) if (m.active) {
            box(c, rx + (m.x - W / 2) * k, ry + (m.y - H / 2) * k, 7f, 7f, Color.CYAN)
        }

        // Bottom Cards
        val cw = vw * .2f
        val top = vh - 22 * u
        w.squad.forEachIndexed { i, m ->
            val l = i * cw
            box(c, l + 4, top, cw - 8, 22 * u, if (m === sel) m.color else 0xFF555555.toInt())
            box(c, l + 8, top + 4, cw - 16, 22 * u - 8, 0xF015181A.toInt())
            text(c, if (m.hp <= 0) "${m.name} KIA" else if (m.out) "${m.name} OUT" else m.name, l + 2 * u, top + 4 * u, 3f, m.color)

            if (m.reloadTimer > 0f) {
                text(c, "RELOADING...", l + 2 * u, top + 8 * u, 2.5f, Color.YELLOW)
            } else {
                text(c, "${m.gun} ${m.ammo}/${m.reserve}", l + 2 * u, top + 8 * u, 2.5f)
            }

            // HP bar
            box(c, l + 2 * u, top + 10 * u, (cw - 4 * u) * max(0f, m.hp) / 100, u, Color.RED)
            // Stamina / Reload bar
            if (m.reloadTimer > 0f) {
                val pct = 1f - (m.reloadTimer / m.gun.reloadTime).coerceIn(0f, 1f)
                box(c, l + 2 * u, top + 12 * u, (cw - 4 * u) * pct, u, Color.CYAN)
            } else {
                box(c, l + 2 * u, top + 12 * u, (cw - 4 * u) * m.stamina / 100, u, Color.YELLOW)
            }

            text(c, "AUTOFIRE " + if (m.auto) "ON" else "OFF", l + 2 * u, top + 19 * u, 3f, if (m.auto) Color.GREEN else Color.GRAY)
        }

        // TLAM-C Button
        box(c, 4 * cw + 4, top, cw - 8, 22 * u, if (aiming) 0xFFAA2200.toInt() else 0xEE33201A.toInt())
        text(c, "TLAM-C x${w.missiles}", 4 * cw + 2 * u, top + 13 * u, 4f)

        // End of mission banner
        if (over()) {
            box(c, 0f, 0f, vw, vh, 0x99000000.toInt())
            val title = if (w.missionState == 1) "EXTRACTED — ${w.kills} KILLS" else "SQUAD LOST — ${w.kills} KILLS"
            text(c, "$title  (TAP TO RESTART)", vw * .20f, vh / 2, 5.5f, if (w.missionState == 1) Color.GREEN else Color.RED)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        synchronized<Unit>(this) {
            pinch.onTouchEvent(e)
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.x; downY = e.y; lastX = e.x; lastY = e.y; dragged = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> dragged = true
                MotionEvent.ACTION_MOVE -> {
                    if (hypot(e.x - downX, e.y - downY) > 3 * u) dragged = true
                    if (dragged && e.pointerCount == 1 && !pinch.isInProgress) {
                        val s = zoom * height / 800f
                        camX = (camX - (e.x - lastX) / s).coerceIn(0f, W)
                        camY = (camY - (e.y - lastY) / s).coerceIn(0f, H)
                    }
                    lastX = e.x; lastY = e.y
                }
                MotionEvent.ACTION_UP -> if (!dragged) tap(e.x, e.y)
            }
        }
        return true
    }

    private fun tap(x: Float, y: Float) {
        val w = world
        if (over()) {
            world = World()
            sel = world.squad[0]
            return
        }
        if (y < 9 * u) {
            if (x < 10 * u) paused = !paused
            else if (x in width - 32 * u..width - 18 * u) w.extract()
            return
        }
        if (paused) return
        if (y > height - 22 * u) {
            val i = (x / (width * .2f)).toInt()
            if (i >= 4) aiming = !aiming && w.missiles > 0
            else {
                val m = w.squad[i]
                if (y > height - 8 * u) m.auto = !m.auto else sel = m
            }
            return
        }
        val s = zoom * height / 800f
        val mx = camX + (x - width / 2f) / s
        val my = camY + (y - height / 2f) / s
        if (aiming) {
            w.callStrike(mx, my)
            aiming = false
        } else if (w.apc.hp > 0 && hypot(mx - w.apc.x, my - w.apc.y) < 45) {
            sel = w.apc
        } else {
            sel?.order(mx, my)
        }
    }
}
