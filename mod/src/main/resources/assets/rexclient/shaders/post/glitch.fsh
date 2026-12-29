#version 330

#moj_import <minecraft:globals.glsl>

uniform sampler2D InSampler;

in vec2 texCoord;

layout(std140) uniform SamplerInfo {
    vec2 OutSize;
    vec2 InSize;
};

out vec4 fragColor;

#define TIME (GameTime * 1200.0)

float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453); }
float noise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + vec2(1, 0)), f.x), mix(hash(i + vec2(0, 1)), hash(i + vec2(1, 1)), f.x), f.y);
}
vec3 hue(vec3 c, float a) {
    const vec3 k = vec3(0.57735);
    return c * cos(a) + cross(k, c) * sin(a) + k * dot(k, c) * (1.0 - cos(a));
}
vec2 mirror(vec2 u) { return abs(mod(u + 1.0, 2.0) - 1.0); }
vec3 tex(vec2 u) { return texture(InSampler, mirror(u)).rgb; }
float luma(vec3 c) { return dot(c, vec3(0.299, 0.587, 0.114)); }

void main() {
    vec2 uv = texCoord;
    vec2 aspect = vec2(OutSize.x / OutSize.y, 1.0);
    float t = TIME;
    vec3 c;

    float beat = floor(t * 2.5);
    float on = step(0.45, hash(vec2(beat, 3.0)));
    float row = floor(uv.y * (6.0 + 22.0 * hash(vec2(beat, 1.0))));
    float jump = (hash(vec2(row, beat)) - 0.5) * step(0.72, hash(vec2(row, beat + 9.0))) * 0.28 * on;
    vec2 b = floor(uv * vec2(14.0, 9.0));
    if (hash(b + beat) > 0.965) uv = fract(uv + hash(b) * 0.3);
    uv.x += jump;
    float s = 0.004 + 0.012 * on;
    c = vec3(tex(uv + vec2(s, 0)).r, tex(uv).g, tex(uv - vec2(s, 0)).b);
    c += (hash(vec2(floor(texCoord.y * OutSize.y * 0.5), beat)) - 0.5) * 0.05;
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
