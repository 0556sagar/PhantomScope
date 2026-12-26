#include <jni.h>
#include <fcntl.h>
#include <unistd.h>
#include <sys/stat.h>
#include <dirent.h>
#include <dlfcn.h>
#include <cerrno>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <atomic>
#include <string>
#include <vector>
#include <unordered_map>
#include <mutex>
#include <android/log.h>
#include "shadowhook.h"
#include "path_trie.hpp"

#define LOG_TAG "PhantomScopeNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

static NativePathTrie g_trie;
static std::mutex g_trieMutex;
static std::atomic<bool> g_hooksInstalled{false};
static std::atomic<bool> g_hideProcMounts{false};
static thread_local bool g_inHook = false;

static std::mutex g_dirMapMutex;
static std::unordered_map<DIR*, std::string> g_dirPaths;

static int (*orig_access)(const char*, int) = nullptr;
static int (*orig_faccessat)(int, const char*, int, int) = nullptr;
static int (*orig_stat)(const char*, struct stat*) = nullptr;
static int (*orig_fstatat)(int, const char*, struct stat*, int) = nullptr;
static int (*orig_stat64)(const char*, struct stat64*) = nullptr;
static int (*orig_fstatat64)(int, const char*, struct stat64*, int) = nullptr;
static int (*orig_lstat)(const char*, struct stat*) = nullptr;
static int (*orig_lstat64)(const char*, struct stat64*) = nullptr;
static int (*orig_statx)(int, const char*, int, unsigned int, void*) = nullptr;
static int (*orig_open)(const char*, int, ...) = nullptr;
static int (*orig_openat)(int, const char*, int, ...) = nullptr;
static FILE* (*orig_fopen)(const char*, const char*) = nullptr;
static DIR* (*orig_opendir)(const char*) = nullptr;
static struct dirent* (*orig_readdir)(DIR*) = nullptr;
static struct dirent64* (*orig_readdir64)(DIR*) = nullptr;

static std::string normalizePath(const std::string& raw) {
    if (raw.empty()) return raw;
    std::string p = raw;
    while (p.size() > 1 && p.back() == '/') p.pop_back();

    const char* prefixes[] = {
        "/sdcard/",
        "/mnt/sdcard/",
        "/storage/self/primary/",
        "/data/media/0/"
    };
    for (const char* prefix : prefixes) {
        size_t len = strlen(prefix);
        if (p.compare(0, len, prefix) == 0) {
            return "/storage/emulated/0/" + p.substr(len);
        }
    }
    if (p == "/sdcard" || p == "/mnt/sdcard" || p == "/storage/self/primary" || p == "/data/media/0") {
        return "/storage/emulated/0";
    }
    return p;
}

static std::string resolveDirFdPath(int dirfd, const char* pathname) {
    if (!pathname) return "";
    if (pathname[0] == '/') return normalizePath(std::string(pathname));
    if (dirfd == AT_FDCWD) {
        char cwd[PATH_MAX];
        if (getcwd(cwd, sizeof(cwd)) != nullptr) {
            return normalizePath(std::string(cwd) + "/" + pathname);
        }
        return normalizePath(std::string(pathname));
    }
    char linkPath[64], resolved[PATH_MAX];
    snprintf(linkPath, sizeof(linkPath), "/proc/self/fd/%d", dirfd);
    ssize_t len = readlink(linkPath, resolved, sizeof(resolved) - 1);
    if (len > 0) {
        resolved[len] = '\0';
        return normalizePath(std::string(resolved) + "/" + pathname);
    }
    return normalizePath(std::string(pathname));
}

static bool shouldHidePathStr(const std::string& path) {
    if (path.empty()) return false;
    std::string norm = normalizePath(path);
    std::lock_guard<std::mutex> lock(g_trieMutex);
    return g_trie.matches(norm) || g_trie.matches(path);
}

static bool shouldHidePath(const char* path) {
    if (!path || path[0] == '\0') return false;
    return shouldHidePathStr(std::string(path));
}

static bool isProcMountsPath(const char* path) {
    if (!path) return false;
    return strcmp(path, "/proc/self/mounts") == 0 ||
           strcmp(path, "/proc/self/mountinfo") == 0 ||
           strcmp(path, "/proc/mounts") == 0;
}

static int createFilteredMountsFd(const char* path) {
    FILE* src = orig_fopen ? orig_fopen(path, "r") : fopen(path, "r");
    if (!src) return -1;
    int pipefd[2];
    if (pipe(pipefd) != 0) { fclose(src); return -1; }
    char line[4096];
    while (fgets(line, sizeof(line), src) != nullptr) {
        bool drop = strstr(line, "magisk") != nullptr ||
                    strstr(line, "kernelsu") != nullptr ||
                    strstr(line, "ksu") != nullptr ||
                    strstr(line, "zygisk") != nullptr ||
                    strstr(line, "/data/adb") != nullptr ||
                    shouldHidePath(line);
        if (!drop) write(pipefd[1], line, strlen(line));
    }
    fclose(src);
    close(pipefd[1]);
    return pipefd[0];
}

static int hook_access(const char* p, int m) {
    if (!g_inHook && shouldHidePath(p)) { errno = ENOENT; return -1; }
    return orig_access(p, m);
}

static int hook_faccessat(int dfd, const char* p, int m, int f) {
    if (!g_inHook) {
        g_inHook = true;
        std::string full = resolveDirFdPath(dfd, p);
        g_inHook = false;
        if (shouldHidePathStr(full)) { errno = ENOENT; return -1; }
    }
    return orig_faccessat(dfd, p, m, f);
}

static int hook_stat(const char* p, struct stat* s) {
    if (!g_inHook && shouldHidePath(p)) { errno = ENOENT; return -1; }
    return orig_stat(p, s);
}

static int hook_fstatat(int dfd, const char* p, struct stat* s, int f) {
    if (!g_inHook) {
        g_inHook = true;
        std::string full = resolveDirFdPath(dfd, p);
        g_inHook = false;
        if (shouldHidePathStr(full)) { errno = ENOENT; return -1; }
    }
    return orig_fstatat(dfd, p, s, f);
}

static int hook_stat64(const char* p, struct stat64* s) {
    if (!g_inHook && shouldHidePath(p)) { errno = ENOENT; return -1; }
    return orig_stat64(p, s);
}

static int hook_fstatat64(int dfd, const char* p, struct stat64* s, int f) {
    if (!g_inHook) {
        g_inHook = true;
        std::string full = resolveDirFdPath(dfd, p);
        g_inHook = false;
        if (shouldHidePathStr(full)) { errno = ENOENT; return -1; }
    }
    return orig_fstatat64(dfd, p, s, f);
}

static int hook_lstat(const char* p, struct stat* s) {
    if (!g_inHook && shouldHidePath(p)) { errno = ENOENT; return -1; }
    return orig_lstat(p, s);
}

static int hook_lstat64(const char* p, struct stat64* s) {
    if (!g_inHook && shouldHidePath(p)) { errno = ENOENT; return -1; }
    return orig_lstat64(p, s);
}

static int hook_statx(int dfd, const char* p, int flags, unsigned int mask, void* buf) {
    if (!g_inHook) {
        g_inHook = true;
        std::string full = resolveDirFdPath(dfd, p);
        g_inHook = false;
        if (shouldHidePathStr(full)) { errno = ENOENT; return -1; }
    }
    return orig_statx(dfd, p, flags, mask, buf);
}

static int hook_open(const char* p, int flags, ...) {
    mode_t mode = 0;
    if (flags & O_CREAT) { va_list ap; va_start(ap, flags); mode = (mode_t)va_arg(ap, int); va_end(ap); }
    if (!g_inHook) {
        if (shouldHidePath(p)) { errno = ENOENT; return -1; }
        if (g_hideProcMounts.load() && isProcMountsPath(p)) {
            int fd = createFilteredMountsFd(p);
            if (fd >= 0) return fd;
        }
    }
    return (flags & O_CREAT) ? orig_open(p, flags, mode) : orig_open(p, flags);
}

static int hook_openat(int dfd, const char* p, int flags, ...) {
    mode_t mode = 0;
    if (flags & O_CREAT) { va_list ap; va_start(ap, flags); mode = (mode_t)va_arg(ap, int); va_end(ap); }
    if (!g_inHook) {
        g_inHook = true;
        std::string full = resolveDirFdPath(dfd, p);
        g_inHook = false;
        if (shouldHidePathStr(full)) { errno = ENOENT; return -1; }
        if (g_hideProcMounts.load() && isProcMountsPath(full.c_str())) {
            int fd = createFilteredMountsFd(full.c_str());
            if (fd >= 0) return fd;
        }
    }
    return (flags & O_CREAT) ? orig_openat(dfd, p, flags, mode) : orig_openat(dfd, p, flags);
}

static FILE* hook_fopen(const char* p, const char* mode) {
    if (!g_inHook) {
        if (shouldHidePath(p)) { errno = ENOENT; return nullptr; }
        if (g_hideProcMounts.load() && isProcMountsPath(p)) {
            int fd = createFilteredMountsFd(p);
            if (fd >= 0) return fdopen(fd, "r");
        }
    }
    return orig_fopen(p, mode);
}

static DIR* hook_opendir(const char* name) {
    if (!g_inHook && shouldHidePath(name)) { errno = ENOENT; return nullptr; }
    DIR* dir = orig_opendir(name);
    if (dir && name) {
        std::lock_guard<std::mutex> lock(g_dirMapMutex);
        g_dirPaths[dir] = normalizePath(std::string(name));
    }
    return dir;
}

static struct dirent* hook_readdir(DIR* dirp) {
    std::string base;
    {
        std::lock_guard<std::mutex> lock(g_dirMapMutex);
        auto it = g_dirPaths.find(dirp);
        if (it != g_dirPaths.end()) base = it->second;
    }
    struct dirent* e;
    while ((e = orig_readdir(dirp)) != nullptr) {
        if (!base.empty() && strcmp(e->d_name, ".") != 0 && strcmp(e->d_name, "..") != 0) {
            if (shouldHidePathStr(base + "/" + e->d_name)) continue;
        }
        return e;
    }
    return nullptr;
}

static struct dirent64* hook_readdir64(DIR* dirp) {
    std::string base;
    {
        std::lock_guard<std::mutex> lock(g_dirMapMutex);
        auto it = g_dirPaths.find(dirp);
        if (it != g_dirPaths.end()) base = it->second;
    }
    struct dirent64* e;
    while ((e = orig_readdir64(dirp)) != nullptr) {
        if (!base.empty() && strcmp(e->d_name, ".") != 0 && strcmp(e->d_name, "..") != 0) {
            if (shouldHidePathStr(base + "/" + e->d_name)) continue;
        }
        return e;
    }
    return nullptr;
}

static void hookSym(const char* sym, void* newFunc, void** origFunc) {
    void* stub = shadowhook_hook_sym_name("libc.so", sym, newFunc, origFunc);
    if (!stub) {
        LOGI("Hook skipped/failed for symbol: %s (errno=%d)", sym, shadowhook_get_errno());
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_phantomscope_xposed_native_NativeBridge_initHooks(JNIEnv*, jobject) {
    if (g_hooksInstalled.exchange(true)) {
        return JNI_TRUE;
    }

    int status = shadowhook_init(SHADOWHOOK_MODE_UNIQUE, false);
    if (status != 0) {
        LOGI("ShadowHook init failed: %d", status);
        g_hooksInstalled.store(false);
        return JNI_FALSE;
    }

    hookSym("access", (void*)hook_access, (void**)&orig_access);
    hookSym("faccessat", (void*)hook_faccessat, (void**)&orig_faccessat);
    hookSym("stat", (void*)hook_stat, (void**)&orig_stat);
    hookSym("fstatat", (void*)hook_fstatat, (void**)&orig_fstatat);
    hookSym("stat64", (void*)hook_stat64, (void**)&orig_stat64);
    hookSym("fstatat64", (void*)hook_fstatat64, (void**)&orig_fstatat64);
    hookSym("lstat", (void*)hook_lstat, (void**)&orig_lstat);
    hookSym("lstat64", (void*)hook_lstat64, (void**)&orig_lstat64);
    hookSym("statx", (void*)hook_statx, (void**)&orig_statx);
    hookSym("open", (void*)hook_open, (void**)&orig_open);
    hookSym("openat", (void*)hook_openat, (void**)&orig_openat);
    hookSym("fopen", (void*)hook_fopen, (void**)&orig_fopen);
    hookSym("opendir", (void*)hook_opendir, (void**)&orig_opendir);
    hookSym("readdir", (void*)hook_readdir, (void**)&orig_readdir);
    hookSym("readdir64", (void*)hook_readdir64, (void**)&orig_readdir64);

    return JNI_TRUE;
}
