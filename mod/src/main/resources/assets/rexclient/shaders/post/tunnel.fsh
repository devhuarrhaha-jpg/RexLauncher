#version 330

#moj_import <minecraft:globals.glsl>

uniform sampler2D InSampler;
uniform sampler2D PrevSampler;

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

    vec2 p = (uv - 0.5) * aspect;
    float a = 0.05 * sin(t * 0.35);
    vec2 q = mat2(cos(a), -sin(a), sin(a), cos(a)) * p * 1.38 / aspect + 0.5;
    vec2 e = abs(uv - 0.5);
    float inner = step(max(e.x, e.y), 0.5 / 1.38);
    float border = step(0.5 / 1.38 - 0.006, max(e.x, e.y)) * inner;
    c = mix(tex(uv), hue(texture(PrevSampler, clamp(q, 0.0, 1.0)).rgb, 0.12), inner);
    c = mix(c, vec3(0.05), border);
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
