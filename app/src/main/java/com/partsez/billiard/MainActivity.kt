package com.partsez.billiard

import android.graphics.Paint
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

const val TW = 1000f   // table width
const val TH = 500f    // table height
const val BR = 12f     // ball radius
const val PR = 25f     // pocket radius
const val FB = 36f     // wooden frame
const val MAX_PULL = 240f

class Ball(val id: Int, var x: Float, var y: Float) {
    var vx = 0f
    var vy = 0f
    var inPlay = true
}

class Game {
    val balls = ArrayList<Ball>()
    var tick by mutableIntStateOf(0)
    var s1 by mutableIntStateOf(0)
    var s2 by mutableIntStateOf(0)
    var turn by mutableIntStateOf(0)
    var msg by mutableStateOf("")
    var over by mutableStateOf(false)
    var aiming by mutableStateOf(false)
    var pull by mutableStateOf(Offset.Zero)
    var moving = false
    var scale = 1f
    private var potted = 0
    private var scratch = false
    private val pockets = listOf(
        Offset(0f, 0f), Offset(TW / 2, 0f), Offset(TW, 0f),
        Offset(0f, TH), Offset(TW / 2, TH), Offset(TW, TH)
    )
    val cue: Ball get() = balls[0]

    init { reset() }

    fun reset() {
        balls.clear()
        balls.add(Ball(0, TW * 0.25f, TH / 2))
        val ids = (1..15).filter { it != 8 }.shuffled().toMutableList()
        val dx = BR * 2 * 0.87f + 0.6f
        val gap = BR * 2 + 0.6f
        for (r in 0 until 5) for (i in 0..r) {
            val id = if (r == 2 && i == 1) 8 else ids.removeAt(0)
            balls.add(Ball(id, TW * 0.68f + r * dx, TH / 2 + (i - r / 2f) * gap))
        }
        s1 = 0; s2 = 0; turn = 0
        over = false; moving = false; aiming = false
        potted = 0; scratch = false
        pull = Offset.Zero
        msg = "Oyunchy 1 baslayar"
        tick++
    }

    fun dragBy(a: Offset) {
        var p = pull + a / scale
        val l = hypot(p.x, p.y)
        if (l > MAX_PULL) p = p * (MAX_PULL / l)
        pull = p
    }

    fun release() {
        val l = hypot(pull.x, pull.y)
        val power = min(1f, l / MAX_PULL)
        aiming = false
        if (power > 0.05f && !moving && !over) {
            val sp = 350f + power * 1650f
            cue.vx = -pull.x / l * sp
            cue.vy = -pull.y / l * sp
            moving = true; potted = 0; scratch = false; msg = ""
        }
        pull = Offset.Zero
    }

    fun aimLength(d: Offset): Float {
        val c = cue
        var t = 2000f
        if (d.x > 0f) t = min(t, (TW - BR - c.x) / d.x) else if (d.x < 0f) t = min(t, (BR - c.x) / d.x)
        if (d.y > 0f) t = min(t, (TH - BR - c.y) / d.y) else if (d.y < 0f) t = min(t, (BR - c.y) / d.y)
        for (b in balls) {
            if (b.id == 0 || !b.inPlay) continue
            val fx = c.x - b.x
            val fy = c.y - b.y
            val q = fx * d.x + fy * d.y
            val disc = q * q - (fx * fx + fy * fy - 4 * BR * BR)
            if (disc >= 0f) {
                val tt = -q - sqrt(disc)
                if (tt > 0f && tt < t) t = tt
            }
        }
        return t
    }

    fun update(dt: Float) {
        if (!moving) return
        val n = 8
        val h = dt / n
        repeat(n) { step(h) }
        val damp = 0.55f.pow(dt)
        var any = false
        for (b in balls) {
            if (!b.inPlay) continue
            val s = hypot(b.vx, b.vy)
            if (s > 0f) {
                val ns = s * damp - 40f * dt
                if (ns < 10f) { b.vx = 0f; b.vy = 0f } else {
                    val k = ns / s
                    b.vx *= k; b.vy *= k
                    any = true
                }
            }
        }
        tick++
        if (!any) endTurn()
    }

    private fun step(h: Float) {
        for (b in balls) {
            if (!b.inPlay) continue
            b.x += b.vx * h
            b.y += b.vy * h
            if (b.x < BR) { b.x = BR; b.vx = abs(b.vx) * 0.8f }
            if (b.x > TW - BR) { b.x = TW - BR; b.vx = -abs(b.vx) * 0.8f }
            if (b.y < BR) { b.y = BR; b.vy = abs(b.vy) * 0.8f }
            if (b.y > TH - BR) { b.y = TH - BR; b.vy = -abs(b.vy) * 0.8f }
            for (p in pockets) {
                if (hypot(b.x - p.x, b.y - p.y) < PR) { pot(b); break }
            }
        }
        for (i in 0 until balls.size) {
            val a = balls[i]
            if (!a.inPlay) continue
            for (j in i + 1 until balls.size) {
                val c = balls[j]
                if (!c.inPlay) continue
                val dx = c.x - a.x
                val dy = c.y - a.y
                val d2 = dx * dx + dy * dy
                if (d2 < 4 * BR * BR && d2 > 0.0001f) {
                    val d = sqrt(d2)
                    val nx = dx / d
                    val ny = dy / d
                    val ov = (2 * BR - d) / 2
                    a.x -= nx * ov; a.y -= ny * ov
                    c.x += nx * ov; c.y += ny * ov
                    val rel = (a.vx - c.vx) * nx + (a.vy - c.vy) * ny
                    if (rel > 0f) {
                        val imp = rel * 0.97f
                        a.vx -= imp * nx; a.vy -= imp * ny
                        c.vx += imp * nx; c.vy += imp * ny
                    }
                }
            }
        }
    }

    private fun pot(b: Ball) {
        b.inPlay = false
        b.vx = 0f; b.vy = 0f
        if (b.id == 0) scratch = true else {
            potted++
            if (turn == 0) s1++ else s2++
        }
    }

    private fun endTurn() {
        moving = false
        if (balls.none { it.id != 0 && it.inPlay }) {
            over = true
            msg = when {
                s1 > s2 -> "Oyunchy 1 yendi!"
                s2 > s1 -> "Oyunchy 2 yendi!"
                else -> "Denlik!"
            }
            return
        }
        if (scratch) {
            val c = cue
            c.x = TW * 0.25f; c.y = TH / 2
            c.vx = 0f; c.vy = 0f; c.inPlay = true
            var g = 0
            while (g++ < 200 && balls.any { it.id != 0 && it.inPlay && hypot(it.x - c.x, it.y - c.y) < 2 * BR + 1f }) c.x += 4f
            turn = 1 - turn
            msg = "Aklyk top girdi. Nobat: Oyunchy ${turn + 1}"
        } else if (potted == 0) {
            turn = 1 - turn
            msg = "Nobat: Oyunchy ${turn + 1}"
        } else {
            msg = "Gowy atyw! Yene at"
        }
        tick++
    }
}

private val BALL_COLORS = arrayOf(
    Color.White, Color(0xFFFBC02D), Color(0xFF1565C0), Color(0xFFD32F2F),
    Color(0xFF6A1B9A), Color(0xFFEF6C00), Color(0xFF2E7D32), Color(0xFF8B1A1A), Color(0xFF111111)
)

private fun ballColor(id: Int) = BALL_COLORS[if (id <= 8) id else id - 8]

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).let {
            it.hide(WindowInsetsCompat.Type.systemBars())
            it.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) { BilliardScreen() }
        }
    }
}

@Composable
fun BilliardScreen() {
    val game = remember { Game() }
    val paint = remember {
        Paint().apply {
            isAntiAlias = true
            textAlign = Paint.Align.CENTER
            textSize = 8f
            isFakeBoldText = true
            color = android.graphics.Color.BLACK
        }
    }

    LaunchedEffect(Unit) {
        var last = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { t ->
                if (last != 0L) game.update(((t - last) / 1_000_000_000f).coerceAtMost(0.033f))
                last = t
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF101418))) {
        Canvas(
            Modifier.fillMaxSize().pointerInput(Unit) {
                detectDragGestures(
                    onDragStart = {
                        if (!game.moving && !game.over) { game.aiming = true; game.pull = Offset.Zero }
                    },
                    onDrag = { change, amount ->
                        change.consume()
                        if (game.aiming) game.dragBy(amount)
                    },
                    onDragEnd = { game.release() },
                    onDragCancel = { game.aiming = false; game.pull = Offset.Zero }
                )
            }
        ) {
            val tk = game.tick
            if (tk < 0) return@Canvas
            val fw = TW + 2 * FB
            val fh = TH + 2 * FB
            val sc = min(size.width / fw, size.height / fh)
            game.scale = sc
            val ox = (size.width - fw * sc) / 2f + FB * sc
            val oy = (size.height - fh * sc) / 2f + FB * sc

            withTransform({
                translate(ox, oy)
                scale(sc, sc, Offset.Zero)
            }) {
                drawRoundRect(Color(0xFF4E2F17), Offset(-FB, -FB), Size(fw, fh), CornerRadius(30f, 30f))
                drawRoundRect(Color(0xFF6B4423), Offset(-FB + 8f, -FB + 8f), Size(fw - 16f, fh - 16f), CornerRadius(24f, 24f))
                drawRect(Color(0xFF0E7C3A), Offset.Zero, Size(TW, TH))
                drawRect(Color(0xFF0A5C2B), Offset.Zero, Size(TW, TH), style = Stroke(10f))
                drawLine(Color(0x22FFFFFF), Offset(TW * 0.25f, 0f), Offset(TW * 0.25f, TH), 2f)
                for (p in listOf(
                    Offset(0f, 0f), Offset(TW / 2, 0f), Offset(TW, 0f),
                    Offset(0f, TH), Offset(TW / 2, TH), Offset(TW, TH)
                )) drawCircle(Color(0xFF050505), PR, p)

                for (b in game.balls) {
                    if (!b.inPlay) continue
                    val c = Offset(b.x, b.y)
                    drawCircle(Color(0x55000000), BR, Offset(b.x + 2.5f, b.y + 3.5f))
                    if (b.id == 0) {
                        drawCircle(Color(0xFFF5F5F5), BR, c)
                    } else {
                        val col = ballColor(b.id)
                        if (b.id > 8) {
                            drawCircle(Color(0xFFF5F5F5), BR, c)
                            val p = Path().apply { addOval(Rect(c, BR)) }
                            clipPath(p) {
                                drawRect(col, Offset(b.x - BR, b.y - BR * 0.55f), Size(BR * 2, BR * 1.1f))
                            }
                        } else {
                            drawCircle(col, BR, c)
                        }
                        drawCircle(Color(0xFFF5F5F5), BR * 0.5f, c)
                        drawContext.canvas.nativeCanvas.drawText(b.id.toString(), b.x, b.y + 2.9f, paint)
                    }
                    drawCircle(Color(0x66FFFFFF), BR * 0.25f, Offset(b.x - BR * 0.35f, b.y - BR * 0.38f))
                }

                if (game.aiming && !game.moving && game.cue.inPlay) {
                    val pl = hypot(game.pull.x, game.pull.y)
                    if (pl > 4f) {
                        val d = Offset(-game.pull.x / pl, -game.pull.y / pl)
                        val cu = game.cue
                        val s = Offset(cu.x, cu.y)
                        val t = game.aimLength(d)
                        val e = s + d * t
                        drawLine(
                            Color(0xCCFFFFFF), s + d * BR, e, 2f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                        )
                        drawCircle(Color(0xCCFFFFFF), BR, e, style = Stroke(2f))
                        val back = BR + 6f + pl * 0.5f
                        drawLine(
                            Color(0xFFE0B878), s - d * back, s - d * (back + 280f), 7f,
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        }

        Row(
            Modifier.align(Alignment.TopCenter).padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PlayerChip("Oyunchy 1", game.s1, game.turn == 0)
            FilledTonalButton(onClick = { game.reset() }) { Text("Tazeden") }
            PlayerChip("Oyunchy 2", game.s2, game.turn == 1)
        }

        val info = if (game.aiming) {
            "Kuwwat: ${(min(1f, hypot(game.pull.x, game.pull.y) / MAX_PULL) * 100).toInt()}%"
        } else game.msg
        Text(
            info,
            Modifier.align(Alignment.BottomCenter).padding(bottom = 6.dp),
            color = Color.White
        )

        if (game.over) {
            AlertDialog(
                onDismissRequest = {},
                confirmButton = { Button(onClick = { game.reset() }) { Text("Tazeden") } },
                title = { Text(game.msg) },
                text = { Text("${game.s1} : ${game.s2}") }
            )
        }
    }
}

@Composable
private fun PlayerChip(name: String, score: Int, active: Boolean) {
    Surface(
        shape = RoundedCornerShape(20.dp),
        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant
    ) {
        Text(
            "$name: $score",
            Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            fontWeight = FontWeight.Bold
        )
    }
}
