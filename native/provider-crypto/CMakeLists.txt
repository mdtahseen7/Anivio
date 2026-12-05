cmake_minimum_required(VERSION 3.22)
project(anivio_sec C)

option(ANIVIO_PROVIDER_CRYPTO "Build the Full edition's provider helper" ON)
if(NOT ANIVIO_PROVIDER_CRYPTO)
  return()
endif()

find_package(Python3 REQUIRED COMPONENTS Interpreter)
set(generated_dir "${CMAKE_CURRENT_BINARY_DIR}/provider-keys")
set(generated_header "${generated_dir}/provider_keys_generated.h")
add_custom_target(anivio_provider_key_shares
  COMMAND "${Python3_EXECUTABLE}" "${CMAKE_CURRENT_SOURCE_DIR}/generate-provider-key-shares.py" "${generated_header}"
  BYPRODUCTS "${generated_header}"
  VERBATIM
)
add_library(anivio_sec SHARED provider_jni.c)
add_dependencies(anivio_sec anivio_provider_key_shares)
target_include_directories(anivio_sec PRIVATE "${generated_dir}")
if(MSVC)
  target_compile_options(anivio_sec PRIVATE /O2)
  target_link_options(anivio_sec PRIVATE /DEBUG:NONE)
else()
  target_compile_options(anivio_sec PRIVATE -O3 -fvisibility=hidden)
  if(ANDROID)
    target_link_options(anivio_sec PRIVATE -Wl,--strip-all)
  endif()
endif()
