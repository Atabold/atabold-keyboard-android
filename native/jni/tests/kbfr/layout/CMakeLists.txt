cmake_minimum_required(VERSION 3.22)
project(layout_test LANGUAGES CXX)

set(src "${CMAKE_CURRENT_SOURCE_DIR}/../../../src")
set(layout "${src}/suggest/core/layout")
add_executable(layout_test layout_test.cpp
    "${layout}/proximity_info.cpp" "${layout}/proximity_info_state.cpp"
    "${layout}/proximity_info_state_utils.cpp" "${layout}/proximity_info_params.cpp"
    "${layout}/additional_proximity_chars.cpp" "${src}/utils/char_utils.cpp")
target_compile_features(layout_test PRIVATE cxx_std_17)
target_include_directories(layout_test PRIVATE "${src}")
if(WIN32)
    # The Windows JDK declares jint as long. Use Android's JNI types with the host CRT.
    find_file(ANDROID_JNI_HEADER jni.h REQUIRED
        HINTS "$ENV{ANDROID_NDK_HOME}/toolchains/llvm/prebuilt/windows-x86_64/sysroot/usr/include")
    configure_file(windows_jni.h.in "${CMAKE_CURRENT_BINARY_DIR}/jni.h" @ONLY)
    target_include_directories(layout_test PRIVATE "${CMAKE_CURRENT_BINARY_DIR}")
elseif(NOT ANDROID)
    find_package(JNI REQUIRED)
    target_include_directories(layout_test PRIVATE ${JNI_INCLUDE_DIRS})
endif()
if(MSVC)
    target_compile_definitions(layout_test PRIVATE _USE_MATH_DEFINES)
endif()
enable_testing()
add_test(NAME layout COMMAND layout_test)
