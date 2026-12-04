# Wii U Vulkan driver

RetrOS loads Mesa Turnip inside the Wii U session on the Adreno 650. Cemu and its presenter use the same Vulkan dispatch table. The driver renders offscreen and RetrOS posts its pixels to an Android native window. On the system Vulkan path, the Android swapchain uses the guest's image dimensions and identity transform. Android scales and rotates this upright image into the SurfaceView. Both paths present a frame when the guest produces one. [Khronos on Android surface scaling](https://docs.vulkan.org/spec/latest/chapters/VK_KHR_surface/wsi.html#_android_platform) and [Android on pre-rotation](https://developer.android.com/games/optimize/vulkan-prerotation).

The ARM64 library is built from Mesa 26.3.1. The release build and APK audit verify its digest against [the build receipt](provenance.json). The receipt also identifies the source archive and the Android system libraries needed at runtime. The Android build includes the redistribution notices under `assets/notices/cemu/Turnip`.

## Rebuild

Download the Mesa archive named in the receipt and verify its SHA-256. Extract it, enter the source directory, and run `git apply /path/to/headless-android.patch`. The patch selects Mesa's portable fence implementation and omits Android window-system headers for a headless build. It also selects the right Flex output when cross-compiling on Windows.

Install Meson, Ninja, Mako, PyYAML, packaging, a host C compiler, Flex, Bison and glslangValidator 12.2 or later. On Windows, use a Visual Studio native tools prompt with WinFlexBison. Use NDK 28.2.13676358. In the cross file below, replace `NDK_BIN` with the NDK's host-specific LLVM bin directory and add the executable suffix on Windows.

```ini
[binaries]
c = ['NDK_BIN/clang', '--target=aarch64-linux-android28']
cpp = ['NDK_BIN/clang++', '--target=aarch64-linux-android28']
ar = 'NDK_BIN/llvm-ar'
strip = 'NDK_BIN/llvm-strip'
nm = 'NDK_BIN/llvm-nm'
[host_machine]
system = 'android'
cpu_family = 'aarch64'
cpu = 'aarch64'
endian = 'little'
[properties]
needs_exe_wrapper = true
[built-in options]
cpp_link_args = ['-static-libstdc++']
```

```sh
meson setup build --cross-file android-arm64.ini --buildtype release -Dexpat:default_library=static -Dplatforms= -Dvulkan-drivers=freedreno -Dfreedreno-kmds=kgsl -Dgallium-drivers= -Dopengl=false -Dgles1=disabled -Dgles2=disabled -Dgbm=disabled -Degl=disabled -Dglx=disabled -Dlibunwind=disabled -Dllvm=disabled -Dzstd=disabled -Dvideo-codecs= -Dbuild-tests=false
ninja -C build src/freedreno/vulkan/libvulkan_freedreno.so
NDK_BIN/llvm-strip --strip-unneeded build/src/freedreno/vulkan/libvulkan_freedreno.so -o libretros_turnip.so
NDK_BIN/llvm-readelf -d libretros_turnip.so
```

After a driver update, verify the dependency list, test both games through the signed RetrOS build, then replace the bundled library and update its receipt. [Mesa Freedreno documentation](https://docs.mesa3d.org/drivers/freedreno.html)
