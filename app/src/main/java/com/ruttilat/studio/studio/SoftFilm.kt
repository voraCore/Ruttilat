package com.ruttilat.studio.studio

import android.content.Context
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.GlShaderProgram
import kotlin.math.roundToInt

/**
 * A film out of focus, as [SoftPicture] makes a picture. The blur of the library asks more of the graphics the stronger it is, and some phones stopped
 * showing the film past a certain strength. Here the work is the same for every strength: the frame is made small, smoothed three times in each
 * direction with nine points, each time farther apart, and laid over the scene again.
 */
@OptIn(UnstableApi::class)
internal class SoftFilm(private val soft: Float) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = Program(useHdr)

    /** Used by the check of the blur itself, which has no film. */
    fun program(): BaseGlShaderProgram = Program(false)

    private inner class Program(private val useHdr: Boolean) : BaseGlShaderProgram(useHdr, 1) {
        private val shrink = made(SHRINK)
        private val smooth = made(SMOOTH)
        private val textures = IntArray(2) { -1 }
        private val frames = IntArray(2) { -1 }
        private var full = Size(0, 0)
        private var small = Size(0, 0)

        private fun made(fragment: String) = GlProgram(VERTEX, fragment).apply {
            setBufferAttribute("aPosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        }

        override fun configure(inputWidth: Int, inputHeight: Int): Size {
            val size = Size(inputWidth, inputHeight)
            if (size != full) try {
                forget()
                full = size
                val part = (SoftPicture.SHORT / minOf(inputWidth, inputHeight)).coerceAtMost(1f)
                small = Size((inputWidth * part).roundToInt().coerceAtLeast(1), (inputHeight * part).roundToInt().coerceAtLeast(1))
                for (index in 0..1) {
                    textures[index] = GlUtil.createTexture(small.width, small.height, useHdr)
                    frames[index] = GlUtil.createFboForTexture(textures[index])
                }
            } catch (error: GlUtil.GlException) { throw VideoFrameProcessingException(error) }
            return size
        }

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) = try {
            val screen = IntArray(1).also { GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, it, 0) }[0]
            // Four points of the frame for each point of the small one, so that fine leaves do not flicker while they move.
            pass(shrink, inputTexId, frames[0], small, .25f / small.width, .25f / small.height)
            val near = SoftPicture.sigma(soft) * minOf(small.width, small.height) / SoftPicture.SHORT / REACH
            for (apart in STEPS) {
                pass(smooth, textures[0], frames[1], small, near * apart / small.width, 0f)
                pass(smooth, textures[1], frames[0], small, 0f, near * apart / small.height)
            }
            pass(shrink, textures[0], screen, full, 0f, 0f)
        } catch (error: GlUtil.GlException) { throw VideoFrameProcessingException(error, presentationTimeUs) }

        private fun pass(program: GlProgram, from: Int, into: Int, size: Size, x: Float, y: Float) {
            GlUtil.focusFramebufferUsingCurrentContext(into, size.width, size.height)
            program.use()
            program.setSamplerTexIdUniform("uFilm", from, 0)
            program.setFloatsUniform("uStep", floatArrayOf(x, y))
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        }

        private fun forget() {
            for (index in 0..1) {
                if (frames[index] >= 0) GlUtil.deleteFbo(frames[index])
                if (textures[index] >= 0) GlUtil.deleteTexture(textures[index])
                frames[index] = -1; textures[index] = -1
            }
        }

        override fun release() {
            super.release()
            try { shrink.delete(); smooth.delete(); forget() } catch (error: GlUtil.GlException) { throw VideoFrameProcessingException(error) }
        }
    }

    private companion object {
        val STEPS = floatArrayOf(1f, 2f, 4f)
        /** How far nine points smooth with these three steps, when the first are one point apart. */
        const val REACH = 8.95f
        const val VERTEX = """
            attribute vec4 aPosition;
            varying vec2 vFilm;
            void main() {
              gl_Position = aPosition;
              vFilm = aPosition.xy * 0.5 + 0.5;
            }"""
        const val PRECISION = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform sampler2D uFilm;
            uniform vec2 uStep;
            varying vec2 vFilm;"""
        const val SHRINK = PRECISION + """
            void main() {
              gl_FragColor = 0.25 * (texture2D(uFilm, vFilm + uStep) + texture2D(uFilm, vFilm - uStep)
                + texture2D(uFilm, vFilm + vec2(uStep.x, -uStep.y)) + texture2D(uFilm, vFilm + vec2(-uStep.x, uStep.y)));
            }"""
        const val SMOOTH = PRECISION + """
            void main() {
              vec4 color = texture2D(uFilm, vFilm) * 0.2042;
              color += (texture2D(uFilm, vFilm + uStep) + texture2D(uFilm, vFilm - uStep)) * 0.1802;
              color += (texture2D(uFilm, vFilm + uStep * 2.0) + texture2D(uFilm, vFilm - uStep * 2.0)) * 0.1238;
              color += (texture2D(uFilm, vFilm + uStep * 3.0) + texture2D(uFilm, vFilm - uStep * 3.0)) * 0.0663;
              color += (texture2D(uFilm, vFilm + uStep * 4.0) + texture2D(uFilm, vFilm - uStep * 4.0)) * 0.0276;
              gl_FragColor = color;
            }"""
    }
}
