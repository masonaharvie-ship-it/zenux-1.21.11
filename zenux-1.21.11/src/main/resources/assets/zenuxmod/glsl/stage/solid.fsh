#version 330

#moj_import <zenuxmod:stage.glsl>

uniform sampler2D TileSampler;
uniform sampler2D ShadowSampler;

in vec3 worldPos;
in vec2 texCoord;
in vec4 vertexColor;
in vec3 worldNormal;
in float glow;

out vec4 fragColor;

float shadowAt(vec3 p, vec3 n) {
    vec4 s = ShadowMat * vec4(p + n * 0.06, 1.0);
    vec3 q = s.xyz;
    vec2 edge = abs(q.xy * 2.0 - 1.0);
    if (max(edge.x, edge.y) > 0.99 || q.z > 0.999) return 1.0;
    float bias = 0.0012, lit = 0.0, tx = SunDir.w;
    if (LowGlow.w < 0.5) {
        for (int i = 0; i < 4; i++) {
            vec2 o = (vec2(i & 1, i >> 1) - 0.5) * tx * 1.4;
            lit += step(q.z - bias, texture(ShadowSampler, q.xy + o).r);
        }
        return lit * 0.25;
    }
    float a = dither(gl_FragCoord.xy) * 6.2832;
    for (int i = 0; i < 12; i++) {
        float r = sqrt((float(i) + 0.5) / 12.0) * tx * 2.6;
        float th = a + float(i) * 2.39996;
        lit += step(q.z - bias, texture(ShadowSampler, q.xy + vec2(cos(th), sin(th)) * r).r);
    }
    return lit / 12.0;
}

// whatever fills the bottom: lava, water or clouds, in chunky pixels like the rest of the game
vec3 lake(vec3 p, vec3 n, vec3 v) {
    float kind = BeamTint.w, sp = LakeDark.w;
    vec2 q = n.y > 0.5 ? p.xz : vec2((p.x + p.z) * 1.0, p.y * 0.45 + Eye.w * 2.2 * sp);
    q = floor(q * 2.0) / 2.0;
    float t = Eye.w * 0.10 * sp;
    vec2 warp = vec2(fbm(q * 0.05 + t * 0.6), fbm(q * 0.05 - t * 0.5 + 7.0)) * 5.0;
    float base = fbm(q * 0.11 + warp * 0.35 + vec2(t, -t * 0.7));
    float veins = 1.0 - abs(vnoise(q * 0.16 + warp * 0.6 - t * 0.4) * 2.0 - 1.0);
    float h = clamp(base * 1.15 + veins * veins * 0.45 - 0.30 + (hash12(q) - 0.5) * 0.10, 0.0, 1.0);
    vec3 c = mix(LakeDark.rgb, LakeMid.rgb, smoothstep(0.14, 0.46, h));
    c = mix(c, LakeHot.rgb, smoothstep(0.44, 0.74, h));
    c = mix(c, LakeTop.rgb, smoothstep(0.74, 1.0, h));
    if (kind > 0.5 && kind < 1.5) { // water: small ripples catch the sky and the sun
        vec2 w = vec2(vnoise(p.xz * 1.3 + Eye.w * 0.7), vnoise(p.xz * 1.3 - Eye.w * 0.6 + 9.0)) - 0.5;
        vec3 wn = n.y > 0.5 ? normalize(vec3(w.x * 0.35, 1.0, w.y * 0.35)) : n;
        float fres = pow(1.0 - max(dot(wn, v), 0.0), 3.0);
        float sh = shadowAt(p, wn);
        c = c * (SkyAmb.rgb + SunColor.rgb * 0.22 * (0.4 + 0.6 * sh));
        c = mix(c, SkyLow.rgb * 0.9, fres * 0.7);
        c += SunColor.rgb * pow(max(dot(reflect(-v, wn), normalize(SunDir.xyz)), 0.0), 110.0) * 0.3 * sh;
    } else if (kind > 1.5) { // clouds: lit from above, deep shade between the puffs
        c = mix(LakeDark.rgb, LakeTop.rgb, smoothstep(0.15, 0.85, base * 0.7 + veins * 0.35));
        c *= SkyAmb.rgb * 1.6 + SunColor.rgb * 0.25;
    }
    return c;
}

void main() {
    vec3 toEye = Eye.xyz - worldPos;
    float dist = length(toEye);
    vec3 v = toEye / dist;
    vec3 n = normalize(worldNormal);
    if (vertexColor.a < 0.75) {
        vec3 c = lake(worldPos, n, v);
        float f = fogAmount(dist * 0.8, worldPos.y);
        fragColor = vec4(mix(c, fogTint(-v, worldPos.y), f), 1.0);
        return;
    }
    vec4 tx = texture(TileSampler, texCoord);
    if (tx.a < 0.5) discard;
    vec3 tint = vertexColor.rgb;
    vec3 base = pow(tx.rgb * tint, vec3(2.2));

    float ndl = dot(n, normalize(SunDir.xyz));
    float sh = ndl > 0.0 ? shadowAt(worldPos, n) : 0.0;
    float beam = mix(0.5, 1.0, shafts(worldPos));
    vec3 light = SunColor.rgb * max(ndl, 0.0) * sh * beam;
    light += mix(GroundAmb.rgb, SkyAmb.rgb, n.y * 0.5 + 0.5);
    // glow from the lava lake, strongest low down and on things facing it
    float low = exp(-max(0.0, worldPos.y - GroundAmb.w) * 0.085);
    light += LowGlow.rgb * low * (0.62 - 0.38 * n.y);

    int count = int(Screen.z);
    for (int i = 0; i < count; i++) {
        vec3 d = LightPos[i].xyz - worldPos;
        float r2 = dot(d, d), reach = LightPos[i].w;
        if (r2 > reach * reach) continue;
        float dl = sqrt(r2);
        float fall = 1.0 - r2 / (reach * reach);
        fall = fall * fall / (1.0 + r2 * 0.16);
        float wrap = max(0.0, (dot(n, d / max(dl, 0.01)) + 0.25) / 1.25);
        light += LightCol[i].rgb * fall * wrap;
    }

    // a thin bright edge where the main light grazes things, so people stand out from the floor
    float rim = pow(1.0 - max(dot(n, v), 0.0), 4.0) * max(0.0, dot(-v, normalize(SunDir.xyz)) * 0.5 + 0.5);
    vec3 c = base * light + (base * 0.6 + 0.02) * SunColor.rgb * rim * 0.55 * beam;

    // a soft highlight on polished stone
    vec3 hv = normalize(v + normalize(SunDir.xyz));
    c += SunColor.rgb * sh * beam * pow(max(dot(n, hv), 0.0), 38.0) * 0.10 * (0.4 + tx.g);

    c += base * glow * 6.0 + vec3(glow * glow * 0.25) * tint;
    float f = fogAmount(dist, worldPos.y);
    fragColor = vec4(mix(c, fogTint(-v, worldPos.y), f), 1.0);
}
