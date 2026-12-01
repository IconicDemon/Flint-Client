package com.flintclient.client.control.fx;

/**
 * Visual Polish's one post pass (every OpenGL line, 1.8.9 too: {@link ClarityGl}, {@code ClarityGl189}): <b>Anti-aliasing</b>
 * and <b>Clarity</b> together, at native resolution, once a frame after the world and the hand and before the HUD.
 *
 * <p>Anti-aliasing is an FXAA-style resolve that only touches geometric edges: it runs where the 3x3 neighbourhood's contrast is
 * high both absolutely and relative to its brightest pixel, so the fine texel detail of distant terrain (lower contrast) is never
 * smeared. Clarity is a gentle unsharp mask over the 3x3 neighbourhood with CAS's (AMD FidelityFX) adaptive weight, luma only so
 * hues stay Minecraft's, never past the neighbourhood's own range (the older CAS + unsharp + local-contrast mix with 12% overshoot
 * read as over-sharpened: crunchy texel edges, halos on players, shimmer while turning). From the Sodium DLSS
 * resolve it takes its guards: no sharpening of nearly flat quantisation noise, none across cutout and translucent edges (alpha
 * steps), and none on a pixel the anti-aliasing just smoothed. One copy of the frame and one full-screen triangle; the AA's four
 * extra taps run only on edge pixels.
 */
public final class ClarityShader {
	public static final String VERTEX = "#version 150\n"
		+ "void main() {\n"
		+ "    vec2 p = vec2(float((gl_VertexID << 1) & 2), float(gl_VertexID & 2));\n"
		+ "    gl_Position = vec4(p * 2.0 - 1.0, 0.0, 1.0);\n"
		+ "}\n";

	public static final String FRAGMENT = "#version 150\n"
		+ "uniform sampler2D frame;\n"
		+ "uniform float amount;\n"
		+ "uniform float aa;\n"
		+ "out vec4 color;\n"
		+ "float luma(vec3 c) { return dot(c, vec3(0.2126, 0.7152, 0.0722)); }\n"
		+ "vec4 px(ivec2 p, ivec2 hi) { return texelFetch(frame, clamp(p, ivec2(0), hi), 0); }\n"
		+ "void main() {\n"
		+ "    ivec2 p = ivec2(gl_FragCoord.xy);\n"
		+ "    ivec2 size = textureSize(frame, 0);\n"
		+ "    ivec2 hi = size - 1;\n"
		+ "    vec4 c = texelFetch(frame, p, 0);\n"
		+ "    vec4 n = px(p + ivec2(0, 1), hi);\n"
		+ "    vec4 s = px(p - ivec2(0, 1), hi);\n"
		+ "    vec4 e = px(p + ivec2(1, 0), hi);\n"
		+ "    vec4 w = px(p - ivec2(1, 0), hi);\n"
		+ "    float lc = luma(c.rgb);\n"
		+ "    float ln = luma(n.rgb);\n"
		+ "    float ls = luma(s.rgb);\n"
		+ "    float le = luma(e.rgb);\n"
		+ "    float lw = luma(w.rgb);\n"
		// The diagonals by their offsets (FXAA's NW/NE/SW/SE in this texture's own space).
		+ "    float lnw = luma(px(p + ivec2(-1, -1), hi).rgb);\n"
		+ "    float lne = luma(px(p + ivec2(1, -1), hi).rgb);\n"
		+ "    float lsw = luma(px(p + ivec2(-1, 1), hi).rgb);\n"
		+ "    float lse = luma(px(p + ivec2(1, 1), hi).rgb);\n"
		+ "    float mn = min(min(lc, min(min(ln, ls), min(le, lw))), min(min(lnw, lne), min(lsw, lse)));\n"
		+ "    float mx = max(max(lc, max(max(ln, ls), max(le, lw))), max(max(lnw, lne), max(lsw, lse)));\n"
		+ "    float range = mx - mn;\n"
		// Anti-aliasing: geometric edges only (FXAA's default thresholds, 1/12 absolute and 1/6 relative, so the fainter texel edges
		// inside Minecraft's pixel art stay sharp; faded in so nothing pops).
		+ "    vec3 base = c.rgb;\n"
		+ "    float aaW = 0.0;\n"
		+ "    float edge = max(0.0833, mx * 0.166);\n"
		+ "    if (aa > 0.5 && range > edge) {\n"
		+ "        vec2 inv = 1.0 / vec2(size);\n"
		+ "        vec2 uv = (vec2(p) + 0.5) * inv;\n"
		+ "        vec2 dir = vec2(-((lnw + lne) - (lsw + lse)), (lnw + lsw) - (lne + lse));\n"
		+ "        float reduce = max((lnw + lne + lsw + lse) * 0.03125, 0.0078125);\n"
		+ "        float rcp = 1.0 / (min(abs(dir.x), abs(dir.y)) + reduce);\n"
		+ "        dir = clamp(dir * rcp, vec2(-8.0), vec2(8.0)) * inv;\n"
		+ "        vec3 a = 0.5 * (textureLod(frame, uv + dir * (1.0 / 3.0 - 0.5), 0.0).rgb + textureLod(frame, uv + dir * (2.0 / 3.0 - 0.5), 0.0).rgb);\n"
		+ "        vec3 b = a * 0.5 + 0.25 * (textureLod(frame, uv - dir * 0.5, 0.0).rgb + textureLod(frame, uv + dir * 0.5, 0.0).rgb);\n"
		+ "        float lb = luma(b);\n"
		+ "        vec3 res = (lb < mn || lb > mx) ? a : b;\n"
		+ "        aaW = smoothstep(edge, edge * 1.5, range);\n"
		+ "        base = mix(c.rgb, res, aaW);\n"
		+ "    }\n"
		// Clarity: an unsharp mask over the 3x3 neighbourhood, luma only, as gentle as a photo editor's natural sharpen at the
		// default (gain 0.46 at 40%, 1.15 at 100%), weighted by CAS's amplitude (less near black and white, where sharpening only
		// adds noise), and never past the neighbourhood's own darkest and brightest pixel: no halos, no ringing on texel edges.
		+ "    float b1 = (lc + ln + ls + le + lw + lnw + lne + lsw + lse) / 9.0;\n"
		+ "    float amp = sqrt(clamp(min(mn, 1.0 - mx) / max(mx, 1e-4), 0.0, 1.0));\n"
		+ "    float gain = amount * 1.15 * mix(0.6, 1.0, amp);\n"
		+ "    float fine = clamp(lc + (lc - b1) * gain, mn, mx);\n"
		// Nearly flat noise is left alone (from Sodium DLSS's adaptive sharpen).
		+ "    float avg = 0.25 * (ln + ls + le + lw);\n"
		+ "    float gate = smoothstep(1.0 / 255.0, 6.0 / 255.0, abs(lc - avg));\n"
		+ "    float l = clamp(lc + (fine - lc) * gate, 0.0, 1.0);\n"
		// No sharpening across alpha steps (cutout leaves, glass, water edges) nor where the anti-aliasing just smoothed.
		+ "    float amin = min(c.a, min(min(n.a, s.a), min(e.a, w.a)));\n"
		+ "    float amax = max(c.a, max(max(n.a, s.a), max(e.a, w.a)));\n"
		+ "    float alphaGuard = 1.0 - smoothstep(1.0 / 255.0, 8.0 / 255.0, amax - amin);\n"
		+ "    float k = (amount > 0.0 ? 1.0 : 0.0) * (1.0 - aaW) * alphaGuard;\n"
		+ "    color = vec4(clamp(base + (l - lc) * k, 0.0, 1.0), c.a);\n"
		+ "}\n";

	private ClarityShader() {
	}
}
