cmake_minimum_required(VERSION 3.18)
project(calistonight_native C)

set(ENET_NO_INSTALL ON CACHE BOOL "" FORCE)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
add_subdirectory(enet ${CMAKE_CURRENT_BINARY_DIR}/enet)

add_library(calistonight_enet SHARED enet_jni.c)
target_include_directories(calistonight_enet PRIVATE enet/include)
target_link_libraries(calistonight_enet enet)
