#version 330

#moj_import <zenuxmod:stage.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec4 Normal;

out vec2 texCoord;
out float depth;

void main() {
    vec4 s = ShadowMat * vec4(Position, 1.0);
    // the map is stored 0..1; turn it into clip space with nearer = bigger, like the rest of the game
    float z = 1.0 - s.z;
    gl_Position = vec4(s.xy * 2.0 - 1.0, FogColor.w > 0.5 ? z : z * 2.0 - 1.0, 1.0);
    texCoord = UV0;
    depth = Color.a < 0.75 ? 2.0 : s.z + 0.0 * Normal.x;
}
