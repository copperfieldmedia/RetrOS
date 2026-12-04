#include <jni.h>
#include <glslang/Public/ShaderLang.h>
#include <glslang/Public/ResourceLimits.h>
#include <SPIRV/GlslangToSpv.h>
#include <spirv_glsl.hpp>
#include <stdexcept>
#include <string>
#include <vector>

namespace {
std::string translate(const char* source, bool vertex, unsigned esVersion) {
    static const bool initialized = glslang::InitializeProcess();
    if (!initialized) throw std::runtime_error("Could not initialize the Slang compiler.");
    const auto stage = vertex ? EShLangVertex : EShLangFragment;
    const auto rules = static_cast<EShMessages>(EShMsgVulkanRules | EShMsgSpvRules);
    glslang::TShader shader(stage);
    shader.setStrings(&source, 1);
    shader.setEnvInput(glslang::EShSourceGlsl, stage, glslang::EShClientVulkan, 100);
    shader.setEnvClient(glslang::EShClientVulkan, glslang::EShTargetVulkan_1_0);
    shader.setEnvTarget(glslang::EShTargetSpv, glslang::EShTargetSpv_1_0);
    if (!shader.parse(GetDefaultResources(), 450, false, rules))
        throw std::runtime_error(shader.getInfoLog());
    glslang::TProgram program;
    program.addShader(&shader);
    if (!program.link(rules)) throw std::runtime_error(program.getInfoLog());
    std::vector<unsigned> words;
    glslang::GlslangToSpv(*program.getIntermediate(stage), words);
    spirv_cross::CompilerGLSL compiler(std::move(words));
    auto active = compiler.get_active_interface_variables();
    const auto resources = compiler.get_shader_resources(active);
    compiler.set_enabled_interface_variables(std::move(active));
    if (!resources.storage_images.empty() || !resources.storage_buffers.empty() ||
        !resources.subpass_inputs.empty() || !resources.separate_images.empty() ||
        !resources.separate_samplers.empty())
        throw std::runtime_error("This preset needs resources outside the Slang video interface.");
    auto location = [&](const auto& r) { return compiler.get_decoration(r.id, spv::DecorationLocation); };
    for (const auto& r : resources.stage_inputs) {
        const auto index = location(r);
        if (vertex && index > 1) throw std::runtime_error("Unexpected Slang vertex attribute.");
        compiler.set_name(r.id, vertex ? (index == 0 ? "VertexCoord" : "TexCoord") : "RetrosVary" + std::to_string(index));
    }
    for (const auto& r : resources.stage_outputs) {
        if (!vertex && location(r) != 0) throw std::runtime_error("Multiple colour outputs are unsupported.");
        if (vertex) compiler.set_name(r.id, "RetrosVary" + std::to_string(location(r)));
    }
    for (const auto& r : resources.sampled_images) {
        const auto& image = compiler.get_type(r.type_id).image;
        if (image.dim != spv::Dim2D || image.arrayed || image.ms)
            throw std::runtime_error("This preset requires a non-2D texture.");
        compiler.set_name(r.id, "RetrosTex" + r.name);
    }
    // Plain structs let GLES report each active semantic by name. Distinct block names
    // allow vertex and fragment shaders to lay out their parameters independently.
    const std::string prefix = vertex ? "RetrosVertex" : "RetrosFragment";
    auto block = [&](const auto& r, const char* kind) {
        compiler.set_name(r.id, prefix + kind);
        compiler.set_name(r.base_type_id, prefix + kind + "Data");
    };
    for (const auto& r : resources.uniform_buffers) block(r, "Uniforms");
    for (const auto& r : resources.push_constant_buffers) block(r, "Push");
    auto options = compiler.get_common_options();
    options.es = true;
    options.version = esVersion;
    options.enable_420pack_extension = false;
    options.emit_uniform_buffer_as_plain_uniforms = true;
    options.fragment.default_float_precision = spirv_cross::CompilerGLSL::Options::Highp;
    compiler.set_common_options(options);
    return compiler.compile();
}
}

extern "C" JNIEXPORT jstring JNICALL
Java_org_retros_console_emulation_shaders_SlangCompiler_compile(JNIEnv* env, jobject, jstring input, jboolean vertex, jint version) {
    const char* text = env->GetStringUTFChars(input, nullptr);
    if (!text) return nullptr;
    try {
        const auto output = translate(text, vertex, version);
        env->ReleaseStringUTFChars(input, text);
        return env->NewStringUTF(output.c_str());
    } catch (const std::exception& e) {
        env->ReleaseStringUTFChars(input, text);
        env->ThrowNew(env->FindClass("java/lang/IllegalArgumentException"), std::string(e.what()).substr(0, 650).c_str());
        return nullptr;
    }
}
