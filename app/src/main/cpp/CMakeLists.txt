# Libreria nativa dei sottotitoli dall'audio: whisper.cpp (solo CPU) + il nostro trascrittore + il ponte JNI.
# I sorgenti di whisper.cpp li scarica la build su GitHub (versione fissata in .github/workflows/build.yml)
# dentro third_party/whisper.cpp; non stanno nel repository.
cmake_minimum_required(VERSION 3.22.1)
project(nihongo_asr C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(WHISPER_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/whisper.cpp)
if (NOT EXISTS ${WHISPER_DIR}/CMakeLists.txt)
    message(FATAL_ERROR "Mancano i sorgenti di whisper.cpp in third_party/whisper.cpp (li scarica la build su GitHub)")
endif()

# whisper.cpp come libreria statica, niente esempi ne' test. OpenMP resta acceso: senza, ggml crea e
# distrugge i suoi thread a ogni calcolo, e il VAD (un calcolo ogni 32 ms di audio) diventa lentissimo.
# La libreria di OpenMP si incorpora (-static-openmp), cosi' non serve libomp.so nell'APK.
# Il Pixel 10 Pro (Tensor G5, core Armv9.2) ha dotprod, i8mm e fp16: sono queste istruzioni a rendere
# veloci le moltiplicazioni dei pesi quantizzati a 8 bit (pesi riordinati e tinyBLAS di llamafile).
# Prima di caricare la libreria, l'app controlla che il processore le abbia (/proc/cpuinfo).
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER OFF CACHE BOOL "" FORCE)
set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP ON CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE ON CACHE BOOL "" FORCE)
set(GGML_CPU_ARM_ARCH "armv8.6-a+dotprod+i8mm+fp16" CACHE STRING "" FORCE)
add_subdirectory(${WHISPER_DIR} whisper EXCLUDE_FROM_ALL)

add_library(nihongo_asr SHARED asr_core.cpp asr_jni.cpp)
target_link_libraries(nihongo_asr PRIVATE whisper)
if (ANDROID)
    target_link_libraries(nihongo_asr PRIVATE log)
    target_link_options(nihongo_asr PRIVATE -fopenmp -static-openmp)
else()
    # prova sul computer (tools/asr/jni): stessa libreria, con il JNI della JDK
    find_package(JNI REQUIRED)
    target_include_directories(nihongo_asr PRIVATE ${JNI_INCLUDE_DIRS})
    set_target_properties(nihongo_asr PROPERTIES POSITION_INDEPENDENT_CODE ON)
endif()
target_compile_options(nihongo_asr PRIVATE -O3 -fvisibility=hidden -ffunction-sections -fdata-sections)
# pagine da 16 KB (Android 15+): la libreria deve essere allineata cosi' anche se il telefono usa pagine da 4 KB
target_link_options(nihongo_asr PRIVATE -Wl,--gc-sections -Wl,--exclude-libs,ALL -Wl,-z,max-page-size=16384)
