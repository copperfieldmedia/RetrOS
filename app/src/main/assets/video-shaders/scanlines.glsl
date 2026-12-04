// SPDX-License-Identifier: Apache-2.0
#pragma parameter STRENGTH "Scanline strength" 0.28 0.0 0.75 0.01
#ifdef VERTEX
attribute vec4 VertexCoord;
attribute vec2 TexCoord;
uniform mat4 MVPMatrix;
varying vec2 uv;
void main() { gl_Position = MVPMatrix * VertexCoord; uv = TexCoord; }
#elif defined(FRAGMENT)
precision highp float;
varying vec2 uv;
uniform sampler2D Texture;
uniform vec2 InputSize;
uniform vec2 OutputSize;
uniform float STRENGTH;
void main() {
    float rows = min(InputSize.y, OutputSize.y / 2.0);
    float line = .5 + .5 * cos(6.2831853 * (gl_FragCoord.y - .5) * rows / OutputSize.y);
    float fade = smoothstep(1.0, 2.5, OutputSize.y / rows);
    gl_FragColor = vec4(texture2D(Texture, uv).rgb * (1.0 - line * STRENGTH * fade), 1.0);
}
#endif
