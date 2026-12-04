package org.retros.console.emulation.catalog

/** Baseline for the tested Find X2 Pro. The remaining settings inherit the core's reviewed schema. */
object NativeDeviceDefaults {
    private val oppo = mapOf(
        "sameboy" to mapOf("sameboy_model" to "Auto", "sameboy_high_pass_filter_mode" to "accurate"),
        "mgba" to mapOf("mgba_frameskip" to "0"),
        "mesen" to mapOf("mesen_overclock" to "None", "mesen_audio_sample_rate" to "48000"),
        "bsnes" to mapOf("bsnes_cpu_overclock" to "100", "bsnes_mode7_supersample" to "OFF"),
        "blastem" to mapOf("blastem_m68k_divider" to "7"),
        "gearsystem" to mapOf("gearsystem_timing" to "Auto", "gearsystem_ym2413" to "Auto"),
        "cemu" to mapOf("cemu_internal_resolution" to "0.75x", "cemu_async_shader_compile" to "enabled"),
        "stella2023" to mapOf("stella_stereo" to "auto"),
        "prosystem" to mapOf("prosystem_color_depth" to "16bit"),
        "beetle-ngp" to emptyMap(), // Its only setting selects a language.
        "geolith" to mapOf("geolith_aspect" to "4:3"),
        "mame" to mapOf("mame_thread_mode" to "enabled", "mame_throttle" to "disabled"),
        "cps2" to mapOf("mame2016_cpu_overclock" to "default"),
        "mupen64plus-next" to mapOf("mupen64plus-cpucore" to "dynamic_recompiler",
            "mupen64plus-rdp-plugin" to "gliden64", "mupen64plus-rsp-plugin" to "hle", "mupen64plus-43screensize" to "640x480"),
        "swanstation" to mapOf("swanstation_CPU_ExecutionMode" to "Recompiler", "swanstation_GPU_Renderer" to "OpenGL",
            "swanstation_GPU_ResolutionScale" to "2", "swanstation_GPU_MSAA" to "1"),
        "ppsspp" to mapOf("ppsspp_cpu_core" to "JIT", "ppsspp_internal_resolution" to "480x272", "ppsspp_auto_frameskip" to "disabled"),
        "flycast" to mapOf("reicast_internal_resolution" to "640x480", "reicast_threaded_rendering" to "enabled"),
        "melonds-ds" to mapOf("melonds_jit_enable" to "enabled", "melonds_jit_fast_memory" to "enabled", "melonds_threaded_renderer" to "enabled"),
        "azahar" to mapOf("citra_use_cpu_jit" to "enabled","citra_graphics_api" to "OpenGL","citra_resolution_factor" to "1","citra_audio_emulation" to "hle"),
        // These match the adapter's base values. Dolphin decides per-title compatibility at boot.
        "dolphin" to mapOf("Main.Core.GFXBackend" to "Vulkan", "Main.Core.CPUCore" to "4", "Main.Core.DSPHLE" to "true",
            "GFX.Settings.InternalResolution" to "1", "GFX.Hardware.VSync" to "false"),
        "play" to mapOf("play_res_multi" to "1x", "play_audio_blocks" to "22",
            "play_ee_clock" to "Game preset", "play_blending" to "Game preset"),
        "armsx2" to mapOf("armsx2_renderer" to "Vulkan", "armsx2_upscale" to "1x", "armsx2_blending_accuracy" to "Basic"),
        "eden" to mapOf("cpu_backend" to "1", "use_asynchronous_gpu_emulation" to "true", "resolution_setup" to "3")
    )

    internal val profiles: Map<String,Map<String,String>> get() = oppo
    private fun tablet(device: String) = device.trim().equals("Teclast/M40 Pro_EEA",ignoreCase=true)
    private fun findX2(device: String) = device.trim().equals("OPPO/CPH2025",ignoreCase=true)
    private val tabletWiiU = mapOf(
        "cemu_internal_resolution" to "0.25x",
        "cemu_zgp_dd87e69818aaab4c" to "enabled",
        "cemu_render_ahead" to "enabled",
        "cemu_bc1_16bit" to "enabled"
    )
    fun label(device: String, core: String?=null) = when {
        findX2(device) -> "OPPO Find X2 Pro"
        tablet(device) && (core==null || core=="cemu") -> "Teclast M40 Pro"
        else -> null
    }
    fun values(core: CoreDescriptor, device: String): Map<String, String> =
        when {
            findX2(device) -> oppo[core.id].orEmpty()
            tablet(device) && core.id=="cemu" -> tabletWiiU
            else -> emptyMap()
        }.filter { (key, value) ->
            core.coreOptions.byKey[key]?.let { it.unavailableReason.isEmpty() && it.accepts(value) } == true
        }
}
