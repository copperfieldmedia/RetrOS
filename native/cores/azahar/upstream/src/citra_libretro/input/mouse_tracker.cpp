// Copyright 2026 Citra Emulator Project / Azahar Emulator Project
// Licensed under GPLv2 or any later version
// Refer to the misc/licenses/gplv2.txt file included.

#include <algorithm>
#include <chrono>
#include <cmath>
#include <memory>

#include "citra_libretro/core_settings.h"
#include "citra_libretro/environment.h"
#include "citra_libretro/input/mouse_tracker.h"
#include "common/settings.h"
#include "core/frontend/framebuffer_layout.h"

#ifdef ENABLE_OPENGL
#include <glad/glad.h>
#endif

#ifdef ENABLE_VULKAN
#include "core/core.h"
#include "video_core/gpu.h"
#include "video_core/renderer_vulkan/renderer_vulkan.h"
#endif

namespace LibRetro {

namespace Input {

MouseTracker::MouseTracker() {
    // Create renderer-specific cursor renderer based on current graphics API
    cursor_renderer = nullptr;
    switch (Settings::values.graphics_api.GetValue()) {
    case Settings::GraphicsAPI::OpenGL:
#ifdef ENABLE_OPENGL
        cursor_renderer = std::make_unique<OpenGLCursorRenderer>();
#endif
        break;
    case Settings::GraphicsAPI::Vulkan:
#ifdef ENABLE_VULKAN
        cursor_renderer = std::make_unique<VulkanCursorRenderer>();
#endif
        break;
    case Settings::GraphicsAPI::Software:
        cursor_renderer = std::make_unique<SoftwareCursorRenderer>();
        break;
    }

    last_moved = std::chrono::steady_clock::now() - std::chrono::seconds(5);
}

MouseTracker::~MouseTracker() = default;

void MouseTracker::OnMouseMove(int deltaX, int deltaY) {
    x += deltaX;
    y += deltaY;
}

void MouseTracker::Restrict(int minX, int minY, int maxX, int maxY) {
    x = std::clamp(x, minX, maxX);
    y = std::clamp(y, minY, maxY);
}

void MouseTracker::Update(int bufferWidth, int bufferHeight,
                          const Layout::FramebufferLayout& layout) {
    bool state = false;
    bool wasMoved = false;
    const auto width = layout.bottom_screen.GetWidth();
    const auto height = layout.bottom_screen.GetHeight();
    if (!layout.bottom_screen_enabled || !width || !height) {
        isPressed = false;
        framebuffer_layout = layout;
        return;
    }
    if (!framebuffer_layout.bottom_screen_enabled || framebuffer_layout.bottom_screen.GetWidth() != width ||
        framebuffer_layout.bottom_screen.GetHeight() != height) {
        x = static_cast<int>(width / 2);
        y = static_cast<int>(height / 2);
        isPressed = false;
    }

    if (LibRetro::settings.enable_mouse_touchscreen) {
        state |= LibRetro::CheckInput(0, RETRO_DEVICE_MOUSE, 0, RETRO_DEVICE_ID_MOUSE_LEFT);
    }

    if (LibRetro::settings.enable_touch_touchscreen) {
        state |= LibRetro::CheckInput(0, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_PRESSED);
    }

    if (state == true) {
        auto pointerX = LibRetro::CheckInput(0, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_X);
        auto pointerY = LibRetro::CheckInput(0, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_Y);
        auto newX = static_cast<int>((pointerX + 0x7fff) / (float)(0x7fff * 2) * bufferWidth);
        auto newY = static_cast<int>((pointerY + 0x7fff) / (float)(0x7fff * 2) * bufferHeight);

        bool covered_by_tile = false;
        if (settings.picture_in_picture && Settings::values.swap_screen.GetValue()) {
            auto tile = layout;
            tile.bottom_screen = layout.top_screen;
            tile.cardboard.bottom_screen_right_eye = layout.cardboard.top_screen_right_eye;
            covered_by_tile = tile.IsWithinTouchscreen(newX, newY);
        }
        if (!covered_by_tile && (layout.IsWithinTouchscreen(newX, newY) || isPressed)) {
            wasMoved = !isPressed || newX != lastMouseX || newY != lastMouseY;
            lastMouseX = newX;
            lastMouseY = newY;
            // Zero on both libretro axes is a valid press in the centre of the viewport.
            x = std::clamp(newX, static_cast<int>(layout.bottom_screen.left),
                           static_cast<int>(layout.bottom_screen.right) - 1) - layout.bottom_screen.left;
            y = std::clamp(newY, static_cast<int>(layout.bottom_screen.top),
                           static_cast<int>(layout.bottom_screen.bottom) - 1) - layout.bottom_screen.top;
        } else {
            state = false;
        }
    }

    if (LibRetro::settings.analog_function != LibRetro::CStickFunction::CStick) {
        // Check right analog input
        state |= LibRetro::CheckInput(0, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_R3);

        // TODO: Provide config option for ratios here
        auto widthSpeed = (layout.bottom_screen.GetWidth() / 20.0);
        auto heightSpeed = (layout.bottom_screen.GetHeight() / 20.0);

        // Use controller movement
        float controllerX =
            ((float)LibRetro::CheckInput(0, RETRO_DEVICE_ANALOG, RETRO_DEVICE_INDEX_ANALOG_RIGHT,
                                         RETRO_DEVICE_ID_ANALOG_X) /
             INT16_MAX);
        float controllerY =
            ((float)LibRetro::CheckInput(0, RETRO_DEVICE_ANALOG, RETRO_DEVICE_INDEX_ANALOG_RIGHT,
                                         RETRO_DEVICE_ID_ANALOG_Y) /
             INT16_MAX);

        // Deadzone the controller inputs
        float magnitudeX = std::abs(controllerX);
        float magnitudeY = std::abs(controllerY);

        if (magnitudeX < LibRetro::settings.analog_deadzone) {
            controllerX = 0;
        }
        if (magnitudeY < LibRetro::settings.analog_deadzone) {
            controllerY = 0;
        }

        if (controllerX != 0 || controllerY != 0) {
            wasMoved = true;
        }

        auto step = [](float axis, double speed) -> int {
            if (axis == 0) return 0;
            return static_cast<int>(std::copysign(std::max(1.0, std::round(std::abs(axis) * speed)), axis));
        };
        OnMouseMove(step(controllerX, widthSpeed), step(controllerY, heightSpeed));
    }

    Restrict(0, 0, layout.bottom_screen.GetWidth() - 1, layout.bottom_screen.GetHeight() - 1);

    // Store as bottom-screen-local pixel coordinates
    projectedX = static_cast<float>(x);
    projectedY = static_cast<float>(y);

    isPressed = state;

    if (wasMoved) {
        last_moved = std::chrono::steady_clock::now();
    }

    this->framebuffer_layout = layout;
}

void MouseTracker::Render(int bufferWidth, int bufferHeight, void* framebuffer_data) {
    if (GetCursorInfo().visible == false) {
        return;
    }

    // Delegate to renderer-specific implementation.
    // Convert from bottom-screen-local to layout-absolute for the legacy renderers.
    if (cursor_renderer) {
        const float abs_x = framebuffer_layout.bottom_screen.left + projectedX;
        const float abs_y = framebuffer_layout.bottom_screen.top + projectedY;
        const float ratio =
            static_cast<float>(framebuffer_layout.bottom_screen.GetHeight()) / 30.0f;
        cursor_renderer->Render(bufferWidth, bufferHeight, abs_x, abs_y, ratio, framebuffer_layout,
                                framebuffer_data);
    }
}

Frontend::EmuWindow::CursorInfo MouseTracker::GetCursorInfo() {
    if (!framebuffer_layout.bottom_screen_enabled || !framebuffer_layout.bottom_screen.GetWidth())
        return {};
    bool visible = true;
    auto current = std::chrono::steady_clock::now();
    uint64_t since_last_moved =
        std::chrono::duration_cast<std::chrono::seconds>(current - last_moved).count();
    constexpr auto timeout_secs = 4; // TODO: Make this configurable maybe? -OS
    if (LibRetro::settings.enable_touch_pointer_timeout && since_last_moved >= timeout_secs) {
        visible = false;
    }
    return {visible, projectedX, projectedY};
}

#ifdef ENABLE_OPENGL
// OpenGL-specific cursor renderer implementation
OpenGLCursorRenderer::OpenGLCursorRenderer() {
    const std::string precision = Settings::values.use_gles ? "precision highp float;\n" : "";
    const auto vertex = precision + R"(
        uniform vec4 bounds;
        void main() {
            vec2 corner = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1));
            gl_Position = vec4(mix(bounds.xy, bounds.zw, corner), 0.0, 1.0);
        }
    )";
    const auto fragment = precision + R"(
        uniform vec4 cursor;
        out vec4 color;
        void main() {
            vec2 distance = abs(gl_FragCoord.xy - cursor.xy);
            float along = max(distance.x, distance.y);
            float across = min(distance.x, distance.y);
            if (along > cursor.z + 1.0 || across > cursor.w + 1.0) discard;
            float ink = along <= cursor.z && across <= cursor.w ? 1.0 : 0.04;
            color = vec4(vec3(ink), 1.0);
        }
    )";
    vao.Create();
    shader.Create(vertex, fragment);
    bounds_uniform = glGetUniformLocation(shader.handle, "bounds");
    cursor_uniform = glGetUniformLocation(shader.handle, "cursor");
}

OpenGLCursorRenderer::~OpenGLCursorRenderer() = default;

void OpenGLCursorRenderer::Render(int bufferWidth, int bufferHeight, float projectedX,
                                  float projectedY, float renderRatio,
                                  const Layout::FramebufferLayout& layout, void* framebuffer_data) {
    // Draw directly into the composed image so shaders and HDMI use the same cursor.
    const auto& rect = layout.bottom_screen;
    float radius = std::max(5.0f, renderRatio);
    float extent = radius + 2.0f;
    float x = std::floor(projectedX) + 0.5f;
    float y = bufferHeight - std::floor(projectedY) - 0.5f;
    auto ndc_x = [&](float px) { return 2.0f * px / bufferWidth - 1.0f; };
    auto ndc_y = [&](float py) { return 2.0f * py / bufferHeight - 1.0f; };
    glDisable(GL_BLEND);
    glUseProgram(shader.handle);
    glBindVertexArray(vao.handle);
    glUniform4f(bounds_uniform,
                ndc_x(std::max<float>(rect.left, x-extent)),
                ndc_y(std::max<float>(bufferHeight-rect.bottom, y-extent)),
                ndc_x(std::min<float>(rect.right, x+extent)),
                ndc_y(std::min<float>(bufferHeight-rect.top, y+extent)));
    glUniform4f(cursor_uniform, x, y, radius, std::max(1.5f, radius/5.0f));
    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
    glBindVertexArray(0);
    glUseProgram(0);
}
#endif

#ifdef ENABLE_VULKAN
// Vulkan cursor is drawn by RendererVulkan::DrawCursor() inside the render pass.
// This class exists only to satisfy the CursorRenderer interface.
VulkanCursorRenderer::VulkanCursorRenderer() = default;
VulkanCursorRenderer::~VulkanCursorRenderer() = default;
void VulkanCursorRenderer::Render(int, int, float, float, float, const Layout::FramebufferLayout&,
                                  void*) {}
#endif

// Software-specific cursor renderer implementation
SoftwareCursorRenderer::SoftwareCursorRenderer() {
    // Software renderer initialization
}

SoftwareCursorRenderer::~SoftwareCursorRenderer() = default;

void SoftwareCursorRenderer::Render(int bufferWidth, int bufferHeight, float projectedX,
                                    float projectedY, float renderRatio,
                                    const Layout::FramebufferLayout& layout,
                                    void* framebuffer_data) {
    if (!framebuffer_data) {
        return; // No framebuffer data available
    }

    const int cx = static_cast<int>(projectedX);
    const int cy = static_cast<int>(projectedY);
    const int radius = std::max(5, static_cast<int>(std::round(renderRatio)));
    const int stroke = std::max(1, radius / 5);
    const int extent = radius + 1;
    const auto& rect = layout.bottom_screen;
    const int left = std::max({0, static_cast<int>(rect.left), cx - extent});
    const int right = std::min({bufferWidth, static_cast<int>(rect.right), cx + extent + 1});
    const int top = std::max({0, static_cast<int>(rect.top), cy - extent});
    const int bottom = std::min({bufferHeight, static_cast<int>(rect.bottom), cy + extent + 1});
    auto* pixels = static_cast<uint32_t*>(framebuffer_data);
    for (int y = top; y < bottom; ++y) {
        for (int x = left; x < right; ++x) {
            const int dx = std::abs(x - cx), dy = std::abs(y - cy);
            const int across = std::min(dx, dy);
            if (across <= stroke + 1) {
                const bool inner = across <= stroke && std::max(dx, dy) <= radius;
                pixels[y * bufferWidth + x] = inner ? 0x00FFFFFF : 0x000A0A0A;
            }
        }
    }
}

} // namespace Input

} // namespace LibRetro
