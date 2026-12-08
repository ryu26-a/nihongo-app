# Banco di prova della trascrizione (gira su Linux, in CI e in locale):
#   cmake -S tools/asr -B build/asr -DWHISPER_DIR=/percorso/whisper.cpp -DCMAKE_BUILD_TYPE=Release
#   cmake --build build/asr -j
cmake_minimum_required(VERSION 3.16)
project(asr_prova C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(WHISPER_DIR "" CACHE PATH "sorgenti di whisper.cpp")
if (NOT WHISPER_DIR)
    message(FATAL_ERROR "indica -DWHISPER_DIR=/percorso/di/whisper.cpp")
endif()

set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
add_subdirectory(${WHISPER_DIR} whisper EXCLUDE_FROM_ALL)

set(CORE ${CMAKE_CURRENT_SOURCE_DIR}/../../app/src/main/cpp)
add_executable(prova prova.cpp ${CORE}/asr_core.cpp)
target_include_directories(prova PRIVATE ${CORE})
target_link_libraries(prova PRIVATE whisper)
