cmake_minimum_required(VERSION 3.22.1)
project(zclgamehost C)

add_library(zclgamehost SHARED ../../app/src/main/cpp/src/gamehost.c)

find_library(log-lib log)
find_library(dl-lib dl)
find_library(android-lib android)

target_link_libraries(zclgamehost ${log-lib} ${dl-lib} ${android-lib})
target_compile_options(zclgamehost PRIVATE -Wall -Wextra -Werror)
