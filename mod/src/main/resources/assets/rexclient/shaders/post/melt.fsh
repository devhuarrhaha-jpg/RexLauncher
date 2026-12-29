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

    float col = floor(uv.x * 110.0);
    float drip = noise(vec2(col * 0.35, t * 0.22)) * 0.6 + noise(vec2(col * 1.7, t * 0.35)) * 0.4;
    float amt = pow(drip, 2.0) * 0.6 * (0.6 + 0.4 * sin(t * 0.4));
    float y = uv.y + amt * smoothstep(0.0, 1.0, 1.0 - uv.y) * 0.9;
    uv.x += sin(y * 16.0 + t) * 0.004 * amt * 8.0;
    c = tex(vec2(uv.x, min(y, 0.999)));
    c = mix(c, c * vec3(1.18, 0.96, 0.9), clamp(amt * 2.0, 0.0, 1.0));
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
