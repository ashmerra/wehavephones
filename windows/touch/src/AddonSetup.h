// Reversible, per-install touch mode files, and discovery of the Windows WoW installs.
// The file handling is a port of app/src/wehavephones/java/com/wehavephones/mobile/addons/required/MobileTouchSetup.java:
// the same toc, Mode.lua, ConsolePort journal and Config.wtf CVars, so a WoW folder copied
// between a phone and a PC keeps working with either app.
#pragma once
#include <filesystem>
#include <string>
#include <vector>

namespace touch {

namespace fs = std::filesystem;

struct WowProduct {
    fs::path directory;   // e.g. C:\Program Files (x86)\World of Warcraft\_retail_
    std::string name;     // _retail_
    std::string code;     // product code from .flavor.info, e.g. wow, wowf
    std::string version;  // e.g. 11.2.0.12345
    int interfaceVersion = 0;
};

struct AddonOptions {
    bool enabled = true;
    float scale = 1.5f;
    bool wheel = true;
    float wheelX = -1, wheelY = -1;  // fractions of the game, or outside 0..1 for the default place
    long long launch = 0;            // a new launch replaces wheel positions the addon saved for UI reloads
    float density = 0;               // the overlay's touch density, or 0 for its default; the wheel matches its keys
};

class AddonSetup {
public:
    static constexpr const char* FOLDER = "WeHavePhonesTouch";
    static constexpr float SCALES[6] = {.75f, .9f, 1.1f, 1.25f, 1.5f, 1.75f};
    static constexpr float DEFAULT_SCALE = 1.5f;
    static float normalizeScale(float scale);

    /** The WoW folder from the Blizzard uninstall/registry keys or the default path, or empty. */
    static fs::path findWowRoot();
    /** Every installed game under the WoW folder that has an executable. */
    static std::vector<WowProduct> scan(const fs::path& root);
    /** major * 10000 + minor * 100 + patch, as WowFlavor.interfaceFromVersion. */
    static int interfaceFromVersion(const std::string& version);
    /** Interface version for a product folder when .build.info has none. */
    static int fallbackInterface(const std::string& directoryName);
    /** Whether a WoW client is running. Touch mode files change only while the game is closed. */
    static bool isWowRunning();

    /** Applies touch mode to one product. Call with the game closed. Throws std::runtime_error on conflicts. */
    static void prepare(const fs::path& product, const AddonOptions& options, int interfaceVersion, const std::string& script);

    /** Pure helpers, exposed for the self-test. */
    static std::string setCvar(const std::string& config, const std::string& name, const std::string* value);
    static bool cvarValue(const std::string& config, const std::string& name, std::string& value);
    static std::string modeLua(const AddonOptions& options);
    /**
     * Config.wtf with the interface size from the addon's account journal (its SavedVariables
     * file), where the addon's touch size "1" is still set and the player didn't choose it.
     */
    static std::string restoreSizeCvars(const std::string& config, const std::string& savedVariables);
};

}  // namespace touch
