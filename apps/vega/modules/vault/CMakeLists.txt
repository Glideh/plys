cmake_minimum_required(VERSION 3.22)

project(PlysVault VERSION 1.0 LANGUAGES CXX C)

set(CMAKE_MODULE_PATH ${CMAKE_BINARY_DIR} ${CMAKE_MODULE_PATH})
set(CMAKE_PREFIX_PATH ${CMAKE_BINARY_DIR} ${CMAKE_PREFIX_PATH})

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

find_package(Apmf REQUIRED)
find_package(Kepler REQUIRED)
find_package(turbomoduleAPI CONFIG REQUIRED)

kepler_add_idl_import_library(vault_idl PACKAGES com.amazon.kepler.keystore com.amazon.kepler.crypto)

kepler_add_turbo_module_library(PlysVault SHARED kepler/PlysVault.h kepler/PlysVault.cpp kepler/AutoLinkInit.cpp)

target_link_libraries(PlysVault PRIVATE vault_idl)

install(TARGETS PlysVault)
