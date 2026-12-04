#include "GSH_OpenGL_Libretro.h"
#include "ext/libretro.h"
#include "Log.h"

#define LOG_NAME "LIBRETRO"

extern int g_res_factor;
extern bool g_widescreen;
extern bool g_accurateBlending;
void ReportPlayFrameRate(unsigned);
extern CGSHandler::PRESENTATION_MODE g_presentation_mode;
extern retro_video_refresh_t g_video_cb;
extern retro_environment_t g_environ_cb;
extern struct retro_hw_render_callback g_hw_render;

CGSH_OpenGL_Libretro::CGSH_OpenGL_Libretro()
    : CGSH_OpenGL(false, g_accurateBlending)
{
}

CGSH_OpenGL_Libretro::~CGSH_OpenGL_Libretro()
{
}

CGSH_OpenGL::FactoryFunction CGSH_OpenGL_Libretro::GetFactoryFunction()
{
	return []() { return new CGSH_OpenGL_Libretro(); };
}

void CGSH_OpenGL_Libretro::InitializeImpl()
{
	fprintf(stderr, "%s\n", __FUNCTION__);

#if defined(USE_GLEW)
	glewExperimental = GL_TRUE;
	auto result = glewInit();
	CLog::GetInstance().Warn(LOG_NAME, "glewInit %d\n", result == GLEW_OK);
	assert(result == GLEW_OK);
	if(result != GLEW_OK)
	{
		fprintf(stderr, "Error: %s\n", glewGetErrorString(result));
		CLog::GetInstance().Warn(LOG_NAME, "Error: %s\n", glewGetErrorString(result));
		return;
	}

#endif

	if(g_hw_render.get_current_framebuffer)
		m_presentFramebuffer = g_hw_render.get_current_framebuffer();

	UpdatePresentationImpl();

	CGSH_OpenGL::InitializeImpl();
}

void CGSH_OpenGL_Libretro::UpdatePresentation()
{
	SendGSCall([this]() { UpdatePresentationImpl(); });
}

void CGSH_OpenGL_Libretro::UpdatePresentationImpl()
{
	PRESENTATION_PARAMS presentationParams;
	presentationParams.mode = g_presentation_mode;
	presentationParams.windowWidth = GetCrtWidth() * g_res_factor;
	presentationParams.windowHeight = (g_widescreen ? GetCrtWidth() * 9 / 16 : GetCrtHeight()) * g_res_factor;
	retro_game_geometry geometry{presentationParams.windowWidth,presentationParams.windowHeight,
		std::max(presentationParams.windowWidth,640u*unsigned(g_res_factor)),
		std::max(presentationParams.windowHeight,576u*unsigned(g_res_factor)),g_widescreen ? 16.f/9.f : 4.f/3.f};
	g_environ_cb(RETRO_ENVIRONMENT_SET_GEOMETRY,&geometry);

	SetPresentationParams(presentationParams);
	NotifyPreferencesChanged();
}

void CGSH_OpenGL_Libretro::FlushMailBox()
{
	bool isFlushed = false;
	SendGSCall([&]() {
		isFlushed = true;
		m_flipped = true;
	},
	           true);
	while(!isFlushed)
	{
		// Wait for flush to complete
		ProcessSingleFrame();
	}
}

void CGSH_OpenGL_Libretro::Reset()
{
	FlushMailBox();
	ResetBase();
	CGSH_OpenGL::ReleaseImpl();
	InitializeImpl();
}

void CGSH_OpenGL_Libretro::Release()
{
	FlushMailBox();
	ResetBase();
	CGSH_OpenGL::ReleaseImpl();
}

void CGSH_OpenGL_Libretro::FlipImpl(const DISPLAY_INFO& dispInfo)
{
	CLog::GetInstance().Print(LOG_NAME, "%s\n", __FUNCTION__);

	ReportPlayFrameRate(GetCrtFrameRate());
	const auto height = (g_widescreen ? GetCrtWidth() * 9 / 16 : GetCrtHeight()) * g_res_factor;
	if(m_presentationParams.windowWidth != GetCrtWidth() * g_res_factor || m_presentationParams.windowHeight != height)
		UpdatePresentationImpl();
	if(g_hw_render.get_current_framebuffer)
		m_presentFramebuffer = g_hw_render.get_current_framebuffer();
	else
		return;

	CGSH_OpenGL::FlipImpl(dispInfo);
}

void CGSH_OpenGL_Libretro::PresentBackbuffer()
{
	CLog::GetInstance().Print(LOG_NAME, "%s\n", __FUNCTION__);

	if(g_video_cb)
		g_video_cb(RETRO_HW_FRAME_BUFFER_VALID, m_presentationParams.windowWidth, m_presentationParams.windowHeight, 0);
}

// One retro_run represents one emulated vertical blank, even when a 30 FPS
// game leaves the 60 Hz scanout unchanged. Keep audio and input on that clock.
void CGSH_OpenGL_Libretro::RepeatFrame()
{
	ReportPlayFrameRate(GetCrtFrameRate());
	if(g_video_cb) g_video_cb(nullptr, m_presentationParams.windowWidth, m_presentationParams.windowHeight, 0);
	m_flipped = true;
}
