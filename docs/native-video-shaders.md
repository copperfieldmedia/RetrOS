# Native video shaders

Open **Pause → Shaders** during a game, or **Settings → Emulation → Shaders** before launch. A preset changes the look of the game picture. The pause menu, touch controls and metrics remain legible above it. **Off** uses the core’s original output surface and is the default on a new installation.

## Choosing an effect

| Preset | What to look for | Availability |
| --- | --- | --- |
| Soft CRT | Scanlines on a television. Adjust the strength and colour saturation independently. | Included |
| LCD pixel grid | Fine gaps between simulated handheld pixels. Adjust the grid strength. | Included |
| Sharp bilinear | Crisp pixel edges when the game image and screen do not scale by a whole number. | Download |
| Sharp bilinear with scanlines | The same scaling treatment with adjustable scanlines. | Download |
| Handheld dots | Shaded LCD cells for handheld games. | Download |
| FXAA | Smoother diagonal edges in 3D games. | Download |
| CRT-Pi | CRT curvature, mask and scanline controls on GPUs with border clamping. | Download |
| Frame blend | Blends the current and previous game frames equally. | Slang download |
| Smart deflicker | Uses five previous frames to distinguish flicker from motion. | Slang download |
| LCD response time | Adjusts the lingering image of a handheld LCD across seven previous frames. | Slang download |
| Motion blur feedback | Blends each new frame with the previous filtered output. The fade is adjustable. | Slang download |
| CRT Easymode / CRT Easymode Halation | Adjustable CRT mask and beam settings, with a five-pass glow variant. | Two Slang downloads |
| Sharp shimmerless | Scales scrolling pixel art at fractional display sizes. | Slang download |
| Seven-frame motion blur | Blends the current frame with seven older inputs. | GLSL download |

Choose **Preset** to activate an installed effect. **Download shaders** installs a complete preset and its dependencies. The download alone leaves the current picture as it was. Each file is verified against its published catalogue hash. After installation it works offline. RetrOS obtains these files from a fixed upstream revision and retains their licence headers. [Catalogue sources](https://github.com/libretro/glsl-shaders/tree/a35069864b4bf30f8c8e740d57206543fb7e745e)

Set **All cores** in Emulation settings for a shared default. A core can override that default, a game can override its core, and **Session** lasts until the running game exits. **Use inherited preset** removes just the shader override at the chosen level. **Restore preset defaults** resets its sliders. These controls also appear under **Core options → Video shaders**. Stop a video recording before changing the active preset.

## What a preset does

In the pause menu, try the controls under **Session**. To keep that exact look, switch the scope to **Game** or **Core** and choose **Save current preset**. You can also choose a persistent scope before editing.

RetroArch’s quick menu loads a preset, exposes its parameters and lets players save scoped overrides. A GLSL preset lists the passes that process the emulator’s completed frame. Each pass can sample a texture, render at a different scale and feed its output to the next pass. PPSSPP likewise separates display effects from the internal resolution used to render a PSP game. RetrOS follows those conventions at its shared video output. [RetroArch shader guide](https://docs.libretro.com/guides/shaders/) · [GLSL format](https://docs.libretro.com/development/shader/glsl-shaders/) · [PPSSPP graphics settings](https://www.ppsspp.org/docs/settings/graphics/)

With a filter active, the emulator renders to an Android `Surface`. A `SurfaceTexture` exposes that frame to the presentation GPU context. RetrOS applies Android’s crop and orientation transform, then renders the selected passes into the game’s existing aspect-correct viewport. The producer can be software, OpenGL or Vulkan. Changes to shader parameters take effect on the next draw. The first picture after enabling a filter while paused may arrive on Resume. The additional GPU work depends on the number and size of the passes and the output resolution. [Android SurfaceTexture](https://developer.android.com/reference/android/graphics/SurfaceTexture)

DuckStation’s renderer likewise passes the original image, each intermediate result and the destination viewport through an ordered chain. RetrOS’s shared Android surface gives all native cores a colour input. Effects that need internal depth, game textures or emulated memory require a different integration with the producing core. [DuckStation post-processing implementation](https://github.com/stenzek/duckstation/blob/master/src/util/postprocessing.cpp)

## Importing an existing preset

Zip the `.slangp` or `.glslp` preset, its `.slang` or `.glsl` passes, included sources and lookup images together, keeping their relative folders. Choose **Import shader ZIP**, then open **Preset**. Simple `#reference` presets need their referenced base preset in the same ZIP. The importer checks dependencies before publishing a pack. A repeated import reuses the installed copy.

The renderer supports modern-style Libretro GLSL on OpenGL ES 3, up to 12 passes, original and earlier-pass inputs, pass aliases, `#pragma parameter`, lookup images that Android can decode, nearest or linear filtering, mipmaps and per-axis source, viewport or absolute scaling. Floating-point and sRGB render targets depend on the GPU. Shader compile or framebuffer errors restore the direct game picture and appear in the shader menu.

For Slang, glslang compiles the vertex and fragment stages to SPIR-V on the device. SPIRV-Cross translates them for its OpenGL ES driver. The renderer binds actual active uniforms, textures, push constants and stage interfaces, including named passes, lookup tables, source and viewport sizes, core aspect, FPS and frame timing. It preserves Slang’s top-left texture coordinates. The compiler library loads when a Slang preset is first activated. [Libretro Slang specification](https://docs.libretro.com/development/shader/slang-shaders/) · [Pinned Slang catalogue](https://github.com/libretro/slang-shaders/tree/5abc83746610d90cced73d6fbe66538a2335fee1)

Previous-frame inputs (`OriginalHistoryN` or GLSL `PrevTexture` / `PrevNTexture`) retain game frames arriving at the presentation surface. Feedback (`PassFeedbackN`, named feedback or GLSL `feedback_pass`) retains the output of a specific pass. Each input frame advances history once. Redrawing a paused frame to change a parameter keeps the same history. Resizing, resetting, loading a state or changing presets starts a fresh history with transparent black. If Android coalesces frames under load, history follows presented frames.

Import limits are 64 MiB per ZIP, 12 passes, 16 previous inputs, 40 parameters, eight lookup images and a 128 MiB GPU texture budget. High resolutions increase the memory cost of each retained frame. GPU format and border-clamp support vary by device. The SDR renderer accepts 8-bit normalized, sRGB and supported floating-point targets. HDR output, integer render targets, compute passes, Cg, emulated memory and depth-buffer effects are outside its supported interface. A driver or resource error restores direct video and appears under Shaders.
