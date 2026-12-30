package com.treelaunch.zalith

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Color
import com.treelaunch.zalith.feature.skin.Skin3DRenderer
import com.treelaunch.zalith.feature.skin.SkinTexture
import com.treelaunch.zalith.feature.skin.SkinVoxelMesh
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.PI

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SkinVoxelMeshTest {

    private fun fullSkin(): Bitmap =
        Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
            // Opaque base boxes.
            for (y in 0 until 16) for (x in 0 until 32) setPixel(x, y, Color.rgb(198, 150, 110))
            for (y in 16 until 32) for (x in 0 until 64) setPixel(x, y, Color.rgb(40, 90, 180))
            for (y in 48 until 64) for (x in 0 until 64) setPixel(x, y, Color.rgb(40, 90, 180))
            // Hat: checkerboard, so half the pixels must become voxel slabs
            // and half must be omitted as fully transparent.
            for (y in 0 until 16) for (x in 32 until 64) {
                if ((x + y) % 2 == 0) setPixel(x, y, Color.rgb(35, 25, 20))
            }
            // Jacket front: one semi-transparent pixel, rest opaque.
            for (y in 32 until 48) for (x in 16 until 40) setPixel(x, y, Color.rgb(190, 30, 40))
            setPixel(24, 40, Color.argb(96, 80, 200, 255))
            // Sleeves and pants.
            for (y in 32 until 48) for (x in 40 until 56) setPixel(x, y, Color.rgb(190, 30, 40))
            for (y in 32 until 48) for (x in 0 until 16) setPixel(x, y, Color.rgb(30, 30, 40))
            for (y in 48 until 64) for (x in 48 until 64) setPixel(x, y, Color.rgb(190, 30, 40))
            for (y in 48 until 64) for (x in 0 until 16) setPixel(x, y, Color.rgb(30, 30, 40))
        }

    private fun legacySkin(): Bitmap =
        Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.TRANSPARENT)
            for (y in 0 until 16) for (x in 0 until 32) setPixel(x, y, Color.rgb(198, 150, 110))
            for (y in 0 until 16) for (x in 32 until 64) setPixel(x, y, Color.rgb(35, 25, 20))
            for (y in 16 until 32) for (x in 0 until 64) setPixel(x, y, Color.rgb(40, 90, 180))
        }

    @Test
    fun `outer layer is voxel slabs and transparent pixels are omitted`() {
        val mesh = SkinVoxelMesh.build(fullSkin(), SkinTexture.MODEL_CLASSIC)
        assertFalse(mesh.slim)
        assertFalse(mesh.legacy)
        assertTrue("overlay pixels ${mesh.overlayPixelCount}", mesh.overlayPixelCount > 700)
        assertEquals(1, mesh.transparentOverlayPixelCount)
        assertTrue("opaque vertices ${mesh.opaqueVertexCount}", mesh.opaqueVertexCount > 10_000)
        assertTrue("transparent vertices ${mesh.transparentVertexCount}", mesh.transparentVertexCount > 20)
        assertTrue(mesh.chunks.all { it.vertexCount < 65_536 })
        assertTrue(mesh.chunks.any { it.transparent })
        assertTrue(mesh.chunks.any { !it.transparent })
    }

    @Test
    fun `cape adds vertices behind torso`() {
        val cape = Bitmap.createBitmap(64, 32, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(180, 30, 40))
        }
        val without = SkinVoxelMesh.build(fullSkin(), SkinTexture.MODEL_CLASSIC)
        val with = SkinVoxelMesh.build(fullSkin(), SkinTexture.MODEL_CLASSIC, cape)
        assertTrue(with.vertexCount > without.vertexCount)
    }

    @Test
    fun `slim mesh is narrower than classic mesh`() {
        fun maxAbsX(model: String): Float {
            val mesh = SkinVoxelMesh.build(fullSkin(), model)
            var max = 0f
            for (chunk in mesh.chunks) {
                var i = 0
                while (i < chunk.vertices.size) {
                    max = maxOf(max, kotlin.math.abs(chunk.vertices[i]))
                    i += SkinVoxelMesh.STRIDE_FLOATS
                }
            }
            return max
        }
        assertTrue(SkinVoxelMesh.build(fullSkin(), SkinTexture.MODEL_SLIM).slim)
        val slimMax = maxAbsX(SkinTexture.MODEL_SLIM)
        val classicMax = maxAbsX(SkinTexture.MODEL_CLASSIC)
        assertTrue("slim $slimMax classic $classicMax", slimMax < classicMax)
        // Flush arms: slim outer edge at 7 (4 torso + 3 arm) plus overlay
        // relief, classic at 8 plus relief. Centred slim arms gave 7.5+.
        assertTrue("slim outer edge $slimMax", slimMax < 7.8f)
        assertTrue("classic outer edge $classicMax", classicMax > 7.9f)
    }

    @Test
    fun `legacy skin keeps hat voxels without inventing second row`() {
        val mesh = SkinVoxelMesh.build(legacySkin(), SkinTexture.MODEL_CLASSIC)
        assertTrue(mesh.legacy)
        // Hat box faces: 2*(8*8) + 4*(8*8) = 384 pixels, all opaque here.
        assertEquals(384, mesh.overlayPixelCount)
        assertEquals(0, mesh.transparentOverlayPixelCount)
    }

    @Test
    fun `flush slabs emit side walls only on exposed edges`() {
        // Solid hat: twice the overlay pixels of the checkerboard hat, but
        // interior pixels need no side walls, so total vertices must drop.
        // That is the no-black-hitbox-outline contract: neighbours are flush
        // and coplanar instead of inset with dark walls between every pixel.
        val solid = fullSkin().apply {
            for (y in 0 until 16) for (x in 32 until 64) setPixel(x, y, Color.rgb(35, 25, 20))
        }
        val checkerMesh = SkinVoxelMesh.build(fullSkin(), SkinTexture.MODEL_CLASSIC)
        val solidMesh = SkinVoxelMesh.build(solid, SkinTexture.MODEL_CLASSIC)
        assertTrue(solidMesh.overlayPixelCount > checkerMesh.overlayPixelCount)
        assertTrue(
            "solid ${solidMesh.opaqueVertexCount} vs checker ${checkerMesh.opaqueVertexCount}",
            solidMesh.opaqueVertexCount < checkerMesh.opaqueVertexCount
        )
        // Relief depth is real geometry: hat front sits well proud of the
        // base head box (z=4), not a flat texture offset.
        var maxZ = 0f
        for (chunk in solidMesh.chunks) {
            var i = 2
            while (i < chunk.vertices.size) {
                maxZ = maxOf(maxZ, chunk.vertices[i])
                i += SkinVoxelMesh.STRIDE_FLOATS
            }
        }
        assertTrue("hat relief maxZ $maxZ", maxZ > 4.9f)
    }

    @Test
    fun `software render differs at four angles`() {
        val skin = fullSkin()
        val angles = listOf(0f, (PI / 2).toFloat(), PI.toFloat(), (PI * 1.5).toFloat())
        val renders = angles.map {
            Skin3DRenderer.render(skin, 240, 420, SkinTexture.MODEL_CLASSIC, it, 0.08f)
        }
        fun painted(bitmap: Bitmap): Int {
            var count = 0
            for (y in 0 until bitmap.height step 3) {
                for (x in 0 until bitmap.width step 3) {
                    if (Color.alpha(bitmap.getPixel(x, y)) > 0) count++
                }
            }
            return count
        }
        renders.forEachIndexed { index, bitmap ->
            assertTrue("angle $index painted ${painted(bitmap)}", painted(bitmap) > 250)
        }
        for (i in renders.indices) {
            val next = renders[(i + 1) % renders.size]
            var diff = 0
            for (y in 0 until 420 step 3) {
                for (x in 0 until 240 step 3) {
                    if (renders[i].getPixel(x, y) != next.getPixel(x, y)) diff++
                }
            }
            assertTrue("angle $i to next diff $diff", diff > 100)
        }
    }
}
