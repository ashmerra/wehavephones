#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include "Config.h"
#include "AddonSetup.h"

#include <windows.h>
#include <shlobj.h>

#include <cstdlib>
#include <fstream>

namespace touch {

namespace fs = std::filesystem;

Config::Config(fs::path file) : file(std::move(file)) {
    std::ifstream in(this->file);
    std::string line;
    while (std::getline(in, line)) {
        if (!line.empty() && line.back() == '\r') line.pop_back();
        if (line.empty() || line[0] == '#' || line[0] == ';') continue;
        size_t equals = line.find('=');
        if (equals == std::string::npos) continue;
        values[line.substr(0, equals)] = line.substr(equals + 1);
    }
}

fs::path Config::defaultPath() {
    PWSTR appData = nullptr;
    fs::path base;
    if (SUCCEEDED(SHGetKnownFolderPath(FOLDERID_RoamingAppData, 0, nullptr, &appData))) base = appData;
    CoTaskMemFree(appData);
    return base / "WeHavePhones" / "touch-settings.ini";
}

float Config::getFloat(const std::string& key, float fallback) const {
    auto it = values.find(key);
    if (it == values.end()) return fallback;
    char* end = nullptr;
    float value = std::strtof(it->second.c_str(), &end);
    return end && *end == 0 && !it->second.empty() ? value : fallback;
}

bool Config::getBool(const std::string& key, bool fallback) const {
    auto it = values.find(key);
    if (it == values.end()) return fallback;
    return it->second == "true" || it->second == "1";
}

std::string Config::getString(const std::string& key, const std::string& fallback) const {
    auto it = values.find(key);
    return it == values.end() ? fallback : it->second;
}

void Config::setFloat(const std::string& key, float value) {
    char buffer[32];
    snprintf(buffer, sizeof buffer, "%.6g", value);
    values[key] = buffer;
    save();
}

void Config::setBool(const std::string& key, bool value) {
    values[key] = value ? "true" : "false";
    save();
}

void Config::setString(const std::string& key, const std::string& value) {
    values[key] = value;
    save();
}

void Config::remove(const std::string& key) {
    if (values.erase(key)) save();
}

float Config::scale() const {
    return AddonSetup::normalizeScale(getFloat("scale", AddonSetup::DEFAULT_SCALE));
}

bool Config::wheelPosition(float& x, float& y) const {
    x = getFloat("wheel_x", -1);
    y = getFloat("wheel_y", -1);
    return x >= 0 && x <= 1 && y >= 0 && y <= 1;
}

void Config::save() const {
    std::error_code error;
    fs::create_directories(file.parent_path(), error);
    fs::path tmp = file;
    tmp += ".tmp";
    {
        std::ofstream out(tmp, std::ios::trunc);
        out << "# WeHavePhones Touch for Windows. Edit while the app is closed.\n";
        for (auto& entry : values) out << entry.first << '=' << entry.second << '\n';
    }
    MoveFileExW(tmp.c_str(), file.c_str(), MOVEFILE_REPLACE_EXISTING);
}

}  // namespace touch
