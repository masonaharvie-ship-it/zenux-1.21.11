layout(std140) uniform StageInfo {
    mat4 ViewProj;
    mat4 InvViewProj;
    mat4 PrevViewProj;
    mat4 ShadowMat;
    vec4 Eye;        // xyz, time
    vec4 SunDir;     // towards the light, shadow texel size
    vec4 SunColor;   // rgb, light beam strength
    vec4 SkyAmb;     // rgb, fog density
    vec4 GroundAmb;  // rgb, lava height
    vec4 FogColor;   // rgb, 1 = depth already 0..1
    vec4 LowGlow;    // rgb glow from the lava below, quality (0 low, 1 high)
    vec4 Grade;      // exposure, vignette, motion blur, white flash
    vec4 Screen;     // width, height, light count, bloom
    vec4 LightPos[24];
    vec4 LightCol[24]; // rgb, how far the floor reaches
    vec4 SkyTop;     // rgb, stars
    vec4 SkyLow;     // rgb, clouds
    vec4 CloudCol;   // rgb, how much clouds break up the main light
    vec4 AuroraCol;  // rgb, amount
    vec4 BeamTint;   // rgb, what lies below (0 lava, 1 water, 2 clouds)
    vec4 LakeDark;   // rgb, speed
    vec4 LakeMid;
    vec4 LakeHot;
    vec4 LakeTop;
};

float hash12(vec2 p) {
    vec3 p3 = fract(vec3(p.xyx) * 0.1031);
    p3 += dot(p3, p3.yzx + 33.33);
    return fract((p3.x + p3.y) * p3.z);
}

float vnoise(vec2 p) {
    vec2 i = floor(p), f = fract(p);
    f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash12(i), hash12(i + vec2(1, 0)), f.x), mix(hash12(i + vec2(0, 1)), hash12(i + vec2(1, 1)), f.x), f.y);
}

float fbm(vec2 p) {
    float a = 0.5, s = 0.0;
    for (int i = 0; i < 4; i++) {
        s += a * vnoise(p);
        p = p * 2.03 + vec2(17.1, 9.2);
        a *= 0.5;
    }
    return s;
}

// screen-space dither that hides banding and sampling steps
float dither(vec2 p) {
    return fract(52.9829189 * fract(dot(p, vec2(0.06711056, 0.00583715))));
}

// rolling smoke high above breaks the main light into shafts
float shafts(vec3 p) {
    float k = (60.0 - p.y) / max(SunDir.y, 0.2);
    vec2 q = p.xz + SunDir.xz * k;
    float n = vnoise(q * 0.13 + vec2(Eye.w * 0.05, 3.0)) * 0.65 + vnoise(q * 0.31 - vec2(0.0, Eye.w * 0.04)) * 0.35;
    return mix(1.0, smoothstep(0.36, 0.56, n), CloudCol.w);
}

// how much fog lies between the eye and something this far away
float fogAmount(float dist, float y) {
    float h = exp(-max(0.0, y - GroundAmb.w) * 0.045);
    return 1.0 - exp(-dist * SkyAmb.w * (0.55 + 1.3 * h));
}

vec3 fogTint(vec3 dir, float y) {
    float toSun = pow(max(dot(dir, normalize(SunDir.xyz)), 0.0), 6.0);
    float h = exp(-max(0.0, y - GroundAmb.w) * 0.07);
    return FogColor.rgb + LowGlow.rgb * h * 0.075 + SunColor.rgb * toSun * 0.035;
}
