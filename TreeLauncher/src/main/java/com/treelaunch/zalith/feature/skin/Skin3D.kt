package com.treelaunch.zalith.feature.skin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.util.AttributeSet
import android.view.Choreographer
import android.view.MotionEvent
import android.view.View
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * One rotatable 3D character, ely.by style, rendered in software on Canvas.
 *
 * The model is twelve cuboids (head/torso/arms/legs, each with its second
 * layer: hat/jacket/sleeves/pants inflated slightly outwards). Every face is
 * drawn as one textured quad: under an orthographic projection a planar face
 * maps affinely, so a single poly-to-poly matrix per face is exact, and the
 * whole character costs ~72 drawBitmap calls — cheap enough to rotate at
 * 60fps on low-end phones without a GL surface. Nearest-neighbour paint keeps
 * the pixel art hard-edged, per-face shading (from the rotated normal against
 * a fixed light) plus a thin dark edge separates arms/legs/torso instead of
 * letting same-coloured limbs merge into one block.
 */
object Skin3DRenderer {

    private val texPaint = Paint().apply { isFilterBitmap = false; isAntiAlias = false }
    private val shadePaint = Paint().apply { style = Paint.Style.FILL }
    private val edgePaint = Paint().apply {
        style = Paint.Style.STROKE
        color = Color.argb(150, 0, 0, 0)
        strokeWidth = 1f
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(80, 0, 0, 0)
    }

    /** A cuboid part: geometry in model pixels (y up, feet at 0) + UV origin. */
    private class Part(
        val x0: Float, val x1: Float, val y0: Float, val y1: Float,
        val z0: Float, val z1: Float,
        val u: Float, val v: Float,
        val texW: Float, val texH: Float, val texD: Float,
        val mirror: Boolean = false
    )

    private class Face(
        val corners: Array<FloatArray>, // 4 x (x,y,z), texture TL,TR,BR,BL order
        val src: Rect,
        val normal: FloatArray,
        var depth: Float = 0f
    )

    private fun parts(slim: Boolean, full: Boolean): List<Part> {
        val armW = if (slim) 3f else 4f
        val armTexW = armW
        // Right arm sits on the viewer's left when facing front.
        val rArmX1 = -4f - (4f - armW) / 2f
        val rArmX0 = rArmX1 - armW
        val lArmX0 = 4f + (4f - armW) / 2f
        val lArmX1 = lArmX0 + armW
        val list = mutableListOf<Part>()
        fun add(p: Part) { list.add(p) }
        // Base layer. UV origins are the standard 64x64 unwrap boxes.
        add(Part(-4f, 4f, 24f, 32f, -4f, 4f, 0f, 0f, 8f, 8f, 8f))            // head
        add(Part(-4f, 4f, 12f, 24f, -2f, 2f, 16f, 16f, 8f, 12f, 4f))         // torso
        add(Part(rArmX0, rArmX1, 12f, 24f, -2f, 2f, 40f, 16f, armTexW, 12f, 4f)) // right arm
        add(Part(lArmX0, lArmX1, 12f, 24f, -2f, 2f,
            if (full) 32f else 40f, if (full) 48f else 16f, armTexW, 12f, 4f, mirror = !full))
        add(Part(-4f, 0f, 0f, 12f, -2f, 2f, 0f, 16f, 4f, 12f, 4f))           // right leg
        add(Part(0f, 4f, 0f, 12f, -2f, 2f,
            if (full) 16f else 0f, if (full) 48f else 16f, 4f, 12f, 4f, mirror = !full))
        if (!full) {
            // Compact 64x32: only the hat layer exists.
            add(Part(-4.5f, 4.5f, 23.5f, 32.5f, -4.5f, 4.5f, 32f, 0f, 8f, 8f, 8f))
            return list
        }
        // Second layer, inflated: hat +0.5/side, jacket/sleeves/pants +0.25/side.
        add(Part(-4.5f, 4.5f, 23.5f, 32.5f, -4.5f, 4.5f, 32f, 0f, 8f, 8f, 8f))
        add(Part(-4.25f, 4.25f, 11.75f, 24.25f, -2.25f, 2.25f, 16f, 32f, 8f, 12f, 4f))
        add(Part(rArmX0 - 0.25f, rArmX1 + 0.25f, 11.75f, 24.25f, -2.25f, 2.25f, 40f, 32f, armTexW, 12f, 4f))
        add(Part(lArmX0 - 0.25f, lArmX1 + 0.25f, 11.75f, 24.25f, -2.25f, 2.25f, 48f, 48f, armTexW, 12f, 4f))
        add(Part(-4.25f, 0.25f, -0.25f, 12.25f, -2.25f, 2.25f, 0f, 32f, 4f, 12f, 4f))
        add(Part(-0.25f, 4.25f, -0.25f, 12.25f, -2.25f, 2.25f, 0f, 48f, 4f, 12f, 4f))
        return list
    }

    private fun facesOf(p: Part, unit: Float): List<Face> {
        val x0=p.x0; val x1=p.x1; val y0=p.y0; val y1=p.y1; val z0=p.z0; val z1=p.z1
        val w = p.texW; val h = p.texH; val d = p.texD
        fun src(u: Float, v: Float, sw: Float, sh: Float): Rect {
            val l = ((p.u + u) * unit).toInt(); val t = ((p.v + v) * unit).toInt()
            val r = ((p.u + u + sw) * unit).toInt(); val b = ((p.v + v + sh) * unit).toInt()
            return if (p.mirror) Rect(r, t, l, b) else Rect(l, t, r, b)
        }
        // Corner order per face matches texture TL,TR,BR,BL as seen from outside.
        return listOf(
            // front (+z)
            Face(arrayOf(f(x0, y1, z1), f(x1, y1, z1), f(x1, y0, z1), f(x0, y0, z1)),
                src(d, d, w, h), f(0f, 0f, 1f)),
            // back (-z)
            Face(arrayOf(f(x1, y1, z0), f(x0, y1, z0), f(x0, y0, z0), f(x1, y0, z0)),
                src(d + w + d, d, w, h), f(0f, 0f, -1f)),
            // character right (-x): unwrap "left" strip
            Face(arrayOf(f(x0, y1, z0), f(x0, y1, z1), f(x0, y0, z1), f(x0, y0, z0)),
                src(0f, d, d, h), f(-1f, 0f, 0f)),
            // character left (+x)
            Face(arrayOf(f(x1, y1, z1), f(x1, y1, z0), f(x1, y0, z0), f(x1, y0, z1)),
                src(d + w, d, d, h), f(1f, 0f, 0f)),
            // top (+y)
            Face(arrayOf(f(x0, y1, z0), f(x1, y1, z0), f(x1, y1, z1), f(x0, y1, z1)),
                src(d, 0f, w, d), f(0f, 1f, 0f)),
            // bottom (-y)
            Face(arrayOf(f(x0, y0, z1), f(x1, y0, z1), f(x1, y0, z0), f(x0, y0, z0)),
                src(d + w, 0f, w, d), f(0f, -1f, 0f))
        )
    }

    private fun f(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)

    /**
     * Draws the character centred in [bounds]. [yaw]/[pitch] in radians;
     * yaw 0 faces the viewer, positive yaw turns the character's left side
     * towards the viewer.
     */
    fun draw(
        canvas: Canvas, source: Bitmap, model: String?,
        yaw: Float, pitch: Float, bounds: RectF
    ) {
        val skin = SkinTexture(source)
        if (!skin.isRenderable) return
        val slim = when (model) {
            SkinTexture.MODEL_SLIM -> true
            SkinTexture.MODEL_CLASSIC -> false
            else -> skin.detectedModel() == SkinTexture.MODEL_SLIM
        }
        val unit = skin.unit
        val cosY = cos(yaw); val sinY = sin(yaw)
        val cosP = cos(pitch); val sinP = sin(pitch)
        // Model is 16 wide, 32.5 tall; fit height, leave headroom for pitch.
        val scale = min(bounds.width() / 19f, bounds.height() / 35f)
        val cx = bounds.centerX()
        val groundY = bounds.bottom - bounds.height() * 0.03f
        val cy = groundY - 16.25f * scale

        fun project(p: FloatArray): FloatArray {
            // rotate yaw around Y, then pitch around X
            val x = p[0] * cosY + p[2] * sinY
            val z1 = -p[0] * sinY + p[2] * cosY
            val yRel = p[1] - 16.25f
            val y = yRel * cosP - z1 * sinP
            val z = yRel * sinP + z1 * cosP
            return floatArrayOf(cx + x * scale, cy - y * scale, z)
        }

        // Ground shadow.
        val shadowW = 11f * scale
        canvas.drawOval(cx - shadowW, groundY - scale * 1.1f, cx + shadowW, groundY + scale * 0.4f, shadowPaint)

        val faces = ArrayList<Face>(72)
        for (part in parts(slim, skin.hasSecondRow)) faces.addAll(facesOf(part, unit))
        val projected = HashMap<Face, Array<FloatArray>>(faces.size)
        for (face in faces) {
            val pts = Array(4) { project(face.corners[it]) }
            projected[face] = pts
            face.depth = pts.sumOf { it[2].toDouble() }.toFloat() / 4f
        }
        faces.sortBy { it.depth } // painter: far first

        val matrix = Matrix()
        val path = Path()
        for (face in faces) {
            val pts = projected[face]!!
            // Backface cull via signed area (screen y down): keep CCW-outward faces.
            var area = 0f
            for (i in 0 until 4) {
                val a = pts[i]; val b = pts[(i + 1) % 4]
                area += a[0] * b[1] - b[0] * a[1]
            }
            if (area >= 0f) continue
            val src = face.src
            if (src.width() == 0 || src.height() == 0) continue
            val srcPts = floatArrayOf(
                src.left.toFloat(), src.top.toFloat(),
                src.right.toFloat(), src.top.toFloat(),
                src.right.toFloat(), src.bottom.toFloat(),
                src.left.toFloat(), src.bottom.toFloat()
            )
            val dstPts = floatArrayOf(
                pts[0][0], pts[0][1], pts[1][0], pts[1][1],
                pts[2][0], pts[2][1], pts[3][0], pts[3][1]
            )
            if (!matrix.setPolyToPoly(srcPts, 0, dstPts, 0, 4)) continue
            path.reset()
            path.moveTo(pts[0][0], pts[0][1])
            for (i in 1 until 4) path.lineTo(pts[i][0], pts[i][1])
            path.close()
            canvas.save()
            canvas.clipPath(path)
            canvas.concat(matrix)
            // Matrix maps texture coordinates to the quad; draw the whole
            // bitmap at origin and let the clip keep only this face.
            canvas.drawBitmap(source, 0f, 0f, texPaint)
            canvas.restore()

            // Shading from rotated normal vs fixed light (front-top-left).
            val n = face.normal
            val nx = n[0] * cosY + n[2] * sinY
            val nz1 = -n[0] * sinY + n[2] * cosY
            val ny = n[1] * cosP - nz1 * sinP
            val nz = n[1] * sinP + nz1 * cosP
            val light = (nx * -0.35f + ny * 0.55f + nz * 0.76f).coerceIn(-1f, 1f)
            val dark = ((1f - light) * 0.34f).coerceIn(0f, 0.55f)
            path.reset()
            path.moveTo(pts[0][0], pts[0][1])
            for (i in 1 until 4) path.lineTo(pts[i][0], pts[i][1])
            path.close()
            if (dark > 0.02f) {
                shadePaint.color = Color.argb((dark * 255).toInt(), 0, 0, 0)
                canvas.drawPath(path, shadePaint)
            }
            canvas.drawPath(path, edgePaint)
        }
    }

    /** Static 3D render into a bitmap (thumbnails, tests). */
    fun render(source: Bitmap, width: Int, height: Int, model: String?, yaw: Float, pitch: Float): Bitmap {
        val out = Bitmap.createBitmap(width.coerceAtLeast(1), height.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        draw(Canvas(out), source, model, yaw, pitch, RectF(0f, 0f, width.toFloat(), height.toFloat()))
        return out
    }
}

/**
 * Interactive skin preview: drag to rotate (with inertia), slow auto-rotate
 * when idle, like ely.by. Rendering pauses when detached/hidden.
 */
class Skin3DView @JvmOverloads constructor(
    context: Context, attrs: AttributeSet? = null
) : View(context, attrs) {

    private var skin: Bitmap? = null
    private var model: String? = null
    var yaw: Float = 0.35f
        private set
    var pitch: Float = 0.08f
        private set
    private var velocityYaw = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var lastMoveTime = 0L
    private var dragging = false
    private var lastInteraction = 0L
    private var framePosted = false
    private var lastFrameTime = 0L

    private val frameCallback = Choreographer.FrameCallback { frameTime ->
        framePosted = false
        if (!isAttachedToWindow || visibility != VISIBLE || skin == null) return@FrameCallback
        val dt = if (lastFrameTime == 0L) 0.016f
            else ((frameTime - lastFrameTime) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastFrameTime = frameTime
        if (!dragging) {
            if (abs(velocityYaw) > 0.02f) {
                yaw += velocityYaw * dt
                velocityYaw *= 0.92f
            } else if (System.currentTimeMillis() - lastInteraction > 2500) {
                yaw += 0.35f * dt // slow showcase spin
            }
        }
        invalidate()
        postFrame()
    }

    fun setSkin(bitmap: Bitmap?, model: String?) {
        skin = bitmap
        this.model = model
        lastFrameTime = 0L
        invalidate()
        postFrame()
    }

    /** Test/screenshot hook: set a fixed angle and stop auto-rotate briefly. */
    fun setAngles(yaw: Float, pitch: Float) {
        this.yaw = yaw; this.pitch = pitch
        velocityYaw = 0f
        lastInteraction = System.currentTimeMillis()
        invalidate()
    }

    private fun postFrame() {
        if (!framePosted && isAttachedToWindow) {
            framePosted = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    override fun onAttachedToWindow() { super.onAttachedToWindow(); postFrame() }
    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE) postFrame() else stop()
    }

    override fun setVisibility(visibility: Int) {
        super.setVisibility(visibility)
        if (visibility == VISIBLE) postFrame() else stop()
    }

    /**
     * Hard stop: no frame callbacks, no thread, no background work. The
     * renderer only ever runs while the Skins screen is on screen, so it
     * cannot touch the game process or cost anything during gameplay.
     */
    fun stop() {
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        framePosted = false
        dragging = false
        velocityYaw = 0f
        lastFrameTime = 0L
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = skin ?: return
        Skin3DRenderer.draw(
            canvas, bmp, model, yaw, pitch,
            RectF(paddingLeft.toFloat(), paddingTop.toFloat(),
                (width - paddingRight).toFloat(), (height - paddingBottom).toFloat())
        )
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = true
                velocityYaw = 0f
                lastTouchX = event.x; lastTouchY = event.y
                lastMoveTime = event.eventTime
                lastInteraction = System.currentTimeMillis()
                parent?.requestDisallowInterceptTouchEvent(true)
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!dragging) return false
                val dx = event.x - lastTouchX
                val dy = event.y - lastTouchY
                val dt = ((event.eventTime - lastMoveTime) / 1000f).coerceAtLeast(0.008f)
                val dYaw = dx * 0.012f
                yaw += dYaw
                pitch = (pitch + dy * 0.006f).coerceIn(-0.55f, 0.55f)
                velocityYaw = (dYaw / dt).coerceIn(-6f, 6f)
                lastTouchX = event.x; lastTouchY = event.y
                lastMoveTime = event.eventTime
                lastInteraction = System.currentTimeMillis()
                invalidate()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                lastInteraction = System.currentTimeMillis()
                parent?.requestDisallowInterceptTouchEvent(false)
                postFrame()
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()
}
