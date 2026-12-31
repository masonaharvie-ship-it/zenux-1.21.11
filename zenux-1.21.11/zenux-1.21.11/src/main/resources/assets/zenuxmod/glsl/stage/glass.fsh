#version 330

#moj_import <zenuxmod:stage.glsl>

in vec3 worldPos;
in vec2 spot;
in vec4 vertexColor;
in vec3 info;

out vec4 fragColor;

void main() {
    int kind = int(info.x + 0.5);
    float extra = info.y, power = info.z;
    vec3 col = pow(vertexColor.rgb, vec3(2.2)) * power;
    float r = length(spot), a = 0.0;
    vec3 add = vec3(0.0);
    vec3 body = vec3(0.0); // colour that covers what is behind it

    if ((kind == 3 || kind == 4 || kind == 5 || kind == 7) && length(worldPos.xz) > LightCol[0].w) discard; // nothing floats past the edge

    if (kind == 0) { // soft glow
        float g = max(0.0, 1.0 - r);
        add = col * g * g * vertexColor.a;
    } else if (kind == 1) { // square ember, like the game's own particles
        float e = max(abs(spot.x), abs(spot.y));
        float core = step(e, 0.42);
        add = col * (core + 0.25 * pow(max(0.0, 1.0 - r), 2.0)) * vertexColor.a;
    } else if (kind == 2) { // smoke puff
        vec2 q = floor(spot * 9.0) / 9.0;
        float n = fbm(q * 1.7 + extra * 40.0 + Eye.w * 0.12);
        a = smoothstep(1.0, 0.25, length(q) + (n - 0.5) * 0.9) * vertexColor.a;
        body = col * (0.55 + n * 0.9);
    } else if (kind == 3) { // danger zone: striped, bright edge, fills up as the hit comes closer
        if (r > 1.0) discard;
        float px = fwidth(r);
        float stripe = step(0.5, fract((worldPos.x + worldPos.z) * 0.42 + Eye.w * 0.7));
        float edge = smoothstep(1.0, 1.0 - px * 1.5, r) * smoothstep(0.93 - px * 3.0, 0.945, r);
        float fillRing = 1.0 - smoothstep(extra, extra + 0.03, r);
        float pulse = 0.75 + 0.25 * sin(Eye.w * 14.0);
        a = (0.50 + 0.10 * stripe + 0.18 * fillRing) * vertexColor.a;
        body = col * (0.50 + 0.18 * stripe + 0.45 * fillRing * pulse);
        add = pow(min(vertexColor.rgb + vec3(0.0, 0.2, 0.06), 1.0), vec3(2.2)) * edge * 3.6 * vertexColor.a;
    } else if (kind == 4) { // shockwave ring
        float w = 0.10 + 0.10 * (1.0 - extra);
        float g = max(0.0, 1.0 - abs(r - (1.0 - w)) / w);
        add = col * g * g * vertexColor.a;
    } else if (kind == 5) { // scorched ground with glowing cracks that cool down
        vec2 q = floor(worldPos.xz * 8.0) / 8.0;
        float n = fbm(q * 1.3 + 3.0);
        float m = smoothstep(1.0, 0.45, r + (n - 0.5) * 0.7);
        a = m * 0.68 * vertexColor.a;
        body = vec3(0.012, 0.009, 0.008);
        float crack = 1.0 - abs(vnoise(q * 1.9) * 2.0 - 1.0);
        bool fire = vertexColor.r > 0.98;
        add = (fire ? vec3(2.4, 0.34, 0.03) : vertexColor.rgb * 2.2) * smoothstep(0.80, 0.99, crack) * m * extra * 1.3
            + (fire ? vec3(2.4, 0.45, 0.05) : vertexColor.rgb * 1.8) * smoothstep(0.45, 0.0, r) * extra * extra * 0.8;
    } else if (kind == 7) { // danger strip: like the zone, but long
        float ex = abs(spot.x), ey = abs(spot.y), px = fwidth(ex), py = fwidth(ey);
        float stripe = step(0.5, fract((worldPos.x + worldPos.z) * 0.42 + Eye.w * 0.7));
        float edge = max(smoothstep(0.93 - px * 2.0, 0.945, ex), smoothstep(1.0 - py * 6.0, 1.0 - py * 4.0, ey));
        float fill = step(spot.y * 0.5 + 0.5, extra);
        a = (0.50 + 0.10 * stripe + 0.18 * fill) * vertexColor.a;
        body = col * (0.50 + 0.18 * stripe + 0.45 * fill * (0.75 + 0.25 * sin(Eye.w * 14.0)));
        add = pow(min(vertexColor.rgb + vec3(0.0, 0.2, 0.06), 1.0), vec3(2.2)) * edge * 3.6 * vertexColor.a;
    } else if (kind == 8) { // a wall of storm: swirling, brightest at the foot, fading out at the top
        vec2 q = floor(vec2(spot.x * 1.0, worldPos.y) * 4.0) / 4.0;
        float n1 = fbm(vec2(q.x * 0.35 + Eye.w * 0.5, q.y * 0.22 - Eye.w * 0.8)), n2 = vnoise(vec2(q.x * 1.1 - Eye.w * 1.3, q.y * 0.6 - Eye.w * 2.0));
        float up = 1.0 - spot.y;
        a = (0.20 + 0.5 * n1) * smoothstep(0.0, 0.5, up) * vertexColor.a;
        body = col * (0.35 + n1);
        add = col * (smoothstep(0.62, 0.95, n1 * 0.7 + n2 * 0.5) * 1.6 + pow(up, 14.0) * 3.0) * smoothstep(0.0, 0.6, up) * vertexColor.a;
    } else if (kind == 9) { // plain see-through colour
        a = vertexColor.a;
        body = col;
    } else { // streak
        float across = max(0.0, 1.0 - abs(spot.x)), along = max(0.0, 1.0 - spot.y);
        add = col * across * across * along * along * vertexColor.a;
    }

    float dist = length(Eye.xyz - worldPos);
    float f = fogAmount(dist, worldPos.y);
    vec3 dir = (worldPos - Eye.xyz) / max(dist, 0.01);
    body = mix(body, fogTint(dir, worldPos.y), f * (kind == 2 ? 0.8 : 1.0));
    fragColor = vec4(body * a + add * (1.0 - f * 0.8), a);
}
