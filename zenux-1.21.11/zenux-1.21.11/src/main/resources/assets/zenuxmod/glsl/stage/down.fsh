#version 330

#moj_import <zenuxmod:pass.glsl>

uniform sampler2D InSampler;

in vec2 texCoord;

out vec4 fragColor;

vec3 pick(vec2 o) {
    vec3 c = min(texture(InSampler, texCoord + o * Texel.xy).rgb, vec3(24.0));
    if (Texel.z > 0.0) { // first step: keep only what is bright, and calm single hot pixels
        float l = max(c.r, max(c.g, c.b));
        c *= smoothstep(Texel.z, Texel.z * 3.0, l) / (1.0 + l * 0.12);
    }
    return c;
}

void main() {
    vec3 s = pick(vec2(0.0)) * 4.0 + pick(vec2(-1, -1)) + pick(vec2(1, -1)) + pick(vec2(-1, 1)) + pick(vec2(1, 1));
    fragColor = vec4(s / 8.0, 1.0);
}
