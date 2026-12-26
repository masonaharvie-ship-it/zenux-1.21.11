#version 330

#moj_import <zenuxmod:stage.glsl>

uniform sampler2D DepthSampler;
uniform sampler2D ShadowSampler;

in vec2 texCoord;

out vec4 fragColor;

vec3 spotAt(vec2 uv, float d) {
    vec4 p = InvViewProj * vec4(uv * 2.0 - 1.0, FogColor.w > 0.5 ? d : d * 2.0 - 1.0, 1.0);
    return p.xyz / p.w;
}

// light beams through the smoky air (rgb) and soft shade in corners (a)
void main() {
    float d = texture(DepthSampler, texCoord).r;
    vec3 p = spotAt(texCoord, max(d, 0.0006));
    vec3 ray = p - Eye.xyz;
    float len = length(ray);
    vec3 dir = ray / len;
    float n = dither(gl_FragCoord.xy);

    const int STEPS = 22;
    float far = min(len, 85.0), stepLen = far / float(STEPS), sum = 0.0;
    vec3 glow = vec3(0.0);
    for (int i = 0; i < STEPS; i++) {
        vec3 q = Eye.xyz + dir * (float(i) + n) * stepLen;
        vec3 s = (ShadowMat * vec4(q, 1.0)).xyz;
        float lit = 1.0;
        if (all(lessThan(abs(s.xy * 2.0 - 1.0), vec2(0.98)))) lit = step(s.z - 0.002, texture(ShadowSampler, s.xy).r);
        float dens = 0.45 + 0.75 * exp(-max(0.0, q.y - GroundAmb.w) * 0.05);
        float sh = shafts(q);
        sum += lit * sh * sh * dens;
        // the brightest lights also light up the air around them
        for (int k = 0; k < min(int(Screen.z), 6); k++) {
            vec3 e = LightPos[k].xyz - q;
            float r2 = dot(e, e), reach = LightPos[k].w;
            float fall = max(0.0, 1.0 - r2 / (reach * reach));
            glow += LightCol[k].rgb * fall * fall / (1.0 + r2 * 0.7) * dens;
        }
    }
    float toSun = dot(dir, normalize(SunDir.xyz));
    float phase = 0.45 + 1.5 * pow(toSun * 0.5 + 0.5, 3.0);
    vec3 air = SunColor.rgb * BeamTint.rgb * sum * stepLen * 0.0017 * phase * SunColor.w + glow * stepLen * 0.0026;

    float ao = 1.0;
    if (d > 0.0 && len < 90.0) {
        vec3 nrm = normalize(cross(dFdx(p), dFdy(p)));
        if (dot(nrm, dir) > 0.0) nrm = -nrm;
        float occ = 0.0, rad = 0.9, px = rad / len * Screen.y * 0.55;
        px = clamp(px, 3.0, 60.0);
        for (int i = 0; i < 10; i++) {
            float th = (float(i) + n) * 2.39996;
            float rr = sqrt((float(i) + 0.5) / 10.0) * px;
            vec2 uv = texCoord + vec2(cos(th), sin(th)) * rr / Screen.xy;
            float dd = texture(DepthSampler, uv).r;
            if (dd <= 0.0) continue;
            vec3 e = spotAt(uv, dd) - p;
            float l2 = dot(e, e);
            occ += max(0.0, dot(nrm, e) - 0.03 * sqrt(l2) - 0.015) / (l2 + 0.08) * step(l2, rad * rad * 4.0);
        }
        ao = clamp(1.0 - occ * 0.17, 0.25, 1.0);
    }
    fragColor = vec4(air, ao);
}
