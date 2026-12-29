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

    vec2 mid = vec2(0.5) + 0.12 * vec2(sin(t * 0.4), cos(t * 0.31));
    vec2 p = (uv - mid) * aspect;
    float r = length(p), hole = 0.09;
    float pull = hole * hole * 2.4 / max(r * r, 1e-4);
    float a = 1.4 * exp(-r * 5.0) + t * 0.0;
    vec2 q = mat2(cos(a), -sin(a), sin(a), cos(a)) * p * (1.0 - min(pull, 2.0));
    c = tex(q / aspect + mid);
    float ang = atan(p.y * 3.2, p.x);
    float d = length(p * vec2(1.0, 3.2));
    float disk = smoothstep(0.13, 0.17, d) * smoothstep(0.42, 0.2, d) * (0.55 + 0.45 * noise(vec2(ang * 3.0 - t * 2.0, d * 30.0)));
    float halo = smoothstep(0.03, 0.0, abs(r - hole * 1.18));
    float inside = smoothstep(hole, hole * 0.94, r);
    c *= 1.0 - inside;
    float front = step(p.y, 0.0);
    c += vec3(1.0, 0.62, 0.28) * halo;
    c += vec3(1.0, 0.55, 0.2) * disk * mix(1.0 - inside, 1.0, front) * 1.5;
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
