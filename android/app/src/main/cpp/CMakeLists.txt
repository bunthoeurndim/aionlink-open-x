cmake_minimum_required(VERSION 3.22.1)
project(aionlink_shell_starter C)

# Build 212: executable packaged as a native lib so AGP extracts it to
# nativeLibraryDir (requires extractNativeLibs / legacy packaging).
# add_executable + OUTPUT_NAME lib*.so is the Shizuku-style trick.
add_executable(aionlink_shell_starter shell_starter.c)
set_target_properties(aionlink_shell_starter PROPERTIES
    OUTPUT_NAME "aionlink_shell_starter"
    PREFIX "lib"
    SUFFIX ".so")
target_compile_options(aionlink_shell_starter PRIVATE -O2 -Wall -Wextra)
