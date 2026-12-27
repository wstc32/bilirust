package org.bili.rust.player;

import android.content.Context;
import android.opengl.GLES20;

import androidx.annotation.OptIn;
import androidx.media3.common.VideoFrameProcessingException;
import androidx.media3.common.util.GlProgram;
import androidx.media3.common.util.GlUtil;
import androidx.media3.common.util.Size;
import androidx.media3.common.util.UnstableApi;
import androidx.media3.effect.BaseGlShaderProgram;
import androidx.media3.effect.GlEffect;
import androidx.media3.effect.GlShaderProgram;

/**
 * Lightweight AMD FidelityFX CAS (Contrast Adaptive Sharpening) GlEffect for Media3:
 * - Single-pass 5-tap GPU shader (~0% CPU overhead, runs smoothly at 60fps on phones/tablets/TV boxes)
 * - Enhances 720p/1080p clarity on large 4K/8K displays while suppressing ringing & film-grain noise
 * - Automatically moderates sharpening strength on native 4K streams
 */
@OptIn(markerClass = UnstableApi.class)
public final class CasSharpenGlEffect implements GlEffect {
    private final float baseSharpness;

    public CasSharpenGlEffect(float sharpness) {
        this.baseSharpness = Math.max(0.0f, Math.min(0.85f, sharpness));
    }

    @Override
    public GlShaderProgram toGlShaderProgram(Context context, boolean useHdr) throws VideoFrameProcessingException {
        return new CasShaderProgram(useHdr, baseSharpness);
    }

    private static final class CasShaderProgram extends BaseGlShaderProgram {
        private static final String VERTEX_SHADER =
                "attribute vec4 aFramePosition;\n" +
                "varying vec2 vTexSamplingCoord;\n" +
                "void main() {\n" +
                "  gl_Position = aFramePosition;\n" +
                "  vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);\n" +
                "}\n";

        // AMD FidelityFX CAS 5-tap contrast-adaptive sharpening (GLES 2.0 compatible)
        private static final String FRAGMENT_SHADER =
                "precision mediump float;\n" +
                "uniform sampler2D uTexSampler;\n" +
                "uniform vec2 uTexelSize;\n" +
                "uniform float uSharpness;\n" +
                "varying vec2 vTexSamplingCoord;\n" +
                "void main() {\n" +
                "  vec3 e = texture2D(uTexSampler, vTexSamplingCoord).rgb;\n" +
                "  vec3 b = texture2D(uTexSampler, vTexSamplingCoord + vec2(0.0, -uTexelSize.y)).rgb;\n" +
                "  vec3 d = texture2D(uTexSampler, vTexSamplingCoord + vec2(-uTexelSize.x, 0.0)).rgb;\n" +
                "  vec3 f = texture2D(uTexSampler, vTexSamplingCoord + vec2(uTexelSize.x, 0.0)).rgb;\n" +
                "  vec3 h = texture2D(uTexSampler, vTexSamplingCoord + vec2(0.0, uTexelSize.y)).rgb;\n" +
                "  vec3 mnRGB = min(min(min(d, e), min(f, b)), h);\n" +
                "  vec3 mxRGB = max(max(max(d, e), max(f, b)), h);\n" +
                "  vec3 amp = clamp(min(mnRGB, 1.0 - mxRGB) / max(mxRGB, vec3(0.0001)), 0.0, 1.0);\n" +
                "  amp = sqrt(amp);\n" +
                "  float peak = -1.0 / mix(8.0, 5.0, uSharpness);\n" +
                "  vec3 w = amp * peak;\n" +
                "  vec3 rcpW = 1.0 / (1.0 + 4.0 * w);\n" +
                "  vec3 outColor = clamp((e + (b + d + f + h) * w) * rcpW, 0.0, 1.0);\n" +
                "  gl_FragColor = vec4(outColor, 1.0);\n" +
                "}\n";

        private final GlProgram glProgram;
        private final float baseSharpness;
        private float invW = 1f / 1280f;
        private float invH = 1f / 720f;
        private float effectiveSharpness;

        CasShaderProgram(boolean useHdr, float baseSharpness) throws VideoFrameProcessingException {
            super(useHdr, 1);
            this.baseSharpness = baseSharpness;
            this.effectiveSharpness = baseSharpness;
            try {
                this.glProgram = new GlProgram(VERTEX_SHADER, FRAGMENT_SHADER);
                this.glProgram.setBufferAttribute(
                        "aFramePosition",
                        GlUtil.getNormalizedCoordinateBounds(),
                        GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE);
            } catch (GlUtil.GlException e) {
                throw new VideoFrameProcessingException(e);
            }
        }

        @Override
        public Size configure(int inputWidth, int inputHeight) {
            invW = 1.0f / Math.max(1, inputWidth);
            invH = 1.0f / Math.max(1, inputHeight);
            // Adaptive strength: crisp upscaling for <=720p, clear 1080p, gentle native 4K
            if (inputHeight <= 760) {
                effectiveSharpness = Math.min(0.85f, Math.max(0.76f, baseSharpness * 1.45f));
            } else if (inputHeight <= 1120) {
                effectiveSharpness = Math.max(0.52f, baseSharpness);
            } else {
                effectiveSharpness = baseSharpness * 0.35f;
            }
            return new Size(inputWidth, inputHeight);
        }

        @Override
        public void drawFrame(int inputTexId, long presentationTimeUs) throws VideoFrameProcessingException {
            QualityFilterStats.recordFrame(presentationTimeUs);
            try {
                glProgram.use();
                glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0);
                glProgram.setFloatsUniform("uTexelSize", new float[]{invW, invH});
                glProgram.setFloatUniform("uSharpness", effectiveSharpness);
                glProgram.bindAttributesAndUniforms();
                GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4);
                GlUtil.checkGlError();
            } catch (GlUtil.GlException e) {
                throw new VideoFrameProcessingException(e, presentationTimeUs);
            }
        }

        @Override
        public void release() throws VideoFrameProcessingException {
            super.release();
            try {
                glProgram.delete();
            } catch (GlUtil.GlException e) {
                throw new VideoFrameProcessingException(e);
            }
        }
    }
}
