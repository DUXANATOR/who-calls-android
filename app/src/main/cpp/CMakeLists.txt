cmake_minimum_required(VERSION 3.22)
project(whocalls LANGUAGES C CXX)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(R src)
file(GLOB CORE src/core/*.cpp)
list(FILTER CORE EXCLUDE REGEX "/(unidata|emoji_data)\\.cpp$")
file(GLOB HTS src/hts_engine/*.c)
add_library(whocalls SHARED voice.cpp ${CORE} ${HTS} src/lib/lib.cpp)
target_include_directories(whocalls PRIVATE
        ${R}/include ${R}/third-party/utf8 ${R}/third-party/rapidxml ${R}/hts_engine)
target_compile_definitions(whocalls PRIVATE PACKAGE="RHVoice" VERSION="1.18.5"
        DATA_PATH="" CONFIG_PATH="" ENABLE_SONIC=0 ENABLE_PKG=0 HTS_EMBEDDED
        _LIBCPP_ENABLE_CXX17_REMOVED_UNARY_BINARY_FUNCTION
        MAX_VOLUME=MAX_MAX_VOLUME DEFAULT_PUNCTUATION_MODE=RHVoice_punctuation_none MAX_RATE=3)
target_compile_options(whocalls PRIVATE -Os -fvisibility=hidden -ffunction-sections -fdata-sections
        -Wno-deprecated-declarations)
# CMake on Windows may shorten clang++.exe to CLANG_~1.EXE, losing its C++ driver mode.
target_link_options(whocalls PRIVATE --driver-mode=g++)
target_link_options(whocalls PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384 -Wl,--exclude-libs,ALL -s)
