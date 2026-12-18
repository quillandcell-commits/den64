#include "core_options.h"

namespace n64 {

namespace {
std::string trim(const std::string& s) {
    size_t a = s.find_first_not_of(" \t");
    size_t b = s.find_last_not_of(" \t");
    return a == std::string::npos ? std::string() : s.substr(a, b - a + 1);
}
}  // namespace

void CoreOptions::registerVariables(const retro_variable* vars) {
    std::lock_guard<std::mutex> lock(mutex_);
    for (; vars && vars->key; ++vars) {
        Entry e;
        std::string v = vars->value ? vars->value : "";
        size_t semi = v.find(';');
        std::string list = semi == std::string::npos ? v : v.substr(semi + 1);
        size_t start = 0;
        while (start <= list.size()) {
            size_t bar = list.find('|', start);
            std::string item = trim(list.substr(start, bar == std::string::npos ? std::string::npos : bar - start));
            if (!item.empty()) e.values.push_back(item);
            if (bar == std::string::npos) break;
            start = bar + 1;
        }
        if (!e.values.empty()) e.defaultValue = e.values.front();
        defs_[vars->key] = std::move(e);
    }
    updated_ = true;
}

void CoreOptions::set(const std::string& key, const std::string& value) {
    std::lock_guard<std::mutex> lock(mutex_);
    auto it = overrides_.find(key);
    if (it != overrides_.end() && it->second == value) return;
    overrides_[key] = value;
    updated_ = true;
}

void CoreOptions::clearOverrides() {
    std::lock_guard<std::mutex> lock(mutex_);
    overrides_.clear();
    updated_ = true;
}

const char* CoreOptions::get(const std::string& key) {
    std::lock_guard<std::mutex> lock(mutex_);
    std::string value;
    auto o = overrides_.find(key);
    if (o != overrides_.end()) {
        value = o->second;
    } else {
        auto d = defs_.find(key);
        if (d == defs_.end()) return nullptr;
        value = d->second.defaultValue;
    }
    std::string& slot = resolved_[key];
    slot = value;
    return slot.c_str();
}

bool CoreOptions::consumeUpdated() {
    std::lock_guard<std::mutex> lock(mutex_);
    bool u = updated_;
    updated_ = false;
    return u;
}

std::vector<std::string> CoreOptions::allowedValues(const std::string& key) {
    std::lock_guard<std::mutex> lock(mutex_);
    auto d = defs_.find(key);
    return d == defs_.end() ? std::vector<std::string>{} : d->second.values;
}

std::string CoreOptions::defaultValue(const std::string& key) {
    std::lock_guard<std::mutex> lock(mutex_);
    auto d = defs_.find(key);
    return d == defs_.end() ? std::string() : d->second.defaultValue;
}

}  // namespace n64
