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

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * AMD FidelityFX Super Resolution 1 (FSR1) spatial upscaling for Media3:
 * EASU (edge-adaptive spatial upsampling, 12-tap) followed by RCAS
 * (robust contrast-adaptive sharpening) as two fragment-shader passes.
 *
 * Ported from the algorithm in GPUOpen-Effects/FidelityFX-FSR
 * (ffx_fsr1.h, FsrEasuF / FsrRcasF), adapted to GLES 2.0 fragment shaders
 * (direct texel taps instead of textureGather, exact rcp/rsq instead of
 * the low-precision approximations). FSR1 is spatial-only, so it suits
 * video playback where no motion vectors / depth are available
 * (unlike FSR2/3/4).
 *
 * Copyright (c) 2021 Advanced Micro Devices, Inc. All rights reserved.
 * Permission is hereby granted, free of charge, to any person obtaining a copy
 * of this software and associated documentation files (the "Software"), to deal
 * in the Software without restriction, including without limitation the rights
 * to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
 * copies of the Software, and to permit persons to whom the Software is
 * furnished to do so, subject to the following conditions:
 * The above copyright notice and this permission notice shall be included in
 * all copies or substantial portions of the Software.
 * THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
 * IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
 * FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
 * AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
 * LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
 * OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN
 * THE SOFTWARE.
 */
@OptIn(markerClass = UnstableApi.class)
public final class Fsr1GlEffects {

    private Fsr1GlEffects() {}

    /** Set when the GPU cannot sustain FSR1 at the video frame rate. */
    public static final AtomicBoolean DEGRADED = new AtomicBoolean(false);

    private static final String VERTEX_SHADER =
            "attribute vec4 aFramePosition;\n" +
            "varying vec2 vTexSamplingCoord;\n" +
            "void main() {\n" +
            "  gl_Position = aFramePosition;\n" +
            "  vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);\n" +
            "}\n";

    private static final String PRECISION =
            "#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
            "precision highp float;\n" +
            "#else\n" +
            "precision mediump float;\n" +
            "#endif\n";

    // ------------------------------------------------------------------ EASU
    public static final class EasuEffect implements GlEffect {
        private final int targetWidth;
        private final int targetHeight;

        /** targetWidth/Height: display size to upscale towards (<=0 = 1.5x). */
        public EasuEffect(int targetWidth, int targetHeight) {
            this.targetWidth = targetWidth;
            this.targetHeight = targetHeight;
        }

        @Override
        public GlShaderProgram toGlShaderProgram(Context context, boolean useHdr)
                throws VideoFrameProcessingException {
            return new EasuProgram(useHdr, targetWidth, targetHeight);
        }
    }

    private static final String EASU_FRAGMENT = PRECISION +
            "uniform sampler2D uTexSampler;\n" +
            "uniform vec2 uInputSize;\n" +
            "varying vec2 vTexSamplingCoord;\n" +
            "vec3 tap(vec2 fp, vec2 off) {\n" +
            "  return texture2D(uTexSampler, (fp + off + 0.5) / uInputSize).rgb;\n" +
            "}\n" +
            "float luma(vec3 c) { return c.b * 0.5 + (c.r * 0.5 + c.g); }\n" +
            "void easuSet(inout vec2 dir, inout float len, vec2 pp, float w,\n" +
            "             float lA, float lB, float lC, float lD, float lE) {\n" +
            "  float dc = lD - lC;\n" +
            "  float cb = lC - lB;\n" +
            "  float lenX = max(abs(dc), abs(cb));\n" +
            "  lenX = 1.0 / max(lenX, 0.0001);\n" +
            "  float dirX = lD - lB;\n" +
            "  dir.x += dirX * w;\n" +
            "  lenX = clamp(abs(dirX) * lenX, 0.0, 1.0);\n" +
            "  lenX *= lenX;\n" +
            "  len += lenX * w;\n" +
            "  float ec = lE - lC;\n" +
            "  float ca = lC - lA;\n" +
            "  float lenY = max(abs(ec), abs(ca));\n" +
            "  lenY = 1.0 / max(lenY, 0.0001);\n" +
            "  float dirY = lE - lA;\n" +
            "  dir.y += dirY * w;\n" +
            "  lenY = clamp(abs(dirY) * lenY, 0.0, 1.0);\n" +
            "  lenY *= lenY;\n" +
            "  len += lenY * w;\n" +
            "}\n" +
            "void easuTap(inout vec3 aC, inout float aW, vec2 off, vec2 dir,\n" +
            "             vec2 len, float lob, float clp, vec3 c) {\n" +
            "  vec2 v;\n" +
            "  v.x = off.x * dir.x + off.y * dir.y;\n" +
            "  v.y = off.x * (-dir.y) + off.y * dir.x;\n" +
            "  v *= len;\n" +
            "  float d2 = v.x * v.x + v.y * v.y;\n" +
            "  d2 = min(d2, clp);\n" +
            "  float wB = (2.0 / 5.0) * d2 - 1.0;\n" +
            "  float wA = lob * d2 - 1.0;\n" +
            "  wB *= wB;\n" +
            "  wA *= wA;\n" +
            "  wB = (25.0 / 16.0) * wB - (25.0 / 16.0 - 1.0);\n" +
            "  float w = wB * wA;\n" +
            "  aC += c * w;\n" +
            "  aW += w;\n" +
            "}\n" +
            "void main() {\n" +
            "  vec2 pp = vTexSamplingCoord * uInputSize - 0.5;\n" +
            "  vec2 fp = floor(pp);\n" +
            "  pp -= fp;\n" +
            // 12-tap kernel:    b c / e f g h / i j k l / n o
            "  vec3 b = tap(fp, vec2( 0.0, -1.0));\n" +
            "  vec3 c = tap(fp, vec2( 1.0, -1.0));\n" +
            "  vec3 e = tap(fp, vec2(-1.0,  0.0));\n" +
            "  vec3 f = tap(fp, vec2( 0.0,  0.0));\n" +
            "  vec3 g = tap(fp, vec2( 1.0,  0.0));\n" +
            "  vec3 h = tap(fp, vec2( 2.0,  0.0));\n" +
            "  vec3 i = tap(fp, vec2(-1.0,  1.0));\n" +
            "  vec3 j = tap(fp, vec2( 0.0,  1.0));\n" +
            "  vec3 k = tap(fp, vec2( 1.0,  1.0));\n" +
            "  vec3 l = tap(fp, vec2( 2.0,  1.0));\n" +
            "  vec3 n = tap(fp, vec2( 0.0,  2.0));\n" +
            "  vec3 o = tap(fp, vec2( 1.0,  2.0));\n" +
            "  vec2 dir = vec2(0.0);\n" +
            "  float len = 0.0;\n" +
            "  easuSet(dir, len, pp, (1.0 - pp.x) * (1.0 - pp.y),\n" +
            "          luma(b), luma(e), luma(f), luma(g), luma(j));\n" +
            "  easuSet(dir, len, pp, pp.x * (1.0 - pp.y),\n" +
            "          luma(c), luma(f), luma(g), luma(h), luma(k));\n" +
            "  easuSet(dir, len, pp, (1.0 - pp.x) * pp.y,\n" +
            "          luma(f), luma(i), luma(j), luma(k), luma(n));\n" +
            "  easuSet(dir, len, pp, pp.x * pp.y,\n" +
            "          luma(g), luma(j), luma(k), luma(l), luma(o));\n" +
            "  vec2 dir2 = dir * dir;\n" +
            "  float dirR = dir2.x + dir2.y;\n" +
            "  bool zro = dirR < (1.0 / 32768.0);\n" +
            "  dirR = zro ? 1.0 : inversesqrt(dirR);\n" +
            "  dir.x = zro ? 1.0 : dir.x;\n" +
            "  dir *= dirR;\n" +
            "  len = len * 0.5;\n" +
            "  len *= len;\n" +
            "  float stretch = (dir.x * dir.x + dir.y * dir.y) /\n" +
            "      max(max(abs(dir.x), abs(dir.y)), 0.0001);\n" +
            "  vec2 len2 = vec2(1.0 + (stretch - 1.0) * len, 1.0 - 0.5 * len);\n" +
            "  float lob = 0.5 + ((1.0 / 4.0 - 0.04) - 0.5) * len;\n" +
            "  float clp = 1.0 / lob;\n" +
            "  vec3 min4 = min(min(f, g), min(j, k));\n" +
            "  vec3 max4 = max(max(f, g), max(j, k));\n" +
            "  vec3 aC = vec3(0.0);\n" +
            "  float aW = 0.0;\n" +
            "  easuTap(aC, aW, vec2( 0.0, -1.0) - pp, dir, len2, lob, clp, b);\n" +
            "  easuTap(aC, aW, vec2( 1.0, -1.0) - pp, dir, len2, lob, clp, c);\n" +
            "  easuTap(aC, aW, vec2(-1.0,  1.0) - pp, dir, len2, lob, clp, i);\n" +
            "  easuTap(aC, aW, vec2( 0.0,  1.0) - pp, dir, len2, lob, clp, j);\n" +
            "  easuTap(aC, aW, vec2( 0.0,  0.0) - pp, dir, len2, lob, clp, f);\n" +
            "  easuTap(aC, aW, vec2(-1.0,  0.0) - pp, dir, len2, lob, clp, e);\n" +
            "  easuTap(aC, aW, vec2( 1.0,  1.0) - pp, dir, len2, lob, clp, k);\n" +
            "  easuTap(aC, aW, vec2( 2.0,  1.0) - pp, dir, len2, lob, clp, l);\n" +
            "  easuTap(aC, aW, vec2( 2.0,  0.0) - pp, dir, len2, lob, clp, h);\n" +
            "  easuTap(aC, aW, vec2( 1.0,  0.0) - pp, dir, len2, lob, clp, g);\n" +
            "  easuTap(aC, aW, vec2( 1.0,  2.0) - pp, dir, len2, lob, clp, o);\n" +
            "  easuTap(aC, aW, vec2( 0.0,  2.0) - pp, dir, len2, lob, clp, n);\n" +
            "  vec3 pix = min(max4, max(min4, aC / max(aW, 0.0001)));\n" +
            "  gl_FragColor = vec4(pix, 1.0);\n" +
            "}\n";

    private static final class EasuProgram extends BaseGlShaderProgram {
        private final GlProgram glProgram;
        private final int targetWidth;
        private final int targetHeight;
        private float inputWidth = 1280f;
        private float inputHeight = 720f;


        EasuProgram(boolean useHdr, int targetWidth, int targetHeight)
                throws VideoFrameProcessingException {
            super(useHdr, 1);
            this.targetWidth = targetWidth;
            this.targetHeight = targetHeight;
            try {
                this.glProgram = new GlProgram(VERTEX_SHADER, EASU_FRAGMENT);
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
            this.inputWidth = Math.max(1, inputWidth);
            this.inputHeight = Math.max(1, inputHeight);
            return QualityFilterStats.upscaleSize(
                    inputWidth, inputHeight, targetWidth, targetHeight);
        }

        @Override
        public void drawFrame(int inputTexId, long presentationTimeUs)
                throws VideoFrameProcessingException {
            QualityFilterStats.recordFrame(presentationTimeUs);
            try {
                glProgram.use();
                glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0);
                glProgram.setFloatsUniform("uInputSize",
                        new float[]{inputWidth, inputHeight});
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

    // ------------------------------------------------------------------ RCAS
    public static final class RcasEffect implements GlEffect {
        /** sharpnessStops: 0 = maximum, higher = softer (halving per stop). */
        private final float sharpnessStops;

        public RcasEffect(float sharpnessStops) {
            this.sharpnessStops = Math.max(0f, sharpnessStops);
        }

        @Override
        public GlShaderProgram toGlShaderProgram(Context context, boolean useHdr)
                throws VideoFrameProcessingException {
            return new RcasProgram(useHdr, sharpnessStops);
        }
    }

    private static final String RCAS_FRAGMENT = PRECISION +
            "uniform sampler2D uTexSampler;\n" +
            "uniform vec2 uTexelSize;\n" +
            "uniform float uSharpness;\n" + // exp2(-stops), precomputed
            "varying vec2 vTexSamplingCoord;\n" +
            "float luma(vec3 c) { return c.b * 0.5 + (c.r * 0.5 + c.g); }\n" +
            "void main() {\n" +
            "  vec3 b = texture2D(uTexSampler, vTexSamplingCoord + vec2(0.0, -uTexelSize.y)).rgb;\n" +
            "  vec3 d = texture2D(uTexSampler, vTexSamplingCoord + vec2(-uTexelSize.x, 0.0)).rgb;\n" +
            "  vec3 e = texture2D(uTexSampler, vTexSamplingCoord).rgb;\n" +
            "  vec3 f = texture2D(uTexSampler, vTexSamplingCoord + vec2(uTexelSize.x, 0.0)).rgb;\n" +
            "  vec3 h = texture2D(uTexSampler, vTexSamplingCoord + vec2(0.0, uTexelSize.y)).rgb;\n" +
            "  float bL = luma(b);\n" +
            "  float dL = luma(d);\n" +
            "  float eL = luma(e);\n" +
            "  float fL = luma(f);\n" +
            "  float hL = luma(h);\n" +
            "  float nz = 0.25 * bL + 0.25 * dL + 0.25 * fL + 0.25 * hL - eL;\n" +
            "  float range = max(max(max(bL, dL), eL), max(fL, hL)) -\n" +
            "                min(min(min(bL, dL), eL), min(fL, hL));\n" +
            "  nz = clamp(abs(nz) / max(range, 0.0001), 0.0, 1.0);\n" +
            "  nz = -0.5 * nz + 1.0;\n" +
            "  vec3 mn4 = min(min(b, d), min(f, h));\n" +
            "  vec3 mx4 = max(max(b, d), max(f, h));\n" +
            "  vec3 hitMin = min(mn4, e) / max(4.0 * mx4, vec3(0.0001));\n" +
            "  vec3 hitMax = (1.0 - max(mx4, e)) / (4.0 * mn4 - 4.0);\n" +
            "  vec3 lobe3 = max(-hitMin, hitMax);\n" +
            "  float lobe = max(-(0.25 - 1.0 / 16.0),\n" +
            "                   min(max(max(lobe3.r, lobe3.g), lobe3.b), 0.0)) * uSharpness;\n" +
            "  lobe *= nz;\n" + // FSR_RCAS_DENOISE path: spare film grain
            "  float rcpL = 1.0 / (4.0 * lobe + 1.0);\n" +
            "  vec3 pix = (lobe * b + lobe * d + lobe * h + lobe * f + e) * rcpL;\n" +
            "  gl_FragColor = vec4(clamp(pix, 0.0, 1.0), 1.0);\n" +
            "}\n";

    private static final class RcasProgram extends BaseGlShaderProgram {
        private final GlProgram glProgram;
        private final float sharpness;
        private float invW = 1f / 1920f;
        private float invH = 1f / 1080f;

        RcasProgram(boolean useHdr, float sharpnessStops)
                throws VideoFrameProcessingException {
            super(useHdr, 1);
            this.sharpness = (float) Math.pow(2.0, -sharpnessStops);
            try {
                this.glProgram = new GlProgram(VERTEX_SHADER, RCAS_FRAGMENT);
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
            return new Size(inputWidth, inputHeight);
        }

        @Override
        public void drawFrame(int inputTexId, long presentationTimeUs)
                throws VideoFrameProcessingException {
            try {
                glProgram.use();
                glProgram.setSamplerTexIdUniform("uTexSampler", inputTexId, 0);
                glProgram.setFloatsUniform("uTexelSize", new float[]{invW, invH});
                glProgram.setFloatUniform("uSharpness", sharpness);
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
