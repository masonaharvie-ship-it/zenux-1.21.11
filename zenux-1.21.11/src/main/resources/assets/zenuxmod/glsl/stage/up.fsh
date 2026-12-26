#version 330

#moj_import <zenuxmod:pass.glsl>

uniform sampler2D InSampler;

in vec2 texCoord;

out vec4 fragColor;

void main() {
    vec2 t = Texel.xy;
    vec3 s = texture(InSampler, texCoord + vec2(-t.x * 2.0, 0)).rgb + texture(InSampler, texCoord + vec2(t.x * 2.0, 0)).rgb
           + texture(InSampler, texCoord + vec2(0, -t.y * 2.0)).rgb + texture(InSampler, texCoord + vec2(0, t.y * 2.0)).rgb
           + 2.0 * (texture(InSampler, texCoord + vec2(-t.x, t.y)).rgb + texture(InSampler, texCoord + vec2(t.x, t.y)).rgb
                  + texture(InSampler, texCoord + vec2(-t.x, -t.y)).rgb + texture(InSampler, texCoord + vec2(t.x, -t.y)).rgb);
    fragColor = vec4(s / 12.0 * Texel.w, 1.0);
}
