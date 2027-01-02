package com.zed.tactics
import android.graphics.*
import kotlin.math.*
import kotlin.random.Random

const val W = 2400f; const val H = 1600f
const val MAX_Z = 260; const val CELL = 80; const val COLS = 30; const val ROWS = 20
enum class Gun(val range: Float, val rate: Float, val mag: Int, val dmg: Float) {
    RIFLE(300f, .18f, 30, 25f), SHOTGUN(160f, .8f, 8, 60f), SNIPER(520f, 1.3f, 5, 120f), SMG(220f, .09f, 40, 14f)
}
open class Unit2(var x: Float, var y: Float) {
    var tx = x; var ty = y; var hp = 100f; var out = false
    val active get() = hp > 0 && !out
    fun order(a: Float, b: Float) { tx = a; ty = b }
}
class Soldier(val name: String, val gun: Gun, val color: Int, x: Float, y: Float) : Unit2(x, y) {
    var stamina = 100f; var ammo = gun.mag; var reserve = gun.mag * 8; var cool = 0f; var auto = true
}

class World {
    val buildings = mutableListOf<RectF>(); val ruined = BooleanArray(12)
    val squad = listOf(
        Soldier("Reyes", Gun.RIFLE, Color.CYAN, 1140f, 780f), Soldier("Kova", Gun.SHOTGUN, Color.GREEN, 1200f, 780f),
        Soldier("Okafor", Gun.SNIPER, Color.YELLOW, 1140f, 830f), Soldier("Lind", Gun.SMG, Color.MAGENTA, 1200f, 830f))
    val apc = Unit2(1280f, 800f).apply { hp = 600f }
    val civs = listOf(Unit2(500f, 800f), Unit2(1900f, 790f), Unit2(1200f, 250f))
    val zx = FloatArray(MAX_Z); val zy = FloatArray(MAX_Z); val zhp = FloatArray(MAX_Z)
    private val head = IntArray(COLS * ROWS); private val next = IntArray(MAX_Z)
    val decals: Bitmap = Bitmap.createBitmap(1200, 800, Bitmap.Config.ARGB_8888)
    private val dc = Canvas(decals).apply { scale(.5f, .5f) }
    private val dp = Paint(Paint.ANTI_ALIAS_FLAG)
    var kills = 0; var time = 180f; var missiles = 3; var heli = false; var heliT = 0f
    var strikeX = 0f; var strikeY = 0f; var strike = 0f; var shake = 0f
    var boomX = 0f; var boomY = 0f; var boomR = 0f; var boom = 0f
    var shotN = 0; val shots = FloatArray(64); private var cannon = 0f; private var spawn = 0f
    val padX = 1200f; val padY = 1450f

    init {
        for (r in 0..2) for (c in 0..3) {
            val l = 80f + c * 600; val t = 80f + r * 530
            buildings.add(RectF(l, t, l + 420, t + if (r == 2) 250f else 340f))
        }
        buildings[9].offset(-60f, 0f); buildings[10].offset(100f, 0f)
        repeat(200) { spawnZ() }
    }
    private fun spawnZ() {
        val i = zhp.indexOfFirst { it <= 0 }; if (i < 0) return
        val side = Random.nextInt(4)
        zx[i] = if (side == 0) 10f else if (side == 1) W - 10 else Random.nextFloat() * W
        zy[i] = if (side == 2) 10f else if (side == 3) H - 10 else Random.nextFloat() * H
        zhp[i] = 50f
    }
    private fun blocked(x: Float, y: Float): Boolean {
        for (i in buildings.indices) if (!ruined[i] && buildings[i].contains(x, y)) return true
        return false
    }
    private fun walk(u: Unit2, speed: Float, dt: Float): Boolean {
        val dx = u.tx - u.x; val dy = u.ty - u.y; val d = hypot(dx, dy)
        if (d < 4) return false
        val s = min(d, speed * dt) / d
        if (!blocked(u.x + dx * s, u.y)) u.x += dx * s
        if (!blocked(u.x, u.y + dy * s)) u.y += dy * s
        return true
    }
    private fun hit(i: Int, dmg: Float) {
        if (zhp[i] <= 0) return
        zhp[i] -= dmg
        if (zhp[i] <= 0) {
            kills++; dp.color = 0xAA7A0C0C.toInt()
            dc.drawCircle(zx[i], zy[i], 9f, dp); dc.drawCircle(zx[i] + 8, zy[i] + 5, 4f, dp)
        }
    }
    private fun nearest(x: Float, y: Float, range: Float): Int {
        var best = -1; var bd = range * range
        for (i in 0 until MAX_Z) if (zhp[i] > 0) {
            val d = (zx[i] - x).pow(2) + (zy[i] - y).pow(2)
            if (d < bd) { bd = d; best = i }
        }
        return best
    }
    private fun tracer(a: Float, b: Float, c: Float, d: Float) {
        if (shotN + 4 > shots.size) return
        shots[shotN++] = a; shots[shotN++] = b; shots[shotN++] = c; shots[shotN++] = d
    }
    fun explode(x: Float, y: Float, r: Float) {
        boomX = x; boomY = y; boomR = r; boom = .5f; shake = r / 12; Sfx.boom()
        for (i in 0 until MAX_Z) if (hypot(zx[i] - x, zy[i] - y) < r) hit(i, 500f)
        for (i in buildings.indices) {
            val b = buildings[i]
            if (hypot(x - x.coerceIn(b.left, b.right), y - y.coerceIn(b.top, b.bottom)) < r * .6f) ruined[i] = true
        }
        dp.color = 0xCC151210.toInt(); dc.drawCircle(x, y, r * .5f, dp)
    }
    fun callStrike(x: Float, y: Float) {
        if (missiles <= 0 || strike > 0) return
        missiles--; strikeX = x; strikeY = y; strike = 1.5f; Sfx.missile()
    }
    fun extract() { heli = true }

    fun update(dt: Float) {
        shotN = 0; time = max(0f, time - dt); if (time == 0f) heli = true
        if (heli) heliT += dt
        shake = max(0f, shake - 30 * dt); boom -= dt
        if (strike > 0) { strike -= dt; if (strike <= 0) explode(strikeX, strikeY, 240f) }
        spawn -= dt; if (spawn <= 0) { spawn = .25f; spawnZ() }
        for (s in squad) if (s.active) {
            val moving = walk(s, if (s.stamina > 10) 120f else 70f, dt)
            s.stamina = (s.stamina + (if (moving) -6 else 12) * dt).coerceIn(0f, 100f)
            s.cool -= dt
            if (s.auto && s.cool <= 0) {
                val i = nearest(s.x, s.y, s.gun.range)
                if (i >= 0 && s.ammo > 0) {
                    tracer(s.x, s.y, zx[i], zy[i]); Sfx.shot()
                    if (s.gun == Gun.SHOTGUN) { val a = zx[i]; val b = zy[i]
                        for (j in 0 until MAX_Z) if (hypot(zx[j] - a, zy[j] - b) < 45) hit(j, s.gun.dmg)
                    } else hit(i, s.gun.dmg)
                    s.cool = s.gun.rate; s.ammo--
                    if (s.ammo == 0 && s.reserve > 0) { s.ammo = s.gun.mag; s.reserve -= s.gun.mag; s.cool = 2f }
                }
            }
            if (heliT > 4 && hypot(s.x - padX, s.y - padY) < 90) s.out = true
        }
        for (c in civs) if (c.active) {
            squad.firstOrNull { it.active && hypot(it.x - c.x, it.y - c.y) < 130 }?.let { c.order(it.x - 25, it.y + 25) }
            walk(c, 100f, dt)
            if (heliT > 4 && hypot(c.x - padX, c.y - padY) < 90) c.out = true
        }
        if (apc.hp > 0) {
            val moving = walk(apc, 170f, dt); cannon -= dt
            if (moving) for (i in 0 until MAX_Z) if (hypot(zx[i] - apc.x, zy[i] - apc.y) < 34) hit(i, 500f)
            val i = if (cannon <= 0) nearest(apc.x, apc.y, 380f) else -1
            if (i >= 0 && hypot(zx[i] - apc.x, zy[i] - apc.y) > 100) {
                cannon = 3f; tracer(apc.x, apc.y, zx[i], zy[i]); explode(zx[i], zy[i], 70f)
            }
        }
        head.fill(-1)
        for (i in 0 until MAX_Z) if (zhp[i] > 0) {
            val k = cell(zx[i], zy[i]); next[i] = head[k]; head[k] = i
        }
        for (i in 0 until MAX_Z) if (zhp[i] > 0) moveZ(i, dt)
    }
    private fun cell(x: Float, y: Float) = (y.toInt() / CELL).coerceIn(0, ROWS - 1) * COLS + (x.toInt() / CELL).coerceIn(0, COLS - 1)
    private fun moveZ(i: Int, dt: Float) {
        var t: Unit2? = null; var bd = Float.MAX_VALUE
        fun consider(u: Unit2) { if (u.active) { val d = hypot(u.x - zx[i], u.y - zy[i]); if (d < bd) { bd = d; t = u } } }
        for (j in squad.indices) consider(squad[j])
        for (j in civs.indices) consider(civs[j])
        consider(apc)
        val u = t ?: return
        if (bd < 20) { u.hp -= 8 * dt; return }
        var vx = (u.x - zx[i]) / bd; var vy = (u.y - zy[i]) / bd
        var j = head[cell(zx[i], zy[i])]; var n = 0
        while (j >= 0 && n < 8) {
            val dx = zx[i] - zx[j]; val dy = zy[i] - zy[j]; val d = dx * dx + dy * dy
            if (j != i && d < 196 && d > .01f) { vx += dx / 14; vy += dy / 14 }
            j = next[j]; n++
        }
        val sp = (45 + i % 30) * dt
        val nx = zx[i] + vx * sp; val ny = zy[i] + vy * sp
        val bx = blocked(nx, zy[i]); val by = blocked(zx[i], ny)
        if (!bx) zx[i] = nx else zy[i] += if (vy >= 0) sp else -sp
        if (!by) zy[i] = ny else zx[i] += if (vx >= 0) sp else -sp
    }
}
