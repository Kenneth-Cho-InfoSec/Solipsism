cmake_minimum_required(VERSION 3.22.1)
project(arcturus_cremona C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

add_library(arcturus_cremona SHARED
    arcturus_cremona_jni.c
)

target_compile_options(arcturus_cremona PRIVATE
    -O2
    -fvisibility=hidden
    -Wno-unused-function
    -Wno-unused-variable
    -Wno-unused-parameter
)

target_link_libraries(arcturus_cremona
    m
    log
)
