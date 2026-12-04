#pragma once
#define VK_USE_PLATFORM_ANDROID_KHR
#include "hardware_renderer.hpp"
#include "libretro_vulkan.h"
#include "cemu_vulkan_dispatch.hpp"
#include <android/native_window.h>
#include <mutex>

// Cemu renders the TV/GamePad composite into a shared Vulkan image. Keep its
// device alive across HDMI changes; only the Android presentation surface moves.
class CemuVulkanRenderer final : public retros::HardwareRenderer {
public:
    ~CemuVulkanRenderer() override;
    unsigned preferredContext() const override {return RETRO_HW_CONTEXT_VULKAN;}
    bool environment(unsigned cmd,void* data) override;
    bool configure(const retro_hw_render_callback& callback) override;
    void geometry(unsigned,unsigned) override {}
    uintptr_t framebuffer() const override {return 0;}
    retro_proc_address_t procedure(const char* name) const override;
    void present(unsigned width,unsigned height) override;
    uint64_t presentedFrames() const { return presentedFrames_; }
    std::vector<int32_t> preview() override;
    void invalidatePreview() override {frameWidth_=frameHeight_=0;image_={};}
    void surface(ANativeWindow* window);
private:
    CemuVulkanDispatch vk_{};
    void* privateDriver_=nullptr;
    void selectDriver(VkInstanceCreateInfo info);
    VkBuffer readbackBuffer_=VK_NULL_HANDLE;
    VkDeviceMemory readbackMemory_=VK_NULL_HANDLE;
    VkDeviceSize readbackCapacity_=0;
    uint32_t* readbackPixels_=nullptr;
    unsigned windowWidth_=0,windowHeight_=0;
    void releaseReadback();
    void readPixels();
    void presentPixels();
    retro_hw_render_context_negotiation_interface_vulkan negotiation_{};
    retro_hw_render_interface_vulkan iface_{};
    retro_vulkan_image image_{};
    retro_vulkan_context context_{};
    std::mutex queueMutex_;
    unsigned frameWidth_=0,frameHeight_=0;
    uint64_t presentedFrames_=0;
    ANativeWindow* window_=nullptr;
    VkInstance instance_=VK_NULL_HANDLE;
    VkSurfaceKHR surface_=VK_NULL_HANDLE;
    VkSwapchainKHR chain_=VK_NULL_HANDLE;
    std::vector<VkImage> targets_;
    std::vector<VkSemaphore> rendered_;
    VkExtent2D extent_{};
    VkFormat swapchainFormat_ = VK_FORMAT_UNDEFINED;
    bool windowNeedsReadback_ = false;
    VkCommandPool pool_=VK_NULL_HANDLE;
    VkCommandBuffer command_=VK_NULL_HANDLE;
    VkFence fence_=VK_NULL_HANDLE;
    VkSemaphore acquired_=VK_NULL_HANDLE;
    bool pending_=false;
    void wait();
    void dropSurface();
    bool prepareSurface();
    void begin();
    void submit(VkSemaphore acquire=VK_NULL_HANDLE,VkSemaphore signal=VK_NULL_HANDLE);
    void transition(VkImage image,VkImageLayout from,VkImageLayout to);
};
