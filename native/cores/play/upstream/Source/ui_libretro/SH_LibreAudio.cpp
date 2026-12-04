#include "SH_LibreAudio.h"
#include "ext/libretro.h"
#include <algorithm>
#include <mutex>

extern retro_audio_sample_batch_t g_set_audio_sample_batch_cb;

CSoundHandler* CSH_LibreAudio::HandlerFactory()
{
	return new CSH_LibreAudio();
}

void CSH_LibreAudio::Write(int16* buffer, unsigned int sampleCount, unsigned int)
{
	if(!buffer) return;
	sampleCount -= sampleCount % 2;
	std::lock_guard<std::mutex> lock(m_buffer_lock);
	if(sampleCount > MAX_SAMPLES)
	{
		buffer += sampleCount - MAX_SAMPLES;
		sampleCount = MAX_SAMPLES;
	}
	m_buffer.insert(m_buffer.end(), buffer, buffer + sampleCount);
	while(m_buffer.size() > MAX_SAMPLES) m_buffer.pop_front();
}

void CSH_LibreAudio::ProcessBuffer()
{
	std::vector<int16> samples;
	uint64 generation = 0;
	{
		std::lock_guard<std::mutex> lock(m_buffer_lock);
		samples.assign(m_buffer.begin(), m_buffer.end());
		m_buffer.clear();
		generation = m_generation;
	}
	if(samples.empty() || !g_set_audio_sample_batch_cb) return;
	// Do not hold the producer lock while calling the frontend. A callback can
	// consume fewer frames; retain the remainder ahead of newly produced audio.
	const size_t consumed = std::min(samples.size() / 2,
	    g_set_audio_sample_batch_cb(samples.data(), samples.size() / 2)) * 2;
	if(consumed < samples.size())
	{
		std::lock_guard<std::mutex> lock(m_buffer_lock);
		if(generation != m_generation) return;
		m_buffer.insert(m_buffer.begin(), samples.begin() + consumed, samples.end());
		while(m_buffer.size() > MAX_SAMPLES) m_buffer.pop_front();
	}
}

bool CSH_LibreAudio::HasFreeBuffers()
{
	std::lock_guard<std::mutex> lock(m_buffer_lock);
	return m_buffer.size() < MAX_SAMPLES;
}

void CSH_LibreAudio::Reset()
{
	std::lock_guard<std::mutex> lock(m_buffer_lock);
	m_buffer.clear();
	++m_generation;
}

void CSH_LibreAudio::RecycleBuffers()
{
}
