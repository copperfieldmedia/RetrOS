#include "cemu_vulkan_dispatch.hpp"

bool CemuVulkanDispatch::global(PFN_vkGetInstanceProcAddr loader) {
    vkGetInstanceProcAddr = loader;
    if (!loader) return false;
    vkCreateInstance = reinterpret_cast<PFN_vkCreateInstance>(loader(VK_NULL_HANDLE, "vkCreateInstance"));
    return vkCreateInstance != nullptr;
}

bool CemuVulkanDispatch::instance(VkInstance instance, bool windowSystem) {
#define LOAD(name) if (!(name = reinterpret_cast<PFN_##name>(vkGetInstanceProcAddr(instance, #name)))) return false
    LOAD(vkGetDeviceProcAddr);
    LOAD(vkDestroyInstance);
    LOAD(vkEnumeratePhysicalDevices);
    LOAD(vkGetPhysicalDeviceProperties);
    LOAD(vkGetPhysicalDeviceMemoryProperties);
    if (windowSystem) {
        LOAD(vkCreateAndroidSurfaceKHR);
        LOAD(vkDestroySurfaceKHR);
        LOAD(vkGetPhysicalDeviceSurfaceCapabilitiesKHR);
        LOAD(vkGetPhysicalDeviceSurfaceFormatsKHR);
        LOAD(vkGetPhysicalDeviceSurfaceSupportKHR);
    }
#undef LOAD
    return true;
}

bool CemuVulkanDispatch::device(VkDevice device, bool windowSystem) {
#define LOAD(name) if (!(name = reinterpret_cast<PFN_##name>(vkGetDeviceProcAddr(device, #name)))) return false
    LOAD(vkAllocateCommandBuffers);
    LOAD(vkAllocateMemory);
    LOAD(vkBeginCommandBuffer);
    LOAD(vkBindBufferMemory);
    LOAD(vkCmdBlitImage);
    LOAD(vkCmdCopyImage);
    LOAD(vkCmdCopyImageToBuffer);
    LOAD(vkCmdPipelineBarrier);
    LOAD(vkCreateBuffer);
    LOAD(vkCreateCommandPool);
    LOAD(vkCreateFence);
    LOAD(vkCreateSemaphore);
    LOAD(vkDestroyBuffer);
    LOAD(vkDestroyCommandPool);
    LOAD(vkDestroyDevice);
    LOAD(vkDestroyFence);
    LOAD(vkDestroySemaphore);
    LOAD(vkDeviceWaitIdle);
    LOAD(vkEndCommandBuffer);
    LOAD(vkFreeMemory);
    LOAD(vkGetBufferMemoryRequirements);
    LOAD(vkMapMemory);
    LOAD(vkQueueSubmit);
    LOAD(vkQueueWaitIdle);
    LOAD(vkResetCommandBuffer);
    LOAD(vkResetFences);
    LOAD(vkUnmapMemory);
    LOAD(vkWaitForFences);
    if (windowSystem) {
        LOAD(vkAcquireNextImageKHR);
        LOAD(vkCreateSwapchainKHR);
        LOAD(vkDestroySwapchainKHR);
        LOAD(vkGetSwapchainImagesKHR);
        LOAD(vkQueuePresentKHR);
    }
#undef LOAD
    return true;
}
