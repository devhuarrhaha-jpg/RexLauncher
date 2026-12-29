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

    float roll = fract(t * 0.07);
    float band = smoothstep(0.06, 0.0, abs(uv.y - roll));
    uv.x += (noise(vec2(uv.y * 220.0, t * 14.0)) - 0.5) * (0.004 + band * 0.05);
    uv.x += sin(uv.y * 5.0 + t) * 0.0015;
    float s = 0.0045;
    c = vec3(tex(uv + vec2(s, 0)).r, tex(uv).g, tex(uv - vec2(s, 0)).b);
    vec3 smear = vec3(0.0);
    for (int i = 1; i < 7; i++) smear += tex(uv - vec2(float(i) * 0.003, 0));
    c = mix(c, smear / 6.0, 0.35);
    c *= 0.9 + 0.1 * sin(texCoord.y * OutSize.y * 1.6);
    c += (hash(uv * OutSize + t) - 0.5) * 0.09 + band * 0.07;
    c = mix(vec3(luma(c)), c, 1.25) * vec3(1.05, 0.98, 1.02) + 0.02;
    c *= 1.0 - 0.5 * dot(texCoord - 0.5, texCoord - 0.5) * 2.0;
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
