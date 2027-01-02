package com.zed.tactics

import android.content.Context
import android.graphics.*
import android.view.*
import kotlin.math.*
import kotlin.random.Random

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

    // Procedural offscreen map layer (sand, asphalt, sidewalks, crosswalks, building shadows)
    private val mapBitmap: Bitmap = Bitmap.createBitmap(W.toInt(), H.toInt(), Bitmap.Config.ARGB_8888)
    private val treePositions = listOf(
        Pair(510f, 340f), Pair(515f, 390f), Pair(1120f, 240f), Pair(1165f, 270f),
        Pair(1740f, 310f), Pair(1785f, 350f), Pair(1750f, 920f), Pair(1810f, 960f),
        Pair(420f, 1080f), Pair(470f, 1110f), Pair(1030f, 1150f), Pair(1640f, 1280f)
    )

    private val pinch = ScaleGestureDetector(c, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
        override fun onScale(d: ScaleGestureDetector): Boolean {
            zoom = (zoom * d.scaleFactor).coerceIn(.5f, 2.5f)
            return true
        }
    })

    init {
        holder.addCallback(this)
        bakeStaticMap()
    }

    /** Generates the gritty desert-urban base map once at startup for 60fps performance */
    private fun bakeStaticMap() {
        val c = Canvas(mapBitmap)
        val mp = Paint(Paint.ANTI_ALIAS_FLAG)
        val rng = Random(42)

        // 1. Dusty desert-concrete base
        c.drawColor(0xFFC5B99E.toInt())
        for (i in 0..9000) {
            val shade = rng.nextInt(32) - 16
            mp.color = Color.argb(45, (185 + shade).coerceIn(0, 255), (173 + shade).coerceIn(0, 255), (146 + shade).coerceIn(0, 255))
            c.drawRect(rng.nextFloat() * W, rng.nextFloat() * H, rng.nextFloat() * W + 18f, rng.nextFloat() * H + 18f, mp)
        }

        // 2. Main asphalt avenues (horizontal & vertical grid)
        mp.color = 0xFF565854.toInt()
        for (row in 0..2) {
            val ry = 420f + row * 530f
            c.drawRect(0f, ry, W, ry + 110f, mp)
        }
        for (col in 0..3) {
            val cx = 500f + col * 600f
            c.drawRect(cx, 0f, cx + 96f, H, mp)
        }

        // 3. Asphalt noise & tire wear
        for (i in 0..3500) {
            mp.color = if (rng.nextBoolean()) 0x22000000 else 0x1AFFFFFF
            val x = rng.nextFloat() * W
            val y = rng.nextFloat() * H
            c.drawPoint(x, y, mp)
        }

        // 4. Sidewalk aprons around buildings
        for (b in world.buildings) {
            mp.color = 0xFF9C968A.toInt()
            c.drawRect(b.left - 24f, b.top - 24f, b.right + 24f, b.bottom + 24f, mp)
            mp.style = Paint.Style.STROKE
            mp.strokeWidth = 3f
            mp.color = 0xFF6B665D.toInt()
            c.drawRect(b.left - 24f, b.top - 24f, b.right + 24f, b.bottom + 24f, mp)
            mp.style = Paint.Style.FILL
        }

        // 5. Crosswalks & lane lines
        mp.color = 0xBBD8D4C8.toInt()
        for (row in 0..2) {
            val ry = 420f + row * 530f
            for (col in 0..3) {
                val cx = 500f + col * 600f
                for (k in 0..5) {
                    c.drawRect(cx - 18f, ry + 10f + k * 16f, cx - 2f, ry + 20f + k * 16f, mp)
                    c.drawRect(cx + 98f, ry + 10f + k * 16f, cx + 114f, ry + 20f + k * 16f, mp)
                }
            }
        }
        mp.color = 0xAAC9B458.toInt()
        for (col in 0..3) {
            val cx = 500f + col * 600f + 46f
            var y = 0f
            while (y < H) {
                c.drawRect(cx, y, cx + 4f, y + 32f, mp)
                y += 64f
            }
        }

        // 6. Marked Concrete Helipad (bottom center)
        val px = world.padX
        val py = world.padY
        mp.color = 0xFF8C877C.toInt()
        c.drawRect(px - 105f, py - 105f, px + 105f, py + 105f, mp)
        mp.style = Paint.Style.STROKE
        mp.strokeWidth = 6f
        mp.color = 0xDDE5E0D0.toInt()
        c.drawCircle(px, py, 82f, mp)
        mp.style = Paint.Style.FILL
        mp.textSize = 76f
        mp.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        c.drawText("H", px - 27f, py + 27f, mp)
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

    private fun dot(c: Canvas, x: Float, y: Float, rad: Float, color: Int, line: Boolean = false, stroke: Float = 3f) {
        p.style = if (line) Paint.Style.STROKE else Paint.Style.FILL
        p.strokeWidth = stroke
        p.color = color
        c.drawCircle(x, y, rad, p)
    }

    private fun text(c: Canvas, s: String, x: Float, y: Float, size: Float = 3f, color: Int = Color.WHITE) {
        p.style = Paint.Style.FILL
        p.color = color
        p.textSize = size * u
        p.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        c.drawText(s, x, y, p)
    }

    private fun drawBuilding(c: Canvas, b: RectF, ruined: Boolean, seed: Int) {
        if (ruined) {
            // Scorched rubble pit
            box(c, b.left, b.top, b.width(), b.height(), 0xFF4F4A43.toInt())
            val rng = Random(seed)
            for (k in 0..42) {
                val rx = b.left + rng.nextFloat() * (b.width() - 28f)
                val ry = b.top + rng.nextFloat() * (b.height() - 22f)
                val col = when (k % 4) {
                    0 -> 0xFF9C9388.toInt()
                    1 -> 0xFF6B6359.toInt()
                    2 -> 0xFF3A3530.toInt()
                    else -> 0xFFB8AFA2.toInt()
                }
                box(c, rx, ry, 14f + rng.nextFloat() * 22f, 10f + rng.nextFloat() * 18f, col)
            }
            dot(c, b.centerX(), b.centerY(), min(b.width(), b.height()) * 0.28f, 0x88201B18.toInt())
            return
        }

        // Ground drop shadow (bottom-right)
        box(c, b.left + 16f, b.top + 16f, b.width(), b.height(), 0x66000000)

        // Outer concrete parapet wall
        box(c, b.left, b.top, b.width(), b.height(), 0xFF7D786E.toInt())
        // Inner recessed roof deck
        box(c, b.left + 12f, b.top + 12f, b.width() - 24f, b.height() - 24f, 0xFFD0C9BC.toInt())
        // Subtle partition wall line across roof
        box(c, b.left + b.width() * 0.52f, b.top + 12f, 8f, b.height() - 24f, 0xFF8C867C.toInt())

        // Rooftop AC units & grates (like reference image)
        val acX = b.left + 32f
        val acY = b.top + 32f
        box(c, acX, acY, 56f, 56f, 0xFF8A857C.toInt())
        for (gx in 0..1) for (gy in 0..1) {
            dot(c, acX + 16f + gx * 24f, acY + 16f + gy * 24f, 9f, 0xFF2D2B28.toInt())
        }
        // Secondary vent box
        box(c, b.right - 92f, b.bottom - 86f, 60f, 50f, 0xFF9E988E.toInt())
        box(c, b.right - 84f, b.bottom - 78f, 44f, 34f, 0xFF524F4A.toInt())
        // Parapet border outline
        p.style = Paint.Style.STROKE
        p.strokeWidth = 3f
        p.color = 0xFF3E3B36.toInt()
        c.drawRect(b, p)
        p.style = Paint.Style.FILL
    }

    private fun drawTree(c: Canvas, x: Float, y: Float) {
        dot(c, x + 8f, y + 8f, 32f, 0x55000000)
        dot(c, x, y, 30f, 0xFF1F3D1B.toInt())
        dot(c, x - 6f, y - 5f, 22f, 0xFF2E5A27.toInt())
        dot(c, x + 6f, y - 8f, 16f, 0xFF437A37.toInt())
    }

    private fun drawCar(c: Canvas, car: RectF, dead: Boolean, idx: Int) {
        if (dead) {
            box(c, car.left, car.top, car.width(), car.height(), 0xFF221F1D.toInt())
            dot(c, car.centerX(), car.centerY(), 16f, 0x77120F0D.toInt())
            return
        }
        // Shadow
        box(c, car.left + 4f, car.top + 4f, car.width(), car.height(), 0x55000000)
        val body = when (idx % 4) {
            0 -> 0xFFD9D6CE.toInt()
            1 -> 0xFF4A5A70.toInt()
            2 -> 0xFF8C443B.toInt()
            else -> 0xFF6B7B6E.toInt()
        }
        box(c, car.left, car.top, car.width(), car.height(), body)
        // Windshield & roof glass
        box(c, car.left + 10f, car.top + 4f, car.width() - 20f, car.height() - 8f, 0xFF252A30.toInt())
        box(c, car.left + 18f, car.top + 6f, car.width() - 36f, car.height() - 12f, body)
    }

    private fun render(c: Canvas) {
        val w = world
        val s = zoom * height / 800f
        c.drawColor(0xFF181B1A.toInt())
        c.save()
        val j = if (w.shake > 0) (Math.random().toFloat() - .5f) * w.shake else 0f
        c.translate(width / 2f + j, height / 2f + j)
        c.scale(s, s)
        c.translate(-camX, -camY)

        // Base map texture
        c.drawBitmap(mapBitmap, 0f, 0f, null)

        // Persistent blood & crater decals
        r.set(0f, 0f, W, H)
        c.drawBitmap(w.decals, null, r, p)

        // Parked cars
        for (i in w.cars.indices) {
            drawCar(c, w.cars[i], w.carDead[i], i)
        }

        // Buildings & rubble
        for (i in w.buildings.indices) {
            drawBuilding(c, w.buildings[i], w.ruined[i], i + 100)
        }

        // Zombies (crimson hordes matching reference!)
        for (i in 0 until MAX_Z) if (w.zhp[i] > 0) {
            val zx = w.zx[i]
            val zy = w.zy[i]
            when (w.ztype[i]) {
                1 -> { // Runner
                    dot(c, zx + 2, zy + 2, 6f, 0x44000000)
                    dot(c, zx, zy, 6.5f, 0xFFE65100.toInt())
                }
                2 -> { // Brute
                    dot(c, zx + 3, zy + 3, 13f, 0x55000000)
                    dot(c, zx, zy, 12.5f, 0xFF6A1B9A.toInt())
                    dot(c, zx, zy, 6f, 0xFFB71C1C.toInt())
                }
                else -> { // Walker
                    dot(c, zx + 2, zy + 2, 7.5f, 0x44000000)
                    dot(c, zx, zy, 7.5f, 0xFFB71C1C.toInt())
                }
            }
        }

        // Civilians
        for (v in w.civs) if (v.active) {
            dot(c, v.x + 2, v.y + 2, 9f, 0x44000000)
            dot(c, v.x, v.y, 9f, 0xFFECEFF1.toInt())
        }

        // Soldiers with crisp tactical range rings
        for (m in w.squad) if (m.active) {
            if (m === sel) {
                dot(c, m.x, m.y, m.gun.range, 0x4400E5FF, true, 2f)
                dot(c, m.x, m.y, 24f, Color.CYAN, true, 3f)
            }
            dot(c, m.x + 2, m.y + 2, 11f, 0x55000000)
            dot(c, m.x, m.y, 11f, m.color)
            dot(c, m.x, m.y, 5f, 0xFF1A2022.toInt())
        }

        // APC / Tank with treads & rotating turret
        val a = w.apc
        if (a.hp > 0) {
            c.save()
            c.translate(a.x, a.y)
            c.rotate(Math.toDegrees(w.apcAngle.toDouble()).toFloat())
            // Shadow
            box(c, -30f, -18f, 68f, 44f, 0x55000000)
            // Treads
            box(c, -34f, -22f, 68f, 8f, 0xFF232620.toInt())
            box(c, -34f, 14f, 68f, 8f, 0xFF232620.toInt())
            // Hull
            box(c, -32f, -16f, 64f, 32f, 0xFF5D6B4F.toInt())
            // Turret & barrel
            dot(c, -2f, 0f, 14f, 0xFF3E4A34.toInt())
            box(c, 0f, -4f, 44f, 8f, 0xFF293022.toInt())
            c.restore()
            if (a === sel) dot(c, a.x, a.y, 48f, 0xFF69F0AE.toInt(), true, 3.5f)
        }

        // Trees drawn above ground entities for canopy depth
        for ((tx, ty) in treePositions) {
            drawTree(c, tx, ty)
        }

        // Glowing muzzle tracers
        p.color = 0xFFFFF59D.toInt()
        p.strokeWidth = 3f
        c.drawLines(w.shots, 0, w.shotN, p)

        // Missile target reticle
        if (w.strike > 0) {
            dot(c, w.strikeX, w.strikeY, 40 + w.strike * 80, Color.RED, true, 4f)
            dot(c, w.strikeX, w.strikeY, 10f, Color.RED)
        }

        // Layered white-yellow-orange explosion bloom
        if (w.boom > 0) {
            val t = (1f - w.boom * 2f).coerceIn(0f, 1f)
            dot(c, w.boomX, w.boomY, w.boomR * (0.4f + t * 0.7f), 0xAAFF6D00.toInt())
            dot(c, w.boomX, w.boomY, w.boomR * 0.55f * (1f - t * 0.3f), 0xDDFFD54F.toInt())
            dot(c, w.boomX, w.boomY, w.boomR * 0.28f, 0xEEFFFFFF.toInt())
        }

        // Extraction Helicopter with blurred spinning rotor disc
        if (w.heli) {
            val y = w.padY + max(0f, 4 - w.heliT) * 120
            val hx = w.padX
            // Drop shadow
            dot(c, hx + 22f, y + 22f, 56f, 0x44000000)
            // Tail boom
            box(c, hx - 8f, y - 92f, 16f, 75f, 0xFF39454E.toInt())
            box(c, hx - 22f, y - 92f, 44f, 10f, 0xFF28323A.toInt())
            // Fuselage
            dot(c, hx, y, 28f, 0xFF45535E.toInt())
            box(c, hx - 22f, y - 24f, 44f, 56f, 0xFF39454E.toInt())
            // Translucent rotor blur disc
            dot(c, hx, y, 88f, 0x33111416)
            val g = w.heliT * 26f
            p.color = 0xAACFD8DC.toInt()
            p.strokeWidth = 6f
            c.drawLine(hx - cos(g) * 86, y - sin(g) * 86, hx + cos(g) * 86, y + sin(g) * 86, p)
            c.drawLine(hx - cos(g + 1.57f) * 86, y - sin(g + 1.57f) * 86, hx + cos(g + 1.57f) * 86, y + sin(g + 1.57f) * 86, p)
        }

        c.restore()
        hud(c)
    }

    private fun hud(c: Canvas) {
        val w = world
        val vw = width.toFloat()
        val vh = height.toFloat()

        // Dark tactical Top Bar
        box(c, 0f, 0f, vw, 10 * u, 0xEE0D1A1C.toInt())
        box(c, 0f, 10 * u - 2f, vw, 2f, 0xFF2C4246.toInt())

        // Settings/Pause gear
        dot(c, 5.5f * u, 5 * u, 3.6f * u, 0xFFC5D632.toInt())
        text(c, if (paused) "▶" else "II", 4.1f * u, 6.4f * u, 3.6f, Color.BLACK)

        // Abort button
        dot(c, 13.5f * u, 5 * u, 3.4f * u, 0xFF8C1D18.toInt(), true, 4f)
        text(c, "✕", 12.1f * u, 6.3f * u, 3.2f, 0xFFFF5252.toInt())

        // Skull & Kill Counter
        dot(c, 22f * u, 5 * u, 2.8f * u, 0xFF7F1616.toInt())
        text(c, "${w.kills}", 26.5f * u, 6.5f * u, 4.2f, Color.WHITE)

        // Squad & Survivor status pips
        val pipStart = vw * 0.34f
        w.squad.forEachIndexed { i, m ->
            val col = when {
                m.out -> 0xFF00E5FF.toInt()
                m.hp > 0 -> 0xFF66BB6A.toInt()
                else -> 0xFFD32F2F.toInt()
            }
            box(c, pipStart + i * 3.4f * u, 2.6f * u, 2.2f * u, 4.8f * u, col)
        }
        w.civs.forEachIndexed { i, v ->
            val col = if (v.out) 0xFF00E5FF.toInt() else if (v.active) 0xFF81C784.toInt() else 0xFFD32F2F.toInt()
            box(c, pipStart + (i + 5) * 3.4f * u, 3.2f * u, 1.8f * u, 4.2f * u, col)
        }

        // Radar (top right)
        val rx = vw - 22 * u
        val ry = 5 * u
        dot(c, rx, ry, 4.2f * u, 0xFF0B2E16.toInt())
        dot(c, rx, ry, 4.2f * u, 0xFF2E7D32.toInt(), true, 2f)
        val k = 7.6f * u / W
        for (i in 0 until MAX_Z) if (w.zhp[i] > 0) {
            box(c, rx + (w.zx[i] - W / 2) * k, ry + (w.zy[i] - H / 2) * k, 2.5f, 2.5f, Color.RED)
        }
        for (m in w.squad) if (m.active) {
            box(c, rx + (m.x - W / 2) * k, ry + (m.y - H / 2) * k, 4.5f, 4.5f, Color.CYAN)
        }

        // Mission Timer
        val t = w.time.toInt()
        text(c, "%02d:%02d".format(t / 60, t % 60), vw - 14.5f * u, 6.4f * u, 3.8f, Color.WHITE)

        // Bottom Tactical Squad Cards
        val cw = vw * .2f
        val top = vh - 22 * u
        w.squad.forEachIndexed { i, m ->
            val l = i * cw
            val selected = m === sel
            // Outer border glow
            box(c, l + 4, top, cw - 8, 22 * u, if (selected) m.color else 0xFF3E4548.toInt())
            // Inner dark panel
            box(c, l + 7, top + 3, cw - 14, 22 * u - 6, 0xF21A1F22.toInt())

            // Name & weapon
            val nameColor = if (m.hp <= 0) Color.RED else if (m.out) Color.CYAN else Color.WHITE
            text(c, m.name.uppercase(), l + 2 * u, top + 4.5f * u, 2.9f, nameColor)
            val ammoLabel = if (m.reloadTimer > 0f) "RELOAD" else "${m.ammo}"
            text(c, ammoLabel, l + cw - 7.5f * u, top + 12.2f * u, 3.2f, if (m.reloadTimer > 0f) Color.YELLOW else Color.WHITE)
            text(c, "${m.gun}", l + 2 * u, top + 8.5f * u, 2.2f, 0xFFB0BEC5.toInt())

            // HP bar
            box(c, l + 2 * u, top + 10.2f * u, (cw - 11f * u), 1.4f * u, 0xFF263238.toInt())
            box(c, l + 2 * u, top + 10.2f * u, (cw - 11f * u) * max(0f, m.hp) / 100f, 1.4f * u, 0xFF66BB6A.toInt())

            // Stamina / Reload bar
            box(c, l + 2 * u, top + 12.2f * u, (cw - 11f * u), 1.2f * u, 0xFF263238.toInt())
            if (m.reloadTimer > 0f) {
                val pct = 1f - (m.reloadTimer / m.gun.reloadTime).coerceIn(0f, 1f)
                box(c, l + 2 * u, top + 12.2f * u, (cw - 11f * u) * pct, 1.2f * u, Color.CYAN)
            } else {
                box(c, l + 2 * u, top + 12.2f * u, (cw - 11f * u) * m.stamina / 100f, 1.2f * u, 0xFF5C6BC0.toInt())
            }

            // AUTOFIRE bar button
            box(c, l + 7, top + 15.2f * u, cw - 14, 6.2f * u, if (m.auto) 0xFFBF2618.toInt() else 0xFF2B3438.toInt())
            text(c, if (m.auto) "AUTOFIRE ON" else "AUTOFIRE OFF", l + 2.8f * u, top + 19.3f * u, 2.5f, Color.WHITE)
        }

        // TLAM-C Missile card (bottom right)
        val ml = 4 * cw + 4
        box(c, ml, top, cw - 8, 22 * u, if (aiming) 0xFFD84315.toInt() else 0xF21A1F22.toInt())
        text(c, "TLAM-C", ml + 2.5f * u, top + 5.5f * u, 2.8f, 0xFFB0BEC5.toInt())
        // Stylized missile graphic
        box(c, ml + 3.5f * u, top + 9.5f * u, 10f * u, 2.8f * u, 0xFFCFD8DC.toInt())
        text(c, "${w.missiles}", ml + cw - 6.5f * u, top + 17.5f * u, 4.4f, Color.WHITE)

        // End-of-mission overlay
        if (over()) {
            box(c, 0f, 0f, vw, vh, 0x99000000.toInt())
            val title = if (w.missionState == 1) "EXTRACTED — ${w.kills} KILLS" else "SQUAD LOST — ${w.kills} KILLS"
            text(c, "$title  (TAP TO RESTART)", vw * .2f, vh / 2, 5.2f, if (w.missionState == 1) Color.GREEN else Color.RED)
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
                    if (dragged && e.pointerCount == 1 && 
