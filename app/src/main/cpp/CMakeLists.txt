cmake_minimum_required(VERSION 3.22.1)
project(sonata_engine CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# the shared sound engine (also compiled to WebAssembly for the desktop app)
set(CORE ${CMAKE_CURRENT_SOURCE_DIR}/../../../../core)

add_library(sonata SHARED
    jni.cpp
    ${CORE}/src/engine.cpp
    ${CORE}/src/fx.cpp)

target_include_directories(sonata PRIVATE
    ${CORE}/include
    ${CORE}/src
    ${CORE}/third_party/signalsmith-linear/include
    ${CORE}/third_party/signalsmith-stretch)

# always optimised, debug builds included: the time-stretch is far too slow at -O0
target_compile_options(sonata PRIVATE -O3 -fno-math-errno -ffp-contract=fast -fvisibility=hidden -Wall -Wno-unused-parameter)
target_link_options(sonata PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384)
target_link_libraries(sonata log)
