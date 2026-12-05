package com.godex.gxfps;

import android.opengl.GLES30;
import android.util.Log;

/** GLSL ES 3.00 shader sources for the v5.0 renderer. */
public final class Shaders {

    private Shaders() {}

    // ---------------------------------------------------------------- shared lighting fragment shader
    public static final String LIT_FS =
            "#version 300 es\n" +
            "precision highp float;\n" +
            "precision highp sampler2DShadow;\n" +
            "in vec3 vWorld;\n" +
            "in vec3 vNormal;\n" +
            "in vec3 vColor;\n" +
            "in vec2 vUV;\n" +
            "in vec4 vShadow;\n" +
            "uniform sampler2D uTex;\n" +
            "uniform sampler2DShadow uShadowMap;\n" +
            "uniform vec4 uTint;\n" +
            "uniform float uUnlit;\n" +
            "uniform vec3 uCamPos;\n" +
            "uniform vec3 uSunDir;\n" +
            "uniform float uSpec;\n" +
            "uniform float uRim;\n" +
            "uniform float uShadowOn;\n" +
            "uniform float uShadowTexel;\n" +
            "uniform int uMode;\n" +
            "uniform vec3 uFogCol;\n" +
            "out vec4 fragColor;\n" +
            "vec3 aces(vec3 x) {\n" +
            "  return clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);\n" +
            "}\n" +
            "float shadowPCF(vec3 N) {\n" +
            "  vec3 p = vShadow.xyz / vShadow.w * 0.5 + 0.5;\n" +
            "  if (p.x <= 0.002 || p.x >= 0.998 || p.y <= 0.002 || p.y >= 0.998 || p.z >= 0.999) return 1.0;\n" +
            "  float ndl = clamp(dot(N, uSunDir), 0.0, 1.0);\n" +
            "  float bias = 0.0006 + 0.0018 * (1.0 - ndl);\n" +
            "  float s = 0.0;\n" +
            "  for (int x = -1; x <= 1; x++) {\n" +
            "    for (int y = -1; y <= 1; y++) {\n" +
            "      s += texture(uShadowMap, vec3(p.xy + vec2(float(x), float(y)) * uShadowTexel * 1.35, p.z - bias));\n" +
            "    }\n" +
            "  }\n" +
            "  return s / 9.0;\n" +
            "}\n" +
            "void main() {\n" +
            "  vec4 tex = texture(uTex, vUV);\n" +
            "  float alpha = tex.a * uTint.a;\n" +
            "  if (alpha < 0.03) discard;\n" +
            "  vec3 base = tex.rgb * vColor * uTint.rgb;\n" +
            "  vec3 albedo = pow(max(base, vec3(0.0)), vec3(2.2));\n" +
            "  vec3 N = normalize(vNormal);\n" +
            "  if (!gl_FrontFacing && uMode != 1) N = -N;\n" +
            "  vec3 V = normalize(uCamPos - vWorld);\n" +
            "  float ndl = max(dot(N, uSunDir), 0.0);\n" +
            "  if (uMode == 1) ndl = 0.45 + 0.55 * ndl;\n" +
            "  float sh = (uShadowOn > 0.5) ? shadowPCF(N) : 1.0;\n" +
            "  vec3 sunC = vec3(1.0, 0.92, 0.80) * 2.75;\n" +
            "  vec3 skyC = vec3(0.40, 0.58, 0.92);\n" +
            "  vec3 gndC = vec3(0.32, 0.27, 0.18);\n" +
            "  vec3 amb = mix(gndC, skyC, N.y * 0.5 + 0.5) * 0.80;\n" +
            "  vec3 H = normalize(uSunDir + V);\n" +
            "  float spec = pow(max(dot(N, H), 0.0), 42.0) * uSpec * ndl * sh;\n" +
            "  float rim = pow(1.0 - max(dot(N, V), 0.0), 3.0) * uRim;\n" +
            "  vec3 col = albedo * (amb + sunC * ndl * sh) + sunC * spec * 0.22 + skyC * rim * (0.35 + 0.65 * sh);\n" +
            "  if (uMode == 2) {\n" +
            "    float fres = pow(1.0 - max(dot(N, V), 0.0), 4.0);\n" +
            "    vec3 refl = pow(mix(vec3(0.50, 0.72, 0.95), vec3(0.86, 0.93, 1.0), fres), vec3(2.2));\n" +
            "    col = mix(albedo * (amb + sunC * 0.45 * sh), refl * 1.15, 0.22 + 0.62 * fres);\n" +
            "    col += sunC * pow(max(dot(reflect(-V, N), uSunDir), 0.0), 220.0) * 2.2 * sh;\n" +
            "  }\n" +
            "  col = mix(col, albedo * 1.7, uUnlit);\n" +
            "  float dist = length(uCamPos - vWorld);\n" +
            "  float fog = 1.0 - exp(-max(dist - 32.0, 0.0) * 0.011);\n" +
            "  vec3 fogLin = pow(uFogCol, vec3(2.2)) * 1.35;\n" +
            "  col = mix(col, fogLin, clamp(fog, 0.0, 0.92) * (1.0 - uUnlit * 0.6));\n" +
            "  col = aces(col * 1.02);\n" +
            "  col = pow(col, vec3(1.0 / 2.2));\n" +
            "  fragColor = vec4(col, alpha);\n" +
            "}\n";

    // ---------------------------------------------------------------- static mesh vertex shader
    public static final String STATIC_VS =
            "#version 300 es\n" +
            "uniform mat4 uVP;\n" +
            "uniform mat4 uModel;\n" +
            "uniform mat4 uLightVP;\n" +
            "uniform float uTime;\n" +
            "uniform int uMode;\n" +
            "layout(location = 0) in vec3 aPos;\n" +
            "layout(location = 1) in vec3 aNormal;\n" +
            "layout(location = 2) in vec3 aColor;\n" +
            "layout(location = 3) in vec2 aUV;\n" +
            "out vec3 vWorld;\n" +
            "out vec3 vNormal;\n" +
            "out vec3 vColor;\n" +
            "out vec2 vUV;\n" +
            "out vec4 vShadow;\n" +
            "void main() {\n" +
            "  vec4 wp = uModel * vec4(aPos, 1.0);\n" +
            "  vec3 n = mat3(uModel) * aNormal;\n" +
            "  vec2 uv = aUV;\n" +
            "  if (uMode == 1) {\n" +
            "    float w = aUV.y * aUV.y;\n" +
            "    float gust = 0.6 + 0.4 * sin(uTime * 0.7 + wp.x * 0.05);\n" +
            "    wp.x += (sin(uTime * 2.2 + wp.x * 0.8 + wp.z * 0.45) * 0.075 + sin(uTime * 5.1 + wp.z * 2.3) * 0.015) * w * gust;\n" +
            "    wp.z += cos(uTime * 1.8 + wp.x * 0.55) * 0.05 * w * gust;\n" +
            "  } else if (uMode == 3) {\n" +
            "    float h = max(aPos.y - 1.0, 0.0);\n" +
            "    float s = h * h * 0.009;\n" +
            "    wp.x += sin(uTime * 1.25 + uModel[3].x * 0.31) * s;\n" +
            "    wp.z += cos(uTime * 1.05 + uModel[3].z * 0.27) * s * 0.7;\n" +
            "  } else if (uMode == 2) {\n" +
            "    float a1 = wp.x * 0.33 + uTime * 1.15;\n" +
            "    float a2 = wp.z * 0.47 - uTime * 1.55;\n" +
            "    float a3 = (wp.x + wp.z) * 0.9 + uTime * 2.4;\n" +
            "    wp.y += sin(a1) * 0.07 + sin(a2) * 0.05 + sin(a3) * 0.015;\n" +
            "    n = normalize(vec3(-cos(a1) * 0.023 - cos(a3) * 0.0135, 1.0, -cos(a2) * 0.0235 - cos(a3) * 0.0135));\n" +
            "    uv = wp.xz * 0.055 + vec2(uTime * 0.011, uTime * 0.007);\n" +
            "  }\n" +
            "  vWorld = wp.xyz;\n" +
            "  vNormal = n;\n" +
            "  vColor = aColor;\n" +
            "  vUV = uv;\n" +
            "  vShadow = uLightVP * wp;\n" +
            "  gl_Position = uVP * wp;\n" +
            "}\n";

    // ---------------------------------------------------------------- GPU 4-bone skinned vertex shader
    public static final String SKIN_VS =
            "#version 300 es\n" +
            "uniform mat4 uVP;\n" +
            "uniform mat4 uModel;\n" +
            "uniform mat4 uLightVP;\n" +
            "uniform vec4 uBones[66];\n" +
            "layout(location = 0) in vec3 aPos;\n" +
            "layout(location = 1) in vec3 aNormal;\n" +
            "layout(location = 2) in vec2 aUV;\n" +
            "layout(location = 3) in vec4 aJoints;\n" +
            "layout(location = 4) in vec4 aWeights;\n" +
            "out vec3 vWorld;\n" +
            "out vec3 vNormal;\n" +
            "out vec3 vColor;\n" +
            "out vec2 vUV;\n" +
            "out vec4 vShadow;\n" +
            "void main() {\n" +
            "  vec4 p = vec4(aPos, 1.0);\n" +
            "  vec3 sp = vec3(0.0);\n" +
            "  vec3 sn = vec3(0.0);\n" +
            "  for (int i = 0; i < 4; i++) {\n" +
            "    float w = aWeights[i];\n" +
            "    if (w > 0.0) {\n" +
            "      int j = int(aJoints[i] + 0.5) * 3;\n" +
            "      vec4 r0 = uBones[j];\n" +
            "      vec4 r1 = uBones[j + 1];\n" +
            "      vec4 r2 = uBones[j + 2];\n" +
            "      sp += w * vec3(dot(r0, p), dot(r1, p), dot(r2, p));\n" +
            "      sn += w * vec3(dot(r0.xyz, aNormal), dot(r1.xyz, aNormal), dot(r2.xyz, aNormal));\n" +
            "    }\n" +
            "  }\n" +
            "  vec4 wp = uModel * vec4(sp, 1.0);\n" +
            "  vWorld = wp.xyz;\n" +
            "  vNormal = mat3(uModel) * sn;\n" +
            "  vColor = vec3(1.0);\n" +
            "  vUV = aUV;\n" +
            "  vShadow = uLightVP * wp;\n" +
            "  gl_Position = uVP * wp;\n" +
            "}\n";

    // ---------------------------------------------------------------- shadow depth passes
    public static final String DEPTH_STATIC_VS =
            "#version 300 es\n" +
            "uniform mat4 uLightVP;\n" +
            "uniform mat4 uModel;\n" +
            "layout(location = 0) in vec3 aPos;\n" +
            "void main() {\n" +
            "  gl_Position = uLightVP * (uModel * vec4(aPos, 1.0));\n" +
            "}\n";

    public static final String DEPTH_SKIN_VS =
            "#version 300 es\n" +
            "uniform mat4 uLightVP;\n" +
            "uniform mat4 uModel;\n" +
            "uniform vec4 uBones[66];\n" +
            "layout(location = 0) in vec3 aPos;\n" +
            "layout(location = 3) in vec4 aJoints;\n" +
            "layout(location = 4) in vec4 aWeights;\n" +
            "void main() {\n" +
            "  vec4 p = vec4(aPos, 1.0);\n" +
            "  vec3 sp = vec3(0.0);\n" +
            "  for (int i = 0; i < 4; i++) {\n" +
            "    float w = aWeights[i];\n" +
            "    if (w > 0.0) {\n" +
            "      int j = int(aJoints[i] + 0.5) * 3;\n" +
            "      sp += w * vec3(dot(uBones[j], p), dot(uBones[j + 1], p), dot(uBones[j + 2], p));\n" +
            "    }\n" +
            "  }\n" +
            "  gl_Position = uLightVP * (uModel * vec4(sp, 1.0));\n" +
            "}\n";

    public static final String DEPTH_FS =
            "#version 300 es\n" +
            "precision mediump float;\n" +
            "out vec4 fragColor;\n" +
            "void main() {\n" +
            "  fragColor = vec4(1.0);\n" +
            "}\n";

    // ---------------------------------------------------------------- procedural sky (fullscreen triangle)
    public static final String SKY_VS =
            "#version 300 es\n" +
            "out vec2 vNdc;\n" +
            "void main() {\n" +
            "  vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2)) * 2.0 - 1.0;\n" +
            "  vNdc = p;\n" +
            "  gl_Position = vec4(p, 0.9999, 1.0);\n" +
            "}\n";

    public static final String SKY_FS =
            "#version 300 es\n" +
            "precision highp float;\n" +
            "in vec2 vNdc;\n" +
            "uniform mat4 uInvVP;\n" +
            "uniform vec3 uCamPos;\n" +
            "uniform vec3 uSunDir;\n" +
            "uniform float uTime;\n" +
            "out vec4 fragColor;\n" +
            "float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }\n" +
            "float noise(vec2 p) {\n" +
            "  vec2 i = floor(p); vec2 f = fract(p);\n" +
            "  vec2 u = f * f * (3.0 - 2.0 * f);\n" +
            "  return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), u.x), mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), u.x), u.y);\n" +
            "}\n" +
            "float fbm(vec2 p) {\n" +
            "  float v = 0.0; float a = 0.5;\n" +
            "  for (int i = 0; i < 5; i++) { v += a * noise(p); p = p * 2.03 + vec2(1.7, 9.2); a *= 0.5; }\n" +
            "  return v;\n" +
            "}\n" +
            "void main() {\n" +
            "  vec4 far = uInvVP * vec4(vNdc, 1.0, 1.0);\n" +
            "  vec3 dir = normalize(far.xyz / far.w - uCamPos);\n" +
            "  float h = dir.y;\n" +
            "  vec3 zenith = vec3(0.17, 0.42, 0.86);\n" +
            "  vec3 horizon = vec3(0.70, 0.84, 0.97);\n" +
            "  vec3 col = mix(horizon, zenith, pow(clamp(h, 0.0, 1.0), 0.55));\n" +
            "  col = mix(col, vec3(0.62, 0.78, 0.94), clamp(-h * 4.0, 0.0, 1.0));\n" +
            "  float sd = max(dot(dir, uSunDir), 0.0);\n" +
            "  col += vec3(1.0, 0.86, 0.62) * pow(sd, 10.0) * 0.30;\n" +
            "  col += vec3(1.0, 0.95, 0.85) * pow(sd, 120.0) * 0.6;\n" +
            "  col += vec3(1.0, 0.98, 0.92) * smoothstep(0.9993, 0.9997, sd) * 3.0;\n" +
            "  if (h > 0.01) {\n" +
            "    vec2 cp = dir.xz / (h + 0.08) * 1.6 + vec2(uTime * 0.012, uTime * 0.004);\n" +
            "    float c = fbm(cp);\n" +
            "    float cov = smoothstep(0.50, 0.78, c) * smoothstep(0.01, 0.20, h);\n" +
            "    vec3 cloudCol = mix(vec3(0.80, 0.84, 0.92), vec3(1.0, 0.98, 0.95), clamp(fbm(cp + 3.1) * 1.4 + pow(sd, 6.0) * 0.6, 0.0, 1.0));\n" +
            "    col = mix(col, cloudCol, cov * 0.85);\n" +
            "  }\n" +
            "  fragColor = vec4(col, 1.0);\n" +
            "}\n";

    // ---------------------------------------------------------------- helpers
    public static int compile(int type, String src) {
        // Unify int precision across stages (VS default highp vs FS default mediump breaks linking on strict drivers)
        if (src.startsWith("#version 300 es\n")) {
            src = "#version 300 es\nprecision highp int;\n" + src.substring(16);
        }
        int s = GLES30.glCreateShader(type);
        GLES30.glShaderSource(s, src);
        GLES30.glCompileShader(s);
        int[] ok = new int[1];
        GLES30.glGetShaderiv(s, GLES30.GL_COMPILE_STATUS, ok, 0);
        if (ok[0] == 0) {
            Log.e("GXDeadZone", "Shader compile failed: " + GLES30.glGetShaderInfoLog(s));
        }
        return s;
    }

    public static int link(String vs, String fs) {
        int v = compile(GLES30.GL_VERTEX_SHADER, vs);
        int f = compile(GLES30.GL_FRAGMENT_SHADER, fs);
        int p = GLES30.glCreateProgram();
        GLES30.glAttachShader(p, v);
        GLES30.glAttachShader(p, f);
        GLES30.glLinkProgram(p);
        int[] ok = new int[1];
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) {
            Log.e("GXDeadZone", "Program link failed: " + GLES30.glGetProgramInfoLog(p));
        } else {
            Log.i("GXDeadZone", "Program linked OK id=" + p);
        }
        return p;
    }
}
