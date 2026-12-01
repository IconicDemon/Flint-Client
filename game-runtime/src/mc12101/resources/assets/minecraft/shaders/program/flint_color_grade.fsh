#version 150

// Flint Color Saturation on Minecraft 1.21.1 and 1.19 (their post chains): the finished world image with brightness,
// contrast, saturation and hue changed, or turned grey; the same grading as the newer versions' pass. The GUI is drawn
// afterwards, so menus and HUD text keep their colours.

uniform sampler2D DiffuseSampler;

uniform float Hue;          // radians
uniform float Saturation;   // -1 (grey) .. 1 (twice as colourful)
uniform float Brightness;   // -1 .. 1, added
uniform float Contrast;     // -1 .. 1
uniform float Grayscale;    // 0 or 1

in vec2 texCoord;
in vec2 oneTexel;

out vec4 fragColor;

const vec3 LUMA = vec3(0.2126, 0.7152, 0.0722);

vec3 rotateHue(vec3 c, float angle) {
    const vec3 k = vec3(0.57735);
    float cosA = cos(angle);
    return c * cosA + cross(k, c) * sin(angle) + k * dot(k, c) * (1.0 - cosA);
}

void main() {
    vec4 source = texture(DiffuseSampler, texCoord);
    vec3 c = source.rgb;
    c += Brightness * 0.5;
    c = (c - 0.5) * (1.0 + Contrast) + 0.5;
    float grey = dot(c, LUMA);
    c = mix(vec3(grey), c, 1.0 + Saturation);
    c = rotateHue(c, Hue);
    c = mix(c, vec3(dot(c, LUMA)), Grayscale);
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
