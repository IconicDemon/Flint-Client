#version 330
#extension GL_ARB_separate_shader_objects : require

// Adapted from Natural Motion Blur's accumulation shaders (LGPL-3.0; META-INF/licenses/LGPL-3.0-NaturalMotionBlur.txt).
// Max keeps the brighter of the new image and the faded trail; Mix blends them in linear light. The trail is stored in
// 8 bits and keeps most of itself every frame at high frame rates, so plain rounding would stop it a few steps short
// of the new image (ghosts and bands that never fade): the result is dithered by under half a step, a pattern that
// moves every frame, which rounds it toward the true value on average. An unchanged pixel stays exactly as it was.
//
// Flint's in-between fill (the idea of Natural Motion Blur's hybrid filler, done in the same pass): a trail of whole frames
// shows separate copies once the view moves faster than the frame rate follows (at 60 FPS, a copy every 3 degrees of a
// 180-degree-a-second turn). The new frame is spread over the motion its own frame time covered (FillAmount of it, at most
// one frame), behind where things are now, so the copies join into one even trail that looks the same at 60, 144 and 240 FPS.
// The motion is the camera's, from the depth buffer and both frames' cameras (Reprojection: this frame's clip space to the
// last frame's). Only what moved with the camera is spread: each pixel checks, against the last frame as drawn, whether it
// was one camera-motion back (the world going by) or where it is now (a player you keep in your crosshair, your own player in
// third person: they stay sharp, as with the trail alone). Three taps along the motion, so a repeating texture can't fool it.
// Nor is such a thing smeared over what lies behind it: a nearer sample that didn't pass over the pixel is swapped for the one
// the other way along the motion (the world beside it), and what a turn uncovers from behind it counts as the world going by,
// so the pixels next to your player blur like the rest instead of staying sharp.

uniform sampler2D InSampler;
uniform sampler2D PrevSampler;
uniform sampler2D LastSampler;
uniform sampler2D DepthSampler;

layout(std140) uniform AccumulationConfig {
    mat4 Reprojection;
    vec2 ViewRes;
    vec2 DepthToNdc;
    float BlendFactor;
    int UseMax;
    float DitherOffset;
    float FillAmount;
    float Reversed;
};

layout(location = 0) in vec2 texCoord;
layout(location = 0) out vec4 fragColor;

// Interleaved gradient noise in [0, 1).
float ign(vec2 p) {
    return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715))));
}

// How near a depth is to the eye (about the near plane over the distance, whichever way the depth runs).
float nearness(float depth) {
    return Reversed > 0.5 ? depth : 1.0 - depth;
}

// Where this pixel's point was on screen in the last frame, as a motion since then (texture units; zero when unknown).
vec2 cameraMotion(vec2 uv, float depth) {
    vec4 prev = Reprojection * vec4(uv * 2.0 - 1.0, depth * DepthToNdc.x + DepthToNdc.y, 1.0);
    if (!(prev.w > 1e-6)) {
        return vec2(0.0);
    }
    vec2 motion = uv - (prev.xy / prev.w * 0.5 + 0.5);
    if (any(isnan(motion)) || any(isinf(motion))) {
        return vec2(0.0);
    }
    float lenSq = dot(motion, motion);
    return lenSq > 0.0625 ? motion * (0.25 * inversesqrt(lenSq)) : motion;
}

// Whether the sample c at q, reach pixels from this one, is something in front that didn't pass over this pixel: nearer, and
// either its own motion over the frame falls short of here (your own player in third person: the camera circles it, so it
// hardly moves on screen) or it held still on screen (it matches the last frame at the same place better than one
// camera-motion back: a player kept in the crosshair).
bool staysInFront(vec2 q, vec3 c, float nearLimit, float reach) {
    float qDepth = textureLod(DepthSampler, q, 0.0).x;
    if (nearness(qDepth) <= nearLimit) {
        return false;
    }
    vec2 qMotion = cameraMotion(q, qDepth);
    if (length(qMotion * FillAmount * ViewRes) < reach) {
        return true;
    }
    vec3 a = c - textureLod(LastSampler, q, 0.0).rgb;
    vec3 b = c - textureLod(LastSampler, q - qMotion, 0.0).rgb;
    return dot(a, a) < dot(b, b);
}

void main() {
    vec3 curr = texture(InSampler, texCoord).rgb;
    vec3 prev = texture(PrevSampler, texCoord).rgb;
    vec3 currSq = curr * curr;
    if (FillAmount > 0.0 && UseMax == 0) {
        float depth = texelFetch(DepthSampler, ivec2(gl_FragCoord.xy), 0).x;
        vec2 motion = cameraMotion(texCoord, depth);
        vec2 span = motion * FillAmount;
        vec2 spanPx = span * ViewRes;
        float spanPixels = length(spanPx);
        if (spanPixels > 1.5) {
            // Moved with the camera, or held still on screen? Three taps 2 pixels apart along the motion.
            vec2 o = (motion * ViewRes) / max(length(motion * ViewRes), 1e-4) * 2.0 / ViewRes;
            vec3 c0 = curr;
            vec3 c1 = texture(InSampler, texCoord - o).rgb;
            vec3 c2 = texture(InSampler, texCoord + o).rgb;
            vec3 s0 = c0 - texture(LastSampler, texCoord).rgb;
            vec3 s1 = c1 - texture(LastSampler, texCoord - o).rgb;
            vec3 s2 = c2 - texture(LastSampler, texCoord + o).rgb;
            vec3 t0 = c0 - texture(LastSampler, texCoord - motion).rgb;
            vec3 t1 = c1 - texture(LastSampler, texCoord - motion - o).rgb;
            vec3 t2 = c2 - texture(LastSampler, texCoord - motion + o).rgb;
            float still = dot(s0, s0) + dot(s1, s1) + dot(s2, s2);
            float turned = dot(t0, t0) + dot(t1, t1) + dot(t2, t2);
            // Came into view past the screen's edge this frame (the edge a turn heads toward): the last frame never showed where
            // this pixel was, so only "held still" can be checked; whatever didn't hold still is the world going by (else a strip
            // along that edge stays sharp at low frame rates).
            vec2 cameFrom = texCoord - motion;
            bool entered = any(lessThan(cameFrom, vec2(0.0))) || any(greaterThan(cameFrom, vec2(1.0)));
            float known = entered ? 0.0 : turned;
            float moved = clamp(2.0 * (still - known) / (still + known + 0.006), 0.0, 1.0);
            float nearLimit = nearness(depth) * 1.1 + 1e-6;
            // Just uncovered: one camera-motion back lies something nearer (your own player in third person, a pillar the view
            // turns past), so the last frame can't show where this pixel was. What a turn uncovers is the world going by.
            if (!entered && nearness(textureLod(DepthSampler, texCoord - motion, 0.0).x) > nearLimit) {
                moved = 1.0;
            }
            if (moved > 0.0) {
                int samples = clamp(int(ceil(spanPixels / 3.0)), 2, 24);
                float jitter = ign(gl_FragCoord.yx + DitherOffset);
                vec3 sum = vec3(0.0);
                float count = 0.0;
                // A fixed bound with an early exit: some OpenGL drivers fail on a loop bound that differs from pixel to pixel.
                for (int i = 0; i < 24; i++) {
                    if (i >= samples) {
                        break;
                    }
                    vec2 along = span * ((float(i) + jitter) / float(samples));
                    float reach = length(along * ViewRes);
                    vec2 q = texCoord + along;
                    vec3 c = textureLod(InSampler, q, 0.0).rgb;
                    if (staysInFront(q, c, nearLimit, reach)) {
                        // A block passing in front moved over this pixel (gathered as it is); your own player or a player you
                        // track did not: not smeared over it (no halo), the world the other way stands in.
                        q = texCoord - along;
                        c = textureLod(InSampler, q, 0.0).rgb;
                        if (staysInFront(q, c, nearLimit, reach)) {
                            continue;
                        }
                    }
                    sum += c * c;
                    count += 1.0;
                }
                if (count > 0.0) {
                    currSq = mix(currSq, sum / count, moved);
                }
            }
        }
    }
    vec3 result;
    if (UseMax == 1) {
        result = max(curr, prev * BlendFactor);
    } else {
        result = sqrt(mix(currSq, prev * prev, BlendFactor));
    }
    // Uniform in (-0.49, 0.49) of one 8-bit step.
    float d = (ign(gl_FragCoord.xy + DitherOffset) - 0.5) * (0.98 / 255.0);
    fragColor = vec4(clamp(result + d, 0.0, 1.0), 1.0);
}
