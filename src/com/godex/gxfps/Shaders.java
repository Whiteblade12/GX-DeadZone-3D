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
            "uniform sampler2D uDet0;\n" +      // terrain grass detail
            "uniform sampler2D uDet1;\n" +      // terrain rock detail
            "uniform sampler2D uNrm;\n" +       // normal map (building tex / terrain grass)
            "uniform sampler2D uNrm1;\n" +      // terrain rock normal
            "uniform float uNrmOn;\n" +
            "uniform vec2 uFogParams;\n" +      // x = start (m), y = density
            "uniform float uBaseY;\n" +         // v11 car paint: vehicle ground height (grime / occlusion)
            "out vec4 fragColor;\n" +
            "vec3 perturb(vec3 N, vec3 p, vec2 uv, vec3 tn) {\n" +
            "  vec3 dp1 = dFdx(p), dp2 = dFdy(p);\n" +
            "  vec2 du1 = dFdx(uv), du2 = dFdy(uv);\n" +
            "  vec3 dp2p = cross(dp2, N), dp1p = cross(N, dp1);\n" +
            "  vec3 T = dp2p * du1.x + dp1p * du2.x;\n" +
            "  vec3 B = dp2p * du1.y + dp1p * du2.y;\n" +
            "  float im = inversesqrt(max(max(dot(T, T), dot(B, B)), 1e-12));\n" +
            "  return normalize(mat3(T * im, B * im, N) * tn);\n" +
            "}\n" +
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
            "  if (uMode == 5) { if (tex.a < 0.5) discard; alpha = uTint.a; }\n" +
            "  if (alpha < 0.03) discard;\n" +
            "  vec3 N = normalize(vNormal);\n" +
            "  float camD = length(uCamPos - vWorld);\n" +
            "  vec3 base;\n" +
            "  if (uMode == 4) {\n" +
            // terrain: macro colour map x tiled detail (grass/rock by slope), detail fades with distance
            "    float rockW = smoothstep(0.80, 0.62, N.y);\n" +
            "    vec2 tuv = vWorld.xz * 0.21;\n" +
            "    vec2 ruv = vWorld.xz * 0.12 + vec2(vWorld.y * 0.11, 0.0);\n" +
            "    float fade = clamp(1.0 - camD / 160.0, 0.0, 1.0);\n" +
            "    vec3 dg = texture(uDet0, tuv).rgb * 2.0;\n" +
            "    vec3 dg2 = texture(uDet0, tuv * 0.13).rgb * 2.0;\n" +
            "    vec3 dr = texture(uDet1, ruv).rgb * 2.0;\n" +
            "    vec3 det = mix(dg * mix(vec3(1.0), dg2, 0.45), dr, rockW);\n" +
            "    vec3 farDet = mix(dg2, vec3(1.0), 0.35);\n" +
            "    vec3 macro = tex.rgb * mix(vec3(1.0), vec3(0.78, 0.74, 0.70), rockW * 0.6);\n" +
            "    base = macro * mix(farDet, det, fade) * vColor;\n" +
            "    if (uNrmOn > 0.5 && fade > 0.0) {\n" +
            "      vec3 tn = mix(texture(uNrm, tuv).xyz, texture(uNrm1, ruv).xyz, rockW) * 2.0 - 1.0;\n" +
            "      tn.xy *= 0.9 * fade;\n" +
            "      N = normalize(N + vec3(1.0, 0.0, 0.0) * tn.x + vec3(0.0, 0.0, 1.0) * tn.y * -1.0);\n" +
            "    }\n" +
            "  } else {\n" +
            "    base = tex.rgb * vColor * uTint.rgb;\n" +
            // v11 weapon skin: re-colour by vertex luminance so dark gunmetal takes the finish colour, detail kept
            "    if (uMode == 8) { float lum = dot(vColor, vec3(0.299, 0.587, 0.114)); base = uTint.rgb * (0.30 + 1.10 * lum); }\n" +
            "    if (uNrmOn > 0.5 && camD < 70.0) {\n" +
            "      vec3 tn = texture(uNrm, vUV).xyz * 2.0 - 1.0;\n" +
            "      tn.xy *= 1.0 - camD / 70.0;\n" +
            "      tn.y = -tn.y;\n" +
            "      vec3 Nf = gl_FrontFacing ? N : -N;\n" +
            "      N = perturb(Nf, vWorld, vUV, normalize(tn));\n" +
            "      if (!gl_FrontFacing) N = -N;\n" +
            "    }\n" +
            "  }\n" +
            "  vec3 albedo = pow(max(base, vec3(0.0)), vec3(2.2));\n" +
            "  if (!gl_FrontFacing && uMode != 1 && uMode != 4 && uMode != 5) N = -N;\n" +
            "  vec3 V = normalize(uCamPos - vWorld);\n" +
            "  float ndl = max(dot(N, uSunDir), 0.0);\n" +
            "  if (uMode == 1) ndl = 0.45 + 0.55 * ndl;\n" +
            "  if (uMode == 5) ndl = 0.30 + 0.70 * max(dot(N, uSunDir), 0.0);\n" +
            "  float sh = (uShadowOn > 0.5) ? shadowPCF(N) : 1.0;\n" +
            "  vec3 sunC = vec3(1.0, 0.92, 0.80) * 2.75;\n" +
            "  vec3 skyC = vec3(0.40, 0.58, 0.92);\n" +
            "  vec3 gndC = vec3(0.32, 0.27, 0.18);\n" +
            "  vec3 amb = mix(gndC, skyC, N.y * 0.5 + 0.5) * 0.80;\n" +
            "  vec3 H = normalize(uSunDir + V);\n" +
            "  float spec = pow(max(dot(N, H), 0.0), 42.0) * uSpec * ndl * sh;\n" +
            "  float rim = pow(1.0 - max(dot(N, V), 0.0), 3.0) * uRim;\n" +
            "  vec3 col = albedo * (amb + sunC * ndl * sh) + sunC * spec * 0.22 + skyC * rim * (0.35 + 0.65 * sh);\n" +
            // v9 foliage: sunlight scattering through leaves when looking toward the sun
            "  if (uMode == 5) col += albedo * vec3(0.55, 0.75, 0.25) * sunC * 0.35 * pow(max(dot(-V, uSunDir), 0.0), 3.0) * sh;\n" +
            "  if (uMode == 2) {\n" +
            "    float fres = pow(1.0 - max(dot(N, V), 0.0), 4.0);\n" +
            "    vec3 refl = pow(mix(vec3(0.50, 0.72, 0.95), vec3(0.86, 0.93, 1.0), fres), vec3(2.2));\n" +
            "    col = mix(albedo * (amb + sunC * 0.45 * sh), refl * 1.15, 0.22 + 0.62 * fres);\n" +
            "    col += sunC * pow(max(dot(reflect(-V, N), uSunDir), 0.0), 220.0) * 2.2 * sh;\n" +
            "  }\n" +
            // v10 clear-coat paint / glass: fresnel sky-ground environment reflection + sharp sun glint
            "  if (uMode == 6 || uMode == 8) {\n" +
            "    vec3 R = reflect(-V, N);\n" +
            "    float fr = 0.04 + 0.96 * pow(1.0 - max(dot(N, V), 0.0), 5.0);\n" +
            "    vec3 envSky = mix(vec3(0.78, 0.86, 1.0), skyC, clamp(R.y * 1.6, 0.0, 1.0));\n" +
            "    vec3 env = pow(mix(gndC * 0.55, envSky, smoothstep(-0.12, 0.08, R.y)), vec3(2.2)) * 1.35;\n" +
            "    col = col * (1.0 - fr * 0.45) + env * (0.06 + 0.6 * fr) * uSpec * (0.5 + 0.5 * sh);\n" +
            "    col += sunC * pow(max(dot(R, uSunDir), 0.0), 320.0) * 2.6 * uSpec * sh;\n" +
            "  }\n" +
            // v11 car paint: studio horizon reflections, metallic flakes, sun glint, road grime + underside occlusion
            "  if (uMode == 9) {\n" +
            "    float mx = max(base.r, max(base.g, base.b)), mn = min(base.r, min(base.g, base.b));\n" +
            "    float lum = dot(base, vec3(0.299, 0.587, 0.114));\n" +
            "    float sat = (mx - mn) / max(mx, 0.001);\n" +
            "    float paint = clamp(smoothstep(0.10, 0.28, sat) * smoothstep(0.06, 0.18, lum) + smoothstep(0.50, 0.72, lum), 0.0, 1.0);\n" +
            "    vec3 R = reflect(-V, N);\n" +
            "    float fr = 0.04 + 0.96 * pow(1.0 - max(dot(N, V), 0.0), 5.0);\n" +
            "    vec3 skyR = mix(vec3(0.96, 0.97, 1.0), skyC * 1.15, clamp(R.y * 2.2, 0.0, 1.0));\n" +
            "    vec3 env = pow(mix(gndC * 0.32, skyR, smoothstep(-0.025, 0.035, R.y)), vec3(2.2)) * 1.45;\n" +
            "    env += vec3(0.9) * exp(-abs(R.y - 0.02) * 30.0) * 0.55;\n" +
            "    vec3 cell = floor(vWorld * 85.0);\n" +
            "    float hs = fract(sin(dot(cell, vec3(12.9898, 78.233, 37.719))) * 43758.5453);\n" +
            "    vec3 fn = normalize(N + (vec3(fract(hs * 7.13), fract(hs * 13.7), fract(hs * 3.31)) - 0.5) * 0.9);\n" +
            "    float flake = pow(max(dot(reflect(-V, fn), uSunDir), 0.0), 48.0) * step(0.5, hs) * clamp(1.0 - camD / 30.0, 0.0, 1.0);\n" +
            "    col = col * (1.0 - fr * 0.5 * paint) + env * (0.05 + 0.62 * fr) * paint * uSpec * (0.45 + 0.55 * sh);\n" +
            "    col += sunC * pow(max(dot(R, uSunDir), 0.0), 420.0) * 3.2 * uSpec * sh * paint;\n" +
            "    col += albedo * sunC * flake * 1.4 * paint * sh * uSpec;\n" +
            "    float hl = vWorld.y - uBaseY;\n" +
            "    float gr = 1.0 - smoothstep(0.08, 0.80, hl);\n" +
            "    float nz = fract(sin(dot(floor(vWorld.xz * 11.0 + vWorld.y * 7.0), vec2(12.9898, 78.233))) * 43758.5453);\n" +
            "    col *= mix(1.0, 0.58 + 0.22 * nz, gr * 0.65);\n" +
            "    col = mix(col, col * vec3(1.06, 0.96, 0.80), gr * 0.4);\n" +
            "    col *= mix(1.0, 0.42, clamp(-N.y, 0.0, 1.0) * 0.85);\n" +
            "  }\n" +
            // v10 fur (gorilla Rakshas): soft wrap light, back-lit sheen, fine strand noise near the camera
            "  if (uMode == 7) {\n" +
            "    float wrap = clamp((dot(N, uSunDir) + 0.45) / 1.45, 0.0, 1.0);\n" +
            "    float hs = fract(sin(dot(floor(vWorld * vec3(48.0, 7.0, 48.0)), vec3(12.9898, 78.233, 37.719))) * 43758.5453);\n" +
            "    float strand = mix(1.0, 0.72 + 0.56 * hs, clamp(1.0 - camD / 28.0, 0.0, 1.0));\n" +
            "    float sheen = pow(1.0 - max(dot(N, V), 0.0), 2.5);\n" +
            "    col = albedo * strand * (amb * 1.15 + sunC * wrap * sh * 0.85) + albedo * sunC * sheen * 0.9 * (0.3 + 0.7 * sh) + skyC * rim * 0.5;\n" +
            "  }\n" +
            "  col = mix(col, albedo * 1.7, uUnlit);\n" +
            "  float fog = 1.0 - exp(-max(camD - uFogParams.x, 0.0) * uFogParams.y);\n" +
            // height fog: thinner high up (plane / hills look across the island)
            "  fog *= clamp(1.15 - max(vWorld.y, 0.0) * 0.0035, 0.35, 1.0);\n" +
            "  vec3 fogLin = pow(uFogCol, vec3(2.2)) * 1.35;\n" +
            "  col = mix(col, fogLin, clamp(fog, 0.0, 0.94) * (1.0 - uUnlit * 0.6));\n" +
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
            "layout(location = 4) in vec4 aInst;\n" +
            "uniform int uInst;\n" +
            "out vec3 vWorld;\n" +
            "out vec3 vNormal;\n" +
            "out vec3 vColor;\n" +
            "out vec2 vUV;\n" +
            "out vec4 vShadow;\n" +
            "void main() {\n" +
            "  vec4 wp;\n" +
            "  vec3 n;\n" +
            "  vec3 origin = uModel[3].xyz;\n" +
            "  if (uInst == 1) {\n" +
            "    float a = fract(sin(dot(aInst.xz, vec2(12.9898, 78.233))) * 43758.5453) * 6.2832;\n" +
            "    float c = cos(a), s = sin(a);\n" +
            "    vec3 lp = aPos * aInst.w;\n" +
            "    wp = vec4(c * lp.x + s * lp.z + aInst.x, lp.y + aInst.y, -s * lp.x + c * lp.z + aInst.z, 1.0);\n" +
            "    n = vec3(c * aNormal.x + s * aNormal.z, aNormal.y, -s * aNormal.x + c * aNormal.z);\n" +
            "    origin = aInst.xyz;\n" +
            "  } else {\n" +
            "    wp = uModel * vec4(aPos, 1.0);\n" +
            "    n = mat3(uModel) * aNormal;\n" +
            "  }\n" +
            "  vec2 uv = aUV;\n" +
            "  if (uMode == 1) {\n" +
            "    float w = aUV.y * aUV.y;\n" +
            "    float gust = 0.6 + 0.4 * sin(uTime * 0.7 + wp.x * 0.05);\n" +
            "    wp.x += (sin(uTime * 2.2 + wp.x * 0.8 + wp.z * 0.45) * 0.075 + sin(uTime * 5.1 + wp.z * 2.3) * 0.015) * w * gust;\n" +
            "    wp.z += cos(uTime * 1.8 + wp.x * 0.55) * 0.05 * w * gust;\n" +
            "  } else if (uMode == 3 || uMode == 5) {\n" +
            "    float h = max(aPos.y - 1.0, 0.0);\n" +
            "    float s = h * h * 0.009;\n" +
            "    wp.x += sin(uTime * 1.25 + origin.x * 0.31) * s;\n" +
            "    wp.z += cos(uTime * 1.05 + origin.z * 0.27) * s * 0.7;\n" +
            // v9: leaf flutter on leaf-card texels (atlas u > 0.25), phase varies per vertex
            "    if (uMode == 5 && aUV.x > 0.25) {\n" +
            "      float ph = dot(wp.xyz, vec3(1.7, 1.3, 2.1));\n" +
            "      wp.xyz += vec3(sin(uTime * 4.3 + ph), sin(uTime * 3.1 + ph * 1.3) * 0.6, cos(uTime * 3.7 + ph)) * 0.035 * min(aPos.y * 0.25, 1.0);\n" +
            "    }\n" +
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
            "uniform vec3 uSkinTone;\n" +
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
            // v11 complexion: exporter offsets skin-vertex UVs by +2 -> tint only skin, clothes/hair/eyes untouched
            "  float sk = step(1.5, aUV.x);\n" +
            "  vColor = mix(vec3(1.0), uSkinTone, sk);\n" +
            "  vUV = vec2(aUV.x - 2.0 * sk, aUV.y);\n" +
            "  vShadow = uLightVP * wp;\n" +
            "  gl_Position = uVP * wp;\n" +
            "}\n";

    // ---------------------------------------------------------------- shadow depth passes
    public static final String DEPTH_STATIC_VS =
            "#version 300 es\n" +
            "uniform mat4 uLightVP;\n" +
            "uniform mat4 uModel;\n" +
            "uniform int uInst;\n" +
            "layout(location = 0) in vec3 aPos;\n" +
            "layout(location = 4) in vec4 aInst;\n" +
            "layout(location = 3) in vec2 aUV;\n" +
            "out vec2 vUV;\n" +
            "void main() {\n" +
            "  vUV = aUV;\n" +
            "  if (uInst == 1) {\n" +
            "    float a = fract(sin(dot(aInst.xz, vec2(12.9898, 78.233))) * 43758.5453) * 6.2832;\n" +
            "    float c = cos(a), s = sin(a);\n" +
            "    vec3 lp = aPos * aInst.w;\n" +
            "    gl_Position = uLightVP * vec4(c * lp.x + s * lp.z + aInst.x, lp.y + aInst.y, -s * lp.x + c * lp.z + aInst.z, 1.0);\n" +
            "  } else {\n" +
            "    gl_Position = uLightVP * (uModel * vec4(aPos, 1.0));\n" +
            "  }\n" +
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

    /** v9: depth pass for static meshes with optional alpha test (leaf cards cast leafy shadows). */
    public static final String DEPTH_ALPHA_FS =
            "#version 300 es\n" +
            "precision mediump float;\n" +
            "in vec2 vUV;\n" +
            "uniform sampler2D uTex;\n" +
            "uniform int uAlphaTest;\n" +
            "out vec4 fragColor;\n" +
            "void main() {\n" +
            "  if (uAlphaTest == 1 && texture(uTex, vUV).a < 0.5) discard;\n" +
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
