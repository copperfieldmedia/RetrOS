#pragma once
#include "stdafx.h"
#include <memory>

class IBatteryProvider
{
public:
	virtual vector<uint8_t> LoadBattery(string extension) = 0;
};

class IBatteryRecorder
{
public:
	virtual void OnLoadBattery(string extension, vector<uint8_t> batteryData) = 0;
};

class BatteryManager
{
private:
	string _romName;
	bool _saveEnabled;
	// RetrOS 2026-11-20: host owns persistent data; reject unexposed stores.
	bool _unsupportedHostStorage = false;
	uint32_t _hostBatteryBytes = 0;
	string GetBasePath();

	std::weak_ptr<IBatteryProvider> _provider;
	std::weak_ptr<IBatteryRecorder> _recorder;

public:
	void Initialize(string romName);
	bool HostCanPersist(uint32_t saveRamBytes) const {
		return !_unsupportedHostStorage && _hostBatteryBytes <= saveRamBytes;
	}

	void SetSaveEnabled(bool enabled);
	
	void SetBatteryProvider(std::shared_ptr<IBatteryProvider> provider);
	void SetBatteryRecorder(std::shared_ptr<IBatteryRecorder> recorder);
	
	void SaveBattery(string extension, uint8_t* data, uint32_t length);
	
	vector<uint8_t> LoadBattery(string extension);
	void LoadBattery(string extension, uint8_t* data, uint32_t length);
};
