cmake_minimum_required(VERSION 3.18)
project(calistonight_native C)

set(ENET_NO_INSTALL ON CACHE BOOL "" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
add_subdirectory(enet ${CMAKE_CURRENT_BINARY_DIR}/enet)

add_library(calistonight_enet SHARED enet_jni.c)
target_include_directories(calistonight_enet PRIVATE enet/include)
target_link_libraries(calistonight_enet enet)

# libopus, downloaded at build time from its release and checked against its hash.
include(FetchContent)
FetchContent_Declare(opus
    URL https://github.com/xiph/opus/releases/download/v1.5.2/opus-1.5.2.tar.gz
    URL_HASH SHA256=65c1d2f78b9f2fb20082c38cbe47c951ad5839345876e46941612ee87f9a7ce1)
set(OPUS_BUILD_PROGRAMS OFF CACHE BOOL "" FORCE)
set(OPUS_BUILD_TESTING OFF CACHE BOOL "" FORCE)
set(OPUS_BUILD_SHARED_LIBRARY OFF CACHE BOOL "" FORCE)
set(OPUS_INSTALL_PKG_CONFIG_MODULE OFF CACHE BOOL "" FORCE)
set(OPUS_INSTALL_CMAKE_CONFIG_MODULE OFF CACHE BOOL "" FORCE)
FetchContent_MakeAvailable(opus)

add_library(calistonight_opus SHARED opus_jni.c)
target_link_libraries(calistonight_opus opus)
