cmake_minimum_required(VERSION 3.24)
project(pale_mirror_recast LANGUAGES CXX)

include(FetchContent)
find_package(JNI REQUIRED COMPONENTS JVM)

set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(CMAKE_CXX_VISIBILITY_PRESET hidden)
set(CMAKE_VISIBILITY_INLINES_HIDDEN ON)
set(CMAKE_POLICY_DEFAULT_CMP0077 NEW)
set(BUILD_SHARED_LIBS OFF)
set(RECASTNAVIGATION_DEMO OFF)
set(RECASTNAVIGATION_TESTS OFF)
set(RECASTNAVIGATION_EXAMPLES OFF)
FetchContent_Declare(recastnavigation
    URL https://codeload.github.com/recastnavigation/recastnavigation/tar.gz/refs/tags/v1.6.0
    URL_HASH SHA256=d48ca0121962fa0639502c0f56c4e3ae72f98e55d88727225444f500775c0074
)
FetchContent_MakeAvailable(recastnavigation)

add_library(pale_mirror_recast SHARED RecastBridge.cpp)
target_compile_features(pale_mirror_recast PRIVATE cxx_std_17)
target_include_directories(pale_mirror_recast PRIVATE ${JNI_INCLUDE_DIRS})
target_link_libraries(pale_mirror_recast PRIVATE RecastNavigation::Recast RecastNavigation::Detour)
set_target_properties(pale_mirror_recast PROPERTIES CXX_VISIBILITY_PRESET hidden VISIBILITY_INLINES_HIDDEN ON)
configure_file(${recastnavigation_SOURCE_DIR}/License.txt LICENSE-Recast.txt COPYONLY)
