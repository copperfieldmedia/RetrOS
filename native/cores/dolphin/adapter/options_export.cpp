// SPDX-License-Identifier: GPL-2.0-or-later
// Development catalogue exporter: read the exact compiled ARM64 defaults.
#include <string>
#include <type_traits>
#include <fmt/format.h>
#include <picojson.h>
#include "Core/Config/MainSettings.h"
#include "Core/Config/GraphicsSettings.h"
#include "VideoCommon/VideoConfig.h"
namespace {
template<class T> void append(picojson::array& rows,const Config::Info<T>& info,
                             const char* symbol,const char* type,const char* key) {
    const auto& value=info.GetDefaultValue();
    std::string encoded;
    if constexpr(std::is_enum_v<T>)encoded=fmt::format("{}",static_cast<int>(value));
    else encoded=fmt::format("{}",value);
    rows.emplace_back(picojson::object{{"key",picojson::value(std::string(key))},
        {"symbol",picojson::value(std::string(symbol))},{"cppType",picojson::value(std::string(type))},
        {"default",picojson::value(encoded)}});
}
}
extern "C" __attribute__((visibility("default"))) const char* retros_dolphin_options() {
    static const std::string catalogue=[] {
        picojson::array rows;
#include "options_catalogue.inc"
        return picojson::value(rows).serialize();
    }();
    return catalogue.c_str();
}
