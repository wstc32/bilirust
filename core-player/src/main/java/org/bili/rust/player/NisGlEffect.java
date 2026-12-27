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

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * NVIDIA Image Scaling (NIS) NVScaler, fragment-shader adaptation for Media3.
 * Single pass: 6-tap polyphase scaling filter + 4 directional edge-adaptive
 * filters + adaptive USM sharpening with ringing suppression (LTI), applied
 * to luma; chroma via bilinear. Sharper look than FSR1 ("锐利档").
 *
 * Algorithm and coefficient tables from the official NVIDIA Image Scaling
 * SDK v1.0.3 (NVIDIAGameWorks/NVIDIAImageScaling), adapted from the compute
 * shader to a GLES 2.0 fragment shader (direct 6x6 taps instead of shared
 * memory tiles; coefficients in a 64x6 RGBA8 LUT texture, 16-bit encoded).
 * NIS is cross-vendor: the SDK is plain GLSL/HLSL and runs on any GPU
 * (NVIDIA/AMD/Intel/consoles per NVIDIA), not bound to NVIDIA hardware.
 *
 * The MIT License (MIT)
 * Copyright (c) 2022 NVIDIA CORPORATION & AFFILIATES. All rights reserved.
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
public final class NisGlEffect implements GlEffect {
    private final int targetWidth;
    private final int targetHeight;
    private final float sharpness; // 0..1 slider, 0.5 = SDK default

    public NisGlEffect(int targetWidth, int targetHeight, float sharpness) {
        this.targetWidth = targetWidth;
        this.targetHeight = targetHeight;
        this.sharpness = Math.max(0f, Math.min(1f, sharpness));
    }

    @Override
    public GlShaderProgram toGlShaderProgram(Context context, boolean useHdr)
            throws VideoFrameProcessingException {
        return new NisProgram(useHdr, targetWidth, targetHeight, sharpness);
    }

    // SDK coefficient tables (64 phases x 6 taps), NIS_Config.h coef_scale/coef_usm.
    private static final float[] COEF_SCALE = {0.0f,0.0f,1.0f,0.0f,0.0f,0.0f,0.0029f,-0.0127f,1.0f,0.0132f,-0.0034f,0.0f,0.0063f,-0.0249f,0.9985f,0.0269f,-0.0068f,0.0f,0.0088f,-0.0361f,0.9956f,0.0415f,-0.0103f,0.0005f,0.0117f,-0.0474f,0.9932f,0.0562f,-0.0142f,0.0005f,0.0142f,-0.0576f,0.9897f,0.0713f,-0.0181f,0.0005f,0.0166f,-0.0674f,0.9844f,0.0874f,-0.022f,0.001f,0.0186f,-0.0762f,0.9785f,0.104f,-0.0264f,0.0015f,0.0205f,-0.085f,0.9727f,0.1206f,-0.0308f,0.002f,0.0225f,-0.0928f,0.9648f,0.1382f,-0.0352f,0.0024f,0.0239f,-0.1006f,0.9575f,0.1558f,-0.0396f,0.0029f,0.0254f,-0.1074f,0.9487f,0.1738f,-0.0439f,0.0034f,0.0264f,-0.1138f,0.939f,0.1929f,-0.0488f,0.0044f,0.0278f,-0.1191f,0.9282f,0.2119f,-0.0537f,0.0049f,0.0288f,-0.1245f,0.917f,0.231f,-0.0581f,0.0059f,0.0293f,-0.1294f,0.9058f,0.251f,-0.063f,0.0063f,0.0303f,-0.1333f,0.8926f,0.271f,-0.0679f,0.0073f,0.0308f,-0.1367f,0.8789f,0.2915f,-0.0728f,0.0083f,0.0308f,-0.1401f,0.8657f,0.312f,-0.0776f,0.0093f,0.0313f,-0.1426f,0.8506f,0.333f,-0.0825f,0.0103f,0.0313f,-0.1445f,0.8354f,0.354f,-0.0874f,0.0112f,0.0313f,-0.146f,0.8193f,0.3755f,-0.0923f,0.0122f,0.0313f,-0.147f,0.8022f,0.3965f,-0.0967f,0.0137f,0.0308f,-0.1479f,0.7856f,0.4185f,-0.1016f,0.0146f,0.0303f,-0.1479f,0.7681f,0.4399f,-0.106f,0.0156f,0.0298f,-0.1479f,0.7505f,0.4614f,-0.1104f,0.0166f,0.0293f,-0.147f,0.7314f,0.4829f,-0.1147f,0.0181f,0.0288f,-0.146f,0.7119f,0.5049f,-0.1187f,0.019f,0.0278f,-0.1445f,0.6929f,0.5264f,-0.1226f,0.02f,0.0273f,-0.1431f,0.6724f,0.5479f,-0.126f,0.0215f,0.0264f,-0.1411f,0.6528f,0.5693f,-0.1299f,0.0225f,0.0254f,-0.1387f,0.6323f,0.5903f,-0.1328f,0.0234f,0.0244f,-0.1357f,0.6113f,0.6113f,-0.1357f,0.0244f,0.0234f,-0.1328f,0.5903f,0.6323f,-0.1387f,0.0254f,0.0225f,-0.1299f,0.5693f,0.6528f,-0.1411f,0.0264f,0.0215f,-0.126f,0.5479f,0.6724f,-0.1431f,0.0273f,0.02f,-0.1226f,0.5264f,0.6929f,-0.1445f,0.0278f,0.019f,-0.1187f,0.5049f,0.7119f,-0.146f,0.0288f,0.0181f,-0.1147f,0.4829f,0.7314f,-0.147f,0.0293f,0.0166f,-0.1104f,0.4614f,0.7505f,-0.1479f,0.0298f,0.0156f,-0.106f,0.4399f,0.7681f,-0.1479f,0.0303f,0.0146f,-0.1016f,0.4185f,0.7856f,-0.1479f,0.0308f,0.0137f,-0.0967f,0.3965f,0.8022f,-0.147f,0.0313f,0.0122f,-0.0923f,0.3755f,0.8193f,-0.146f,0.0313f,0.0112f,-0.0874f,0.354f,0.8354f,-0.1445f,0.0313f,0.0103f,-0.0825f,0.333f,0.8506f,-0.1426f,0.0313f,0.0093f,-0.0776f,0.312f,0.8657f,-0.1401f,0.0308f,0.0083f,-0.0728f,0.2915f,0.8789f,-0.1367f,0.0308f,0.0073f,-0.0679f,0.271f,0.8926f,-0.1333f,0.0303f,0.0063f,-0.063f,0.251f,0.9058f,-0.1294f,0.0293f,0.0059f,-0.0581f,0.231f,0.917f,-0.1245f,0.0288f,0.0049f,-0.0537f,0.2119f,0.9282f,-0.1191f,0.0278f,0.0044f,-0.0488f,0.1929f,0.939f,-0.1138f,0.0264f,0.0034f,-0.0439f,0.1738f,0.9487f,-0.1074f,0.0254f,0.0029f,-0.0396f,0.1558f,0.9575f,-0.1006f,0.0239f,0.0024f,-0.0352f,0.1382f,0.9648f,-0.0928f,0.0225f,0.002f,-0.0308f,0.1206f,0.9727f,-0.085f,0.0205f,0.0015f,-0.0264f,0.104f,0.9785f,-0.0762f,0.0186f,0.001f,-0.022f,0.0874f,0.9844f,-0.0674f,0.0166f,0.0005f,-0.0181f,0.0713f,0.9897f,-0.0576f,0.0142f,0.0005f,-0.0142f,0.0562f,0.9932f,-0.0474f,0.0117f,0.0005f,-0.0103f,0.0415f,0.9956f,-0.0361f,0.0088f,0.0f,-0.0068f,0.0269f,0.9985f,-0.0249f,0.0063f,0.0f,-0.0034f,0.0132f,1.0f,-0.0127f,0.0029f};
    private static final float[] COEF_USM = {0.0f,-0.6001f,1.2002f,-0.6001f,0.0f,0.0f,0.0029f,-0.6084f,1.1987f,-0.5903f,-0.0029f,0.0f,0.0049f,-0.6147f,1.1958f,-0.5791f,-0.0068f,0.0005f,0.0073f,-0.6196f,1.189f,-0.5659f,-0.0103f,0.0f,0.0093f,-0.6235f,1.1802f,-0.5513f,-0.0151f,0.0f,0.0112f,-0.6265f,1.1699f,-0.5352f,-0.0195f,0.0005f,0.0122f,-0.627f,1.1582f,-0.5181f,-0.0259f,0.0005f,0.0142f,-0.6284f,1.1455f,-0.5005f,-0.0317f,0.0005f,0.0156f,-0.6265f,1.1274f,-0.479f,-0.0386f,0.0005f,0.0166f,-0.6235f,1.1089f,-0.457f,-0.0454f,0.001f,0.0176f,-0.6187f,1.0879f,-0.4346f,-0.0532f,0.001f,0.0181f,-0.6138f,1.0659f,-0.4102f,-0.0615f,0.0015f,0.019f,-0.6069f,1.0405f,-0.3843f,-0.0698f,0.0015f,0.0195f,-0.6006f,1.0161f,-0.3574f,-0.0796f,0.002f,0.02f,-0.5928f,0.9893f,-0.3286f,-0.0898f,0.0024f,0.02f,-0.582f,0.958f,-0.2988f,-0.1001f,0.0029f,0.02f,-0.5728f,0.9292f,-0.269f,-0.1104f,0.0034f,0.02f,-0.562f,0.8975f,-0.2368f,-0.1226f,0.0039f,0.0205f,-0.5498f,0.8643f,-0.2046f,-0.1343f,0.0044f,0.02f,-0.5371f,0.8301f,-0.1709f,-0.1465f,0.0049f,0.0195f,-0.5239f,0.7944f,-0.1367f,-0.1587f,0.0054f,0.0195f,-0.5107f,0.7598f,-0.1021f,-0.1724f,0.0059f,0.019f,-0.4966f,0.7231f,-0.0649f,-0.1865f,0.0063f,0.0186f,-0.4819f,0.6846f,-0.0288f,-0.1997f,0.0068f,0.0186f,-0.4668f,0.646f,0.0093f,-0.2144f,0.0073f,0.0176f,-0.4507f,0.6055f,0.0479f,-0.229f,0.0083f,0.0171f,-0.437f,0.5693f,0.0859f,-0.2446f,0.0088f,0.0161f,-0.4199f,0.5283f,0.1255f,-0.2598f,0.0098f,0.0161f,-0.4048f,0.4883f,0.1655f,-0.2754f,0.0103f,0.0151f,-0.3887f,0.4497f,0.2041f,-0.291f,0.0107f,0.0142f,-0.3711f,0.4072f,0.2446f,-0.3066f,0.0117f,0.0137f,-0.3555f,0.3672f,0.2852f,-0.3228f,0.0122f,0.0132f,-0.3394f,0.3262f,0.3262f,-0.3394f,0.0132f,0.0122f,-0.3228f,0.2852f,0.3672f,-0.3555f,0.0137f,0.0117f,-0.3066f,0.2446f,0.4072f,-0.3711f,0.0142f,0.0107f,-0.291f,0.2041f,0.4497f,-0.3887f,0.0151f,0.0103f,-0.2754f,0.1655f,0.4883f,-0.4048f,0.0161f,0.0098f,-0.2598f,0.1255f,0.5283f,-0.4199f,0.0161f,0.0088f,-0.2446f,0.0859f,0.5693f,-0.437f,0.0171f,0.0083f,-0.229f,0.0479f,0.6055f,-0.4507f,0.0176f,0.0073f,-0.2144f,0.0093f,0.646f,-0.4668f,0.0186f,0.0068f,-0.1997f,-0.0288f,0.6846f,-0.4819f,0.0186f,0.0063f,-0.1865f,-0.0649f,0.7231f,-0.4966f,0.019f,0.0059f,-0.1724f,-0.1021f,0.7598f,-0.5107f,0.0195f,0.0054f,-0.1587f,-0.1367f,0.7944f,-0.5239f,0.0195f,0.0049f,-0.1465f,-0.1709f,0.8301f,-0.5371f,0.02f,0.0044f,-0.1343f,-0.2046f,0.8643f,-0.5498f,0.0205f,0.0039f,-0.1226f,-0.2368f,0.8975f,-0.562f,0.02f,0.0034f,-0.1104f,-0.269f,0.9292f,-0.5728f,0.02f,0.0029f,-0.1001f,-0.2988f,0.958f,-0.582f,0.02f,0.0024f,-0.0898f,-0.3286f,0.9893f,-0.5928f,0.02f,0.002f,-0.0796f,-0.3574f,1.0161f,-0.6006f,0.0195f,0.0015f,-0.0698f,-0.3843f,1.0405f,-0.6069f,0.019f,0.0015f,-0.0615f,-0.4102f,1.0659f,-0.6138f,0.0181f,0.001f,-0.0532f,-0.4346f,1.0879f,-0.6187f,0.0176f,0.001f,-0.0454f,-0.457f,1.1089f,-0.6235f,0.0166f,0.0005f,-0.0386f,-0.479f,1.1274f,-0.6265f,0.0156f,0.0005f,-0.0317f,-0.5005f,1.1455f,-0.6284f,0.0142f,0.0005f,-0.0259f,-0.5181f,1.1582f,-0.627f,0.0122f,0.0005f,-0.0195f,-0.5352f,1.1699f,-0.6265f,0.0112f,0.0f,-0.0151f,-0.5513f,1.1802f,-0.6235f,0.0093f,0.0f,-0.0103f,-0.5659f,1.189f,-0.6196f,0.0073f,0.0005f,-0.0068f,-0.5791f,1.1958f,-0.6147f,0.0049f,0.0f,-0.0029f,-0.5903f,1.1987f,-0.6084f,0.0029f};

    private static final String VERTEX_SHADER =
            "attribute vec4 aFramePosition;\n" +
            "varying vec2 vTexSamplingCoord;\n" +
            "void main() {\n" +
            "  gl_Position = aFramePosition;\n" +
            "  vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);\n" +
            "}\n";

    private static final String FRAGMENT_SHADER =
            "#ifdef GL_FRAGMENT_PRECISION_HIGH\n" +
            "precision highp float;\n" +
            "#else\n" +
            "precision mediump float;\n" +
            "#endif\n" +
            "uniform sampler2D uTexSampler;\n" +
            "uniform sampler2D uCoefSampler;\n" +
            "uniform vec2 uInputSize;\n" +
            "uniform vec4 uSharp; // strengthMin, strengthScale, limitMin, limitScale\n" +
            "varying vec2 vTexSamplingCoord;\n" +
            // 6x6 luma support, p[row][col], rows/cols at base-2..base+3
            "float p[36];\n" +
            "float lumaAt(vec2 base, float dx, float dy) {\n" +
            "  vec3 c = texture2D(uTexSampler, (base + vec2(dx, dy) + 0.5) / uInputSize).rgb;\n" +
            "  return 0.2126 * c.r + 0.7152 * c.g + 0.0722 * c.b;\n" +
            "}\n" +
            // coef LUT: x=phase(64), y=tap(6); RG=scaler 16-bit, BA=usm 16-bit, range [-1,2]
            "vec2 coef(int phase, int tap) {\n" +
            "  vec4 t = texture2D(uCoefSampler,\n" +
            "      vec2((float(phase) + 0.5) / 64.0, (float(tap) + 0.5) / 6.0));\n" +
            "  float s = (t.r * 65280.0 + t.g * 255.0) / 65535.0 * 3.0 - 1.0;\n" +
            "  float u = (t.b * 65280.0 + t.a * 255.0) / 65535.0 * 3.0 - 1.0;\n" +
            "  return vec2(s, u);\n" +
            "}\n" +
            "float calcLTI(float p0, float p1, float p2, float p3, float p4, float p5, int phase) {\n" +
            "  bool sel = phase <= 32;\n" +
            "  float aMin = min(min(p1, p2), sel ? p0 : p3);\n" +
            "  float aMax = max(max(p1, p2), sel ? p0 : p3);\n" +
            "  float bMin = min(min(p3, p4), sel ? p2 : p5);\n" +
            "  float bMax = max(max(p3, p4), sel ? p2 : p5);\n" +
            "  float contRatio = max(aMax - aMin, bMax - bMin) /\n" +
            "      (min(aMax - aMin, bMax - bMin) + 1.0 / 255.0);\n" +
            "  return 1.0 - clamp((contRatio - 2.0) * (1.0 / 8.0), 0.0, 1.0);\n" +
            "}\n" +
            "float evalPoly6(float q0, float q1, float q2, float q3, float q4, float q5, int phase) {\n" +
            "  float y = 0.0;\n" +
            "  float yUsm = 0.0;\n" +
            "  vec2 c;\n" +
            "  c = coef(phase, 0); y += c.x * q0; yUsm += c.y * q0;\n" +
            "  c = coef(phase, 1); y += c.x * q1; yUsm += c.y * q1;\n" +
            "  c = coef(phase, 2); y += c.x * q2; yUsm += c.y * q2;\n" +
            "  c = coef(phase, 3); y += c.x * q3; yUsm += c.y * q3;\n" +
            "  c = coef(phase, 4); y += c.x * q4; yUsm += c.y * q4;\n" +
            "  c = coef(phase, 5); y += c.x * q5; yUsm += c.y * q5;\n" +
            "  float yScale = 1.0 - clamp((y - 0.45) * (1.0 / 0.45), 0.0, 1.0);\n" +
            "  float ySharpness = yScale * uSharp.y + uSharp.x;\n" +
            "  yUsm *= ySharpness;\n" +
            "  float yLimit = (yScale * uSharp.w + uSharp.z) * y;\n" +
            "  yUsm = clamp(yUsm, -yLimit, yLimit);\n" +
            "  yUsm *= calcLTI(q0, q1, q2, q3, q4, q5, phase);\n" +
            "  return y + yUsm;\n" +
            "}\n" +
            // Edge map for the 3x3 window whose top-left is p index (r,c); SDK GetEdgeMap.
            "vec4 edgeMap(int r, int c) {\n" +
            "  float p00 = p[r * 6 + c];     float p01 = p[r * 6 + c + 1]; float p02 = p[r * 6 + c + 2];\n" +
            "  float p10 = p[(r+1) * 6 + c]; float p11 = p[(r+1) * 6 + c + 1]; float p12 = p[(r+1) * 6 + c + 2];\n" +
            "  float p20 = p[(r+2) * 6 + c]; float p21 = p[(r+2) * 6 + c + 1]; float p22 = p[(r+2) * 6 + c + 2];\n" +
            "  float g0 = abs(p00 + p01 + p02 - p20 - p21 - p22);\n" +
            "  float g45 = abs(p10 + p00 + p01 - p21 - p22 - p12);\n" +
            "  float g90 = abs(p00 + p10 + p20 - p02 - p12 - p22);\n" +
            "  float g135 = abs(p10 + p20 + p21 - p01 - p02 - p12);\n" +
            "  float max090 = max(g0, g90); float min090 = min(g0, g90);\n" +
            "  float max45135 = max(g45, g135); float min45135 = min(g45, g135);\n" +
            "  if (max090 + max45135 == 0.0) return vec4(0.0);\n" +
            "  float e090 = min(max090 / (max090 + max45135), 1.0);\n" +
            "  float e45135 = 1.0 - e090;\n" +
            "  float detectRatio = 2.0 * 1127.0 / 1024.0;\n" +
            "  float detectThres = 64.0 / 1024.0;\n" +
            "  bool c090 = max090 > min090 * detectRatio && max090 > detectThres && max090 > min45135;\n" +
            "  bool c45135 = max45135 > min45135 * detectRatio && max45135 > detectThres && max45135 > min090;\n" +
            "  float fe090 = (c090 && c45135) ? e090 : 1.0;\n" +
            "  float fe45135 = (c090 && c45135) ? e45135 : 1.0;\n" +
            "  return vec4(\n" +
            "      (c090 && max090 == g0) ? fe090 : 0.0,\n" +
            "      (c090 && max090 != g0) ? fe090 : 0.0,\n" +
            "      (c45135 && max45135 == g45) ? fe45135 : 0.0,\n" +
            "      (c45135 && max45135 != g45) ? fe45135 : 0.0);\n" +
            "}\n" +
            "void main() {\n" +
            "  vec2 srcPos = vTexSamplingCoord * uInputSize - 0.5;\n" +
            "  vec2 base = floor(srcPos);\n" +
            "  vec2 frac = srcPos - base;\n" +
            "  for (int i = 0; i < 6; i++) {\n" +
            "    for (int j = 0; j < 6; j++) {\n" +
            "      p[i * 6 + j] = lumaAt(base, float(j - 2), float(i - 2));\n" +
            "    }\n" +
            "  }\n" +
            "  int phaseX = int(min(frac.x * 64.0, 63.0));\n" +
            "  int phaseY = int(min(frac.y * 64.0, 63.0));\n" +
            // Directional weights: bilinear interp of edge maps at the 4 central pixels.
            "  vec4 e00 = edgeMap(1, 1);\n" +
            "  vec4 e01 = edgeMap(1, 2);\n" +
            "  vec4 e10 = edgeMap(2, 1);\n" +
            "  vec4 e11 = edgeMap(2, 2);\n" +
            "  vec4 w = mix(mix(e00, e01, frac.x), mix(e10, e11, frac.x), frac.y);\n" +
            "  float baseWeight = 1.0 - w.x - w.y - w.z - w.w;\n" +
            // Normal 6-tap separable filter.
            "  float opY = 0.0;\n" +
            "  if (baseWeight > 0.0) {\n" +
            "    float hAcc = 0.0;\n" +
            "    for (int j = 0; j < 6; j++) {\n" +
            "      float vAcc = 0.0;\n" +
            "      for (int i = 0; i < 6; i++) {\n" +
            "        vAcc += p[i * 6 + j] * coef(phaseY, i).x;\n" +
            "      }\n" +
            "      hAcc += vAcc * coef(phaseX, j).x;\n" +
            "    }\n" +
            "    opY += hAcc * baseWeight;\n" +
            "  }\n" +
            // Directional filters (SDK AddDirFilters).
            "  if (w.x > 0.0) {\n" +
            "    opY += evalPoly6(\n" +
            "        mix(p[0*6+2], p[0*6+3], frac.x), mix(p[1*6+2], p[1*6+3], frac.x),\n" +
            "        mix(p[2*6+2], p[2*6+3], frac.x), mix(p[3*6+2], p[3*6+3], frac.x),\n" +
            "        mix(p[4*6+2], p[4*6+3], frac.x), mix(p[5*6+2], p[5*6+3], frac.x),\n" +
            "        phaseY) * w.x;\n" +
            "  }\n" +
            "  if (w.y > 0.0) {\n" +
            "    opY += evalPoly6(\n" +
            "        mix(p[2*6+0], p[3*6+0], frac.y), mix(p[2*6+1], p[3*6+1], frac.y),\n" +
            "        mix(p[2*6+2], p[3*6+2], frac.y), mix(p[2*6+3], p[3*6+3], frac.y),\n" +
            "        mix(p[2*6+4], p[3*6+4], frac.y), mix(p[2*6+5], p[3*6+5], frac.y),\n" +
            "        phaseX) * w.y;\n" +
            "  }\n" +
            "  if (w.z > 0.0) {\n" +
            "    float pb = 0.5 + 0.5 * (frac.x - frac.y);\n" +
            "    float t1 = mix(p[2*6+1], p[1*6+2], pb);\n" +
            "    float t3 = mix(p[3*6+2], p[2*6+3], pb);\n" +
            "    float t5 = mix(p[4*6+3], p[3*6+4], pb);\n" +
            "    float q = pb - 0.5;\n" +
            "    float t0 = mix(p[1*6+1], q >= 0.0 ? p[0*6+2] : p[2*6+0], abs(q));\n" +
            "    float t2 = mix(p[2*6+2], q >= 0.0 ? p[1*6+3] : p[3*6+1], abs(q));\n" +
            "    float t4 = mix(p[3*6+3], q >= 0.0 ? p[2*6+4] : p[4*6+2], abs(q));\n" +
            "    float t6 = mix(p[4*6+4], q >= 0.0 ? p[3*6+5] : p[5*6+3], abs(q));\n" +
            "    float pp = frac.x + frac.y;\n" +
            "    if (pp >= 1.0) {\n" +
            "      opY += evalPoly6(t1, t2, t3, t4, t5, t6, int(min((pp - 1.0) * 64.0, 63.0))) * w.z;\n" +
            "    } else {\n" +
            "      opY += evalPoly6(t0, t1, t2, t3, t4, t5, int(min(pp * 64.0, 63.0))) * w.z;\n" +
            "    }\n" +
            "  }\n" +
            "  if (w.w > 0.0) {\n" +
            "    float pb = 0.5 * (frac.x + frac.y);\n" +
            "    float t1 = mix(p[3*6+1], p[4*6+2], pb);\n" +
            "    float t3 = mix(p[2*6+2], p[3*6+3], pb);\n" +
            "    float t5 = mix(p[1*6+3], p[2*6+4], pb);\n" +
            "    float q = pb - 0.5;\n" +
            "    float t0 = mix(p[4*6+1], q >= 0.0 ? p[5*6+2] : p[3*6+0], abs(q));\n" +
            "    float t2 = mix(p[3*6+2], q >= 0.0 ? p[4*6+3] : p[2*6+1], abs(q));\n" +
            "    float t4 = mix(p[2*6+3], q >= 0.0 ? p[3*6+4] : p[1*6+2], abs(q));\n" +
            "    float t6 = mix(p[1*6+4], q >= 0.0 ? p[0*6+5] : p[2*6+3], abs(q));\n" +
            "    float pp = 1.0 + (frac.x - frac.y);\n" +
            "    if (pp >= 1.0) {\n" +
            "      opY += evalPoly6(t1, t2, t3, t4, t5, t6, int(min((pp - 1.0) * 64.0, 63.0))) * w.w;\n" +
            "    } else {\n" +
            "      opY += evalPoly6(t0, t1, t2, t3, t4, t5, int(min(pp * 64.0, 63.0))) * w.w;\n" +
            "    }\n" +
            "  }\n" +
            // Chroma bilinear + luma correction.
            "  vec4 op = texture2D(uTexSampler, vTexSamplingCoord);\n" +
            "  float y = 0.2126 * op.r + 0.7152 * op.g + 0.0722 * op.b;\n" +
            "  float corr = opY - y;\n" +
            "  gl_FragColor = vec4(clamp(op.rgb + corr, 0.0, 1.0), 1.0);\n" +
            "}\n";

    private static final class NisProgram extends BaseGlShaderProgram {
        private final GlProgram glProgram;
        private final int targetWidth;
        private final int targetHeight;
        private final float[] sharpParams;
        private float inputWidth = 1280f;
        private float inputHeight = 720f;
        private int coefTexId = 0;

        NisProgram(boolean useHdr, int targetWidth, int targetHeight, float sharpness)
                throws VideoFrameProcessingException {
            super(useHdr, 1);
            this.targetWidth = targetWidth;
            this.targetHeight = targetHeight;
            // SDK NVScalerUpdateConfig SDR parameter derivation.
            float slider = sharpness - 0.5f;
            float maxScale = slider >= 0 ? 1.25f : 1.75f;
            float minScale = slider >= 0 ? 1.25f : 1.0f;
            float limitScale = slider >= 0 ? 1.25f : 1.0f;
            float strengthMin = Math.max(0f, 0.4f + slider * minScale * 1.2f);
            float strengthMax = 1.6f + slider * maxScale * 1.8f;
            float limitMin = Math.max(0.1f, 0.14f + slider * limitScale * 0.32f);
            float limitMax = 0.5f + slider * limitScale * 0.6f;
            this.sharpParams = new float[]{
                    strengthMin, strengthMax - strengthMin,
                    limitMin, limitMax - limitMin};
            try {
                this.glProgram = new GlProgram(VERTEX_SHADER, FRAGMENT_SHADER);
                this.glProgram.setBufferAttribute(
                        "aFramePosition",
                        GlUtil.getNormalizedCoordinateBounds(),
                        GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE);
                coefTexId = createCoefTexture();
            } catch (GlUtil.GlException e) {
                throw new VideoFrameProcessingException(e);
            }
        }

        private static int encode16(float v) {
            float t = Math.max(0f, Math.min(1f, (v + 1f) / 3f));
            return Math.round(t * 65535f);
        }

        private static int createCoefTexture() {
            int[] tex = new int[1];
            GLES20.glGenTextures(1, tex, 0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, tex[0]);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                    GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                    GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_NEAREST);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                    GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE);
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D,
                    GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE);
            ByteBuffer buf = ByteBuffer.allocateDirect(64 * 6 * 4)
                    .order(ByteOrder.nativeOrder());
            for (int tap = 0; tap < 6; tap++) {
                for (int phase = 0; phase < 64; phase++) {
                    int s = encode16(COEF_SCALE[phase * 6 + tap]);
                    int u = encode16(COEF_USM[phase * 6 + tap]);
                    buf.put((byte) (s >> 8)).put((byte) s)
                       .put((byte) (u >> 8)).put((byte) u);
                }
            }
            buf.position(0);
            GLES20.glTexImage2D(GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA,
                    64, 6, 0, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf);
            return tex[0];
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
                glProgram.setSamplerTexIdUniform("uCoefSampler", coefTexId, 1);
                glProgram.setFloatsUniform("uInputSize",
                        new float[]{inputWidth, inputHeight});
                glProgram.setFloatsUniform("uSharp", sharpParams);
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
                if (coefTexId != 0) {
                    GLES20.glDeleteTextures(1, new int[]{coefTexId}, 0);
                    coefTexId = 0;
                }
            } catch (GlUtil.GlException e) {
                throw new VideoFrameProcessingException(e);
            }
        }
    }
}
