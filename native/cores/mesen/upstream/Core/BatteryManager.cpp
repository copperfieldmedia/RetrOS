#include "stdafx.h"
#include "BatteryManager.h"
#include "VirtualFile.h"
#include "../Utilities/FolderUtilities.h"

void BatteryManager::Initialize(string romName)
{
	_romName = romName;
	_saveEnabled = true;
	_unsupportedHostStorage = false;
	_hostBatteryBytes = 0;
}

string BatteryManager::GetBasePath()
{
	return FolderUtilities::CombinePath(FolderUtilities::GetSaveFolder(), _romName);
}

void BatteryManager::SetSaveEnabled(bool enabled)
{
	_saveEnabled = enabled;
}

void BatteryManager::SetBatteryProvider(shared_ptr<IBatteryProvider> provider)
{
	_provider = provider;
}

void BatteryManager::SetBatteryRecorder(shared_ptr<IBatteryRecorder> recorder)
{
	_recorder = recorder;
}

void BatteryManager::SaveBattery(string extension, uint8_t* data, uint32_t length)
{
#ifdef RETROS_HOST_SAVES
	// RetrOS 2026-11-20: atomic SAVE_RAM persistence belongs to the host.
	return;
#else
	if(!_saveEnabled)
		return;

	//Disable .sav files for libretro
	if(extension == ".sav")
		return;

	ofstream out(GetBasePath() + extension, ios::binary);
	if(out)
		out.write((char*)data, length);
#endif
}

vector<uint8_t> BatteryManager::LoadBattery(string extension)
{
#ifdef RETROS_HOST_SAVES
	// Never read basename-based files behind the host's content identity.
	_unsupportedHostStorage |= extension != ".sav";
	return {};
#else
	shared_ptr<IBatteryProvider> provider = _provider.lock();
	
	vector<uint8_t> batteryData;
	if(provider) {
		//Used by movie player to provider initial state of ram at startup
		batteryData = provider->LoadBattery(extension);
	} else {
		VirtualFile file = GetBasePath() + extension;
		if(file.IsValid()) {
			file.ReadFile(batteryData);
		}
	}

	if(!batteryData.empty()) {
		shared_ptr<IBatteryRecorder> recorder = _recorder.lock();
		if(recorder) {
			//Used by movies to record initial state of battery-backed ram at power on
			recorder->OnLoadBattery(extension, batteryData);
		}
	}

	return batteryData;
#endif
}

void BatteryManager::LoadBattery(string extension, uint8_t* data, uint32_t length)
{
#ifdef RETROS_HOST_SAVES
	_hostBatteryBytes = std::max(_hostBatteryBytes, length);
#endif
	vector<uint8_t> batteryData = LoadBattery(extension);
	memset(data, 0, length);
	memcpy(data, batteryData.data(), std::min((uint32_t)batteryData.size(), length));
}
