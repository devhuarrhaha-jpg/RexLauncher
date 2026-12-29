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

    vec2 o = max(1.0, OutSize.y / 900.0) / OutSize;
    float tl = luma(tex(uv + o * vec2(-1, 1))), tc = luma(tex(uv + o * vec2(0, 1))), tr = luma(tex(uv + o));
    float ml = luma(tex(uv - vec2(o.x, 0))), mr = luma(tex(uv + vec2(o.x, 0)));
    float bl = luma(tex(uv - o)), bc = luma(tex(uv - vec2(0, o.y))), br = luma(tex(uv + o * vec2(1, -1)));
    float gx = tr + 2.0 * mr + br - tl - 2.0 * ml - bl, gy = tl + 2.0 * tc + tr - bl - 2.0 * bc - br;
    float ink = smoothstep(0.22, 0.5, sqrt(gx * gx + gy * gy));
    vec3 m = tex(uv);
    float l = luma(m);
    vec2 d = mat2(0.707, -0.707, 0.707, 0.707) * uv * OutSize / max(5.0, OutSize.y / 170.0);
    float dots = length(fract(d) - 0.5);
    c = floor(mix(vec3(l), m, 1.7) * 4.0 + 0.6) / 4.0;
    c = mix(c, c * 0.55, step(dots, (0.62 - l) * 0.85));
    c = mix(c, vec3(0.04, 0.03, 0.07), ink);
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
