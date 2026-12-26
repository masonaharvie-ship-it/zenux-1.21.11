#version 330

#moj_import <zenuxmod:stage.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec4 Normal;

out vec3 worldPos;
out vec2 texCoord;
out vec4 vertexColor;
out vec3 worldNormal;
out float glow;

void main() {
    gl_Position = ViewProj * vec4(Position, 1.0);
    worldPos = Position;
    texCoord = UV0;
    vertexColor = Color;
    worldNormal = Normal.xyz;
    glow = Normal.w;
}
