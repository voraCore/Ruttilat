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

/**
 * Lays the drawn scene over each frame of the film. A picture of the system holds its colours already multiplied by how solid they are, and the
 * overlay of the library multiplies them once more: a soft edge, a fade or a light around a word came out darker in the film than in the
 * preview. Here they are taken as they are.
 */
@OptIn(UnstableApi::class)
internal class SceneOverFilm(private val overlay: TimelineOverlay) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): GlShaderProgram = Program()

    private inner class Program : BaseGlShaderProgram(false, 1) {
        private val program = GlProgram(VERTEX, FRAGMENT).apply {
            setBufferAttribute("aPosition", GlUtil.getNormalizedCoordinateBounds(), GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE)
        }
        private var texture = -1
        private var drawn = -1

        override fun configure(inputWidth: Int, inputHeight: Int) = Size(inputWidth, inputHeight)

        override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) = try {
            val picture = overlay.getBitmap(presentationTimeUs)
            if (texture < 0) texture = GlUtil.generateTexture()
            if (drawn != picture.generationId) { GlUtil.setTexture(texture, picture); drawn = picture.generationId }
            program.use()
            program.setSamplerTexIdUniform("uFilm", inputTexId, 0)
            program.setSamplerTexIdUniform("uScene", texture, 1)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (error: GlUtil.GlException) { throw VideoFrameProcessingException(error, presentationTimeUs) }

        override fun release() {
            super.release()
            try {
                program.delete()
                if (texture >= 0) GlUtil.deleteTexture(texture)
            } catch (error: GlUtil.GlException) { throw VideoFrameProcessingException(error) }
        }
    }

    private companion object {
        // A picture begins at its top, and a frame of the film at its bottom.
        const val VERTEX = """
            attribute vec4 aPosition;
            varying vec2 vFilm;
            varying vec2 vScene;
            void main() {
              gl_Position = aPosition;
              vFilm = aPosition.xy * 0.5 + 0.5;
              vScene = vec2(vFilm.x, 1.0 - vFilm.y);
            }"""
// The grain lies still, so the encoder keeps it. It is weaker than the eye sees, and hides the steps between the tones of a dark sky.
        // Black stays black.
        const val FRAGMENT = """
            #ifdef GL_FRAGMENT_PRECISION_HIGH
            precision highp float;
            #else
            precision mediump float;
            #endif
            uniform sampler2D uFilm;
            uniform sampler2D uScene;
            varying vec2 vFilm;
            varying vec2 vScene;
            float grain(vec2 at) { return fract(52.9829189 * fract(dot(at, vec2(0.06711056, 0.00583715)))) - 0.5; }
            void main() {
              vec4 film = texture2D(uFilm, vFilm);
              vec4 scene = texture2D(uScene, vScene);
              vec3 color = scene.rgb + film.rgb * (1.0 - scene.a);
              vec2 at = gl_FragCoord.xy;
              vec3 noise = vec3(grain(at), grain(at + vec2(47.0, 17.0)), grain(at + vec2(113.0, 71.0)));
              float lit = clamp(max(color.r, max(color.g, color.b)) * 32.0, 0.0, 1.0);
              gl_FragColor = vec4(color + noise * (3.0 / 255.0) * lit, scene.a + film.a * (1.0 - scene.a));
            }"""
    }
}
