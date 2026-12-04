#include "cemu_vulkan.hpp"
#include <android/log.h>
#include <algorithm>
#include <array>
#include <cstring>
#include <dlfcn.h>
#include <string_view>
#include <stdexcept>

namespace {
void check(VkResult result,const char* operation) {
    if(result!=VK_SUCCESS)throw std::runtime_error(std::string(operation)+" ("+std::to_string(result)+")");
}
VkImageSubresourceLayers layer(){return {VK_IMAGE_ASPECT_COLOR_BIT,0,0,1};}
}

bool CemuVulkanRenderer::environment(unsigned cmd,void* data) {
    if(!data)return false;
    if(cmd==RETRO_ENVIRONMENT_SET_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE) {
        const auto* n=static_cast<const retro_hw_render_context_negotiation_interface_vulkan*>(data);
        if(n->interface_type!=RETRO_HW_RENDER_CONTEXT_NEGOTIATION_INTERFACE_VULKAN || !n->create_device)return false;
        negotiation_.get_application_info=n->get_application_info;
        negotiation_.create_device=n->create_device;
        return true;
    }
    if(cmd==RETRO_ENVIRONMENT_GET_HW_RENDER_INTERFACE && iface_.device) {
        *static_cast<const retro_hw_render_interface**>(data)=reinterpret_cast<const retro_hw_render_interface*>(&iface_);
        return true;
    }
    return false;
}

bool CemuVulkanRenderer::configure(const retro_hw_render_callback& callback) {
    if(callback.context_type!=RETRO_HW_CONTEXT_VULKAN || !negotiation_.create_device)return false;
    if(iface_.device)return true;
    VkInstanceCreateInfo instanceInfo{};
    instanceInfo.sType = VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO;
    if (negotiation_.get_application_info)
        instanceInfo.pApplicationInfo = negotiation_.get_application_info();
    const char* extensions[] = {VK_KHR_SURFACE_EXTENSION_NAME, VK_KHR_ANDROID_SURFACE_EXTENSION_NAME};
    instanceInfo.enabledExtensionCount = 2;
    instanceInfo.ppEnabledExtensionNames = extensions;
    if (!vk_.global(::vkGetInstanceProcAddr))
        throw std::runtime_error("Android's Vulkan loader is unavailable");
    check(vk_.vkCreateInstance(&instanceInfo, nullptr, &instance_), "Create Wii U Vulkan instance");
    if (!vk_.instance(instance_, true))
        throw std::runtime_error("Android's Vulkan surface functions are unavailable");
    selectDriver(instanceInfo);
    const char* swapchain = VK_KHR_SWAPCHAIN_EXTENSION_NAME;
    VkPhysicalDeviceFeatures features{};
    if (!negotiation_.create_device(&context_, instance_, VK_NULL_HANDLE, VK_NULL_HANDLE, vk_.vkGetInstanceProcAddr,
                                    privateDriver_ ? nullptr : &swapchain, privateDriver_ ? 0 : 1, nullptr, 0, &features))
        throw std::runtime_error("Cemu could not create a Vulkan device on this GPU");
    if (!vk_.device(context_.device, !privateDriver_))
        throw std::runtime_error("The Wii U Vulkan device has incomplete rendering functions");
    iface_.interface_type=RETRO_HW_RENDER_INTERFACE_VULKAN;
    iface_.interface_version=RETRO_HW_RENDER_INTERFACE_VULKAN_VERSION;
    iface_.instance=instance_;iface_.gpu=context_.gpu;iface_.device=context_.device;
    iface_.queue=context_.queue;iface_.queue_index=context_.queue_family_index;iface_.handle=this;
    iface_.get_instance_proc_addr=vk_.vkGetInstanceProcAddr;iface_.get_device_proc_addr=vk_.vkGetDeviceProcAddr;
    // The pinned Cemu core submits its commands on this queue before handing
    // over its image, without a cross-queue semaphore or deferred commands.
    iface_.set_image=[](void* h,const retro_vulkan_image* image,uint32_t,const VkSemaphore*,uint32_t) {
        static_cast<CemuVulkanRenderer*>(h)->image_=image?*image:retro_vulkan_image{};
    };
    iface_.get_sync_index=[](void*)->uint32_t{return 0;};
    iface_.get_sync_index_mask=[](void*)->uint32_t{return 1;};
    iface_.wait_sync_index=[](void* h){static_cast<CemuVulkanRenderer*>(h)->wait();};
    iface_.lock_queue=[](void* h){static_cast<CemuVulkanRenderer*>(h)->queueMutex_.lock();};
    iface_.unlock_queue=[](void* h){static_cast<CemuVulkanRenderer*>(h)->queueMutex_.unlock();};
    VkCommandPoolCreateInfo pool{}; pool.sType=VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO;
    pool.queueFamilyIndex=iface_.queue_index;pool.flags=VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT;
    check(vk_.vkCreateCommandPool(context_.device,&pool,nullptr,&pool_),"Create presentation command pool");
    VkCommandBufferAllocateInfo alloc{};alloc.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO;
    alloc.commandPool=pool_;alloc.level=VK_COMMAND_BUFFER_LEVEL_PRIMARY;alloc.commandBufferCount=1;
    check(vk_.vkAllocateCommandBuffers(context_.device,&alloc,&command_),"Allocate presentation commands");
    VkFenceCreateInfo fence{};fence.sType=VK_STRUCTURE_TYPE_FENCE_CREATE_INFO;
    check(vk_.vkCreateFence(context_.device,&fence,nullptr,&fence_),"Create presentation fence");
    VkSemaphoreCreateInfo sem{};sem.sType=VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
    check(vk_.vkCreateSemaphore(context_.device,&sem,nullptr,&acquired_),"Create presentation semaphore");
    return true;
}

void CemuVulkanRenderer::selectDriver(VkInstanceCreateInfo info) {
    uint32_t count = 0;
    if (vk_.vkEnumeratePhysicalDevices(instance_, &count, nullptr) != VK_SUCCESS || count == 0) return;
    std::vector<VkPhysicalDevice> gpus(count);
    if (vk_.vkEnumeratePhysicalDevices(instance_, &count, gpus.data()) != VK_SUCCESS) return;
    VkPhysicalDeviceProperties props{};
    vk_.vkGetPhysicalDeviceProperties(gpus.front(), &props);
    if (props.vendorID != 0x5143 || std::string_view(props.deviceName).find("650") == std::string_view::npos) return;

    void* library = dlopen("libretros_turnip.so", RTLD_NOW | RTLD_LOCAL);
    if (!library) return;
    auto loader = reinterpret_cast<PFN_vkGetInstanceProcAddr>(dlsym(library, "vk_icdGetInstanceProcAddr"));
    using Negotiate = VkResult (*)(uint32_t*);
    auto negotiate = reinterpret_cast<Negotiate>(dlsym(library, "vk_icdNegotiateLoaderICDInterfaceVersion"));
    uint32_t version = 5;
    CemuVulkanDispatch candidate;
    VkInstance instance = VK_NULL_HANDLE;
    info.enabledExtensionCount = 0;
    info.ppEnabledExtensionNames = nullptr;
    if ((!negotiate || negotiate(&version) == VK_SUCCESS) && candidate.global(loader) &&
        candidate.vkCreateInstance(&info, nullptr, &instance) == VK_SUCCESS &&
        candidate.instance(instance, false)) {
        uint32_t devices = 0;
        if (candidate.vkEnumeratePhysicalDevices(instance, &devices, nullptr) == VK_SUCCESS && devices) {
            vk_.vkDestroyInstance(instance_, nullptr);
            vk_ = candidate;
            instance_ = instance;
            privateDriver_ = library;
            __android_log_print(ANDROID_LOG_INFO, "RetrOS-Cemu", "Using Mesa Turnip for %s", props.deviceName);
            return;
        }
    }
    if (instance && candidate.vkDestroyInstance) candidate.vkDestroyInstance(instance, nullptr);
    dlclose(library);
}

retro_proc_address_t CemuVulkanRenderer::procedure(const char* name) const {
    return reinterpret_cast<retro_proc_address_t>(vk_.vkGetInstanceProcAddr(instance_,name));
}
void CemuVulkanRenderer::wait() {
    if(!pending_)return;
    check(vk_.vkWaitForFences(context_.device,1,&fence_,VK_TRUE,UINT64_MAX),"Wait for Wii U frame");
    pending_=false;
}
void CemuVulkanRenderer::dropSurface() {
    if(chain_) {
        std::lock_guard lock(queueMutex_);
        vk_.vkQueueWaitIdle(context_.queue);pending_=false;
        for(auto sem:rendered_)if(sem)vk_.vkDestroySemaphore(context_.device,sem,nullptr);
        rendered_.clear();targets_.clear();
        vk_.vkDestroySwapchainKHR(context_.device,chain_,nullptr);chain_=VK_NULL_HANDLE;
    }
    if(surface_){vk_.vkDestroySurfaceKHR(instance_,surface_,nullptr);surface_=VK_NULL_HANDLE;}
}
void CemuVulkanRenderer::surface(ANativeWindow* window) {
    if(window_==window){if(window)ANativeWindow_release(window);return;}
    dropSurface();
    if(window_)ANativeWindow_release(window_);
    window_=window;
    windowWidth_=windowHeight_=0;
    windowNeedsReadback_ = false;
}
bool CemuVulkanRenderer::prepareSurface() {
    if(chain_)return true;
    if(!window_)return false;
    VkAndroidSurfaceCreateInfoKHR info{};info.sType=VK_STRUCTURE_TYPE_ANDROID_SURFACE_CREATE_INFO_KHR;info.window=window_;
    if(vk_.vkCreateAndroidSurfaceKHR(instance_,&info,nullptr,&surface_)!=VK_SUCCESS)return false;
    VkBool32 supported=VK_FALSE;vk_.vkGetPhysicalDeviceSurfaceSupportKHR(context_.gpu,iface_.queue_index,surface_,&supported);
    VkSurfaceCapabilitiesKHR caps{};
    if(!supported || vk_.vkGetPhysicalDeviceSurfaceCapabilitiesKHR(context_.gpu,surface_,&caps)!=VK_SUCCESS ||
       !(caps.supportedUsageFlags&VK_IMAGE_USAGE_TRANSFER_DST_BIT)){dropSurface();return false;}
    uint32_t count=0;vk_.vkGetPhysicalDeviceSurfaceFormatsKHR(context_.gpu,surface_,&count,nullptr);
    std::vector<VkSurfaceFormatKHR> formats(count);
    if(!count || vk_.vkGetPhysicalDeviceSurfaceFormatsKHR(context_.gpu,surface_,&count,formats.data())!=VK_SUCCESS){dropSurface();return false;}
    auto format=formats.front();
    for(const auto& f:formats)if(f.format==VK_FORMAT_R8G8B8A8_UNORM){format=f;break;}
    // Cemu supplies an upright, unrotated TV or GamePad image. Android scales the
    // producer buffer to the SurfaceView and applies the actual display rotation.
    if (!(caps.supportedTransforms & VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR)) {
        dropSurface();
        windowNeedsReadback_ = true;
        return false;
    }
    extent_ = {std::clamp(frameWidth_, caps.minImageExtent.width, caps.maxImageExtent.width),
               std::clamp(frameHeight_, caps.minImageExtent.height, caps.maxImageExtent.height)};
    swapchainFormat_ = format.format;
    VkSwapchainCreateInfoKHR ci{};ci.sType=VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR;ci.surface=surface_;
    ci.minImageCount=std::max(caps.minImageCount,2u);if(caps.maxImageCount)ci.minImageCount=std::min(ci.minImageCount,caps.maxImageCount);
    ci.imageFormat=format.format;ci.imageColorSpace=format.colorSpace;ci.imageExtent=extent_;ci.imageArrayLayers=1;
    ci.imageUsage=VK_IMAGE_USAGE_TRANSFER_DST_BIT;ci.imageSharingMode=VK_SHARING_MODE_EXCLUSIVE;
    ci.preTransform=VK_SURFACE_TRANSFORM_IDENTITY_BIT_KHR;
    ci.compositeAlpha=static_cast<VkCompositeAlphaFlagBitsKHR>(caps.supportedCompositeAlpha&(~caps.supportedCompositeAlpha+1));
    ci.presentMode=VK_PRESENT_MODE_FIFO_KHR;ci.clipped=VK_TRUE;
    if(vk_.vkCreateSwapchainKHR(context_.device,&ci,nullptr,&chain_)!=VK_SUCCESS){dropSurface();return false;}
    check(vk_.vkGetSwapchainImagesKHR(context_.device,chain_,&count,nullptr),"Get presentation image count");
    targets_.resize(count);rendered_.resize(count);check(vk_.vkGetSwapchainImagesKHR(context_.device,chain_,&count,targets_.data()),"Get presentation images");
    VkSemaphoreCreateInfo sem{};sem.sType=VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO;
    for(auto& s:rendered_)check(vk_.vkCreateSemaphore(context_.device,&sem,nullptr,&s),"Create image semaphore");
    return true;
}
void CemuVulkanRenderer::begin() {
    wait();check(vk_.vkResetCommandBuffer(command_,0),"Reset presentation commands");
    VkCommandBufferBeginInfo bi{};bi.sType=VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO;bi.flags=VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT;
    check(vk_.vkBeginCommandBuffer(command_,&bi),"Begin presentation commands");
}
void CemuVulkanRenderer::transition(VkImage image,VkImageLayout from,VkImageLayout to) {
    VkImageMemoryBarrier b{};b.sType=VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER;
    b.oldLayout=from;b.newLayout=to;b.image=image;b.subresourceRange={VK_IMAGE_ASPECT_COLOR_BIT,0,1,0,1};
    b.srcQueueFamilyIndex=b.dstQueueFamilyIndex=VK_QUEUE_FAMILY_IGNORED;
    b.srcAccessMask=from==VK_IMAGE_LAYOUT_UNDEFINED?0:VK_ACCESS_MEMORY_READ_BIT|VK_ACCESS_MEMORY_WRITE_BIT;
    b.dstAccessMask=VK_ACCESS_MEMORY_READ_BIT|VK_ACCESS_MEMORY_WRITE_BIT;
    vk_.vkCmdPipelineBarrier(command_,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,VK_PIPELINE_STAGE_ALL_COMMANDS_BIT,0,0,nullptr,0,nullptr,1,&b);
}
void CemuVulkanRenderer::submit(VkSemaphore acquire,VkSemaphore signal) {
    check(vk_.vkEndCommandBuffer(command_),"End presentation commands");
    VkSubmitInfo submitInfo{};submitInfo.sType=VK_STRUCTURE_TYPE_SUBMIT_INFO;
    const VkPipelineStageFlags stage=VK_PIPELINE_STAGE_TRANSFER_BIT;
    if(acquire){submitInfo.waitSemaphoreCount=1;submitInfo.pWaitSemaphores=&acquire;submitInfo.pWaitDstStageMask=&stage;}
    if(signal){submitInfo.signalSemaphoreCount=1;submitInfo.pSignalSemaphores=&signal;}
    submitInfo.commandBufferCount=1;submitInfo.pCommandBuffers=&command_;
    check(vk_.vkResetFences(context_.device,1,&fence_),"Reset presentation fence");
    std::lock_guard lock(queueMutex_);check(vk_.vkQueueSubmit(context_.queue,1,&submitInfo,fence_),"Submit Wii U frame");pending_=true;
}
void CemuVulkanRenderer::present(unsigned width,unsigned height) {
    if(!image_.create_info.image || !width || !height || width>8192 || height>8192)return;
    if (chain_ && (width != frameWidth_ || height != frameHeight_)) dropSurface();
    frameWidth_=width;frameHeight_=height;
    ++presentedFrames_;
    if (privateDriver_ || windowNeedsReadback_) {
        if (window_) presentPixels();
        return;
    }
    if(!prepareSurface())return;
    wait();uint32_t index=0;
    auto result=vk_.vkAcquireNextImageKHR(context_.device,chain_,32000000,acquired_,VK_NULL_HANDLE,&index);
    if(result==VK_TIMEOUT || result==VK_NOT_READY)return;
    if(result==VK_ERROR_OUT_OF_DATE_KHR || result==VK_ERROR_SURFACE_LOST_KHR){dropSurface();return;}
    if(result!=VK_SUBOPTIMAL_KHR)check(result,"Acquire Wii U display image");
    begin();const auto source=image_.create_info.image;
    transition(source,image_.image_layout,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
    transition(targets_[index],VK_IMAGE_LAYOUT_UNDEFINED,VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL);
    if (image_.create_info.format == swapchainFormat_ && width == extent_.width && height == extent_.height) {
        VkImageCopy copy{};
        copy.srcSubresource = copy.dstSubresource = layer();
        copy.extent = {width, height, 1};
        vk_.vkCmdCopyImage(command_, source, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
            targets_[index], VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, &copy);
    } else {
        VkImageBlit blit{};blit.srcSubresource=blit.dstSubresource=layer();
        blit.srcOffsets[1]={static_cast<int32_t>(width),static_cast<int32_t>(height),1};
        blit.dstOffsets[1]={static_cast<int32_t>(extent_.width),static_cast<int32_t>(extent_.height),1};
        vk_.vkCmdBlitImage(command_,source,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,targets_[index],VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,1,&blit,VK_FILTER_LINEAR);
    }
    transition(source,VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,image_.image_layout);
    transition(targets_[index],VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,VK_IMAGE_LAYOUT_PRESENT_SRC_KHR);
    submit(acquired_,rendered_[index]);
    VkPresentInfoKHR pi{};pi.sType=VK_STRUCTURE_TYPE_PRESENT_INFO_KHR;
    pi.waitSemaphoreCount=1;pi.pWaitSemaphores=&rendered_[index];pi.swapchainCount=1;pi.pSwapchains=&chain_;pi.pImageIndices=&index;
    {std::lock_guard lock(queueMutex_);result=vk_.vkQueuePresentKHR(context_.queue,&pi);}
    if(result==VK_ERROR_OUT_OF_DATE_KHR || result==VK_ERROR_SURFACE_LOST_KHR || result==VK_SUBOPTIMAL_KHR)dropSurface();
    else check(result,"Present Wii U display image");
}

void CemuVulkanRenderer::releaseReadback() {
    if (readbackPixels_) vk_.vkUnmapMemory(context_.device, readbackMemory_);
    if (readbackBuffer_) vk_.vkDestroyBuffer(context_.device, readbackBuffer_, nullptr);
    if (readbackMemory_) vk_.vkFreeMemory(context_.device, readbackMemory_, nullptr);
    readbackPixels_ = nullptr;
    readbackMemory_ = VK_NULL_HANDLE;
    readbackBuffer_ = VK_NULL_HANDLE;
    readbackCapacity_ = 0;
}

void CemuVulkanRenderer::readPixels() {
    const VkDeviceSize size = VkDeviceSize(frameWidth_) * frameHeight_ * sizeof(uint32_t);
    if (size > readbackCapacity_) {
        wait();
        releaseReadback();
        VkBufferCreateInfo info{};
        info.sType = VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO;
        info.size = size;
        info.usage = VK_BUFFER_USAGE_TRANSFER_DST_BIT;
        check(vk_.vkCreateBuffer(context_.device, &info, nullptr, &readbackBuffer_), "Create Wii U transfer buffer");
        VkMemoryRequirements req{};
        vk_.vkGetBufferMemoryRequirements(context_.device, readbackBuffer_, &req);
        VkPhysicalDeviceMemoryProperties properties{};
        vk_.vkGetPhysicalDeviceMemoryProperties(context_.gpu, &properties);
        constexpr auto required = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
        uint32_t type = 0;
        while (type < properties.memoryTypeCount &&
               (!(req.memoryTypeBits & (1u << type)) || (properties.memoryTypes[type].propertyFlags & required) != required)) ++type;
        if (type == properties.memoryTypeCount) throw std::runtime_error("No CPU-visible Wii U transfer buffer");
        VkMemoryAllocateInfo alloc{};
        alloc.sType = VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO;
        alloc.allocationSize = req.size;
        alloc.memoryTypeIndex = type;
        check(vk_.vkAllocateMemory(context_.device, &alloc, nullptr, &readbackMemory_), "Allocate Wii U transfer memory");
        check(vk_.vkBindBufferMemory(context_.device, readbackBuffer_, readbackMemory_, 0), "Bind Wii U transfer buffer");
        void* mapped = nullptr;
        check(vk_.vkMapMemory(context_.device, readbackMemory_, 0, size, 0, &mapped), "Map Wii U transfer buffer");
        readbackPixels_ = static_cast<uint32_t*>(mapped);
        readbackCapacity_ = size;
    }
    begin();
    VkBufferImageCopy copy{};
    copy.imageSubresource = layer();
    copy.imageExtent = {frameWidth_, frameHeight_, 1};
    auto src = image_.create_info.image;
    transition(src, image_.image_layout, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL);
    vk_.vkCmdCopyImageToBuffer(command_, src, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, readbackBuffer_, 1, &copy);
    transition(src, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, image_.image_layout);
    VkMemoryBarrier available{};
    available.sType = VK_STRUCTURE_TYPE_MEMORY_BARRIER;
    available.srcAccessMask = VK_ACCESS_TRANSFER_WRITE_BIT;
    available.dstAccessMask = VK_ACCESS_HOST_READ_BIT;
    vk_.vkCmdPipelineBarrier(command_, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_HOST_BIT, 0, 1, &available, 0, nullptr, 0, nullptr);
    submit();
    wait();
}

void CemuVulkanRenderer::presentPixels() {
    if (windowWidth_ != frameWidth_ || windowHeight_ != frameHeight_) {
        if (ANativeWindow_setBuffersGeometry(window_, frameWidth_, frameHeight_, WINDOW_FORMAT_RGBA_8888) != 0) return;
        windowWidth_ = frameWidth_;
        windowHeight_ = frameHeight_;
    }
    readPixels();
    ANativeWindow_Buffer buffer{};
    if (ANativeWindow_lock(window_, &buffer, nullptr) != 0) return;
    if (buffer.bits && buffer.format == WINDOW_FORMAT_RGBA_8888 && buffer.width == int(frameWidth_) &&
        buffer.height == int(frameHeight_) && buffer.stride >= int(frameWidth_)) {
        auto* dest = static_cast<uint32_t*>(buffer.bits);
        if (buffer.stride == int(frameWidth_)) {
            std::memcpy(dest, readbackPixels_, size_t(frameWidth_) * frameHeight_ * sizeof(uint32_t));
        } else {
            for (unsigned y = 0; y < frameHeight_; ++y)
                std::memcpy(dest + size_t(y) * buffer.stride, readbackPixels_ + size_t(y) * frameWidth_, size_t(frameWidth_) * sizeof(uint32_t));
        }
    }
    ANativeWindow_unlockAndPost(window_);
}

std::vector<int32_t> CemuVulkanRenderer::preview() {
    if (!frameWidth_ || !frameHeight_ || !image_.create_info.image) return {};
    readPixels();
    const unsigned w = std::min(frameWidth_, 320u), h = std::max(1u, frameHeight_ * w / frameWidth_);
    std::vector<int32_t> output(2 + size_t(w) * h);
    output[0] = w;
    output[1] = h;
    for (unsigned y = 0; y < h; ++y) for (unsigned x = 0; x < w; ++x) {
        const auto p = readbackPixels_[size_t(y * frameHeight_ / h) * frameWidth_ + x * frameWidth_ / w];
        output[2 + size_t(y) * w + x] = static_cast<int32_t>(0xff000000u | ((p & 255) << 16) | (p & 0xff00) | ((p >> 16) & 255));
    }
    return output;
}
CemuVulkanRenderer::~CemuVulkanRenderer() {
    dropSurface();
    if(window_)ANativeWindow_release(window_);
    if(context_.device && vk_.vkDestroyDevice) {
        if(vk_.vkDeviceWaitIdle)vk_.vkDeviceWaitIdle(context_.device);
        releaseReadback();
        if(acquired_)vk_.vkDestroySemaphore(context_.device,acquired_,nullptr);
        if(fence_)vk_.vkDestroyFence(context_.device,fence_,nullptr);
        if(pool_)vk_.vkDestroyCommandPool(context_.device,pool_,nullptr);
        vk_.vkDestroyDevice(context_.device,nullptr);
    }
    if(instance_ && vk_.vkDestroyInstance)vk_.vkDestroyInstance(instance_,nullptr);
    if(privateDriver_)dlclose(privateDriver_);
}
