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
 * Snapdragon Game Super Resolution 1 (SGSR1), fragment adaptation for Media3.
 * Single pass: 12-tap Lanczos-like scaling + adaptive sharpening on the green
 * channel (OperationMode 1), delta applied to RGB, clamped to +-23/255.
 * Cheapest upscale tier; tuned for Adreno tile GPUs but plain GLSL with no
 * vendor-specific instructions, so it runs on Mali/PowerVR/TV chips too
 * (only the tuning/performance profile is Adreno-oriented, not a hard bind).
 *
 * Adapted from sgsr/v1/include/glsl/sgsr1_shader_mobile.frag in
 * SnapdragonGameStudios/snapdragon-gsr (GLES 3.0 textureGather version)
 * to GLES 2.0 direct taps for old TV boxes.
 *
 * Copyright (c) 2025, Qualcomm Innovation Center, Inc. All rights reserved.
 * SPDX-License-Identifier: BSD-3-Clause
 *
 * Redistribution and use in source and binary forms, with or without
 * modification, are permitted provided that the following conditions are met:
 * 1. Redistributions of source code must retain the above copyright notice,
 *    this list of conditions and the following disclaimer.
 * 2. Redistributions in binary form must reproduce the above copyright
 *    notice, this list of conditions and the following disclaimer in the
 *    documentation and/or other materials provided with the distribution.
 * 3. Neither the name of the copyright holder nor the names of its
 *    contributors may be used to endorse or promote products derived from
 *    this software without specific prior written permission.
 * THIS SOFTWARE IS PROVIDED BY THE COPYRIGHT HOLDERS AND CONTRIBUTORS "AS IS"
 * AND ANY EXPRESS OR IMPLIED WARRANTIES, INCLUDING, BUT NOT LIMITED TO, THE
 * IMPLIED WARRANTIES OF MERCHANTABILITY AND FITNESS FOR A PARTICULAR PURPOSE
 * ARE DISCLAIMED. IN NO EVENT SHALL THE COPYRIGHT HOLDER OR CONTRIBUTORS BE
 * LIABLE FOR ANY DIRECT, INDIRECT, INCIDENTAL, SPECIAL, EXEMPLARY, OR
 * CONSEQUENTIAL DAMAGES (INCLUDING, BUT NOT LIMITED TO, PROCUREMENT OF
 * SUBSTITUTE GOODS OR SERVICES; LOSS OF USE, DATA, OR PROFITS; OR BUSINESS
 * INTERRUPTION) HOWEVER CAUSED AND ON ANY THEORY OF LIABILITY, WHETHER IN
 * CONTRACT, STRICT LIABILITY, OR TORT (INCLUDING NEGLIGENCE OR OTHERWISE)
 * ARISING IN ANY WAY OUT OF THE USE OF THIS SOFTWARE, EVEN IF ADVISED OF THE
 * POSSIBILITY OF SUCH DAMAGE.
 */
@OptIn(markerClass = UnstableApi.class)
public final class Sgsr1GlEffect implements GlEffect {
    private final int targetWidth;
    private final int targetHeight;

    public Sgsr1GlEffect(int targetWidth, int targetHeight) {
        this.targetWidth = targetWidth;
        this.targetHeight = targetHeight;
    }

    @Override
    public GlShaderProgram toGlShaderProgram(Context context, boolean useHdr)
            throws VideoFrameProcessingException {
        return new SgsrProgram(useHdr, targetWidth, targetHeight);
    }

    private static final String VERTEX_SHADER =
            "attribute vec4 aFramePosition;\n" +
            "varying vec2 vTexSamplingCoord;\n" +
            "void main() {\n" +
            "  gl_Position = aFramePosition;\n" +
            "  vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);\n" +
            "}\n";

    private static final String FRAGMENT_SHADER =
            "precision mediump float;\n" +
            "uniform sampler2D uTexSampler;\n" +
            "uniform vec2 uInputSize;\n" +
            "varying vec2 vTexSamplingCoord;\n" +
            "float fastLanczos2(float x) {\n" +
            "  float wA = x - 4.0;\n" +
            "  float wB = x * wA - wA;\n" +
            "  wA *= wA;\n" +
            "  return wB * wA;\n" +
            "}\n" +
            "vec2 weightY(float dx, float dy, float c, float std) {\n" +
            "  float x = (dx * dx + dy * dy) * 0.55 + clamp(abs(c) * std, 0.0, 1.0);\n" +
            "  float w = fastLanczos2(x);\n" +
            "  return vec2(w, w * c);\n" +
            "}\n" +
            "float greenAt(vec2 base, float dx, float dy) {\n" +
            "  return texture2D(uTexSampler,\n" +
            "      (base + vec2(dx, dy) + 0.5) / uInputSize).g;\n" +
            "}\n" +
            "void main() {\n" +
            "  vec4 color = texture2D(uTexSampler, vTexSamplingCoord);\n" +
            "  vec2 srcPos = vTexSamplingCoord * uInputSize - 0.5;\n" +
            "  vec2 base = floor(srcPos);\n" +
            "  vec2 pl = srcPos - base;\n" +
            // 12-tap neighborhood (4x4 minus corners), offsets from base.
            "  float t00 = greenAt(base,  0.0, -1.0);\n" +
            "  float t10 = greenAt(base,  1.0, -1.0);\n" +
            "  float t01 = greenAt(base, -1.0,  0.0);\n" +
            "  float t11 = greenAt(base,  0.0,  0.0);\n" +
            "  float t21 = greenAt(base,  1.0,  0.0);\n" +
            "  float t31 = greenAt(base,  2.0,  0.0);\n" +
            "  float t02 = greenAt(base, -1.0,  1.0);\n" +
            "  float t12 = greenAt(base,  0.0,  1.0);\n" +
            "  float t22 = greenAt(base,  1.0,  1.0);\n" +
            "  float t32 = greenAt(base,  2.0,  1.0);\n" +
            "  float t13 = greenAt(base,  0.0,  2.0);\n" +
            "  float t23 = greenAt(base,  1.0,  2.0);\n" +
            "  float edgeVote = abs(t21 - t11) + abs(color.g - t11) + abs(color.g - t21);\n" +
            "  if (edgeVote > 8.0 / 255.0) {\n" +
            "    float mean = (t11 + t21 + t12 + t22) * 0.25;\n" +
            "    float c00 = t00 - mean; float c10 = t10 - mean;\n" +
            "    float c01 = t01 - mean; float c11 = t11 - mean;\n" +
            "    float c21 = t21 - mean; float c31 = t31 - mean;\n" +
            "    float c02 = t02 - mean; float c12 = t12 - mean;\n" +
            "    float c22 = t22 - mean; float c32 = t32 - mean;\n" +
            "    float c13 = t13 - mean; float c23 = t23 - mean;\n" +
            "    float sum = abs(c00) + abs(c10) + abs(c01) + abs(c11) + abs(c21) + abs(c31)\n" +
            "              + abs(c02) + abs(c12) + abs(c22) + abs(c32) + abs(c13) + abs(c23);\n" +
            "    float std = 2.181818 / max(sum, 0.0001);\n" +
            "    vec2 aWY = vec2(0.0);\n" +
            "    aWY += weightY(pl.x,       pl.y + 1.0, c00, std);\n" +
            "    aWY += weightY(pl.x - 1.0, pl.y + 1.0, c10, std);\n" +
            "    aWY += weightY(pl.x + 1.0, pl.y,       c01, std);\n" +
            "    aWY += weightY(pl.x,       pl.y,       c11, std);\n" +
            "    aWY += weightY(pl.x - 1.0, pl.y,       c21, std);\n" +
            "    aWY += weightY(pl.x - 2.0, pl.y,       c31, std);\n" +
            "    aWY += weightY(pl.x + 1.0, pl.y - 1.0, c02, std);\n" +
            "    aWY += weightY(pl.x,       pl.y - 1.0, c12, std);\n" +
            "    aWY += weightY(pl.x - 1.0, pl.y - 1.0, c22, std);\n" +
            "    aWY += weightY(pl.x - 2.0, pl.y - 1.0, c32, std);\n" +
            "    aWY += weightY(pl.x,       pl.y - 2.0, c13, std);\n" +
            "    aWY += weightY(pl.x - 1.0, pl.y - 2.0, c23, std);\n" +
            "    float finalY = aWY.y / aWY.x;\n" +
            "    float maxY = max(max(c11, c21), max(c12, c22));\n" +
            "    float minY = min(min(c11, c21), min(c12, c22));\n" +
            "    finalY = clamp(2.0 * finalY, minY, maxY);\n" +
            "    float deltaY = clamp(finalY - (color.g - mean),\n" +
            "        -23.0 / 255.0, 23.0 / 255.0);\n" +
            "    color.rgb = clamp(color.rgb + deltaY, 0.0, 1.0);\n" +
            "  }\n" +
            "  gl_FragColor = vec4(color.rgb, 1.0);\n" +
            "}\n";

    private static final class SgsrProgram extends BaseGlShaderProgram {
        private final GlProgram glProgram;
        private final int targetWidth;
        private final int targetHeight;
        private float inputWidth = 1280f;
        private float inputHeight = 720f;

        SgsrProgram(boolean useHdr, int targetWidth, int targetHeight)
                throws VideoFrameProcessingException {
            super(useHdr, 1);
            this.targetWidth = targetWidth;
            this.targetHeight = targetHeight;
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
}
