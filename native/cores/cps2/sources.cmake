# Generated from the pinned CPS-2 GENie target by scripts/vendor-cps2.py.

cps2_target(cps2_7z STATIC
    upstream/3rdparty/lzma/C/7zAlloc.c
    upstream/3rdparty/lzma/C/7zArcIn.c
    upstream/3rdparty/lzma/C/7zBuf.c
    upstream/3rdparty/lzma/C/7zBuf2.c
    upstream/3rdparty/lzma/C/7zCrc.c
    upstream/3rdparty/lzma/C/7zCrcOpt.c
    upstream/3rdparty/lzma/C/7zDec.c
    upstream/3rdparty/lzma/C/7zFile.c
    upstream/3rdparty/lzma/C/7zStream.c
    upstream/3rdparty/lzma/C/Aes.c
    upstream/3rdparty/lzma/C/AesOpt.c
    upstream/3rdparty/lzma/C/Alloc.c
    upstream/3rdparty/lzma/C/Bcj2.c
    upstream/3rdparty/lzma/C/Bra.c
    upstream/3rdparty/lzma/C/Bra86.c
    upstream/3rdparty/lzma/C/BraIA64.c
    upstream/3rdparty/lzma/C/CpuArch.c
    upstream/3rdparty/lzma/C/Delta.c
    upstream/3rdparty/lzma/C/LzFind.c
    upstream/3rdparty/lzma/C/Lzma2Dec.c
    upstream/3rdparty/lzma/C/Lzma2Enc.c
    upstream/3rdparty/lzma/C/Lzma86Dec.c
    upstream/3rdparty/lzma/C/Lzma86Enc.c
    upstream/3rdparty/lzma/C/LzmaDec.c
    upstream/3rdparty/lzma/C/LzmaEnc.c
    upstream/3rdparty/lzma/C/Ppmd7.c
    upstream/3rdparty/lzma/C/Ppmd7Dec.c
    upstream/3rdparty/lzma/C/Ppmd7Enc.c
    upstream/3rdparty/lzma/C/Sha256.c
    upstream/3rdparty/lzma/C/Sort.c
)
target_compile_definitions(cps2_7z PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1 _7ZIP_PPMD_SUPPPORT _7ZIP_ST)

cps2_target(retros_cps2 SHARED
    upstream/generated/mame/cps2/drivlist.cpp
    upstream/src/mame/mame.cpp
    upstream/src/osd/retro/libretro.cpp
    upstream/src/osd/retro/retromain.cpp
    upstream/src/version.cpp
)
target_compile_definitions(retros_cps2 PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1)
target_include_directories(retros_cps2 PRIVATE
    upstream/src/osd/retro/libretro-common/include
    upstream/src/osd
    upstream/src/emu
    upstream/src/devices
    upstream/src/mame
    upstream/src/lib
    upstream/src/lib/util
    upstream/3rdparty
    upstream/generated/mame/layout
    upstream/generated/resource
    upstream/3rdparty/zlib
    upstream/3rdparty/libflac/include
    upstream/src/osd/retro
    upstream/src/osd/modules/render
    upstream/3rdparty/winpcap/Include
    upstream/3rdparty/bgfx/include
    upstream/3rdparty/bx/include
)

cps2_target(cps2_dasm STATIC
    upstream/src/devices/cpu/m68000/m68kdasm.cpp
    upstream/src/devices/cpu/pic16c5x/16c5xdsm.cpp
    upstream/src/devices/cpu/z80/z80dasm.cpp
)
target_compile_definitions(cps2_dasm PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1)
target_include_directories(cps2_dasm PRIVATE
    upstream/src/osd
    upstream/src/emu
    upstream/src/devices
    upstream/src/lib
    upstream/src/lib/util
    upstream/3rdparty
    upstream/generated/emu
    upstream/3rdparty/expat/lib
    upstream/3rdparty/lua/src
)
target_precompile_headers(cps2_dasm PRIVATE "$<$<COMPILE_LANGUAGE:CXX>:${CMAKE_CURRENT_SOURCE_DIR}/upstream/src/emu/emu.h>")

cps2_target(cps2_emu STATIC
    upstream/generated/emu/layout/dualhovu.lh
    upstream/generated/emu/layout/dualhsxs.lh
    upstream/generated/emu/layout/dualhuov.lh
    upstream/generated/emu/layout/horizont.lh
    upstream/generated/emu/layout/lcd.lh
    upstream/generated/emu/layout/lcd_rot.lh
    upstream/generated/emu/layout/noscreens.lh
    upstream/generated/emu/layout/quadhsxs.lh
    upstream/generated/emu/layout/snap.lh
    upstream/generated/emu/layout/svg.lh
    upstream/generated/emu/layout/triphsxs.lh
    upstream/generated/emu/layout/vertical.lh
    upstream/generated/emu/ui/uicmd14.fh
    upstream/generated/emu/uismall.fh
    upstream/src/emu/addrmap.cpp
    upstream/src/emu/attotime.cpp
    upstream/src/emu/bookkeeping.cpp
    upstream/src/emu/config.cpp
    upstream/src/emu/crsshair.cpp
    upstream/src/emu/debug/debugcmd.cpp
    upstream/src/emu/debug/debugcon.cpp
    upstream/src/emu/debug/debugcpu.cpp
    upstream/src/emu/debug/debughlp.cpp
    upstream/src/emu/debug/debugvw.cpp
    upstream/src/emu/debug/dvbpoints.cpp
    upstream/src/emu/debug/dvdisasm.cpp
    upstream/src/emu/debug/dvmemory.cpp
    upstream/src/emu/debug/dvstate.cpp
    upstream/src/emu/debug/dvtext.cpp
    upstream/src/emu/debug/dvwpoints.cpp
    upstream/src/emu/debug/express.cpp
    upstream/src/emu/debug/textbuf.cpp
    upstream/src/emu/debugger.cpp
    upstream/src/emu/devcb.cpp
    upstream/src/emu/devcpu.cpp
    upstream/src/emu/devdelegate.cpp
    upstream/src/emu/devfind.cpp
    upstream/src/emu/device.cpp
    upstream/src/emu/didisasm.cpp
    upstream/src/emu/diexec.cpp
    upstream/src/emu/digfx.cpp
    upstream/src/emu/diimage.cpp
    upstream/src/emu/dimemory.cpp
    upstream/src/emu/dinetwork.cpp
    upstream/src/emu/dinvram.cpp
    upstream/src/emu/dioutput.cpp
    upstream/src/emu/dipty.cpp
    upstream/src/emu/dirtc.cpp
    upstream/src/emu/diserial.cpp
    upstream/src/emu/dislot.cpp
    upstream/src/emu/disound.cpp
    upstream/src/emu/dispatch.cpp
    upstream/src/emu/distate.cpp
    upstream/src/emu/divideo.cpp
    upstream/src/emu/divtlb.cpp
    upstream/src/emu/drawgfx.cpp
    upstream/src/emu/drivenum.cpp
    upstream/src/emu/driver.cpp
    upstream/src/emu/drivers/empty.cpp
    upstream/src/emu/emualloc.cpp
    upstream/src/emu/emucore.cpp
    upstream/src/emu/emumem.cpp
    upstream/src/emu/emuopts.cpp
    upstream/src/emu/emupal.cpp
    upstream/src/emu/fileio.cpp
    upstream/src/emu/hash.cpp
    upstream/src/emu/hashfile.cpp
    upstream/src/emu/image.cpp
    upstream/src/emu/input.cpp
    upstream/src/emu/ioport.cpp
    upstream/src/emu/machine.cpp
    upstream/src/emu/mconfig.cpp
    upstream/src/emu/memarray.cpp
    upstream/src/emu/network.cpp
    upstream/src/emu/output.cpp
    upstream/src/emu/parameters.cpp
    upstream/src/emu/profiler.cpp
    upstream/src/emu/render.cpp
    upstream/src/emu/rendfont.cpp
    upstream/src/emu/rendlay.cpp
    upstream/src/emu/rendutil.cpp
    upstream/src/emu/romload.cpp
    upstream/src/emu/save.cpp
    upstream/src/emu/schedule.cpp
    upstream/src/emu/screen.cpp
    upstream/src/emu/softlist.cpp
    upstream/src/emu/sound.cpp
    upstream/src/emu/speaker.cpp
    upstream/src/emu/tilemap.cpp
    upstream/src/emu/timer.cpp
    upstream/src/emu/uiinput.cpp
    upstream/src/emu/validity.cpp
    upstream/src/emu/video.cpp
    upstream/src/emu/video/generic.cpp
    upstream/src/emu/video/resnet.cpp
    upstream/src/emu/video/rgbgen.cpp
    upstream/src/emu/video/rgbsse.cpp
    upstream/src/emu/video/rgbvmx.cpp
)
target_compile_definitions(cps2_emu PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1)
target_include_directories(cps2_emu PRIVATE
    upstream/src/osd
    upstream/src/emu
    upstream/src/lib
    upstream/src/lib/util
    upstream/3rdparty
    upstream/generated/emu
    upstream/generated/emu/layout
    upstream/3rdparty/expat/lib
    upstream/3rdparty/lua/src
    upstream/3rdparty/zlib
    upstream/3rdparty/libflac/include
)
target_precompile_headers(cps2_emu PRIVATE "$<$<COMPILE_LANGUAGE:CXX>:${CMAKE_CURRENT_SOURCE_DIR}/upstream/src/emu/emu.h>")

cps2_target(cps2_expat STATIC
    upstream/3rdparty/expat/lib/xmlparse.c
    upstream/3rdparty/expat/lib/xmlrole.c
    upstream/3rdparty/expat/lib/xmltok.c
)
target_compile_definitions(cps2_expat PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1 HAVE_MEMMOVE HAVE_STDINT_H HAVE_STDLIB_H HAVE_STRING_H [=[PACKAGE_BUGREPORT="expat-bugs@libexpat.org"]=] [=[PACKAGE_NAME="expat"]=] [=[PACKAGE_STRING="expat 2.1.1"]=] [=[PACKAGE_TARNAME="expat"]=] [=[PACKAGE_URL=""]=] [=[PACKAGE_VERSION="2.1.1"]=] STDC_HEADERS XML_CONTEXT_BYTES=1024 XML_DTD XML_NS BYTEORDER=1234)

cps2_target(cps2_flac STATIC
    upstream/3rdparty/libflac/src/libFLAC/bitmath.c
    upstream/3rdparty/libflac/src/libFLAC/bitreader.c
    upstream/3rdparty/libflac/src/libFLAC/bitwriter.c
    upstream/3rdparty/libflac/src/libFLAC/cpu.c
    upstream/3rdparty/libflac/src/libFLAC/crc.c
    upstream/3rdparty/libflac/src/libFLAC/fixed.c
    upstream/3rdparty/libflac/src/libFLAC/float.c
    upstream/3rdparty/libflac/src/libFLAC/format.c
    upstream/3rdparty/libflac/src/libFLAC/lpc.c
    upstream/3rdparty/libflac/src/libFLAC/md5.c
    upstream/3rdparty/libflac/src/libFLAC/memory.c
    upstream/3rdparty/libflac/src/libFLAC/stream_decoder.c
    upstream/3rdparty/libflac/src/libFLAC/stream_encoder.c
    upstream/3rdparty/libflac/src/libFLAC/stream_encoder_framing.c
    upstream/3rdparty/libflac/src/libFLAC/window.c
)
target_compile_definitions(cps2_flac PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1 WORDS_BIGENDIAN=0 FLAC__NO_ASM _LARGEFILE_SOURCE _FILE_OFFSET_BITS=64 FLAC__HAS_OGG=0 HAVE_CONFIG_H=1)
target_include_directories(cps2_flac PRIVATE
    upstream/3rdparty/libflac/src/libFLAC/include
    upstream/3rdparty/libflac/include
)

cps2_target(cps2_formats STATIC
    upstream/src/lib/formats/2d_dsk.cpp
    upstream/src/lib/formats/a26_cas.cpp
    upstream/src/lib/formats/a5105_dsk.cpp
    upstream/src/lib/formats/abc800_dsk.cpp
    upstream/src/lib/formats/abcfd2_dsk.cpp
    upstream/src/lib/formats/ace_tap.cpp
    upstream/src/lib/formats/adam_cas.cpp
    upstream/src/lib/formats/adam_dsk.cpp
    upstream/src/lib/formats/ami_dsk.cpp
    upstream/src/lib/formats/ap2_dsk.cpp
    upstream/src/lib/formats/ap_dsk35.cpp
    upstream/src/lib/formats/apf_apt.cpp
    upstream/src/lib/formats/apollo_dsk.cpp
    upstream/src/lib/formats/applix_dsk.cpp
    upstream/src/lib/formats/apridisk.cpp
    upstream/src/lib/formats/asst128_dsk.cpp
    upstream/src/lib/formats/atari_dsk.cpp
    upstream/src/lib/formats/atom_dsk.cpp
    upstream/src/lib/formats/atom_tap.cpp
    upstream/src/lib/formats/basicdsk.cpp
    upstream/src/lib/formats/bbc_dsk.cpp
    upstream/src/lib/formats/bw12_dsk.cpp
    upstream/src/lib/formats/bw2_dsk.cpp
    upstream/src/lib/formats/c3040_dsk.cpp
    upstream/src/lib/formats/c4040_dsk.cpp
    upstream/src/lib/formats/c8280_dsk.cpp
    upstream/src/lib/formats/camplynx_cas.cpp
    upstream/src/lib/formats/camplynx_dsk.cpp
    upstream/src/lib/formats/cassimg.cpp
    upstream/src/lib/formats/cbm_crt.cpp
    upstream/src/lib/formats/cbm_tap.cpp
    upstream/src/lib/formats/ccvf_dsk.cpp
    upstream/src/lib/formats/cd90_640_dsk.cpp
    upstream/src/lib/formats/cgen_cas.cpp
    upstream/src/lib/formats/cgenie_dsk.cpp
    upstream/src/lib/formats/coco_cas.cpp
    upstream/src/lib/formats/comx35_dsk.cpp
    upstream/src/lib/formats/concept_dsk.cpp
    upstream/src/lib/formats/coupedsk.cpp
    upstream/src/lib/formats/cpis_dsk.cpp
    upstream/src/lib/formats/cqm_dsk.cpp
    upstream/src/lib/formats/csw_cas.cpp
    upstream/src/lib/formats/d64_dsk.cpp
    upstream/src/lib/formats/d71_dsk.cpp
    upstream/src/lib/formats/d80_dsk.cpp
    upstream/src/lib/formats/d81_dsk.cpp
    upstream/src/lib/formats/d82_dsk.cpp
    upstream/src/lib/formats/d88_dsk.cpp
    upstream/src/lib/formats/dcp_dsk.cpp
    upstream/src/lib/formats/dfi_dsk.cpp
    upstream/src/lib/formats/dim_dsk.cpp
    upstream/src/lib/formats/dip_dsk.cpp
    upstream/src/lib/formats/dmk_dsk.cpp
    upstream/src/lib/formats/dmv_dsk.cpp
    upstream/src/lib/formats/dsk_dsk.cpp
    upstream/src/lib/formats/ep64_dsk.cpp
    upstream/src/lib/formats/esq16_dsk.cpp
    upstream/src/lib/formats/esq8_dsk.cpp
    upstream/src/lib/formats/excali64_dsk.cpp
    upstream/src/lib/formats/fc100_cas.cpp
    upstream/src/lib/formats/fdd_dsk.cpp
    upstream/src/lib/formats/fdi_dsk.cpp
    upstream/src/lib/formats/flex_dsk.cpp
    upstream/src/lib/formats/flopimg.cpp
    upstream/src/lib/formats/fm7_cas.cpp
    upstream/src/lib/formats/fmsx_cas.cpp
    upstream/src/lib/formats/fmtowns_dsk.cpp
    upstream/src/lib/formats/fsd_dsk.cpp
    upstream/src/lib/formats/g64_dsk.cpp
    upstream/src/lib/formats/gtp_cas.cpp
    upstream/src/lib/formats/guab_dsk.cpp
    upstream/src/lib/formats/hect_dsk.cpp
    upstream/src/lib/formats/hect_tap.cpp
    upstream/src/lib/formats/hector_minidisc.cpp
    upstream/src/lib/formats/hxcmfm_dsk.cpp
    upstream/src/lib/formats/imageutl.cpp
    upstream/src/lib/formats/imd_dsk.cpp
    upstream/src/lib/formats/ioprocs.cpp
    upstream/src/lib/formats/ipf_dsk.cpp
    upstream/src/lib/formats/iq151_dsk.cpp
    upstream/src/lib/formats/itt3030_dsk.cpp
    upstream/src/lib/formats/jvc_dsk.cpp
    upstream/src/lib/formats/kaypro_dsk.cpp
    upstream/src/lib/formats/kc85_dsk.cpp
    upstream/src/lib/formats/kc_cas.cpp
    upstream/src/lib/formats/kim1_cas.cpp
    upstream/src/lib/formats/lviv_lvt.cpp
    upstream/src/lib/formats/m20_dsk.cpp
    upstream/src/lib/formats/m5_dsk.cpp
    upstream/src/lib/formats/mbee_cas.cpp
    upstream/src/lib/formats/mfi_dsk.cpp
    upstream/src/lib/formats/mfm_hd.cpp
    upstream/src/lib/formats/mm_dsk.cpp
    upstream/src/lib/formats/msx_dsk.cpp
    upstream/src/lib/formats/mz_cas.cpp
    upstream/src/lib/formats/nanos_dsk.cpp
    upstream/src/lib/formats/nascom_dsk.cpp
    upstream/src/lib/formats/naslite_dsk.cpp
    upstream/src/lib/formats/nes_dsk.cpp
    upstream/src/lib/formats/nfd_dsk.cpp
    upstream/src/lib/formats/orao_cas.cpp
    upstream/src/lib/formats/oric_dsk.cpp
    upstream/src/lib/formats/oric_tap.cpp
    upstream/src/lib/formats/p6001_cas.cpp
    upstream/src/lib/formats/pasti_dsk.cpp
    upstream/src/lib/formats/pc98_dsk.cpp
    upstream/src/lib/formats/pc98fdi_dsk.cpp
    upstream/src/lib/formats/pc_dsk.cpp
    upstream/src/lib/formats/phc25_cas.cpp
    upstream/src/lib/formats/pk8020_dsk.cpp
    upstream/src/lib/formats/pmd_cas.cpp
    upstream/src/lib/formats/primoptp.cpp
    upstream/src/lib/formats/pyldin_dsk.cpp
    upstream/src/lib/formats/ql_dsk.cpp
    upstream/src/lib/formats/rk_cas.cpp
    upstream/src/lib/formats/rx50_dsk.cpp
    upstream/src/lib/formats/sc3000_bit.cpp
    upstream/src/lib/formats/sf7000_dsk.cpp
    upstream/src/lib/formats/smx_dsk.cpp
    upstream/src/lib/formats/sol_cas.cpp
    upstream/src/lib/formats/sorc_cas.cpp
    upstream/src/lib/formats/sorc_dsk.cpp
    upstream/src/lib/formats/sord_cas.cpp
    upstream/src/lib/formats/spc1000_cas.cpp
    upstream/src/lib/formats/st_dsk.cpp
    upstream/src/lib/formats/svi_cas.cpp
    upstream/src/lib/formats/svi_dsk.cpp
    upstream/src/lib/formats/tandy2k_dsk.cpp
    upstream/src/lib/formats/td0_dsk.cpp
    upstream/src/lib/formats/thom_cas.cpp
    upstream/src/lib/formats/thom_dsk.cpp
    upstream/src/lib/formats/ti99_dsk.cpp
    upstream/src/lib/formats/tiki100_dsk.cpp
    upstream/src/lib/formats/trd_dsk.cpp
    upstream/src/lib/formats/trs80_dsk.cpp
    upstream/src/lib/formats/trs_cas.cpp
    upstream/src/lib/formats/tvc_cas.cpp
    upstream/src/lib/formats/tvc_dsk.cpp
    upstream/src/lib/formats/tzx_cas.cpp
    upstream/src/lib/formats/uef_cas.cpp
    upstream/src/lib/formats/upd765_dsk.cpp
    upstream/src/lib/formats/vdk_dsk.cpp
    upstream/src/lib/formats/vector06_dsk.cpp
    upstream/src/lib/formats/vg5k_cas.cpp
    upstream/src/lib/formats/victor9k_dsk.cpp
    upstream/src/lib/formats/vt_cas.cpp
    upstream/src/lib/formats/wavfile.cpp
    upstream/src/lib/formats/wd177x_dsk.cpp
    upstream/src/lib/formats/x07_cas.cpp
    upstream/src/lib/formats/x1_tap.cpp
    upstream/src/lib/formats/xdf_dsk.cpp
    upstream/src/lib/formats/zx81_p.cpp
)
target_compile_definitions(cps2_formats PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1)
target_include_directories(cps2_formats PRIVATE
    upstream/src/osd
    upstream/src/emu
    upstream/src/lib
    upstream/src/lib/util
    upstream/3rdparty
    upstream/3rdparty/zlib
)

cps2_target(cps2_frontend STATIC
    upstream/src/frontend/mame/audit.cpp
    upstream/src/frontend/mame/cheat.cpp
    upstream/src/frontend/mame/clifront.cpp
    upstream/src/frontend/mame/info.cpp
    upstream/src/frontend/mame/language.cpp
    upstream/src/frontend/mame/luaengine.cpp
    upstream/src/frontend/mame/mame.cpp
    upstream/src/frontend/mame/mameopts.cpp
    upstream/src/frontend/mame/pluginopts.cpp
    upstream/src/frontend/mame/ui/auditmenu.cpp
    upstream/src/frontend/mame/ui/barcode.cpp
    upstream/src/frontend/mame/ui/cheatopt.cpp
    upstream/src/frontend/mame/ui/custmenu.cpp
    upstream/src/frontend/mame/ui/custui.cpp
    upstream/src/frontend/mame/ui/datfile.cpp
    upstream/src/frontend/mame/ui/datmenu.cpp
    upstream/src/frontend/mame/ui/devopt.cpp
    upstream/src/frontend/mame/ui/dirmenu.cpp
    upstream/src/frontend/mame/ui/filemngr.cpp
    upstream/src/frontend/mame/ui/filesel.cpp
    upstream/src/frontend/mame/ui/floppycntrl.cpp
    upstream/src/frontend/mame/ui/imgcntrl.cpp
    upstream/src/frontend/mame/ui/info.cpp
    upstream/src/frontend/mame/ui/info_pty.cpp
    upstream/src/frontend/mame/ui/inifile.cpp
    upstream/src/frontend/mame/ui/inputmap.cpp
    upstream/src/frontend/mame/ui/mainmenu.cpp
    upstream/src/frontend/mame/ui/menu.cpp
    upstream/src/frontend/mame/ui/miscmenu.cpp
    upstream/src/frontend/mame/ui/moptions.cpp
    upstream/src/frontend/mame/ui/optsmenu.cpp
    upstream/src/frontend/mame/ui/pluginopt.cpp
    upstream/src/frontend/mame/ui/selector.cpp
    upstream/src/frontend/mame/ui/selgame.cpp
    upstream/src/frontend/mame/ui/selsoft.cpp
    upstream/src/frontend/mame/ui/simpleselgame.cpp
    upstream/src/frontend/mame/ui/sliders.cpp
    upstream/src/frontend/mame/ui/slotopt.cpp
    upstream/src/frontend/mame/ui/sndmenu.cpp
    upstream/src/frontend/mame/ui/submenu.cpp
    upstream/src/frontend/mame/ui/swlist.cpp
    upstream/src/frontend/mame/ui/tapectrl.cpp
    upstream/src/frontend/mame/ui/ui.cpp
    upstream/src/frontend/mame/ui/utils.cpp
    upstream/src/frontend/mame/ui/videoopt.cpp
    upstream/src/frontend/mame/ui/viewgfx.cpp
)
target_compile_definitions(cps2_frontend PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1)
target_include_directories(cps2_frontend PRIVATE
    upstream/src/osd
    upstream/src/emu
    upstream/src/frontend/mame
    upstream/src/devices
    upstream/src/lib
    upstream/src/lib/util
    upstream/3rdparty/rapidjson/include
    upstream/3rdparty
    upstream/generated/emu
    upstream/generated/emu/layout
    upstream/3rdparty/expat/lib
    upstream/3rdparty/lua/src
    upstream/3rdparty/zlib
    upstream/3rdparty/libflac/include
)
target_precompile_headers(cps2_frontend PRIVATE "$<$<COMPILE_LANGUAGE:CXX>:${CMAKE_CURRENT_SOURCE_DIR}/upstream/src/emu/emu.h>")

cps2_target(cps2_http-parser STATIC
    upstream/3rdparty/http-parser/http_parser.c
)
target_compile_definitions(cps2_http-parser PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1)

cps2_target(cps2_jpeg STATIC
    upstream/3rdparty/libjpeg/jaricom.c
    upstream/3rdparty/libjpeg/jcapimin.c
    upstream/3rdparty/libjpeg/jcapistd.c
    upstream/3rdparty/libjpeg/jcarith.c
    upstream/3rdparty/libjpeg/jccoefct.c
    upstream/3rdparty/libjpeg/jccolor.c
    upstream/3rdparty/libjpeg/jcdctmgr.c
    upstream/3rdparty/libjpeg/jchuff.c
    upstream/3rdparty/libjpeg/jcinit.c
    upstream/3rdparty/libjpeg/jcmainct.c
    upstream/3rdparty/libjpeg/jcmarker.c
    upstream/3rdparty/libjpeg/jcmaster.c
    upstream/3rdparty/libjpeg/jcomapi.c
    upstream/3rdparty/libjpeg/jcparam.c
    upstream/3rdparty/libjpeg/jcprepct.c
    upstream/3rdparty/libjpeg/jcsample.c
    upstream/3rdparty/libjpeg/jctrans.c
    upstream/3rdparty/libjpeg/jdapimin.c
    upstream/3rdparty/libjpeg/jdapistd.c
    upstream/3rdparty/libjpeg/jdarith.c
    upstream/3rdparty/libjpeg/jdatadst.c
    upstream/3rdparty/libjpeg/jdatasrc.c
    upstream/3rdparty/libjpeg/jdcoefct.c
    upstream/3rdparty/libjpeg/jdcolor.c
    upstream/3rdparty/libjpeg/jddctmgr.c
    upstream/3rdparty/libjpeg/jdhuff.c
    upstream/3rdparty/libjpeg/jdinput.c
    upstream/3rdparty/libjpeg/jdmainct.c
    upstream/3rdparty/libjpeg/jdmarker.c
    upstream/3rdparty/libjpeg/jdmaster.c
    upstream/3rdparty/libjpeg/jdmerge.c
    upstream/3rdparty/libjpeg/jdpostct.c
    upstream/3rdparty/libjpeg/jdsample.c
    upstream/3rdparty/libjpeg/jdtrans.c
    upstream/3rdparty/libjpeg/jerror.c
    upstream/3rdparty/libjpeg/jfdctflt.c
    upstream/3rdparty/libjpeg/jfdctfst.c
    upstream/3rdparty/libjpeg/jfdctint.c
    upstream/3rdparty/libjpeg/jidctflt.c
    upstream/3rdparty/libjpeg/jidctfst.c
    upstream/3rdparty/libjpeg/jidctint.c
    upstream/3rdparty/libjpeg/jmemansi.c
    upstream/3rdparty/libjpeg/jmemmgr.c
    upstream/3rdparty/libjpeg/jquant1.c
    upstream/3rdparty/libjpeg/jquant2.c
    upstream/3rdparty/libjpeg/jutils.c
)
target_compile_definitions(cps2_jpeg PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1)

cps2_target(cps2_lua STATIC
    upstream/3rdparty/lua/src/lapi.c
    upstream/3rdparty/lua/src/lauxlib.c
    upstream/3rdparty/lua/src/lbaselib.c
    upstream/3rdparty/lua/src/lbitlib.c
    upstream/3rdparty/lua/src/lcode.c
    upstream/3rdparty/lua/src/lcorolib.c
    upstream/3rdparty/lua/src/lctype.c
    upstream/3rdparty/lua/src/ldblib.c
    upstream/3rdparty/lua/src/ldebug.c
    upstream/3rdparty/lua/src/ldo.c
    upstream/3rdparty/lua/src/ldump.c
    upstream/3rdparty/lua/src/lfunc.c
    upstream/3rdparty/lua/src/lgc.c
    upstream/3rdparty/lua/src/linit.c
    upstream/3rdparty/lua/src/liolib.c
    upstream/3rdparty/lua/src/llex.c
    upstream/3rdparty/lua/src/lmathlib.c
    upstream/3rdparty/lua/src/lmem.c
    upstream/3rdparty/lua/src/loadlib.c
    upstream/3rdparty/lua/src/lobject.c
    upstream/3rdparty/lua/src/lopcodes.c
    upstream/3rdparty/lua/src/loslib.c
    upstream/3rdparty/lua/src/lparser.c
    upstream/3rdparty/lua/src/lstate.c
    upstream/3rdparty/lua/src/lstring.c
    upstream/3rdparty/lua/src/lstrlib.c
    upstream/3rdparty/lua/src/ltable.c
    upstream/3rdparty/lua/src/ltablib.c
    upstream/3rdparty/lua/src/ltm.c
    upstream/3rdparty/lua/src/lundump.c
    upstream/3rdparty/lua/src/lutf8lib.c
    upstream/3rdparty/lua/src/lvm.c
    upstream/3rdparty/lua/src/lzio.c
)
target_compile_definitions(cps2_lua PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1 LUA_USE_POSIX)
target_include_directories(cps2_lua PRIVATE
    upstream/3rdparty
)

cps2_target(cps2_lualibs STATIC
    upstream/3rdparty/lsqlite3/lsqlite3.c
    upstream/3rdparty/lua-zlib/lua_zlib.c
    upstream/3rdparty/luafilesystem/src/lfs.c
)
target_compile_definitions(cps2_lualibs PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1)
target_include_directories(cps2_lualibs PRIVATE
    upstream/3rdparty
    upstream/3rdparty/lua/src
    upstream/3rdparty/zlib
    upstream/3rdparty/sqlite3
)

cps2_target(cps2_mame_cps2 STATIC
    upstream/src/mame/drivers/cps1.cpp
    upstream/src/mame/drivers/cps2.cpp
    upstream/src/mame/machine/cps2crypt.cpp
    upstream/src/mame/machine/kabuki.cpp
    upstream/src/mame/video/cps1.cpp
)
target_compile_definitions(cps2_mame_cps2 PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1)
target_include_directories(cps2_mame_cps2 PRIVATE
    upstream/src/osd
    upstream/src/emu
    upstream/src/devices
    upstream/src/mame
    upstream/src/lib
    upstream/src/lib/util
    upstream/src/lib/netlist
    upstream/3rdparty
    upstream/generated/mame/layout
    upstream/3rdparty/zlib
    upstream/3rdparty/libflac/include
)

cps2_target(cps2_netlist STATIC
    upstream/src/lib/netlist/analog/nld_bjt.cpp
    upstream/src/lib/netlist/analog/nld_fourterm.cpp
    upstream/src/lib/netlist/analog/nld_opamps.cpp
    upstream/src/lib/netlist/analog/nld_switches.cpp
    upstream/src/lib/netlist/analog/nld_twoterm.cpp
    upstream/src/lib/netlist/devices/net_lib.cpp
    upstream/src/lib/netlist/devices/nld_4020.cpp
    upstream/src/lib/netlist/devices/nld_4066.cpp
    upstream/src/lib/netlist/devices/nld_74107.cpp
    upstream/src/lib/netlist/devices/nld_74123.cpp
    upstream/src/lib/netlist/devices/nld_74153.cpp
    upstream/src/lib/netlist/devices/nld_74175.cpp
    upstream/src/lib/netlist/devices/nld_74192.cpp
    upstream/src/lib/netlist/devices/nld_74193.cpp
    upstream/src/lib/netlist/devices/nld_74279.cpp
    upstream/src/lib/netlist/devices/nld_7448.cpp
    upstream/src/lib/netlist/devices/nld_7450.cpp
    upstream/src/lib/netlist/devices/nld_7474.cpp
    upstream/src/lib/netlist/devices/nld_7483.cpp
    upstream/src/lib/netlist/devices/nld_7490.cpp
    upstream/src/lib/netlist/devices/nld_7493.cpp
    upstream/src/lib/netlist/devices/nld_74ls629.cpp
    upstream/src/lib/netlist/devices/nld_82S16.cpp
    upstream/src/lib/netlist/devices/nld_9310.cpp
    upstream/src/lib/netlist/devices/nld_9312.cpp
    upstream/src/lib/netlist/devices/nld_9316.cpp
    upstream/src/lib/netlist/devices/nld_legacy.cpp
    upstream/src/lib/netlist/devices/nld_log.cpp
    upstream/src/lib/netlist/devices/nld_mm5837.cpp
    upstream/src/lib/netlist/devices/nld_ne555.cpp
    upstream/src/lib/netlist/devices/nld_r2r_dac.cpp
    upstream/src/lib/netlist/devices/nld_system.cpp
    upstream/src/lib/netlist/devices/nld_truthtable.cpp
    upstream/src/lib/netlist/macro/nlm_cd4xxx.cpp
    upstream/src/lib/netlist/macro/nlm_opamp.cpp
    upstream/src/lib/netlist/macro/nlm_other.cpp
    upstream/src/lib/netlist/macro/nlm_ttl74xx.cpp
    upstream/src/lib/netlist/nl_base.cpp
    upstream/src/lib/netlist/nl_factory.cpp
    upstream/src/lib/netlist/nl_parser.cpp
    upstream/src/lib/netlist/nl_setup.cpp
    upstream/src/lib/netlist/plib/palloc.cpp
    upstream/src/lib/netlist/plib/pdynlib.cpp
    upstream/src/lib/netlist/plib/pfmtlog.cpp
    upstream/src/lib/netlist/plib/pparser.cpp
    upstream/src/lib/netlist/plib/pstate.cpp
    upstream/src/lib/netlist/plib/pstream.cpp
    upstream/src/lib/netlist/plib/pstring.cpp
    upstream/src/lib/netlist/solver/nld_solver.cpp
    upstream/src/lib/netlist/tools/nl_convert.cpp
)
target_compile_definitions(cps2_netlist PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1)
target_include_directories(cps2_netlist PRIVATE
    upstream/src/lib/netlist
    upstream/src/osd
    upstream/src/lib/util
)

cps2_target(cps2_ocore_retro STATIC
    upstream/src/osd/modules/file/posixfile.cpp
    upstream/src/osd/modules/file/posixptty.cpp
    upstream/src/osd/modules/file/posixsocket.cpp
    upstream/src/osd/modules/file/retrofile.cpp
    upstream/src/osd/modules/font/font_none.cpp
    upstream/src/osd/modules/lib/osdlib_retro.cpp
    upstream/src/osd/modules/midi/none.cpp
    upstream/src/osd/modules/osdmodule.cpp
    upstream/src/osd/modules/output/console.cpp
    upstream/src/osd/modules/output/none.cpp
    upstream/src/osd/osdcore.cpp
    upstream/src/osd/osdsync.cpp
    upstream/src/osd/retro/retrodir.cpp
    upstream/src/osd/strconv.cpp
    upstream/src/osd/watchdog.cpp
)
target_compile_definitions(cps2_ocore_retro PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1 OSD_RETRO USE_QTDEBUG=0 USE_SDL=0 SDLMAME_NOASM=0 USE_OPENGL=0)
target_include_directories(cps2_ocore_retro PRIVATE
    upstream/src/emu
    upstream/src/osd
    upstream/src/lib
    upstream/src/lib/util
    upstream/src/osd/retro
    upstream/src/osd/retro/libretro-common/include
)

cps2_target(cps2_optional STATIC
    upstream/src/devices/cpu/dsp16/dsp16.cpp
    upstream/src/devices/cpu/dsp16/dsp16dis.cpp
    upstream/src/devices/cpu/m68000/m68kcpu.cpp
    upstream/src/devices/cpu/m68000/m68kops.cpp
    upstream/src/devices/cpu/pic16c5x/pic16c5x.cpp
    upstream/src/devices/cpu/z80/kl5c80a12.cpp
    upstream/src/devices/cpu/z80/tmpz84c011.cpp
    upstream/src/devices/cpu/z80/tmpz84c015.cpp
    upstream/src/devices/cpu/z80/z80.cpp
    upstream/src/devices/cpu/z80/z80daisy.cpp
    upstream/src/devices/imagedev/bitbngr.cpp
    upstream/src/devices/imagedev/cassette.cpp
    upstream/src/devices/imagedev/chd_cd.cpp
    upstream/src/devices/imagedev/diablo.cpp
    upstream/src/devices/imagedev/flopdrv.cpp
    upstream/src/devices/imagedev/floppy.cpp
    upstream/src/devices/imagedev/harddriv.cpp
    upstream/src/devices/imagedev/mfmhd.cpp
    upstream/src/devices/imagedev/midiin.cpp
    upstream/src/devices/imagedev/midiout.cpp
    upstream/src/devices/imagedev/printer.cpp
    upstream/src/devices/imagedev/snapquik.cpp
    upstream/src/devices/machine/bcreader.cpp
    upstream/src/devices/machine/buffer.cpp
    upstream/src/devices/machine/clock.cpp
    upstream/src/devices/machine/eeprom.cpp
    upstream/src/devices/machine/eeprompar.cpp
    upstream/src/devices/machine/eepromser.cpp
    upstream/src/devices/machine/gen_latch.cpp
    upstream/src/devices/machine/keyboard.cpp
    upstream/src/devices/machine/laserdsc.cpp
    upstream/src/devices/machine/latch.cpp
    upstream/src/devices/machine/legscsi.cpp
    upstream/src/devices/machine/nvram.cpp
    upstream/src/devices/machine/ram.cpp
    upstream/src/devices/machine/terminal.cpp
    upstream/src/devices/machine/timekpr.cpp
    upstream/src/devices/sound/2151intf.cpp
    upstream/src/devices/sound/flt_rc.cpp
    upstream/src/devices/sound/flt_vol.cpp
    upstream/src/devices/sound/msm5205.cpp
    upstream/src/devices/sound/okiadpcm.cpp
    upstream/src/devices/sound/okim6295.cpp
    upstream/src/devices/sound/qsound.cpp
    upstream/src/devices/sound/samples.cpp
    upstream/src/devices/sound/ym2151.cpp
    upstream/src/devices/video/cgapal.cpp
    upstream/src/devices/video/sprite.cpp
    upstream/src/devices/video/vector.cpp
)
target_compile_definitions(cps2_optional PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1)
target_include_directories(cps2_optional PRIVATE
    upstream/src/osd
    upstream/src/emu
    upstream/src/devices
    upstream/src/lib/netlist
    upstream/src/mame
    upstream/src/lib
    upstream/src/lib/util
    upstream/3rdparty
    upstream/generated/emu
    upstream/generated/emu/layout
    upstream/3rdparty/expat/lib
    upstream/3rdparty/lua/src
    upstream/3rdparty/libflac/include
)
target_precompile_headers(cps2_optional PRIVATE "$<$<COMPILE_LANGUAGE:CXX>:${CMAKE_CURRENT_SOURCE_DIR}/upstream/src/emu/emu.h>")

cps2_target(cps2_osd_retro STATIC
    upstream/src/osd/modules/debugger/none.cpp
    upstream/src/osd/modules/input/input_common.cpp
    upstream/src/osd/modules/input/input_none.cpp
    upstream/src/osd/modules/lib/osdobj_common.cpp
    upstream/src/osd/modules/midi/none.cpp
    upstream/src/osd/modules/netdev/none.cpp
    upstream/src/osd/modules/netdev/pcap.cpp
    upstream/src/osd/modules/netdev/taptun.cpp
    upstream/src/osd/modules/sound/none.cpp
    upstream/src/osd/modules/sound/retro_sound.cpp
    upstream/src/osd/osdnet.cpp
    upstream/src/osd/retro/retromain.cpp
)
target_compile_definitions(cps2_osd_retro PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1 OSD_RETRO USE_QTDEBUG=0 USE_SDL=0 SDLMAME_NOASM=0 USE_OPENGL=0 NO_USE_MIDI)
target_include_directories(cps2_osd_retro PRIVATE
    upstream/3rdparty
    upstream/3rdparty/bx/include
    upstream/3rdparty/winpcap/Include
    upstream/src/emu
    upstream/src/lib
    upstream/src/lib/util
    upstream/src/osd
    upstream/src/osd/modules/render
    upstream/src/osd/retro
    upstream/src/osd/retro/libretro-common/include
)

cps2_target(cps2_softfloat STATIC
    upstream/3rdparty/softfloat/fsincos.c
    upstream/3rdparty/softfloat/fyl2x.c
    upstream/3rdparty/softfloat/softfloat.c
)
set_source_files_properties(upstream/3rdparty/softfloat/fsincos.c PROPERTIES LANGUAGE CXX)
set_source_files_properties(upstream/3rdparty/softfloat/fyl2x.c PROPERTIES LANGUAGE CXX)
set_source_files_properties(upstream/3rdparty/softfloat/softfloat.c PROPERTIES LANGUAGE CXX)
target_compile_definitions(cps2_softfloat PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1)
target_include_directories(cps2_softfloat PRIVATE
    upstream/src/osd
)

cps2_target(cps2_sqlite3 STATIC
    upstream/3rdparty/sqlite3/sqlite3.c
)
target_compile_definitions(cps2_sqlite3 PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1)

cps2_target(cps2_utils STATIC
    upstream/src/lib/util/avhuff.cpp
    upstream/src/lib/util/aviio.cpp
    upstream/src/lib/util/bitmap.cpp
    upstream/src/lib/util/cdrom.cpp
    upstream/src/lib/util/chd.cpp
    upstream/src/lib/util/chdcd.cpp
    upstream/src/lib/util/chdcodec.cpp
    upstream/src/lib/util/corefile.cpp
    upstream/src/lib/util/corestr.cpp
    upstream/src/lib/util/coreutil.cpp
    upstream/src/lib/util/cstrpool.cpp
    upstream/src/lib/util/delegate.cpp
    upstream/src/lib/util/flac.cpp
    upstream/src/lib/util/harddisk.cpp
    upstream/src/lib/util/hashing.cpp
    upstream/src/lib/util/huffman.cpp
    upstream/src/lib/util/jedparse.cpp
    upstream/src/lib/util/md5.cpp
    upstream/src/lib/util/nanosvg.cpp
    upstream/src/lib/util/opresolv.cpp
    upstream/src/lib/util/options.cpp
    upstream/src/lib/util/palette.cpp
    upstream/src/lib/util/plaparse.cpp
    upstream/src/lib/util/png.cpp
    upstream/src/lib/util/pool.cpp
    upstream/src/lib/util/sha1.cpp
    upstream/src/lib/util/un7z.cpp
    upstream/src/lib/util/unicode.cpp
    upstream/src/lib/util/unzip.cpp
    upstream/src/lib/util/vbiparse.cpp
    upstream/src/lib/util/wavwrite.cpp
    upstream/src/lib/util/xmlfile.cpp
    upstream/src/lib/util/zippath.cpp
)
target_compile_definitions(cps2_utils PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1)
target_include_directories(cps2_utils PRIVATE
    upstream/src/osd
    upstream/src/lib/util
    upstream/3rdparty
    upstream/3rdparty/expat/lib
    upstream/3rdparty/zlib
    upstream/3rdparty/libflac/include
)

cps2_target(cps2_uv STATIC
    upstream/3rdparty/libuv/src/fs-poll.c
    upstream/3rdparty/libuv/src/inet.c
    upstream/3rdparty/libuv/src/threadpool.c
    upstream/3rdparty/libuv/src/unix/async.c
    upstream/3rdparty/libuv/src/unix/core.c
    upstream/3rdparty/libuv/src/unix/dl.c
    upstream/3rdparty/libuv/src/unix/fs.c
    upstream/3rdparty/libuv/src/unix/getaddrinfo.c
    upstream/3rdparty/libuv/src/unix/getnameinfo.c
    upstream/3rdparty/libuv/src/unix/linux-core.c
    upstream/3rdparty/libuv/src/unix/linux-inotify.c
    upstream/3rdparty/libuv/src/unix/linux-syscalls.c
    upstream/3rdparty/libuv/src/unix/loop-watcher.c
    upstream/3rdparty/libuv/src/unix/loop.c
    upstream/3rdparty/libuv/src/unix/pipe.c
    upstream/3rdparty/libuv/src/unix/poll.c
    upstream/3rdparty/libuv/src/unix/process.c
    upstream/3rdparty/libuv/src/unix/proctitle.c
    upstream/3rdparty/libuv/src/unix/signal.c
    upstream/3rdparty/libuv/src/unix/stream.c
    upstream/3rdparty/libuv/src/unix/tcp.c
    upstream/3rdparty/libuv/src/unix/thread.c
    upstream/3rdparty/libuv/src/unix/timer.c
    upstream/3rdparty/libuv/src/unix/tty.c
    upstream/3rdparty/libuv/src/unix/udp.c
    upstream/3rdparty/libuv/src/uv-common.c
    upstream/3rdparty/libuv/src/version.c
)
target_compile_definitions(cps2_uv PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1 _GNU_SOURCE)
target_include_directories(cps2_uv PRIVATE
    upstream/3rdparty/libuv/include
    upstream/3rdparty/libuv/src
    upstream/3rdparty/libuv/src/win
)

cps2_target(cps2_zlib STATIC
    upstream/3rdparty/zlib/adler32.c
    upstream/3rdparty/zlib/compress.c
    upstream/3rdparty/zlib/crc32.c
    upstream/3rdparty/zlib/deflate.c
    upstream/3rdparty/zlib/infback.c
    upstream/3rdparty/zlib/inffast.c
    upstream/3rdparty/zlib/inflate.c
    upstream/3rdparty/zlib/inftrees.c
    upstream/3rdparty/zlib/trees.c
    upstream/3rdparty/zlib/uncompr.c
    upstream/3rdparty/zlib/zutil.c
)
target_compile_definitions(cps2_zlib PRIVATE __LIBRETRO__ CRLF=2 LSB_FIRST FLAC__NO_DLL MAME_NOASM LUA_COMPAT_ALL LUA_COMPAT_5_1 LUA_COMPAT_5_2 PTR64=1 ZLIB_CONST)

target_link_libraries(retros_cps2 PRIVATE cps2_mame_cps2 cps2_osd_retro cps2_frontend cps2_netlist cps2_optional cps2_emu cps2_formats cps2_dasm cps2_utils cps2_expat cps2_softfloat cps2_jpeg cps2_7z cps2_lua cps2_lualibs cps2_uv cps2_http-parser cps2_zlib cps2_flac cps2_sqlite3 cps2_ocore_retro dl m)
