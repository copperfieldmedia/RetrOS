#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
# Build the inventoried FFmpeg source, without upstream's binary CI artifacts.
set -euo pipefail
# MSVC's concatenated -Fo/path switch is not translated by MSYS. Use a native
# forward-slash temporary path so configure's host compile probes can write it.
export TMPDIR=$(cygpath -m "${TMPDIR:-/tmp}")
export MSYS2_ARG_CONV_EXCL='-Fo;-Fe;/std:'
retros_root=$(cygpath -u "$1")
retros_ndk=$(cygpath -u "$2")
retros_make=$(cygpath -u "$3")
retros_source="$retros_root/native/cores/eden/dependency-sources/ffmpeg"
retros_build="$retros_root/artifacts/core-builds/retros-ffmpeg-arm64"
retros_tools="$retros_ndk/toolchains/llvm/prebuilt/windows-x86_64/bin"
retros_host_cc=$(cygpath -ms "$VCToolsInstallDir/bin/Hostx64/x64/cl.exe")
mkdir -p "$retros_build"
cd "$retros_build"
bash "$retros_source/configure" \
  --prefix="$retros_build/out" --target-os=android --arch=aarch64 --enable-cross-compile \
  --cc="$retros_tools/clang.exe --target=aarch64-linux-android30" \
  --cxx="$retros_tools/clang++.exe --target=aarch64-linux-android30" \
  --host-cc="$retros_host_cc" \
  --ar="$retros_tools/llvm-ar.exe" --ranlib="$retros_tools/llvm-ranlib.exe" \
  --nm="$retros_tools/llvm-nm.exe" --strip="$retros_tools/llvm-strip.exe" \
  --extra-cflags=-fPIC --extra-ldflags=-Wl,-z,max-page-size=16384 \
  --disable-autodetect --disable-avdevice --disable-avformat --disable-doc \
  --disable-everything --disable-ffmpeg --disable-ffprobe --disable-network \
  --enable-static --disable-shared --enable-small --enable-pic --enable-swresample \
  --enable-filter=yadif,scale --enable-decoder=h264,vp8,vp9,opus \
  --enable-mediacodec --enable-jni --enable-decoder=h264_mediacodec,vp8_mediacodec,vp9_mediacodec
"$retros_make" -j2
"$retros_make" install
