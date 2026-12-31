set(TINYASR_ROOT "${CMAKE_CURRENT_SOURCE_DIR}/../../../../../tinyasr")
add_library(tinyasr STATIC IMPORTED)
set_target_properties(tinyasr PROPERTIES
    IMPORTED_LOCATION "${TINYASR_ROOT}/target/aarch64-linux-android/release/libtinyasr.a"
    INTERFACE_INCLUDE_DIRECTORIES "${TINYASR_ROOT}/include")
add_library(tinyasr_jni SHARED tinyasr_jni.cpp)
target_link_options(tinyasr_jni PRIVATE -Wl,--build-id=none -Wl,--exclude-libs,ALL)
target_link_libraries(tinyasr_jni PRIVATE tinyasr log android dl m)
