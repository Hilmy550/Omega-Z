cmake_minimum_required(VERSION 3.22.1)
project(omegaz_native C)

add_library(omegaz SHARED pty.c)
target_compile_options(omegaz PRIVATE -Wall -Wextra -Werror)
target_link_libraries(omegaz log)
