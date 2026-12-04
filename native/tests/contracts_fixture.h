// SPDX-License-Identifier: Apache-2.0
// Authored test selectors, passed as one byte of synthetic content. No game ROM is used.
#pragma once

enum retros_contract_scenario {
    RETROS_CONTRACT_ABSENT_RTC = 0,
    RETROS_CONTRACT_OVERSIZED_ABSENT_RTC = 1,
    RETROS_CONTRACT_NULL_SAVE_RAM = 2,
    RETROS_CONTRACT_PRESENT_RTC = 3,
    RETROS_CONTRACT_OVERSIZED_SAVE_RAM = 4,
    RETROS_CONTRACT_GPU_LIFETIME = 5
};

enum {
    RETROS_CONTRACT_RAM_BYTES = 16,
    RETROS_CONTRACT_RTC_BYTES = 8,
    RETROS_CONTRACT_ABSENT_RTC_BYTES = 24
};
