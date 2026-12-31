#version 330

#moj_import <zenuxmod:stage.glsl>

uniform sampler2D InSampler;
uniform sampler2D DepthSampler;
uniform sampler2D AirSampler;
uniform sampler2D BloomSampler;

in vec2 texCoord;

out vec4 fragColor;

vec3 film(vec3 x) {
    // half per channel, half by brightness, so strong orange stays orange instead of turning yellow
    vec3 a = clamp((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14), 0.0, 1.0);
    float m = max(x.r, max(x.g, x.b)) + 1e-4;
    float t = clamp((m * (2.51 * m + 0.03)) / (m * (2.43 * m + 0.59) + 0.14), 0.0, 1.0);
    vec3 b = x / m * t;
    b = mix(b, vec3(t), smoothstep(2.5, 14.0, m) * 0.75);
    return mix(a, b, 0.62);
}

void main() {
    vec3 c = texture(InSampler, texCoord).rgb;
    bool high = LowGlow.w > 0.5;
    if (high && Grade.z > 0.0) { // smear along the camera's own movement
        float d = max(texture(DepthSampler, texCoord).r, 0.0006);
        vec4 p = InvViewProj * vec4(texCoord * 2.0 - 1.0, FogColor.w > 0.5 ? d : d * 2.0 - 1.0, 1.0);
        vec4 q = PrevViewProj * vec4(p.xyz / p.w, 1.0);
        vec2 vel = (texCoord - (q.xy / q.w * 0.5 + 0.5)) * Grade.z;
        float l = length(vel);
        if (q.w > 0.0 && l > 0.0008) {
            vel *= min(1.0, 0.022 / l);
            float n = dither(gl_FragCoord.xy) - 0.5;
            for (int i = 1; i < 7; i++) c += texture(InSampler, texCoord + vel * ((float(i) + n) / 7.0 - 0.5)).rgb;
            c /= 7.0;
        }
    }
    if (high) {
        vec4 air = texture(AirSampler, texCoord);
        c = c * air.a + air.rgb;
    }
    c += texture(BloomSampler, texCoord).rgb * Screen.w;
    c *= Grade.x;
    c += Grade.w;
    c = film(c);
    // a touch of colour contrast: warm lights, cool darks
    float l = dot(c, vec3(0.299, 0.587, 0.114));
    c = mix(vec3(l), c, 1.10);
    c = mix(c, c * c * (3.0 - 2.0 * c), 0.35); // deeper darks
    c += mix(vec3(-0.004, 0.0, 0.012), vec3(0.012, 0.004, -0.010), smoothstep(0.0, 0.7, l));
    vec2 e = texCoord - 0.5;
    c *= 1.0 - Grade.y * smoothstep(0.18, 0.62, dot(e, e) * 1.6);
    c = pow(max(c, 0.0), vec3(1.0 / 2.2));
    fragColor = vec4(c, dot(c, vec3(0.299, 0.587, 0.114)));
}
