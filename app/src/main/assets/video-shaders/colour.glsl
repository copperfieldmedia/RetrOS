// SPDX-License-Identifier: Apache-2.0
#pragma parameter SATURATION "Colour saturation" 1.06 0.0 1.5 0.02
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
uniform float SATURATION;
void main() {
    vec3 c = texture2D(Texture, uv).rgb;
    gl_FragColor = vec4(mix(vec3(dot(c, vec3(.2126,.7152,.0722))), c, SATURATION), 1.0);
}
#endif
