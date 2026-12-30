package com.treelaunch.zalith.feature.skin

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.util.AttributeSet
import android.util.Log
import android.view.Choreographer
import android.view.MotionEvent
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.nio.ShortBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Clean-room voxel skin mesh.
 *
 * The base layer is the six textured faces of each body cuboid. The second
 * layer is not another inflated cuboid: every non-transparent outer-layer
 * pixel becomes a shallow slab extruded along the face normal, flush with
 * its neighbours (no inset, so no black per-pixel hitbox outline). Side
 * walls are emitted only on exposed edges -- where the neighbouring pixel
 * is absent -- and shaded by their world direction against a fixed light,
 * so relief reads from the silhouette and exposed steps, not from a grid.
 * Geometry stays deterministic and small (at most about sixteen hundred
 * slabs for a 64x64 skin, fewer triangles than a wall-per-pixel mesh).
 *
 * This code is written from the public Minecraft skin unwrap layout only; it
 * does not copy or port any mod implementation.
 */
object SkinVoxelMesh {
    const val STRIDE_FLOATS = 10 // position xyz, uv, rgba, useTexture

    data class Chunk(
        val vertices: FloatArray,
        val indices: ShortArray,
        val transparent: Boolean
    ) {
        val vertexCount: Int get() = vertices.size / STRIDE_FLOATS
        val triangleCount: Int get() = indices.size / 3
    }

    data class Mesh(
        val chunks: List<Chunk>,
        val opaqueVertexCount: Int,
        val transparentVertexCount: Int,
        val overlayPixelCount: Int,
        val transparentOverlayPixelCount: Int,
        val slim: Boolean,
        val legacy: Boolean
    ) {
        val vertexCount: Int get() = opaqueVertexCount + transparentVertexCount
        val triangleCount: Int get() = chunks.sumOf { it.triangleCount }
    }

    private data class Bounds(
        val x0: Float, val x1: Float,
        val y0: Float, val y1: Float,
        val z0: Float, val z1: Float
    ) {
        fun inflated(amount: Float) = Bounds(
            x0 - amount, x1 + amount,
            y0 - amount, y1 + amount,
            z0 - amount, z1 + amount
        )
    }

    private data class Part(
        val bounds: Bounds,
        val u: Int,
        val v: Int,
        val texW: Int,
        val texH: Int,
        val texD: Int,
        val mirror: Boolean = false,
        val overlayU: Int? = null,
        val overlayV: Int? = null,
        val overlayInflate: Float = 0.30f,
        val overlayDepth: Float = 0.36f
    )

    private enum class Face(val shade: Float) {
        FRONT(0.98f), BACK(0.78f), RIGHT(0.85f),
        LEFT(0.91f), TOP(1.0f), BOTTOM(0.64f)
    }

    private data class Frame(
        val center: FloatArray,
        val tangentU: FloatArray,
        val tangentV: FloatArray,
        val normal: FloatArray,
        val cellW: Float,
        val cellH: Float
    )

    private data class OverlayPixel(
        val frame: Frame,
        val color: Int,
        val depth: Float,
        val shade: Float,
        /** Exposed edges in corner order: 0=-V, 1=+U, 2=+V, 3=-U. */
        val exposed: BooleanArray
    )

    private class Builder(private val transparent: Boolean) {
        private val vertices = ArrayList<Float>(8192)
        private val indices = ArrayList<Short>(12288)
        val chunks = ArrayList<Chunk>()

        private fun flush() {
            if (indices.isEmpty()) return
            chunks += Chunk(
                vertices.toFloatArray(),
                ShortArray(indices.size) { indices[it] },
                transparent
            )
            vertices.clear()
            indices.clear()
        }

        fun finish(): List<Chunk> {
            flush()
            return chunks
        }

        private fun vertex(
            p: FloatArray,
            u: Float,
            v: Float,
            r: Float,
            g: Float,
            b: Float,
            a: Float,
            useTexture: Float
        ): Int {
            // Short indices are deliberate: every supported GLES2 device can
            // draw them, unlike UNSIGNED_INT which is extension-dependent.
            if (vertices.size / STRIDE_FLOATS >= 60_000) flush()
            val index = vertices.size / STRIDE_FLOATS
            vertices.add(p[0]); vertices.add(p[1]); vertices.add(p[2])
            vertices.add(u); vertices.add(v)
            vertices.add(r); vertices.add(g); vertices.add(b); vertices.add(a)
            vertices.add(useTexture)
            return index
        }

        fun texturedQuad(corners: Array<FloatArray>, uvs: Array<FloatArray>, shade: Float) {
            val ids = IntArray(4) { i ->
                vertex(corners[i], uvs[i][0], uvs[i][1], shade, shade, shade, 1f, 1f)
            }
            indices.add(ids[0].toShort()); indices.add(ids[1].toShort()); indices.add(ids[2].toShort())
            indices.add(ids[0].toShort()); indices.add(ids[2].toShort()); indices.add(ids[3].toShort())
        }

        fun solidQuad(corners: Array<FloatArray>, color: Int, shade: Float) {
            val a = Color.alpha(color) / 255f
            val r = Color.red(color) / 255f * shade
            val g = Color.green(color) / 255f * shade
            val b = Color.blue(color) / 255f * shade
            val ids = IntArray(4) { i -> vertex(corners[i], 0f, 0f, r, g, b, a, 0f) }
            indices.add(ids[0].toShort()); indices.add(ids[1].toShort()); indices.add(ids[2].toShort())
            indices.add(ids[0].toShort()); indices.add(ids[2].toShort()); indices.add(ids[3].toShort())
        }

        fun solidTriangle(a: FloatArray, b: FloatArray, c: FloatArray, color: Int) {
            val alpha = Color.alpha(color) / 255f
            val r = Color.red(color) / 255f
            val g = Color.green(color) / 255f
            val bl = Color.blue(color) / 255f
            val ids = arrayOf(a, b, c).map { vertex(it, 0f, 0f, r, g, bl, alpha, 0f) }
            ids.forEach { indices.add(it.toShort()) }
        }
    }

    fun build(source: Bitmap, model: String?, cape: Bitmap? = null): Mesh {
        val skin = SkinTexture(source)
        if (!skin.isRenderable) {
            return Mesh(emptyList(), 0, 0, 0, 0, slim = false, legacy = !skin.hasSecondRow)
        }
        val slim = when (model) {
            SkinTexture.MODEL_SLIM -> true
            SkinTexture.MODEL_CLASSIC -> false
            else -> skin.detectedModel() == SkinTexture.MODEL_SLIM
        }
        val pixels = IntArray(source.width * source.height)
        source.getPixels(pixels, 0, source.width, 0, 0, source.width, source.height)

        val opaque = Builder(transparent = false)
        val transparent = Builder(transparent = true)
        val overlayPixels = ArrayList<OverlayPixel>(1700)

        for (part in parts(slim, skin.hasSecondRow)) {
            addBasePart(opaque, source, part)
            if (part.overlayU != null && part.overlayV != null) {
                collectOverlayPixels(overlayPixels, source, pixels, skin.unit, part)
            }
        }

        var transparentOverlayPixels = 0
        for (pixel in overlayPixels) {
            if (Color.alpha(pixel.color) >= 254) {
                addOverlaySlab(opaque, pixel)
            } else {
                transparentOverlayPixels++
                addOverlaySlab(transparent, pixel)
            }
        }
        if (cape != null) addCape(opaque, transparent, cape)
        addGroundShadow(transparent)

        val opaqueChunks = opaque.finish()
        val transparentChunks = transparent.finish()
        return Mesh(
            chunks = opaqueChunks + transparentChunks,
            opaqueVertexCount = opaqueChunks.sumOf { it.vertexCount },
            transparentVertexCount = transparentChunks.sumOf { it.vertexCount },
            overlayPixelCount = overlayPixels.size,
            transparentOverlayPixelCount = transparentOverlayPixels,
            slim = slim,
            legacy = !skin.hasSecondRow
        )
    }


    /** Cape plane behind the torso, per-pixel solid quads from the cape texture front. */
    private fun addCape(opaque: Builder, transparent: Builder, cape: Bitmap) {
        val scale = max(1, cape.width / 64)
        val cols = 10; val rows = 16
        for (j in 0 until rows) for (i in 0 until cols) {
            val px = (1 + i) * scale + scale / 2
            val py = (1 + j) * scale + scale / 2
            if (px >= cape.width || py >= cape.height) continue
            val color = cape.getPixel(px, py)
            if (Color.alpha(color) == 0) continue
            val x0 = -5f + i; val x1 = x0 + 1f
            val yTop = 24f - j; val yBot = yTop - 1f
            fun z(y: Float) = -2.5f - (24f - y) * 0.11f
            val corners = arrayOf(
                floatArrayOf(x1, yTop, z(yTop)), floatArrayOf(x0, yTop, z(yTop)),
                floatArrayOf(x0, yBot, z(yBot)), floatArrayOf(x1, yBot, z(yBot))
            )
            val builder = if (Color.alpha(color) >= 254) opaque else transparent
            builder.solidQuad(corners, color, 0.86f)
        }
    }

    private fun parts(slim: Boolean, full: Boolean): List<Part> {
        val armW = if (slim) 3 else 4
        val armWidth = armW.toFloat()
        // Arms sit flush against the torso (x = -4 / +4) in both models,
        // exactly like the in-game player model: a slim arm is 3px wide
        // measured outward from the torso, never centred in the 4px slot,
        // which left a visible gap between arm and body.
        val rightArmX1 = -4f
        val rightArmX0 = rightArmX1 - armWidth
        val leftArmX0 = 4f
        val leftArmX1 = leftArmX0 + armWidth

        return listOf(
            Part(
                Bounds(-4f, 4f, 24f, 32f, -4f, 4f), 0, 0, 8, 8, 8,
                overlayU = 32, overlayV = 0, overlayInflate = 0.5f, overlayDepth = 0.44f
            ),
            Part(
                Bounds(-4f, 4f, 12f, 24f, -2f, 2f), 16, 16, 8, 12, 4,
                overlayU = if (full) 16 else null, overlayV = if (full) 32 else null
            ),
            Part(
                Bounds(rightArmX0, rightArmX1, 12f, 24f, -2f, 2f), 40, 16, armW, 12, 4,
                overlayU = if (full) 40 else null, overlayV = if (full) 32 else null
            ),
            Part(
                Bounds(leftArmX0, leftArmX1, 12f, 24f, -2f, 2f),
                if (full) 32 else 40, if (full) 48 else 16, armW, 12, 4,
                mirror = !full,
                overlayU = if (full) 48 else null, overlayV = if (full) 48 else null
            ),
            Part(
                Bounds(-4f, 0f, 0f, 12f, -2f, 2f), 0, 16, 4, 12, 4,
                overlayU = if (full) 0 else null, overlayV = if (full) 32 else null
            ),
            Part(
                Bounds(0f, 4f, 0f, 12f, -2f, 2f),
                if (full) 16 else 0, if (full) 48 else 16, 4, 12, 4,
                mirror = !full,
                overlayU = if (full) 0 else null, overlayV = if (full) 48 else null
            )
        )
    }

    private fun faceSize(part: Part, face: Face): Pair<Int, Int> = when (face) {
        Face.FRONT, Face.BACK -> part.texW to part.texH
        Face.RIGHT, Face.LEFT -> part.texD to part.texH
        Face.TOP, Face.BOTTOM -> part.texW to part.texD
    }

    private fun faceUvOrigin(part: Part, face: Face, overlay: Boolean): Pair<Int, Int> {
        val u = if (overlay) part.overlayU!! else part.u
        val v = if (overlay) part.overlayV!! else part.v
        val w = part.texW
        val d = part.texD
        return when (face) {
            Face.FRONT -> (u + d) to (v + d)
            Face.BACK -> (u + d + w + d) to (v + d)
            Face.RIGHT -> u to (v + d)
            Face.LEFT -> (u + d + w) to (v + d)
            Face.TOP -> (u + d) to v
            Face.BOTTOM -> (u + d + w) to v
        }
    }

    private fun frame(bounds: Bounds, face: Face, cols: Int, rows: Int, i: Int, j: Int): Frame {
        val fx = (i + 0.5f) / cols
        val fy = (j + 0.5f) / rows
        fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t
        return when (face) {
            Face.FRONT -> Frame(
                floatArrayOf(lerp(bounds.x0, bounds.x1, fx), lerp(bounds.y1, bounds.y0, fy), bounds.z1),
                floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, -1f, 0f), floatArrayOf(0f, 0f, 1f),
                (bounds.x1 - bounds.x0) / cols, (bounds.y1 - bounds.y0) / rows
            )
            Face.BACK -> Frame(
                floatArrayOf(lerp(bounds.x1, bounds.x0, fx), lerp(bounds.y1, bounds.y0, fy), bounds.z0),
                floatArrayOf(-1f, 0f, 0f), floatArrayOf(0f, -1f, 0f), floatArrayOf(0f, 0f, -1f),
                (bounds.x1 - bounds.x0) / cols, (bounds.y1 - bounds.y0) / rows
            )
            Face.RIGHT -> Frame(
                floatArrayOf(bounds.x0, lerp(bounds.y1, bounds.y0, fy), lerp(bounds.z0, bounds.z1, fx)),
                floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, -1f, 0f), floatArrayOf(-1f, 0f, 0f),
                (bounds.z1 - bounds.z0) / cols, (bounds.y1 - bounds.y0) / rows
            )
            Face.LEFT -> Frame(
                floatArrayOf(bounds.x1, lerp(bounds.y1, bounds.y0, fy), lerp(bounds.z1, bounds.z0, fx)),
                floatArrayOf(0f, 0f, -1f), floatArrayOf(0f, -1f, 0f), floatArrayOf(1f, 0f, 0f),
                (bounds.z1 - bounds.z0) / cols, (bounds.y1 - bounds.y0) / rows
            )
            Face.TOP -> Frame(
                floatArrayOf(lerp(bounds.x0, bounds.x1, fx), bounds.y1, lerp(bounds.z0, bounds.z1, fy)),
                floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 0f, 1f), floatArrayOf(0f, 1f, 0f),
                (bounds.x1 - bounds.x0) / cols, (bounds.z1 - bounds.z0) / rows
            )
            Face.BOTTOM -> Frame(
                floatArrayOf(lerp(bounds.x0, bounds.x1, fx), bounds.y0, lerp(bounds.z1, bounds.z0, fy)),
                floatArrayOf(1f, 0f, 0f), floatArrayOf(0f, 0f, -1f), floatArrayOf(0f, -1f, 0f),
                (bounds.x1 - bounds.x0) / cols, (bounds.z1 - bounds.z0) / rows
            )
        }
    }

    private fun faceCorners(bounds: Bounds, face: Face): Array<FloatArray> {
        // Reuse the pixel-frame mapping at the four face corners. The frame
        // centre formula is linear, so evaluating it at (-0.5,-0.5) etc. via
        // a 1x1 grid offset is avoided by direct corner construction below.
        val x0 = bounds.x0; val x1 = bounds.x1
        val y0 = bounds.y0; val y1 = bounds.y1
        val z0 = bounds.z0; val z1 = bounds.z1
        fun p(x: Float, y: Float, z: Float) = floatArrayOf(x, y, z)
        return when (face) {
            Face.FRONT -> arrayOf(p(x0, y1, z1), p(x1, y1, z1), p(x1, y0, z1), p(x0, y0, z1))
            Face.BACK -> arrayOf(p(x1, y1, z0), p(x0, y1, z0), p(x0, y0, z0), p(x1, y0, z0))
            Face.RIGHT -> arrayOf(p(x0, y1, z0), p(x0, y1, z1), p(x0, y0, z1), p(x0, y0, z0))
            Face.LEFT -> arrayOf(p(x1, y1, z1), p(x1, y1, z0), p(x1, y0, z0), p(x1, y0, z1))
            Face.TOP -> arrayOf(p(x0, y1, z0), p(x1, y1, z0), p(x1, y1, z1), p(x0, y1, z1))
            Face.BOTTOM -> arrayOf(p(x0, y0, z1), p(x1, y0, z1), p(x1, y0, z0), p(x0, y0, z0))
        }
    }

    private fun addBasePart(builder: Builder, source: Bitmap, part: Part) {
        for (face in Face.entries) {
            val (cols, rows) = faceSize(part, face)
            val (u0, v0) = faceUvOrigin(part, face, overlay = false)
            var left = u0 / 64f
            var right = (u0 + cols) / 64f
            if (part.mirror) {
                val tmp = left; left = right; right = tmp
            }
            val top = v0 / 64f
            val bottom = (v0 + rows) / 64f
            // Legacy skins are 64x32: v coordinates still use the 64-high
            // model space, and the texture upload pads the bitmap to 64x64.
            builder.texturedQuad(
                faceCorners(part.bounds, face),
                arrayOf(
                    floatArrayOf(left, top), floatArrayOf(right, top),
                    floatArrayOf(right, bottom), floatArrayOf(left, bottom)
                ),
                face.shade
            )
        }
    }

    private fun collectOverlayPixels(
        out: MutableList<OverlayPixel>,
        source: Bitmap,
        pixels: IntArray,
        unit: Float,
        part: Part
    ) {
        val bounds = part.bounds.inflated(part.overlayInflate)
        for (face in Face.entries) {
            val (cols, rows) = faceSize(part, face)
            val (u0, v0) = faceUvOrigin(part, face, overlay = true)
            val grid = IntArray(cols * rows)
            for (j in 0 until rows) {
                for (i in 0 until cols) {
                    val sampleI = if (part.mirror) cols - 1 - i else i
                    val sx = floor((u0 + sampleI + 0.5f) * unit).toInt()
                        .coerceIn(0, source.width - 1)
                    val sy = floor((v0 + j + 0.5f) * unit).toInt()
                        .coerceIn(0, source.height - 1)
                    grid[j * cols + i] = pixels[sy * source.width + sx]
                }
            }
            fun present(i: Int, j: Int): Boolean =
                i in 0 until cols && j in 0 until rows &&
                    Color.alpha(grid[j * cols + i]) != 0
            for (j in 0 until rows) {
                for (i in 0 until cols) {
                    val color = grid[j * cols + i]
                    if (Color.alpha(color) == 0) continue
                    // A side wall exists only where the neighbour pixel is
                    // absent. Between two present pixels the fronts are flush
                    // and coplanar, so a wall there is pure black grid.
                    // Semi-transparent neighbours still count as present for
                    // opaque pixels only when they are (near-)opaque.
                    val opaque = Color.alpha(color) >= 254
                    fun exposedTo(ni: Int, nj: Int): Boolean {
                        if (!present(ni, nj)) return true
                        return opaque && Color.alpha(grid[nj * cols + ni]) < 254
                    }
                    out += OverlayPixel(
                        frame(bounds, face, cols, rows, i, j),
                        color,
                        part.overlayDepth,
                        face.shade,
                        booleanArrayOf(
                            exposedTo(i, j - 1), exposedTo(i + 1, j),
                            exposedTo(i, j + 1), exposedTo(i - 1, j)
                        )
                    )
                }
            }
        }
    }

    private fun addOverlaySlab(builder: Builder, pixel: OverlayPixel) {
        val f = pixel.frame
        // Flush with neighbours: no inset. The old inset left a dark gap
        // around every pixel, which read as a black hitbox outline.
        val halfU = f.cellW / 2f
        val halfV = f.cellH / 2f

        fun point(normalDistance: Float, du: Float, dv: Float): FloatArray = floatArrayOf(
            f.center[0] + f.normal[0] * normalDistance + f.tangentU[0] * du + f.tangentV[0] * dv,
            f.center[1] + f.normal[1] * normalDistance + f.tangentU[1] * du + f.tangentV[1] * dv,
            f.center[2] + f.normal[2] * normalDistance + f.tangentU[2] * du + f.tangentV[2] * dv
        )

        val backDistance = 0.015f
        val frontDistance = backDistance + pixel.depth
        val back = arrayOf(
            point(backDistance, -halfU, -halfV),
            point(backDistance, halfU, -halfV),
            point(backDistance, halfU, halfV),
            point(backDistance, -halfU, halfV)
        )
        val front = arrayOf(
            point(frontDistance, -halfU, -halfV),
            point(frontDistance, halfU, -halfV),
            point(frontDistance, halfU, halfV),
            point(frontDistance, -halfU, halfV)
        )
        builder.solidQuad(front, pixel.color, pixel.shade)
        // Exposed side walls only, shaded by world direction against a fixed
        // key light (upper front-left): top steps catch light, undersides
        // fall off, vertical steps sit in between. Same hue as the pixel,
        // never a black outline.
        val light = floatArrayOf(-0.35f, 0.80f, 0.49f)
        val outward = arrayOf(
            floatArrayOf(-f.tangentV[0], -f.tangentV[1], -f.tangentV[2]),
            f.tangentU,
            f.tangentV,
            floatArrayOf(-f.tangentU[0], -f.tangentU[1], -f.tangentU[2])
        )
        for (edge in 0 until 4) {
            if (!pixel.exposed[edge]) continue
            val next = (edge + 1) % 4
            val n = outward[edge]
            val dot = n[0] * light[0] + n[1] * light[1] + n[2] * light[2]
            val sideShade = (pixel.shade * (0.78f + 0.30f * dot)).coerceIn(0.45f, 1.05f)
            builder.solidQuad(
                arrayOf(back[edge], back[next], front[next], front[edge]),
                pixel.color,
                sideShade
            )
        }
    }

    private fun addGroundShadow(builder: Builder) {
        val center = floatArrayOf(0f, -0.42f, 0f)
        val segments = 28
        val color = Color.argb(72, 0, 0, 0)
        for (i in 0 until segments) {
            val a0 = (i.toFloat() / segments) * (Math.PI * 2).toFloat()
            val a1 = ((i + 1).toFloat() / segments) * (Math.PI * 2).toFloat()
            builder.solidTriangle(
                center,
                floatArrayOf(cos(a0) * 6.4f, -0.42f, sin(a0) * 3.2f),
                floatArrayOf(cos(a1) * 6.4f, -0.42f, sin(a1) * 3.2f),
                color
            )
        }
    }
}

/**
 * Static software rasterisation of the same voxel mesh, used for library
 * thumbnails and unit tests. The interactive preview uses GLES; thumbnails
 * stay on the existing single background thread and never create a GL surface
 * per row.
 */
object Skin3DRenderer {
    fun render(
        source: Bitmap,
        width: Int,
        height: Int,
        model: String?,
        yaw: Float,
        pitch: Float
    ): Bitmap {
        val outWidth = width.coerceAtLeast(1)
        val outHeight = height.coerceAtLeast(1)
        val out = Bitmap.createBitmap(outWidth, outHeight, Bitmap.Config.ARGB_8888)
        val skin = SkinTexture(source)
        if (!skin.isRenderable) return out

        val mesh = SkinVoxelMesh.build(source, model)
        val sourcePixels = IntArray(source.width * source.height)
        source.getPixels(sourcePixels, 0, source.width, 0, 0, source.width, source.height)
        val pixels = IntArray(outWidth * outHeight)
        val depth = FloatArray(outWidth * outHeight) { Float.NEGATIVE_INFINITY }

        val scale = min(outWidth / 20f, outHeight / 36f)
        val cx = outWidth / 2f
        val groundY = outHeight - outHeight * 0.03f
        val cy = groundY - 16.25f * scale
        val cosY = cos(yaw); val sinY = sin(yaw)
        val cosP = cos(pitch); val sinP = sin(pitch)

        for (chunk in mesh.chunks) {
            val v = chunk.vertices
            val projected = FloatArray(chunk.vertexCount * 3)
            for (i in 0 until chunk.vertexCount) {
                val base = i * SkinVoxelMesh.STRIDE_FLOATS
                val x0 = v[base]
                val y0 = v[base + 1] - 16.25f
                val z0 = v[base + 2]
                val x = x0 * cosY + z0 * sinY
                val z1 = -x0 * sinY + z0 * cosY
                val y = y0 * cosP - z1 * sinP
                val z = y0 * sinP + z1 * cosP
                projected[i * 3] = cx + x * scale
                projected[i * 3 + 1] = cy - y * scale
                projected[i * 3 + 2] = z
            }
            var t = 0
            while (t < chunk.indices.size) {
                val ids = intArrayOf(
                    chunk.indices[t].toInt() and 0xffff,
                    chunk.indices[t + 1].toInt() and 0xffff,
                    chunk.indices[t + 2].toInt() and 0xffff
                )
                rasterizeTriangle(
                    chunk, ids, projected, source, sourcePixels,
                    pixels, depth, outWidth, outHeight
                )
                t += 3
            }
        }
        out.setPixels(pixels, 0, outWidth, 0, 0, outWidth, outHeight)
        return out
    }

    private fun rasterizeTriangle(
        chunk: SkinVoxelMesh.Chunk,
        ids: IntArray,
        projected: FloatArray,
        source: Bitmap,
        sourcePixels: IntArray,
        pixels: IntArray,
        depth: FloatArray,
        width: Int,
        height: Int
    ) {
        val x = FloatArray(3) { projected[ids[it] * 3] }
        val y = FloatArray(3) { projected[ids[it] * 3 + 1] }
        val z = FloatArray(3) { projected[ids[it] * 3 + 2] }
        val area = (x[1] - x[0]) * (y[2] - y[0]) - (y[1] - y[0]) * (x[2] - x[0])
        if (abs(area) < 0.0001f) return
        val minX = floor(min(x[0], min(x[1], x[2]))).toInt().coerceIn(0, width - 1)
        val maxX = ceil(max(x[0], max(x[1], x[2]))).toInt().coerceIn(0, width - 1)
        val minY = floor(min(y[0], min(y[1], y[2]))).toInt().coerceIn(0, height - 1)
        val maxY = ceil(max(y[0], max(y[1], y[2]))).toInt().coerceIn(0, height - 1)
        val v = chunk.vertices

        for (py in minY..maxY) {
            for (px in minX..maxX) {
                val sx = px + 0.5f
                val sy = py + 0.5f
                val w0 = ((x[1] - sx) * (y[2] - sy) - (y[1] - sy) * (x[2] - sx)) / area
                val w1 = ((x[2] - sx) * (y[0] - sy) - (y[2] - sy) * (x[0] - sx)) / area
                val w2 = 1f - w0 - w1
                if (w0 < -0.001f || w1 < -0.001f || w2 < -0.001f) continue
                val weights = floatArrayOf(w0, w1, w2)
                val pz = z[0] * w0 + z[1] * w1 + z[2] * w2
                val index = py * width + px
                if (pz <= depth[index]) continue

                var r = 0f; var g = 0f; var b = 0f; var a = 0f
                var u = 0f; var vv = 0f; var useTexture = 0f
                for (k in 0 until 3) {
                    val base = ids[k] * SkinVoxelMesh.STRIDE_FLOATS
                    u += v[base + 3] * weights[k]
                    vv += v[base + 4] * weights[k]
                    r += v[base + 5] * weights[k]
                    g += v[base + 6] * weights[k]
                    b += v[base + 7] * weights[k]
                    a += v[base + 8] * weights[k]
                    useTexture += v[base + 9] * weights[k]
                }
                if (useTexture > 0.5f) {
                    // UVs are in 64x64 model space; legacy bitmaps are padded
                    // conceptually to square, so y scales by width, not height.
                    val tx = floor(u * source.width).toInt().coerceIn(0, source.width - 1)
                    val ty = floor(vv * source.width).toInt().coerceIn(0, source.height - 1)
                    val texel = sourcePixels[ty * source.width + tx]
                    a = Color.alpha(texel) / 255f
                    r *= Color.red(texel) / 255f
                    g *= Color.green(texel) / 255f
                    b *= Color.blue(texel) / 255f
                }
                if (a < 0.02f) continue
                if (!chunk.transparent && a >= 0.999f) depth[index] = pz
                pixels[index] = blend(pixels[index], r, g, b, a)
            }
        }
    }

    private fun blend(dst: Int, r: Float, g: Float, b: Float, a: Float): Int {
        val da = Color.alpha(dst) / 255f
        val outA = a + da * (1f - a)
        if (outA <= 0f) return Color.TRANSPARENT
        fun channel(src: Float, dstChannel: Int): Int {
            val d = dstChannel / 255f
            return (((src * a + d * da * (1f - a)) / outA) * 255f)
                .toInt().coerceIn(0, 255)
        }
        return Color.argb(
            (outA * 255f).toInt().coerceIn(0, 255),
            channel(r, Color.red(dst)),
            channel(g, Color.green(dst)),
            channel(b, Color.blue(dst))
        )
    }
}

/**
 * Interactive GLES voxel preview: drag to rotate with inertia, slow
 * auto-rotate when idle. Rendering is dirty-only and hard-stops when the
 * Skins screen is paused, hidden, or detached, so it costs nothing during
 * gameplay and never touches the game process.
 */
class Skin3DView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : GLSurfaceView(context, attrs) {

    private val renderer = VoxelRenderer()
    private var skin: Bitmap? = null
    private var model: String? = null
    @Volatile var yaw: Float = 0.35f
        private set
    @Volatile var pitch: Float = 0.08f
        private set
    private var velocityYaw = 0f
    private var lastTouchX = 0f
    private var lastTouchY = 0f
    private var lastMoveTime = 0L
    private var dragging = false
    private var lastInteraction = 0L
    private var framePosted = false
    private var lastFrameTime = 0L
    private var running = false
    private var needsReupload = false

    private val frameCallback = Choreographer.FrameCallback { frameTime ->
        framePosted = false
        if (!running || !isAttachedToWindow || visibility != VISIBLE || skin == null) {
            return@FrameCallback
        }
        val dt = if (lastFrameTime == 0L) 0.016f
        else ((frameTime - lastFrameTime) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        lastFrameTime = frameTime
        var changed = false
        if (!dragging) {
            if (abs(velocityYaw) > 0.02f) {
                yaw += velocityYaw * dt
                velocityYaw *= Math.pow(0.92, (dt * 60f).toDouble()).toFloat()
                changed = true
            } else if (System.currentTimeMillis() - lastInteraction > 8000) {
                yaw += 0.28f * dt
                changed = true
            }
        }
        if (changed) requestRender()
        postFrame()
    }

    init {
        setEGLContextClientVersion(2)
        setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        holder.setFormat(PixelFormat.TRANSLUCENT)
        setZOrderOnTop(true)
        preserveEGLContextOnPause = true
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        isClickable = true
    }

    fun setSkin(bitmap: Bitmap?, model: String?, name: String? = null, cape: Bitmap? = null) {
        skin = bitmap
        this.model = model
        yaw = -0.31f
        pitch = 0.14f
        velocityYaw = 0f
        lastInteraction = System.currentTimeMillis()
        renderer.setSkin(bitmap, model, name, cape)
        lastFrameTime = 0L
        if (bitmap != null && isAttachedToWindow && visibility == VISIBLE) {
            start()
        } else if (bitmap == null) {
            stop()
        }
        requestRender()
    }

    /** Test/screenshot hook: set a fixed angle and pause auto-rotate briefly. */
    fun setAngles(yaw: Float, pitch: Float) {
        this.yaw = yaw
        this.pitch = pitch
        velocityYaw = 0f
        lastInteraction = System.currentTimeMillis()
        requestRender()
    }

    fun start() {
        if (running) {
            postFrame()
            return
        }
        running = true
        if (needsReupload) {
            // Surface/context may have been recreated while paused even if
            // onSurfaceCreated is not called again; re-upload explicitly.
            renderer.markDirty()
            needsReupload = false
        }
        super.onResume()
        lastFrameTime = 0L
        postFrame()
        requestRender()
    }

    /**
     * Hard stop: no Choreographer callbacks, GL thread paused, no inertia or
     * background work. Called by the fragment on pause and by lifecycle
     * visibility changes.
     */
    fun stop() {
        if (skin != null) needsReupload = true
        running = false
        Choreographer.getInstance().removeFrameCallback(frameCallback)
        framePosted = false
        dragging = false
        velocityYaw = 0f
        lastFrameTime = 0L
        super.onPause()
    }

    private fun postFrame() {
        if (running && !framePosted && isAttachedToWindow) {
            framePosted = true
            Choreographer.getInstance().postFrameCallback(frameCallback)
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        if (skin != null && visibility == VISIBLE) start()
    }

    override fun onDetachedFromWindow() {
        stop()
        super.onDetachedFromWindow()
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        if (visibility == VISIBLE && skin != null) start() else stop()
    }

    override fun setVisibility(visibility: Int) {
        super.setVisibility(visibility)
        if (visibility == VISIBLE && skin != null && isAttachedToWindow) start() else stop()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = true
                velocityYaw = 0f
                lastTouchX = event.x
                lastTouchY = event.y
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
                val dYaw = dx * 0.0075f
                yaw += dYaw
                pitch = (pitch + dy * 0.006f).coerceIn(-0.55f, 0.55f)
                velocityYaw = (dYaw / dt).coerceIn(-6f, 6f)
                lastTouchX = event.x
                lastTouchY = event.y
                lastMoveTime = event.eventTime
                lastInteraction = System.currentTimeMillis()
                requestRender()
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                dragging = false
                lastInteraction = System.currentTimeMillis()
                Log.i("SkinVoxel", "VOXEL_YAW deg=${Math.toDegrees(yaw.toDouble())}")
                parent?.requestDisallowInterceptTouchEvent(false)
                postFrame()
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean = super.performClick()

    private class GpuChunk(
        val vertexBuffer: Int,
        val indexBuffer: Int,
        val indexCount: Int,
        val transparent: Boolean
    )

    private inner class VoxelRenderer : Renderer {
        private var program = 0
        private var positionHandle = -1
        private var uvHandle = -1
        private var colorHandle = -1
        private var useTextureHandle = -1
        private var mvpHandle = -1
        private var textureHandle = -1
        private var textureId = 0
        private var surfaceWidth = 1
        private var surfaceHeight = 1
        private var pendingBitmap: Bitmap? = null
        private var pendingModel: String? = null
        private var pendingName: String? = null
        private var pendingCape: Bitmap? = null
        private var frameLogged = false
        private var pendingDirty = false
        private var gpuChunks: List<GpuChunk> = emptyList()

        fun markDirty() {
            synchronized(this) { if (pendingBitmap != null) pendingDirty = true }
        }

        fun setSkin(bitmap: Bitmap?, model: String?, name: String?, cape: Bitmap? = null) {
            synchronized(this) {
                pendingBitmap = bitmap
                pendingModel = model
                pendingName = name
                pendingCape = cape
                pendingDirty = true
            }
        }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            // Context may be new even when preserve-on-pause was requested;
            // always re-upload so a lost context can never show a blank model.
            synchronized(this) { if (pendingBitmap != null) pendingDirty = true }
            GLES20.glClearColor(0f, 0f, 0f, 0f)
            GLES20.glEnable(GLES20.GL_DEPTH_TEST)
            GLES20.glDepthFunc(GLES20.GL_LEQUAL)
            GLES20.glDisable(GLES20.GL_CULL_FACE)
            GLES20.glEnable(GLES20.GL_BLEND)
            GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA)
            program = createProgram()
            positionHandle = GLES20.glGetAttribLocation(program, "aPosition")
            uvHandle = GLES20.glGetAttribLocation(program, "aUv")
            colorHandle = GLES20.glGetAttribLocation(program, "aColor")
            useTextureHandle = GLES20.glGetAttribLocation(program, "aUseTexture")
            mvpHandle = GLES20.glGetUniformLocation(program, "uMvp")
            textureHandle = GLES20.glGetUniformLocation(program, "uTexture")
            // A recreated surface has a new context: old buffer/texture ids
            // are invalid, so force the pending skin to upload again.
            gpuChunks = emptyList()
            textureId = 0
            synchronized(this) { pendingDirty = pendingBitmap != null }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            surfaceWidth = width.coerceAtLeast(1)
            surfaceHeight = height.coerceAtLeast(1)
            GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight)
        }

        override fun onDrawFrame(gl: GL10?) {
            uploadPendingIfNeeded()
            GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
            if (program == 0 || gpuChunks.isEmpty()) return

            val aspect = surfaceWidth.toFloat() / surfaceHeight.toFloat()
            val halfHeight = 18.2f
            val halfWidth = max(10.4f, halfHeight * aspect)
            val projection = FloatArray(16)
            val modelMatrix = FloatArray(16)
            val mvp = FloatArray(16)
            Matrix.orthoM(
                projection, 0,
                -halfWidth, halfWidth, -halfHeight, halfHeight, 1f, 100f
            )
            Matrix.setIdentityM(modelMatrix, 0)
            Matrix.translateM(modelMatrix, 0, 0f, -16.25f, -40f)
            Matrix.rotateM(modelMatrix, 0, Math.toDegrees(pitch.toDouble()).toFloat(), 1f, 0f, 0f)
            Matrix.rotateM(modelMatrix, 0, Math.toDegrees(yaw.toDouble()).toFloat(), 0f, 1f, 0f)
            Matrix.multiplyMM(mvp, 0, projection, 0, modelMatrix, 0)

            GLES20.glUseProgram(program)
            GLES20.glUniformMatrix4fv(mvpHandle, 1, false, mvp, 0)
            GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, textureId)
            GLES20.glUniform1i(textureHandle, 0)

            for (transparentPass in listOf(false, true)) {
                GLES20.glDepthMask(!transparentPass)
                for (chunk in gpuChunks) {
                    if (chunk.transparent != transparentPass) continue
                    drawChunk(chunk)
                }
            }
            GLES20.glDepthMask(true)
            if (!frameLogged) {
                frameLogged = true
                Log.i(
                    "SkinVoxel",
                    "VOXEL_FRAME firstDraw glError=${GLES20.glGetError()} " +
                        "renderer=${GLES20.glGetString(GLES20.GL_RENDERER)}"
                )
            }
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, 0)
        }

        private fun drawChunk(chunk: GpuChunk) {
            val stride = SkinVoxelMesh.STRIDE_FLOATS * 4
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, chunk.vertexBuffer)
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, chunk.indexBuffer)
            GLES20.glEnableVertexAttribArray(positionHandle)
            GLES20.glVertexAttribPointer(positionHandle, 3, GLES20.GL_FLOAT, false, stride, 0)
            GLES20.glEnableVertexAttribArray(uvHandle)
            GLES20.glVertexAttribPointer(uvHandle, 2, GLES20.GL_FLOAT, false, stride, 12)
            GLES20.glEnableVertexAttribArray(colorHandle)
            GLES20.glVertexAttribPointer(colorHandle, 4, GLES20.GL_FLOAT, false, stride, 20)
            GLES20.glEnableVertexAttribArray(useTextureHandle)
            GLES20.glVertexAttribPointer(useTextureHandle, 1, GLES20.GL_FLOAT, false, stride, 36)
            GLES20.glDrawElements(
                GLES20.GL_TRIANGLES, chunk.indexCount, GLES20.GL_UNSIGNED_SHORT, 0
            )
            GLES20.glDisableVertexAttribArray(positionHandle)
            GLES20.glDisableVertexAttribArray(uvHandle)
            GLES20.glDisableVertexAttribArray(colorHandle)
            GLES20.glDisableVertexAttribArray(useTextureHandle)
        }

        private fun uploadPendingIfNeeded() {
            val bitmap: Bitmap?
            val model: String?
            val name: String?
            val cape: Bitmap?
            synchronized(this) {
                if (!pendingDirty) return
                bitmap = pendingBitmap
                model = pendingModel
                name = pendingName
                cape = pendingCape
                pendingDirty = false
            }
            frameLogged = false
            releaseGpuResources()
            if (bitmap == null) return

            val mesh = SkinVoxelMesh.build(bitmap, model, cape)
            textureId = uploadTexture(bitmap)
            gpuChunks = mesh.chunks.map { chunk ->
                GpuChunk(
                    uploadFloatBuffer(chunk.vertices),
                    uploadShortBuffer(chunk.indices),
                    chunk.indices.size,
                    chunk.transparent
                )
            }
            Log.i(
                "SkinVoxel",
                "VOXEL_MESH skin=${name ?: "unknown"} " +
                    "model=${if (mesh.slim) "slim" else "classic"} " +
                    "layout=${if (mesh.legacy) "compact" else "full"} " +
                    "vertices=${mesh.vertexCount} indices=${mesh.chunks.sumOf { it.indices.size }} " +
                    "opaqueVertices=${mesh.opaqueVertexCount} " +
                    "transparentVertices=${mesh.transparentVertexCount} " +
                    "overlayPixels=${mesh.overlayPixelCount} " +
                    "transparentOverlayPixels=${mesh.transparentOverlayPixelCount}"
            )
        }

        private fun uploadTexture(bitmap: Bitmap): Int {
            val ids = IntArray(1)
            GLES20.glGenTextures(1, ids, 0)
            val id = ids[0]
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            if (bitmap.height * 2 == bitmap.width) {
                // Pad legacy 64x32 to 64x64 so model-space V coordinates are
                // uniform. The padded half is never sampled by base faces.
                val padded = Bitmap.createBitmap(bitmap.width, bitmap.width, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(padded)
                canvas.drawBitmap(bitmap, 0f, 0f, null)
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, padded, 0)
                padded.recycle()
            } else {
                GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bitmap, 0)
            }
            return id
        }

        private fun uploadFloatBuffer(values: FloatArray): Int {
            val buffer: FloatBuffer = ByteBuffer
                .allocateDirect(values.size * 4)
                .order(ByteOrder.nativeOrder())
                .asFloatBuffer()
                .apply { put(values); position(0) }
            val ids = IntArray(1)
            GLES20.glGenBuffers(1, ids, 0)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, ids[0])
            GLES20.glBufferData(
                GLES20.GL_ARRAY_BUFFER, values.size * 4, buffer, GLES20.GL_STATIC_DRAW
            )
            return ids[0]
        }

        private fun uploadShortBuffer(values: ShortArray): Int {
            val buffer: ShortBuffer = ByteBuffer
                .allocateDirect(values.size * 2)
                .order(ByteOrder.nativeOrder())
                .asShortBuffer()
                .apply { put(values); position(0) }
            val ids = IntArray(1)
            GLES20.glGenBuffers(1, ids, 0)
            GLES20.glBindBuffer(GLES20.GL_ELEMENT_ARRAY_BUFFER, ids[0])
            GLES20.glBufferData(
                GLES20.GL_ELEMENT_ARRAY_BUFFER, values.size * 2, buffer, GLES20.GL_STATIC_DRAW
            )
            return ids[0]
        }

        private fun releaseGpuResources() {
            if (gpuChunks.isNotEmpty()) {
                val buffers = gpuChunks.flatMap { listOf(it.vertexBuffer, it.indexBuffer) }
                    .toIntArray()
                GLES20.glDeleteBuffers(buffers.size, buffers, 0)
                gpuChunks = emptyList()
            }
            if (textureId != 0) {
                GLES20.glDeleteTextures(1, intArrayOf(textureId), 0)
                textureId = 0
            }
        }

        private fun createProgram(): Int {
            val vertexShader = compileShader(
                GLES20.GL_VERTEX_SHADER,
                """
                attribute vec3 aPosition;
                attribute vec2 aUv;
                attribute vec4 aColor;
                attribute float aUseTexture;
                uniform mat4 uMvp;
                varying vec2 vUv;
                varying vec4 vColor;
                varying float vUseTexture;
                void main() {
                    gl_Position = uMvp * vec4(aPosition, 1.0);
                    vUv = aUv;
                    vColor = aColor;
                    vUseTexture = aUseTexture;
                }
                """.trimIndent()
            )
            val fragmentShader = compileShader(
                GLES20.GL_FRAGMENT_SHADER,
                """
                precision mediump float;
                uniform sampler2D uTexture;
                varying vec2 vUv;
                varying vec4 vColor;
                varying float vUseTexture;
                void main() {
                    vec4 color = vColor;
                    if (vUseTexture > 0.5) {
                        vec4 texel = texture2D(uTexture, vUv);
                        if (texel.a < 0.02) discard;
                        color = vec4(texel.rgb * vColor.rgb, texel.a);
                    }
                    gl_FragColor = color;
                }
                """.trimIndent()
            )
            val id = GLES20.glCreateProgram()
            GLES20.glAttachShader(id, vertexShader)
            GLES20.glAttachShader(id, fragmentShader)
            GLES20.glLinkProgram(id)
            val status = IntArray(1)
            GLES20.glGetProgramiv(id, GLES20.GL_LINK_STATUS, status, 0)
            if (status[0] == 0) {
                val log = GLES20.glGetProgramInfoLog(id)
                GLES20.glDeleteProgram(id)
                Log.e("SkinVoxel", "shader link failed: $log")
                return 0
            }
            GLES20.glDeleteShader(vertexShader)
            GLES20.glDeleteShader(fragmentShader)
            return id
        }

        private fun compileShader(type: Int, source: String): Int {
            val id = GLES20.glCreateShader(type)
            GLES20.glShaderSource(id, source)
            GLES20.glCompileShader(id)
            val status = IntArray(1)
            GLES20.glGetShaderiv(id, GLES20.GL_COMPILE_STATUS, status, 0)
            if (status[0] == 0) {
                Log.e("SkinVoxel", "shader compile failed: ${GLES20.glGetShaderInfoLog(id)}")
                GLES20.glDeleteShader(id)
                return 0
            }
            return id
        }
    }
}
