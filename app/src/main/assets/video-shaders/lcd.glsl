// SPDX-License-Identifier: Apache-2.0
#pragma parameter GRID "Grid strength" 0.32 0.0 0.8 0.01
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
uniform float GRID;
void main() {
    vec2 cells = min(InputSize, OutputSize / 3.0);
    vec2 edge = abs(fract((gl_FragCoord.xy - .5) * cells / OutputSize) - .5) * 2.0;
    float mask = smoothstep(.70, 1.0, max(edge.x,edge.y));
    float fade = smoothstep(1.0, 3.0, min(OutputSize.x/cells.x,OutputSize.y/cells.y));
    gl_FragColor = vec4(texture2D(Texture,uv).rgb * (1.0-mask*GRID*fade),1.0);
}
#endif
