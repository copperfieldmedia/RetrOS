// SPDX-License-Identifier: GPL-2.0-or-later
#pragma once
#include <algorithm>
#include <array>
#include <optional>
#include <string_view>

namespace retros {
struct WiiInput {
    unsigned buttons;
    std::array<int,4> axes;
    std::array<float,2> triggers;
    bool sideways, pointerTouch;
    double pointerX, pointerY;

    std::optional<double> operator()(std::string_view group, std::string_view key, unsigned extension) const {
        auto pressed=[this](unsigned bit){return buttons&(1u<<bit)?1.0:0.0;};
        if(group=="Buttons") {
            if(extension==1) {
                if(key=="C")return pressed(10);
                if(key=="Z")return std::max(pressed(12),double(triggers[0]));
                return std::nullopt;
            }
            if(key=="A")return std::max(pressed(sideways?9:8),extension==0 && pointerTouch?1.0:0.0);
            if(key=="B")return extension==0?std::max(pressed(sideways?1:0),double(triggers[1])):pressed(0);
            if(key=="1")return pressed(sideways?0:9);if(key=="2")return pressed(sideways?8:1);
            if(key=="X")return pressed(9);if(key=="Y")return pressed(1);
            if(key=="ZL")return pressed(12);if(key=="ZR")return pressed(13);
            if(key=="+")return pressed(3);if(key=="-")return pressed(2);
            if(key=="Home")return extension==2?pressed(14):pressed(11);
        }
        if(group=="D-Pad") {
            if(key=="Up")return pressed(4);if(key=="Down")return pressed(5);
            if(key=="Left")return pressed(6);if(key=="Right")return pressed(7);
        }
        if(group=="IR") {if(key=="X")return pointerX;if(key=="Y")return -pointerY;}
        if(group=="Stick" || group=="Left Stick" || group=="Right Stick") {
            const unsigned offset=group=="Right Stick"?2:0;
            if(key=="X")return axes[offset]/32767.0;
            if(key=="Y")return -axes[offset+1]/32767.0;
        }
        if(group=="Triggers") {
            if(key=="L" || key=="L-Analog")return std::max(pressed(10),double(triggers[0]));
            if(key=="R" || key=="R-Analog")return std::max(pressed(11),double(triggers[1]));
        }
        // Dolphin has already synthesized gravity, shake and tilt for IMU inputs.
        // An absent override preserves those values; zero would erase motion.
        return std::nullopt;
    }
};
}
