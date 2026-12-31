#version 330

#moj_import <zenuxmod:pass.glsl>

uniform sampler2D InSampler;

in vec2 texCoord;

out vec4 fragColor;

float hash(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

// smooth out jagged edges, then a hint of film grain
void main() {
    vec2 t = Texel.xy;
    vec4 m = texture(InSampler, texCoord);
    float nw = texture(InSampler, texCoord + vec2(-t.x, -t.y)).a, ne = texture(InSampler, texCoord + vec2(t.x, -t.y)).a;
    float sw = texture(InSampler, texCoord + vec2(-t.x, t.y)).a, se = texture(InSampler, texCoord + vec2(t.x, t.y)).a;
    float lo = min(m.a, min(min(nw, ne), min(sw, se))), hi = max(m.a, max(max(nw, ne), max(sw, se)));
    vec3 c = m.rgb;
    if (hi - lo > max(0.03, hi * 0.10)) {
        vec2 dir = vec2(-((nw + ne) - (sw + se)), (nw + sw) - (ne + se));
        float red = max((nw + ne + sw + se) * 0.03125, 0.0078125);
        dir = clamp(dir / (min(abs(dir.x), abs(dir.y)) + red), -8.0, 8.0) * t;
        vec3 a = 0.5 * (texture(InSampler, texCoord + dir * (1.0 / 3.0 - 0.5)).rgb + texture(InSampler, texCoord + dir * (2.0 / 3.0 - 0.5)).rgb);
        vec4 b4 = 0.25 * (texture(InSampler, texCoord - dir * 0.5) + texture(InSampler, texCoord + dir * 0.5));
        vec3 b = a * 0.5 + b4.rgb;
        float lb = dot(b, vec3(0.299, 0.587, 0.114));
        c = lb < lo || lb > hi ? a : b;
    }
    c += (hash(gl_FragCoord.xy + fract(Texel.z) * 917.0) - 0.5) * 0.018;
    fragColor = vec4(clamp(c, 0.0, 1.0), 1.0);
}
