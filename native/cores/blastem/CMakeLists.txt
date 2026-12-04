cmake_minimum_required(VERSION 3.22.1)
if(CMAKE_SOURCE_DIR STREQUAL CMAKE_CURRENT_SOURCE_DIR)
    project(retros_blastem_core LANGUAGES C)
endif()
set(BLASTEM_SOURCE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/upstream")
set(BLASTEM_GENERATED_DIR "${CMAKE_CURRENT_BINARY_DIR}/generated")
file(STRINGS "${CMAKE_CURRENT_SOURCE_DIR}/source-files.sha256" BLASTEM_HASHES)
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/source-files.sha256")
foreach(HASH_LINE IN LISTS BLASTEM_HASHES)
    string(SUBSTRING "${HASH_LINE}" 0 64 EXPECTED_HASH)
    string(SUBSTRING "${HASH_LINE}" 66 -1 SOURCE_RELATIVE)
    file(SHA256 "${CMAKE_CURRENT_SOURCE_DIR}/${SOURCE_RELATIVE}" ACTUAL_HASH)
    if(NOT ACTUAL_HASH STREQUAL EXPECTED_HASH)
        message(FATAL_ERROR "BlastEm audited source changed: ${SOURCE_RELATIVE}")
    endif()
    set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/${SOURCE_RELATIVE}")
endforeach()

find_package(Python3 3.10 REQUIRED COMPONENTS Interpreter)
set(GENERATED_NAMES m68k.c m68k.h z80.c z80.h sh2.c sh2.h upd78k2.h rom.db.c systems.cfg.c system.c)
set(GENERATED_FILES ${GENERATED_NAMES})
list(TRANSFORM GENERATED_FILES PREPEND "${BLASTEM_GENERATED_DIR}/")
add_custom_command(OUTPUT ${GENERATED_FILES}
    BYPRODUCTS "${BLASTEM_GENERATED_DIR}/upd78k2.c"
    COMMAND "${Python3_EXECUTABLE}" "${CMAKE_CURRENT_SOURCE_DIR}/generate.py" "${BLASTEM_SOURCE_DIR}" "${BLASTEM_GENERATED_DIR}"
    DEPENDS generate.py upstream/cpu_dsl.py upstream/m68k.cpu upstream/z80.cpu upstream/sh2.cpu upstream/upd78k2.cpu upstream/rom.db upstream/systems.cfg upstream/system.c
    COMMENT "Generating pinned BlastEm portable CPU cores and data" VERBATIM)

# Mirrors Makefile LIBOBJS with NEW_CORE/NEW_Z80, excluding LaserActive (see provenance).
set(BLASTEM_SOURCES
    genesis.c vdp.c io.c romdb.c hash.c xband.c realtec.c i2c.c nor.c 68kinst.c disasm.c
    sega_mapper.c multi_game.c megawifi.c net.c serialize.c terminal.c config.c tern.c util.c paths.c gst.c
    gen.c backend.c mem.c arena.c ym2612.c ymf262.c ym_common.c psg.c wave.c flac.c vgm.c event_log.c render_audio.c rf5c164.c
    saves.c jcart.c gen_player.c coleco.c pico_pcm.c ymz263b.c segacd.c lc8951.c cdimage.c chdimage.c
    cdd_mcu.c cd_graphics.c cdd_fader.c sft_mapper.c mediaplayer.c radica.c 32x.c 32x_video.c sh2_decode.c sh7095.c
    sms.c i8255.c korean_sms_multi.c z80inst.c libblastem.c lib_stubs.c vfs_file.c
    libchdr/libchdr_bitstream.c libchdr/libchdr_cdrom.c libchdr/libchdr_chd.c
    libchdr/libchdr_flac.c libchdr/libchdr_huffman.c libchdr/zstd_stub.c lzma/LzmaDec.c
    zlib/adler32.c zlib/compress.c zlib/crc32.c zlib/deflate.c zlib/gzclose.c zlib/gzlib.c
    zlib/gzread.c zlib/gzwrite.c zlib/infback.c zlib/inffast.c zlib/inflate.c zlib/inftrees.c zlib/trees.c zlib/uncompr.c zlib/zutil.c)
list(TRANSFORM BLASTEM_SOURCES PREPEND "${BLASTEM_SOURCE_DIR}/")
add_library(retros_blastem SHARED ${BLASTEM_SOURCES} ${GENERATED_FILES})
# Generated translation units are large; cap this target independently of Gradle's -j.
set_property(GLOBAL APPEND PROPERTY JOB_POOLS retros_blastem_compile=2)
set_property(TARGET retros_blastem PROPERTY JOB_POOL_COMPILE retros_blastem_compile)
set_target_properties(retros_blastem PROPERTIES C_STANDARD 99 C_STANDARD_REQUIRED YES C_EXTENSIONS YES)
target_include_directories(retros_blastem PRIVATE "${BLASTEM_GENERATED_DIR}" "${BLASTEM_SOURCE_DIR}")
foreach(CHD_SOURCE IN LISTS BLASTEM_SOURCES)
    if(CHD_SOURCE MATCHES "/(libchdr/|lzma/|chdimage\\.c$)")
        set_property(SOURCE "${CHD_SOURCE}" APPEND PROPERTY INCLUDE_DIRECTORIES
            "${BLASTEM_SOURCE_DIR}/libchdr/include" "${BLASTEM_SOURCE_DIR}/libchdr" "${BLASTEM_SOURCE_DIR}/lzma" "${BLASTEM_SOURCE_DIR}/zlib")
    endif()
endforeach()
target_compile_definitions(retros_blastem PRIVATE NEW_CORE=1 NEW_Z80=1 IS_LIB DISABLE_NUKLEAR HAVE_UNISTD_H)
target_compile_options(retros_blastem PRIVATE "$<$<CONFIG:Release>:-O2>" -Wreturn-type -Werror=return-type -Werror=implicit-function-declaration -Wno-unused-value -Wpointer-arith -Werror=pointer-arith)
target_link_libraries(retros_blastem PRIVATE m)
target_link_options(retros_blastem PRIVATE "-Wl,--version-script=${BLASTEM_SOURCE_DIR}/link.T" -Wl,-Bsymbolic -Wl,--no-undefined)
set_property(TARGET retros_blastem APPEND PROPERTY LINK_DEPENDS "${BLASTEM_SOURCE_DIR}/link.T")
