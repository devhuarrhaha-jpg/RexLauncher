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

    vec2 cell = vec2(9.0, 14.0) * max(1.0, OutSize.y / 1080.0);
    vec2 id = floor(uv * OutSize / cell), f = fract(uv * OutSize / cell);
    float l = luma(tex((id + 0.5) * cell / OutSize));
    float speed = 6.0 + hash(vec2(id.x, 1.0)) * 14.0;
    float fall = fract((id.y + t * speed + hash(vec2(id.x, 7.0)) * 90.0) / 46.0);
    float trail = pow(fall, 3.0);
    vec2 g = floor(f * vec2(5.0, 7.0));
    float glyph = step(0.48, hash(g + id * 17.0 + floor(t * (1.0 + hash(id) * 3.0)))) * step(g.x, 3.5) * step(0.5, g.y);
    float b = l * 1.5 + trail * 0.75;
    c = vec3(0.12, 1.0, 0.35) * glyph * b + vec3(0.0, 0.10, 0.03) * l * 2.0;
    c += vec3(0.8, 1.0, 0.85) * glyph * smoothstep(0.965, 1.0, fall);
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
