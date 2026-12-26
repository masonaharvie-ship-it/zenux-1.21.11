#version 330

#moj_import <zenuxmod:stage.glsl>

in vec3 Position;
in vec2 UV0;
in vec4 Color;
in vec4 Normal;

out vec3 worldPos;
out vec2 spot;
out vec4 vertexColor;
out vec3 info;

void main() {
    gl_Position = ViewProj * vec4(Position, 1.0);
    worldPos = Position;
    spot = UV0;
    vertexColor = Color;
    info = vec3(floor(Normal.x * 127.0 / 8.0 + 0.5), Normal.y, Normal.z * 16.0); // kind, extra, power
}
