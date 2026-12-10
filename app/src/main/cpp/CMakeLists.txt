# Adapted from AndroidHarness 4.1 (MIT, Copyright (c) 2026 Sanuu7) — app/src/main/cpp/CMakeLists.txt
# (only the harness_pty target; the llama/adb targets were NOT ported).
cmake_minimum_required(VERSION 3.22.1)
project(nexcode_pty LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)

if(ANDROID)
    add_library(nexcode_pty SHARED pty.cpp)
    target_link_options(nexcode_pty PRIVATE "-Wl,-z,max-page-size=16384")
endif()
