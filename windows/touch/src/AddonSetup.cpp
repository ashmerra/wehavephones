#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include "AddonSetup.h"

#include <windows.h>
#include <tlhelp32.h>

#include <algorithm>
#include <cctype>
#include <charconv>
#include <cstdio>
#include <fstream>
#include <map>
#include <set>
#include <sstream>
#include <stdexcept>

namespace touch {

static const char* STATE = "WTF/.wehavephones-touch-consoleport";
/** Original values of CONTROLLER_OFF, one name=value or bare absent name per line. */
static const char* CVARS = "WTF/.wehavephones-touch-cvars";
static const char* DISABLED = ".disabled";
/** Turned off in Config.wtf before launch, so the game starts in mouse mode. */
static const char* CONTROLLER_OFF[][2] = {{"GamePadEnable", "0"}, {"InputDeviceInterfaceStyle", "0"}};

static std::string lower(std::string text) {
    std::transform(text.begin(), text.end(), text.begin(), [](unsigned char c) { return (char)std::tolower(c); });
    return text;
}

static bool readFile(const fs::path& path, std::string& out) {
    std::ifstream in(path, std::ios::binary);
    if (!in) return false;
    std::ostringstream buffer;
    buffer << in.rdbuf();
    out = buffer.str();
    return true;
}

/** Atomic replace, skipped when the content is unchanged, like MobileTouchSetup.write. */
static void writeFile(const fs::path& target, const std::string& bytes) {
    std::string existing;
    if (fs::is_regular_file(target) && readFile(target, existing) && existing == bytes) return;
    fs::create_directories(target.parent_path());
    fs::path tmp = target;
    tmp += ".tmp";
    {
        std::ofstream out(tmp, std::ios::binary | std::ios::trunc);
        if (!out) throw std::runtime_error("Cannot write " + tmp.u8string());
        out.write(bytes.data(), (std::streamsize)bytes.size());
        if (!out) throw std::runtime_error("Cannot write " + tmp.u8string());
    }
    if (!MoveFileExW(tmp.c_str(), target.c_str(), MOVEFILE_REPLACE_EXISTING | MOVEFILE_WRITE_THROUGH))
        throw std::runtime_error("Cannot replace " + target.u8string());
}

static std::vector<std::string> splitLines(const std::string& text) {
    std::vector<std::string> lines;
    std::string line;
    for (size_t i = 0; i < text.size(); i++) {
        char c = text[i];
        if (c == '\r' || c == '\n') {
            lines.push_back(line);
            line.clear();
            if (c == '\r' && i + 1 < text.size() && text[i + 1] == '\n') i++;
        } else line += c;
    }
    // Java's split drops trailing empty strings.
    lines.push_back(line);
    while (!lines.empty() && lines.back().empty()) lines.pop_back();
    return lines;
}

static std::string trim(const std::string& text) {
    size_t a = text.find_first_not_of(" \t"), b = text.find_last_not_of(" \t");
    return a == std::string::npos ? "" : text.substr(a, b - a + 1);
}

static bool isController(const std::string& name) {
    std::string l = lower(name);
    return l == "consoleport" || l.rfind("consoleport_", 0) == 0 || l == "wehavephonescontrollersetup";
}

static bool isControllerCvar(const std::string& name) {
    for (auto& cvar : CONTROLLER_OFF) if (name == cvar[0]) return true;
    return false;
}

static bool cvarName(const std::string& line, std::string& name) {
    std::string trimmed = trim(line);
    if (trimmed.size() < 4 || lower(trimmed.substr(0, 4)) != "set ") return false;
    std::string rest = trim(trimmed.substr(4));
    size_t space = rest.find(' ');
    name = space != std::string::npos && space > 0 ? rest.substr(0, space) : rest;
    return true;
}

float AddonSetup::normalizeScale(float scale) {
    for (float offered : SCALES) if (scale == offered) return scale;
    return DEFAULT_SCALE;
}

std::string AddonSetup::setCvar(const std::string& config, const std::string& name, const std::string* value) {
    std::string newline = config.find("\r\n") != std::string::npos ? "\r\n" : "\n";
    std::string out;
    if (!config.empty()) {
        for (auto& line : splitLines(config)) {
            std::string current;
            if (cvarName(line, current) && lower(current) == lower(name)) continue;
            out += line + newline;
        }
    }
    if (value) out += "SET " + name + " \"" + *value + "\"" + newline;
    return out;
}

bool AddonSetup::cvarValue(const std::string& config, const std::string& name, std::string& value) {
    for (auto& line : splitLines(config)) {
        std::string current;
        if (!cvarName(line, current) || lower(current) != lower(name)) continue;
        size_t open = line.find('"'), close = line.rfind('"');
        value = open != std::string::npos && close > open ? line.substr(open + 1, close - open - 1) : "";
        return true;
    }
    return false;
}

/** Java's Float.toString for the plain fractions the editor stores. */
static std::string javaFloat(float value) {
    char buffer[32];
    auto result = std::to_chars(buffer, buffer + sizeof buffer, value);
    std::string text(buffer, result.ptr);
    if (text.find('.') == std::string::npos && text.find('e') == std::string::npos) text += ".0";
    return text;
}

std::string AddonSetup::modeLua(const AddonOptions& options) {
    char size[16];
    std::snprintf(size, sizeof size, "%.2f", normalizeScale(options.scale));
    std::string placement;
    if (options.wheelX >= 0 && options.wheelX <= 1 && options.wheelY >= 0 && options.wheelY <= 1)
        placement = "addon.wheelX = " + javaFloat(options.wheelX) + "\naddon.wheelY = " + javaFloat(options.wheelY) + "\n";
    return std::string("local _, addon = ...\naddon.enabled = ") + (options.enabled ? "true" : "false")
           + "\naddon.scale = " + size + "\naddon.wheel = " + (options.wheel ? "true" : "false")
           + "\naddon.wheelLaunch = " + std::to_string(options.launch) + "\naddon.density = "
           + javaFloat(std::max(0.f, options.density)) + "\naddon.fullControlScale = true\n" + placement;
}

/** Journals the player's controller CVars once, turns them off, and restores them on opt-out. */
static void prepareControllerCvars(const fs::path& product, bool enabled) {
    fs::path config = product / "WTF/Config.wtf", cvars = product / CVARS;
    std::string existing;
    if (fs::is_regular_file(config)) readFile(config, existing);
    std::string updated = existing;
    if (enabled) {
        if (!fs::is_regular_file(cvars)) {
            std::string journal;
            for (auto& cvar : CONTROLLER_OFF) {
                std::string value;
                bool present = AddonSetup::cvarValue(existing, cvar[0], value);
                journal += std::string(cvar[0]) + (present ? "=" + value : "") + "\n";
            }
            writeFile(cvars, journal);
        }
        for (auto& cvar : CONTROLLER_OFF) {
            std::string value = cvar[1];
            updated = AddonSetup::setCvar(updated, cvar[0], &value);
        }
    } else if (fs::is_regular_file(cvars)) {
        std::string journal;
        readFile(cvars, journal);
        for (auto& line : splitLines(journal)) {
            if (line.empty()) continue;
            size_t equals = line.find('=');
            std::string name = equals == std::string::npos ? line : line.substr(0, equals);
            if (!isControllerCvar(name) || (equals != std::string::npos && line.find('"') != std::string::npos))
                throw std::runtime_error("Invalid touch mode CVar entry");
            std::string value = equals == std::string::npos ? "" : line.substr(equals + 1);
            updated = AddonSetup::setCvar(updated, name, equals == std::string::npos ? nullptr : &value);
        }
    }
    if (updated != existing) writeFile(config, updated);
    if (!enabled) fs::remove(cvars);
}

/** The interface size CVars the touch addon sets to "1", and journals in WeHavePhonesTouchAccount. */
static const char* SIZE_CVARS[] = {"uiScale", "useUiScale"};

static bool quotedKey(const std::string& line, std::string& key, std::string& rest) {
    std::string trimmed = trim(line);
    if (trimmed.rfind("[\"", 0) != 0) return false;
    size_t close = trimmed.find("\"]");
    if (close == std::string::npos) return false;
    key = trimmed.substr(2, close - 2);
    size_t equals = trimmed.find('=', close);
    if (equals == std::string::npos) return false;
    rest = trim(trimmed.substr(equals + 1));
    return true;
}

std::string AddonSetup::restoreSizeCvars(const std::string& config, const std::string& savedVariables) {
    // WoW writes saved variables one entry per line. Read the account journal's cvars and
    // playerCVars tables, like CVars.Restore in the addon.
    std::map<std::string, std::string> journal;
    std::set<std::string> player;
    bool inAccount = false;
    int depth = 0;
    std::string section;
    for (auto& raw : splitLines(savedVariables)) {
        std::string line = trim(raw), key, rest;
        if (!inAccount) {
            if (line.rfind("WeHavePhonesTouchAccount = {", 0) == 0) inAccount = true, depth = 1;
            continue;
        }
        if (line.rfind("}", 0) == 0) {
            if (--depth == 0) break;
            if (depth == 1) section.clear();
            continue;
        }
        if (!quotedKey(line, key, rest)) continue;
        if (rest.rfind("{", 0) == 0) {
            if (rest.find('}') == std::string::npos) {
                depth++;
                if (depth == 2) section = key;
            }
            continue;
        }
        if (depth != 2) continue;
        if (section == "playerCVars") player.insert(key);
        else if (section == "cvars" && rest.size() >= 2 && rest[0] == '"') {
            size_t end = rest.find('"', 1);
            std::string value = end == std::string::npos ? "" : rest.substr(1, end - 1);
            if (end != std::string::npos && value.find('\\') == std::string::npos) journal[key] = value;
        }
    }
    std::string updated = config;
    for (const char* name : SIZE_CVARS) {
        auto found = journal.find(name);
        std::string current;
        // Only a value the addon left: a size the player chose since stays.
        if (found == journal.end() || player.count(name) || !cvarValue(updated, name, current) || current != "1") continue;
        updated = setCvar(updated, name, &found->second);
    }
    return updated;
}

/**
 * Puts back the interface size the touch addon journaled, as touch mode turns off. The addon does
 * this itself, but only once a character is in the world: the login and character screens read
 * Config.wtf first, and would still be at the touch size.
 */
static void restoreInstallSize(const fs::path& product) {
    fs::path config = product / "WTF/Config.wtf", accounts = product / "WTF/Account";
    std::string existing;
    if (!fs::is_regular_file(config) || !readFile(config, existing) || !fs::is_directory(accounts)) return;
    // Every account's journal, newest first: uiScale is shared by the whole install.
    std::vector<std::pair<fs::file_time_type, fs::path>> journals;
    std::error_code error;
    for (auto& account : fs::directory_iterator(accounts, error)) {
        fs::path saved = account.path() / "SavedVariables" / (std::string(AddonSetup::FOLDER) + ".lua");
        if (fs::is_regular_file(saved, error)) journals.push_back({fs::last_write_time(saved, error), saved});
    }
    std::sort(journals.begin(), journals.end(), [](auto& a, auto& b) { return a.first > b.first; });
    for (auto& journal : journals) {
        std::string saved;
        if (!readFile(journal.second, saved)) continue;
        std::string updated = AddonSetup::restoreSizeCvars(existing, saved);
        if (updated != existing) {
            writeFile(config, updated);
            return;
        }
    }
}

void AddonSetup::prepare(const fs::path& product, const AddonOptions& options, int interfaceVersion,
                         const std::string& script) {
    bool enabled = options.enabled;
    fs::path state = product / STATE;
    fs::path folder = product / "Interface/AddOns" / FOLDER;
    fs::path cvars = product / CVARS;
    // Default-off installs never acquire a touch addon or have their addons changed.
    if (!enabled && !fs::is_regular_file(state) && !fs::is_directory(folder) && !fs::is_regular_file(cvars)) return;
    prepareControllerCvars(product, enabled);
    if (!enabled) restoreInstallSize(product);
    fs::path addons = folder.parent_path();
    fs::create_directories(addons);
    std::vector<std::string> owned;
    if (fs::is_regular_file(state)) {
        std::string journal;
        readFile(state, journal);
        for (auto& name : splitLines(journal)) {
            if (name.find('/') != std::string::npos || name.find('\\') != std::string::npos
                || (name.size() >= 9 && name.compare(name.size() - 9, 9, DISABLED) == 0) || !isController(name))
                throw std::runtime_error("Invalid touch mode restore entry");
            owned.push_back(name);
        }
    }
    auto join = [](const std::vector<std::string>& names) {
        std::string out;
        for (size_t i = 0; i < names.size(); i++) out += (i ? "\n" : "") + names[i];
        return out;
    };
    if (enabled) {
        std::vector<fs::path> children;
        for (auto& entry : fs::directory_iterator(addons)) children.push_back(entry.path());
        for (auto& child : children) {
            std::string name = child.filename().u8string();
            bool disabledName = name.size() >= 9 && name.compare(name.size() - 9, 9, DISABLED) == 0;
            if (!fs::is_directory(child) || disabledName || !isController(name)) continue;
            fs::path disabled = addons / fs::u8path(name + DISABLED);
            if (fs::exists(disabled)) throw std::runtime_error("Both enabled and disabled controller folders exist: " + name);
            if (std::find(owned.begin(), owned.end(), name) == owned.end()) owned.push_back(name);
            // Journal the ownership before renaming, so an interrupted launch can restore it.
            writeFile(state, join(owned));
            fs::rename(child, disabled);
        }
    } else {
        for (auto& name : owned) {
            fs::path disabled = addons / fs::u8path(name + DISABLED), restored = addons / fs::u8path(name);
            if (fs::exists(disabled)) {
                if (fs::exists(restored)) throw std::runtime_error("Cannot restore controller folder: " + name);
                fs::rename(disabled, restored);
            }
        }
        fs::remove(state);
    }
    fs::create_directories(folder);
    std::string toc = "## Interface: " + std::to_string(interfaceVersion) + "\n## Title: WeHavePhones Touch\n"
                      "## Notes: Large paged touch actions and temporary movement bindings.\n"
                      "## Version: 1.7.0\n## SavedVariables: WeHavePhonesTouchWheelLayout, WeHavePhonesTouchAccount\n"
                      "## SavedVariablesPerCharacter: WeHavePhonesTouchDB\n\nMode.lua\nTouch.lua\n";
    writeFile(folder / (std::string(FOLDER) + ".toc"), toc);
    writeFile(folder / "Touch.lua", script);
    writeFile(folder / "Mode.lua", modeLua(options));
}

int AddonSetup::interfaceFromVersion(const std::string& version) {
    std::string cleaned = trim(version);
    if (!cleaned.empty() && (cleaned[0] == 'v' || cleaned[0] == 'V')) cleaned = cleaned.substr(1);
    std::vector<long long> numbers;
    std::string part;
    auto flush = [&]() {
        if (!part.empty() && numbers.size() < 4) numbers.push_back(std::stoll(part.substr(0, 9)));
        part.clear();
    };
    for (char c : cleaned) {
        if (std::isdigit((unsigned char)c)) part += c;
        else flush();
    }
    flush();
    if (numbers.size() < 3) return 0;
    long long major = numbers[0], minor = numbers[1], patch = numbers[2];
    if (major <= 0 || minor > 99 || patch > 99) return 0;
    return (int)(major * 10000 + minor * 100 + patch);
}

int AddonSetup::fallbackInterface(const std::string& directoryName) {
    // WowFlavor's fallbacks, by install folder.
    static const std::pair<const char*, int> table[] = {
        {"_retail_", 120100}, {"_ptr_", 120100}, {"_xptr_", 120007}, {"_beta_", 120001},
        {"_forever_", 16001}, {"_forever_ptr_", 16001}, {"_classic_beta_", 16001},
        {"_classic_", 50504}, {"_classic_ptr_", 50504}, {"_classic_titan_", 38002}, {"_anniversary_", 20506},
        {"_classic_era_", 11509}, {"_classic_era_ptr_", 11509}, {"_classic_era_beta_", 11509}};
    std::string key = lower(directoryName);
    for (auto& row : table) if (key == row.first) return row.second;
    return 0;
}

/** Rows of a Battle.net .build.info table, keyed by lower-case column name. */
static std::vector<std::vector<std::pair<std::string, std::string>>> readBuildInfo(const fs::path& file) {
    std::vector<std::vector<std::pair<std::string, std::string>>> rows;
    std::string text;
    if (!readFile(file, text)) return rows;
    std::vector<std::string> header;
    for (auto& line : splitLines(text)) {
        if (trim(line).empty() || line[0] == '#') continue;
        std::vector<std::string> cells;
        std::string cell;
        for (char c : line) {
            if (c == '|') { cells.push_back(cell); cell.clear(); }
            else cell += c;
        }
        cells.push_back(cell);
        if (header.empty()) {
            for (auto& name : cells) {
                size_t bang = name.find('!');
                header.push_back(lower(trim(bang == std::string::npos ? name : name.substr(0, bang))));
            }
            continue;
        }
        std::vector<std::pair<std::string, std::string>> row;
        for (size_t i = 0; i < header.size() && i < cells.size(); i++) row.emplace_back(header[i], trim(cells[i]));
        rows.push_back(row);
    }
    return rows;
}

static std::string cell(const std::vector<std::pair<std::string, std::string>>& row, const char* name) {
    for (auto& entry : row) if (entry.first == name) return entry.second;
    return "";
}

static const char* EXECUTABLES[] = {"Wow.exe", "WowT.exe", "WowB.exe", "WowClassic.exe", "WowClassicT.exe",
                                    "WowClassicB.exe", "Wow-ARM64.exe", "WowClassic-arm64.exe"};

std::vector<WowProduct> AddonSetup::scan(const fs::path& root) {
    std::vector<WowProduct> products;
    std::error_code error;
    if (root.empty() || !fs::is_directory(root, error)) return products;
    auto rootRows = readBuildInfo(root / ".build.info");
    for (auto& entry : fs::directory_iterator(root, error)) {
        if (!entry.is_directory()) continue;
        std::string name = entry.path().filename().u8string();
        if (name.size() < 3 || name.front() != '_' || name.back() != '_') continue;
        bool hasExe = false;
        for (auto exe : EXECUTABLES) if (fs::is_regular_file(entry.path() / exe)) hasExe = true;
        if (!hasExe) continue;
        WowProduct product;
        product.directory = entry.path();
        product.name = name;
        std::string flavor;
        if (readFile(entry.path() / ".flavor.info", flavor)) {
            auto lines = splitLines(flavor);
            for (auto it = lines.rbegin(); it != lines.rend(); ++it) {
                if (!trim(*it).empty() && it->find('!') == std::string::npos) { product.code = trim(*it); break; }
            }
        }
        const std::vector<std::pair<std::string, std::string>>* match = nullptr;
        for (auto& row : rootRows) {
            if (product.code.empty() || lower(cell(row, "product")) != lower(product.code)) continue;
            if (!match || cell(row, "active") == "1") match = &row;
        }
        auto ownRows = readBuildInfo(entry.path() / ".build.info");
        if (!match && ownRows.size() == 1) match = &ownRows[0];
        if (match) product.version = cell(*match, "version");
        product.interfaceVersion = interfaceFromVersion(product.version);
        if (product.interfaceVersion == 0) product.interfaceVersion = fallbackInterface(name);
        products.push_back(product);
    }
    return products;
}

static fs::path registryPath(HKEY hive, const wchar_t* key, const wchar_t* value) {
    wchar_t buffer[MAX_PATH * 2];
    DWORD size = sizeof buffer;
    if (RegGetValueW(hive, key, value, RRF_RT_REG_SZ, nullptr, buffer, &size) != ERROR_SUCCESS) return {};
    return fs::path(buffer);
}

fs::path AddonSetup::findWowRoot() {
    std::vector<fs::path> candidates;
    // InstallPath points at the last launched game folder, such as ...\World of Warcraft\_retail_\.
    fs::path install = registryPath(HKEY_LOCAL_MACHINE, L"SOFTWARE\\WOW6432Node\\Blizzard Entertainment\\World of Warcraft",
                                    L"InstallPath");
    if (!install.empty()) {
        fs::path p = install;
        if (!p.has_filename()) p = p.parent_path();
        std::string name = p.filename().u8string();
        if (name.size() > 2 && name.front() == '_' && name.back() == '_') p = p.parent_path();
        candidates.push_back(p);
    }
    fs::path uninstall = registryPath(HKEY_LOCAL_MACHINE,
                                      L"SOFTWARE\\WOW6432Node\\Microsoft\\Windows\\CurrentVersion\\Uninstall\\World of Warcraft",
                                      L"InstallLocation");
    if (!uninstall.empty()) candidates.push_back(uninstall);
    candidates.push_back(L"C:\\Program Files (x86)\\World of Warcraft");
    candidates.push_back(L"C:\\Program Files\\World of Warcraft");
    for (auto& candidate : candidates) {
        std::error_code error;
        if (fs::is_directory(candidate, error) && !scan(candidate).empty()) return candidate;
    }
    return {};
}

bool AddonSetup::isWowRunning() {
    HANDLE snapshot = CreateToolhelp32Snapshot(TH32CS_SNAPPROCESS, 0);
    if (snapshot == INVALID_HANDLE_VALUE) return false;
    PROCESSENTRY32W entry{sizeof(entry)};
    bool running = false;
    for (BOOL ok = Process32FirstW(snapshot, &entry); ok && !running; ok = Process32NextW(snapshot, &entry)) {
        for (auto exe : EXECUTABLES) {
            wchar_t wide[64];
            MultiByteToWideChar(CP_UTF8, 0, exe, -1, wide, 64);
            if (_wcsicmp(entry.szExeFile, wide) == 0) running = true;
        }
    }
    CloseHandle(snapshot);
    return running;
}

}  // namespace touch
