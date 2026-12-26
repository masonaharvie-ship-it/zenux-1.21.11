#version 330

#moj_import <zenuxmod:stage.glsl>

in vec2 texCoord;

out vec4 fragColor;

void main() {
    vec4 a = InvViewProj * vec4(texCoord * 2.0 - 1.0, FogColor.w > 0.5 ? 0.5 : 0.0, 1.0);
    vec3 d = normalize(a.xyz / a.w - Eye.xyz);
    float up = max(d.y, 0.02);
    vec2 q = d.xz / (up + 0.25);
    float t = Eye.w * 0.012;
    float n = fbm(q * 1.3 + vec2(t, t * 0.4) + fbm(q * 2.1 - t) * 0.9);
    float n2 = fbm(q * 3.1 + vec2(-t * 1.7, 5.0) + n);
    float cloud = smoothstep(0.32, 0.78, n * 0.75 + n2 * 0.4) * SkyLow.w;
    vec3 c = mix(SkyLow.rgb, SkyTop.rgb, smoothstep(0.0, 0.55, d.y));
    vec2 sq = floor(q * 90.0);
    float star = step(0.9965, hash12(sq)) * (0.5 + 0.5 * sin(Eye.w * 2.0 + hash12(sq + 3.0) * 40.0));
    c += vec3(0.9, 0.85, 1.0) * star * smoothstep(0.1, 0.4, d.y) * 0.8 * SkyTop.w;
    if (AuroraCol.w > 0.0) { // curtains of light
        float band = 0.0;
        for (int i = 0; i < 3; i++) {
            float fi = float(i);
            float line = d.y - 0.28 - fi * 0.13 - 0.10 * sin(d.x * (2.2 + fi) + Eye.w * 0.15 + fi * 2.0) - 0.07 * vnoise(vec2(d.x * 4.0 + fi * 9.0, Eye.w * 0.1));
            float ray = 0.55 + 0.45 * vnoise(vec2(d.x * 26.0 + fi * 5.0, Eye.w * 0.35));
            band += exp(-max(line, 0.0) * 7.0) * smoothstep(-0.03, 0.015, line) * ray;
        }
        c += mix(AuroraCol.rgb, AuroraCol.brg, clamp(d.y * 1.3 - 0.35, 0.0, 1.0)) * band * AuroraCol.w;
    }
    vec3 lit = CloudCol.rgb * (0.55 + n2 * 0.9) + LowGlow.rgb * 0.5 * pow(1.0 - clamp(d.y, 0.0, 1.0), 3.0) * n2;
    float toSun = max(dot(d, normalize(SunDir.xyz)), 0.0);
    lit += SunColor.rgb * pow(toSun, 5.0) * 0.10 * (0.5 + n);
    c += SunColor.rgb * (pow(toSun, 900.0) * 6.0 + pow(toSun, 24.0) * 0.10) * (1.0 - CloudCol.w); // the sun itself on clear days
    c = mix(c, lit, cloud * 0.92);
    float haze = exp(-max(d.y, 0.0) * 7.0);
    c = mix(c, fogTint(d, 4.0) * 1.15, haze);
    fragColor = vec4(c, 1.0);
}
