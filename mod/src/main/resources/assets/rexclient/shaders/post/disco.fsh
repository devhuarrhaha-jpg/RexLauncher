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

    vec2 p = (uv - 0.5) * aspect;
    c = tex(uv);
    float l = luma(c);
    vec3 light = vec3(0.0);
    for (int i = 0; i < 5; i++) {
        float k = float(i);
        vec2 at = vec2(sin(t * (0.5 + k * 0.13) + k * 2.1), cos(t * (0.4 + k * 0.11) + k * 1.3)) * vec2(0.8, 0.42);
        light += hue(vec3(1.0, 0.15, 0.2), k * 1.3 + t * 0.4) * smoothstep(0.42, 0.0, length(p - at));
    }
    vec2 q = p * 9.0 + vec2(t * 0.5, 0);
    float spark = smoothstep(0.16, 0.05, length(fract(q) - 0.5)) * step(0.5, hash(floor(q)));
    c = c * (0.35 + light * 1.5) + light * (0.12 + l * 0.35) + spark * 0.22 * (light + 0.2);
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
