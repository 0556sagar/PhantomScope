#include <jni.h>
#include <dlfcn.h>
#include <fcntl.h>
#include <unistd.h>
#include <sys/stat.h>
#include <dirent.h>
#include <cerrno>
#include <cstdarg>
#include <cstdio>
#include <cstring>
#include <atomic>
#include <string>
#include <unordered_map>
#include <mutex>
#include <android/log.h>
#include "shadowhook.h"
#include "path_trie.hpp"

#define LOG_TAG "PhantomScopeNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

static NativePathTrie g_trie;
static std::atomic<bool> g_hooksInstalled{false};
static std::atomic<bool> g_hideProcMounts{false};
static thread_local bool g_inHook = false;

static std::mutex g_dirMapMutex;
static std::unordered_map<DIR*, std::string> g_dirPaths;

// Original function pointers
static int (*orig_access)(const char*, int) = nullptr;
static int (*orig_faccessat)(int, const char*, int, int) = nullptr;
static int (*orig_stat)(const char*, struct stat*) = nullptr;
static int (*orig_fstatat)(int, const char*, struct stat*, int) = nullptr;
static int (*orig_lstat)(const char*, struct stat*) = nullptr;
static int (*orig_open)(const char*, int, ...) = nullptr;
static int (*orig_openat)(int, const char*, int, ...) = nullptr;
static FILE* (*orig_fopen)(const char*, const char*) = nullptr;
static DIR* (*orig_opendir)(const char*) = nullptr;
static struct dirent* (*orig_readdir)(DIR*) = nullptr;
static struct dirent64* (*orig_readdir64)(DIR*) = nullptr;

static std::string resolveDirFdPath(int dirfd, const char* pathname) {
    if (!pathname) return "";
    if (pathname[0] == '/') return std::string(pathname);
    if (dirfd == AT_FDCWD) {
        char cwd[PATH_MAX];
        if (getcwd(cwd, sizeof(cwd)) != nullptr) {
            return std::string(cwd) + "/" + pathname;
        }
        return std::string(pathname);
    }
    char linkPath[64];
    char resolved[PATH_MAX];
    snprintf(linkPath, sizeof(linkPath), "/proc/self/fd/%d", dirfd);
    ssize_t len = readlink(linkPath, resolved, sizeof(resolved) - 1);
    if (len > 0) {
        resolved[len] = '\0';
        return std::string(resolved) + "/" + pathname;
    }
    return std::string(pathname);
}

static bool shouldHidePath(const char* path) {
    if (!path || path[0] == '\0') return false;
    return g_trie.matches(path);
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
    if (pipe(pipefd) != 0) {
        fclose(src);
        return -1;
    }

    char line[4096];
    while (fgets(line, sizeof(line), src) != nullptr) {
        bool drop = strstr(line, "magisk") != nullptr ||
                    strstr(line, "kernelsu") != nullptr ||
                    strstr(line, "ksu") != nullptr ||
                    strstr(line, "zygisk") != nullptr ||
                    strstr(line, "/data/adb") != nullptr ||
                    g_trie.matches(line);
        if (!drop) {
            write(pipefd[1], line, strlen(line));
        }
    }
    fclose(src);
    close(pipefd[1]);
    return pipefd[0];
}

// --- Hook Implementations ---

static int hook_access(const char* pathname, int mode) {
    if (!g_inHook && shouldHidePath(pathname)) {
        errno = ENOENT;
        return -1;
    }
    return orig_access(pathname, mode);
}

static int hook_faccessat(int dirfd, const char* pathname, int mode, int flags) {
    if (!g_inHook) {
        g_inHook = true;
        std::string full = resolveDirFdPath(dirfd, pathname);
        g_inHook = false;
        if (g_trie.matches(full)) {
            errno = ENOENT;
            return -1;
        }
    }
    return orig_faccessat(dirfd, pathname, mode, flags);
}

static int hook_stat(const char* pathname, struct stat* statbuf) {
    if (!g_inHook && shouldHidePath(pathname)) {
        errno = ENOENT;
        return -1;
    }
    return orig_stat(pathname, statbuf);
}

static int hook_fstatat(int dirfd, const char* pathname, struct stat* statbuf, int flags) {
    if (!g_inHook) {
        g_inHook = true;
        std::string full = resolveDirFdPath(dirfd, pathname);
        g_inHook = false;
        if (g_trie.matches(full)) {
            errno = ENOENT;
            return -1;
        }
    }
    return orig_fstatat(dirfd, pathname, statbuf, flags);
}

static int hook_lstat(const char* pathname, struct stat* statbuf) {
    if (!g_inHook && shouldHidePath(pathname)) {
        errno = ENOENT;
        return -1;
    }
    return orig_lstat(pathname, statbuf);
}

static int hook_open(const char* pathname, int flags, ...) {
    mode_t mode = 0;
    if (flags & O_CREAT) {
        va_list ap;
        va_start(ap, flags);
        mode = va_arg(ap, mode_t);
        va_end(ap);
    }
    if (!g_inHook) {
        if (shouldHidePath(pathname)) {
            errno = ENOENT;
            return -1;
        }
        if (g_hideProcMounts.load() && isProcMountsPath(pathname)) {
            int fd = createFilteredMountsFd(pathname);
            if (fd >= 0) return fd;
        }
    }
    return (flags & O_CREAT) ? orig_open(pathname, flags, mode) : orig_open(pathname, flags);
}

static int hook_openat(int dirfd, const char* pathname, int flags, ...) {
    mode_t mode = 0;
    if (flags & O_CREAT) {
        va_list ap;
        va_start(ap, flags);
        mode = va_arg(ap, mode_t);
        va_end(ap);
    }
    if (!g_inHook) {
        g_inHook = true;
        std::string full = resolveDirFdPath(dirfd, pathname);
        g_inHook = false;
        if (g_trie.matches(full)) {
            errno = ENOENT;
            return -1;
        }
        if (g_hideProcMounts.load() && isProcMountsPath(full.c_str())) {
            int fd = createFilteredMountsFd(full.c_str());
            if (fd >= 0) return fd;
        }
    }
    return (flags & O_CREAT) ? orig_openat(dirfd, pathname, flags, mode) : orig_openat(dirfd, pathname, flags);
}

static FILE* hook_fopen(const char* pathname, const char* mode) {
    if (!g_inHook) {
        if (shouldHidePath(pathname)) {
            errno = ENOENT;
            return nullptr;
        }
        if (g_hideProcMounts.load() && isProcMountsPath(pathname)) {
            int fd = createFilteredMountsFd(pathname);
            if (fd >= 0) return fdopen(fd, "r");
        }
    }
    return orig_fopen(pathname, mode);
}

static DIR* hook_opendir(const char* name) {
    if (!g_inHook && shouldHidePath(name)) {
        errno = ENOENT;
        return nullptr;
    }
    DIR* dir = orig_opendir(name);
    if (dir && name) {
        std::lock_guard<std::mutex> lock(g_dirMapMutex);
        g_dirPaths[dir] = std::string(name);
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
    struct dirent* entry;
    while ((entry = orig_readdir(dirp)) != nullptr) {
        if (!base.empty() && strcmp(entry->d_name, ".") != 0 && strcmp(entry->d_name, "..") != 0) {
            std::string full = base + "/" + entry->d_name;
            if (g_trie.matches(full)) continue;
        }
        return entry;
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
    struct dirent64* entry;
    while ((entry = orig_readdir64(dirp)) != nullptr) {
        if (!base.empty() && strcmp(entry->d_name, ".") != 0 && strcmp(entry->d_name, "..") != 0) {
            std::string full = base + "/" + entry->d_name;
            if (g_trie.matches(full)) continue;
        }
        return entry;
    }
    return nullptr;
}

// --- JNI Exports ---

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_phantomscope_xposed_native_NativeBridge_initHooks(JNIEnv* env, jobject thiz) {
    if (g_hooksInstalled.load()) return JNI_TRUE;

    int initRet = shadowhook_init(SHADOWHOOK_MODE_UNIQUE, false);
    if (initRet != 0) {
        LOGI("shadowhook_init failed: %d", initRet);
        return JNI_FALSE;
    }

    shadowhook_hook_sym_name("libc.so", "access", (void*)hook_access, (void**)&orig_access);
    shadowhook_hook_sym_name("libc.so", "faccessat", (void*)hook_faccessat, (void**)&orig_faccessat);
    shadowhook_hook_sym_name("libc.so", "stat", (void*)hook_stat, (void**)&orig_stat);
    shadowhook_hook_sym_name("libc.so", "fstatat", (void*)hook_fstatat, (void**)&orig_fstatat);
    shadowhook_hook_sym_name("libc.so", "lstat", (void*)hook_lstat, (void**)&orig_lstat);
    shadowhook_hook_sym_name("libc.so", "open", (void*)hook_open, (void**)&orig_open);
    shadowhook_hook_sym_name("libc.so", "openat", (void*)hook_openat, (void**)&orig_openat);
    shadowhook_hook_sym_name("libc.so", "fopen", (void*)hook_fopen, (void**)&orig_fopen);
    shadowhook_hook_sym_name("libc.so", "opendir", (void*)hook_opendir, (void**)&orig_opendir);
    shadowhook_hook_sym_name("libc.so", "readdir", (void*)hook_readdir, (void**)&orig_readdir);
    shadowhook_hook_sym_name("libc.so", "readdir64", (void*)hook_readdir64, (void**)&orig_readdir64);

    g_hooksInstalled.store(true);
    LOGI("ShadowHook libc syscall hooks installed successfully");
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_phantomscope_xposed_native_NativeBridge_updateRules(
    JNIEnv* env, jobject thiz, jobjectArray rules, jboolean hideMounts
) {
    g_trie.clear();
    g_hideProcMounts.store(hideMounts);
    if (!rules) return;
    jsize len = env->GetArrayLength(rules);
    for (jsize i = 0; i < len; ++i) {
        auto jstr = (jstring)env->GetObjectArrayElement(rules, i);
        const char* chars = env->GetStringUTFChars(jstr, nullptr);
        if (chars) {
            g_trie.insert(std::string(chars));
            env->ReleaseStringUTFChars(jstr, chars);
        }
        env->DeleteLocalRef(jstr);
    }
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_phantomscope_xposed_native_NativeBridge_probeAccess(JNIEnv* env, jobject thiz, jstring path) {
    const char* p = env->GetStringUTFChars(path, nullptr);
    int res = access(p, F_OK);
    env->ReleaseStringUTFChars(path, p);
    return (res == 0) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_phantomscope_xposed_native_NativeBridge_probeStat(JNIEnv* env, jobject thiz, jstring path) {
    const char* p = env->GetStringUTFChars(path, nullptr);
    struct stat st{};
    int res = stat(p, &st);
    env->ReleaseStringUTFChars(path, p);
    return (res == 0) ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_io_github_phantomscope_xposed_native_NativeBridge_probeOpenDir(JNIEnv* env, jobject thiz, jstring path) {
    const char* p = env->GetStringUTFChars(path, nullptr);
    DIR* d = opendir(p);
    if (d) closedir(d);
    env->ReleaseStringUTFChars(path, p);
    return (d != nullptr) ? JNI_TRUE : JNI_FALSE;
}
