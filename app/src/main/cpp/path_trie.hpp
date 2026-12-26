#ifndef PHANTOMSCOPE_PATH_TRIE_HPP
#define PHANTOMSCOPE_PATH_TRIE_HPP

#include <string>
#include <vector>
#include <unordered_map>
#include <unordered_set>
#include <regex>
#include <mutex>
#include <sstream>
#include <algorithm>

class NativePathTrie {
private:
    struct Node {
        std::unordered_map<std::string, Node*> children;
        bool isExactEnd = false;
        bool isRecursive = false;
        ~Node() {
            for (auto& kv : children) delete kv.second;
        }
    };

    Node* root;
    std::unordered_set<std::string> extensions;
    std::vector<std::regex> regexes;
    mutable std::mutex mtx;

    static std::string normalize(const std::string& raw) {
        if (raw.empty()) return "";
        if (raw.rfind("regex:", 0) == 0 || raw.rfind("*.", 0) == 0) return raw;

        std::string out;
        out.reserve(raw.size());
        bool prevSlash = false;
        for (char c : raw) {
            if (c == '/') {
                if (!prevSlash) out.push_back(c);
                prevSlash = true;
            } else {
                out.push_back(c);
                prevSlash = false;
            }
        }

        static const std::vector<std::string> aliases = {
            "/mnt/user/0/emulated/0",
            "/storage/self/primary",
            "/mnt/sdcard",
            "/sdcard"
        };
        for (const auto& alias : aliases) {
            if (out == alias || (out.size() > alias.size() && out.compare(0, alias.size(), alias) == 0 && out[alias.size()] == '/')) {
                out = "/storage/emulated/0" + out.substr(alias.size());
                break;
            }
        }
        if (out.size() > 1 && out.back() == '/') {
            out.pop_back();
        }
        return out;
    }

    static std::vector<std::string> splitSegments(const std::string& path) {
        std::vector<std::string> segs;
        std::stringstream ss(path);
        std::string item;
        while (std::getline(ss, item, '/')) {
            if (!item.empty()) segs.push_back(item);
        }
        return segs;
    }

public:
    NativePathTrie() : root(new Node()) {}
    ~NativePathTrie() { delete root; }

    void clear() {
        std::lock_guard<std::mutex> lock(mtx);
        delete root;
        root = new Node();
        extensions.clear();
        regexes.clear();
    }

    void insert(const std::string& rawRule) {
        std::lock_guard<std::mutex> lock(mtx);
        std::string rule = normalize(rawRule);
        if (rule.empty()) return;

        if (rule.rfind("regex:", 0) == 0) {
            try {
                regexes.emplace_back(rule.substr(6));
            } catch (...) {}
            return;
        }
        if (rule.rfind("*.", 0) == 0) {
            std::string ext = rule.substr(2);
            std::transform(ext.begin(), ext.end(), ext.begin(), ::tolower);
            extensions.insert(ext);
            return;
        }

        bool recursive = false;
        if (rule.size() >= 2 && rule.substr(rule.size() - 2) == "/*") {
            recursive = true;
            rule = rule.substr(0, rule.size() - 2);
        }
        auto segs = splitSegments(rule);
        Node* curr = root;
        for (const auto& s : segs) {
            if (!curr->children.count(s)) curr->children[s] = new Node();
            curr = curr->children[s];
        }
        if (recursive) curr->isRecursive = true;
        else curr->isExactEnd = true;
    }

    bool matches(const std::string& rawPath) const {
        if (rawPath.empty()) return false;
        std::string path = normalize(rawPath);
        std::lock_guard<std::mutex> lock(mtx);

        if (!extensions.empty()) {
            size_t dot = path.rfind('.');
            size_t slash = path.rfind('/');
            if (dot != std::string::npos && (slash == std::string::npos || dot > slash)) {
                std::string ext = path.substr(dot + 1);
                std::transform(ext.begin(), ext.end(), ext.begin(), ::tolower);
                if (extensions.count(ext)) return true;
            }
        }

        auto segs = splitSegments(path);
        const Node* curr = root;
        for (size_t i = 0; i < segs.size(); ++i) {
            if (curr->isRecursive) return true;
            auto it = curr->children.find(segs[i]);
            if (it == curr->children.end()) break;
            curr = it->second;
            if (i == segs.size() - 1 && (curr->isExactEnd || curr->isRecursive)) {
                return true;
            }
        }

        for (const auto& re : regexes) {
            if (std::regex_search(path, re)) return true;
        }
        return false;
    }
};

#endif
