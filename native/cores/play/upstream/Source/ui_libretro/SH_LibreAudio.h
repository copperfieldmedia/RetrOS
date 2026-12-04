#pragma once

#include "sound/SoundHandler.h"

#include <deque>
#include <vector>
#include <mutex>

class CSH_LibreAudio : public CSoundHandler
{
public:
	CSH_LibreAudio() = default;

	static CSoundHandler* HandlerFactory();

	void Reset() override;
	void Write(int16*, unsigned int, unsigned int) override;
	bool HasFreeBuffers() override;
	void RecycleBuffers() override;

	void ProcessBuffer();

private:
	// Stereo samples, bounded to 250 ms so a stalled frontend cannot accumulate
	// unbounded latency. The VM produces audio on a different thread.
	static constexpr size_t MAX_SAMPLES = (44100 / 4) * 2;
	std::deque<int16> m_buffer;
	uint64 m_generation = 0;
	std::mutex m_buffer_lock;
};
