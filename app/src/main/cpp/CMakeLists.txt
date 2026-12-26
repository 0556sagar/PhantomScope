cmake_minimum_required(VERSION 3.22.1)
project(phantomscope_native LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

find_package(shadowhook REQUIRED CONFIG)

add_library(phantomscope_native SHARED native_hider.cpp)

target_link_libraries(
    phantomscope_native
    shadowhook::shadowhook
    log
)
