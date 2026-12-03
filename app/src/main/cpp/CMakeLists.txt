cmake_minimum_required(VERSION 3.22.1)
project(zclgamehost C)

add_library(zclgamehost SHARED src/gamehost.c)

find_library(log-lib log)
find_library(dl-lib dl)
find_library(android-lib android)

target_link_libraries(zclgamehost ${log-lib} ${dl-lib} ${android-lib})
target_compile_definitions(zclgamehost PRIVATE $<$<CONFIG:Debug>:ZCL_DEBUG_LWJGL>)
target_compile_options(zclgamehost PRIVATE -Wall -Wextra -Werror)

add_library(zclvulkan SHARED src/graphics_compat.c)
target_link_libraries(zclvulkan ${log-lib} ${dl-lib})
target_compile_options(zclvulkan PRIVATE -Wall -Wextra -Werror)

# G1: SDL3 + raw Vulkan clear demo.
add_library(SDL3 SHARED IMPORTED)
set_target_properties(SDL3 PROPERTIES
    IMPORTED_LOCATION "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/arm64-v8a/libSDL3.so")

add_library(zclg1 SHARED src/g1demo.c)
target_include_directories(zclg1 PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../sdl-backend/include")
find_library(vulkan-lib vulkan)
target_link_libraries(zclg1 SDL3 ${vulkan-lib} ${android-lib} ${log-lib})
target_compile_options(zclg1 PRIVATE -Wall -Wextra)
