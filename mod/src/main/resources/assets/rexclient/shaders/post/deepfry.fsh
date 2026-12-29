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

    vec2 o = 1.5 / OutSize;
    vec2 q = floor(uv * OutSize / 3.0) * 3.0 / OutSize;
    vec3 m = tex(q);
    vec3 blur = (tex(uv + vec2(o.x, 0)) + tex(uv - vec2(o.x, 0)) + tex(uv + vec2(0, o.y)) + tex(uv - vec2(0, o.y))) / 4.0;
    c = m + (m - blur) * 5.0;
    c = (c - 0.45) * 2.4 + 0.55;
    c = mix(vec3(luma(c)), c, 2.6) * vec3(1.25, 0.98, 0.7);
    c = floor(c * 7.0) / 7.0 + (hash(q * 999.0 + floor(t * 8.0)) - 0.5) * 0.12;
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
