// Core option store: defaults come from the core (RETRO_ENVIRONMENT_SET_VARIABLES),
// overrides come from the app (graphics presets, per-game settings).
#pragma once

#include <map>
#include <mutex>
#include <string>
#include <vector>

#include "libretro/libretro.h"

namespace n64 {

class CoreOptions {
public:
    // Parse "Description; default|value2|value3" entries from SET_VARIABLES.
    void registerVariables(const retro_variable* vars);

    // App-side override. Takes effect on the core's next GET_VARIABLE_UPDATE poll.
    void set(const std::string& key, const std::string& value);
    void clearOverrides();

    // Returns nullptr when the key is unknown. Pointer stays valid until the next set()/registerVariables().
    const char* get(const std::string& key);

    // True once after any change (consumed by RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE).
    bool consumeUpdated();

    std::vector<std::string> allowedValues(const std::string& key);
    std::string defaultValue(const std::string& key);

private:
    struct Entry {
        std::string defaultValue;
        std::vector<std::string> values;
    };
    std::mutex mutex_;
    std::map<std::string, Entry> defs_;
    std::map<std::string, std::string> overrides_;
    std::map<std::string, std::string> resolved_;  // stable storage for get()
    bool updated_ = false;
};

}  // namespace n64
