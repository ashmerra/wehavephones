// App settings, the Windows counterpart of the Android WeHavePhonesConfig preferences.
// A plain key=value file, by default %APPDATA%\WeHavePhones\touch-settings.ini.
#pragma once
#include <filesystem>
#include <map>
#include <string>

namespace touch {

class Config {
public:
    explicit Config(std::filesystem::path file);
    static std::filesystem::path defaultPath();

    float getFloat(const std::string& key, float fallback) const;
    bool getBool(const std::string& key, bool fallback) const;
    std::string getString(const std::string& key, const std::string& fallback = "") const;
    void setFloat(const std::string& key, float value);
    void setBool(const std::string& key, bool value);
    void setString(const std::string& key, const std::string& value);
    void remove(const std::string& key);
    const std::filesystem::path& path() const { return file; }

    // The settings shared with the addon preparation.
    bool touchEnabled() const { return getBool("touch_enabled", true); }
    float scale() const;
    bool wheel() const { return getBool("wheel", true); }
    /** The moved wheel, as fractions of the game, or false for its default place. */
    bool wheelPosition(float& x, float& y) const;

private:
    void save() const;
    std::filesystem::path file;
    std::map<std::string, std::string> values;
};

}  // namespace touch
