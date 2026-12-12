#!/usr/bin/env bash
# Compila o decodificador de vídeo do OMT para Android (arm64): a libvmx (MIT, openmediatransport.org)
# + a pequena ponte JNI do app (app/src/omtOn/cpp/vmx_jni.cpp) numa só biblioteca, libvmxjni.so.
# O Gradle pega o resultado em app/src/omtOn/jniLibs/arm64-v8a/ e põe dentro do APK "com OMT".
#
# Usado pelo GitHub Actions (que já traz o NDK do Android). Precisa de internet só para baixar a libvmx.
#   tools/build_native.sh
# Variáveis opcionais: ANDROID_NDK_HOME, CXX (outro compilador), LIBVMX_DIR (pasta já baixada da libvmx).
set -euo pipefail
cd "$(dirname "$0")/.."

LIBVMX_REPO="https://github.com/openmediatransport/libvmx.git"
LIBVMX_SHA="31724bb96530325a989bc157c8e07538d6f1c4db"   # versão conferida; trocar só testando
API=26

NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-${ANDROID_NDK_LATEST_HOME:-}}}"
BIN="$NDK/toolchains/llvm/prebuilt/linux-x86_64/bin"
CXX="${CXX:-$BIN/aarch64-linux-android${API}-clang++}"
NM="${NM:-$BIN/llvm-nm}"
if [ ! -x "$CXX" ]; then
  echo "ERRO: compilador do NDK não encontrado ($CXX). ANDROID_NDK_HOME='${NDK}'"
  exit 2
fi

SRC="${LIBVMX_DIR:-third_party/libvmx}"
if [ ! -f "$SRC/src/vmxcodec.cpp" ]; then
  echo ">> baixando a libvmx"
  rm -rf "$SRC"
  mkdir -p "$(dirname "$SRC")"
  git clone --quiet "$LIBVMX_REPO" "$SRC"
  git -C "$SRC" checkout --quiet "$LIBVMX_SHA"
fi
for f in src/vmxcodec.h src/vmxcodec.cpp src/vmxcodec_arm.cpp; do
  [ -f "$SRC/$f" ] || { echo "ERRO: faltou $SRC/$f"; exit 3; }
done
echo ">> libvmx em $SRC ($(git -C "$SRC" rev-parse --short HEAD 2>/dev/null || echo 'sem git'))"
echo ">> compilador: $CXX"

OUTDIR="app/src/omtOn/jniLibs/arm64-v8a"
OBJ="$(mktemp -d)"
trap 'rm -rf "$OBJ"' EXIT
mkdir -p "$OUTDIR"
rm -f "$OUTDIR/libvmxjni.so"

# Mesmas opções que já funcionaram para a libvmx no Android (projeto opencamera-omt)
COMMON=(-std=c++17 -O3 -fPIC -ffunction-sections -fdata-sections -DANDROID -DARM64 -fms-extensions -fdeclspec -Wno-macro-redefined "-I$SRC/src")

echo ">> compilando vmxcodec.cpp"
"$CXX" "${COMMON[@]}" -w -c "$SRC/src/vmxcodec.cpp" -o "$OBJ/vmxcodec.o"
echo ">> compilando vmxcodec_arm.cpp"
"$CXX" "${COMMON[@]}" -w -c "$SRC/src/vmxcodec_arm.cpp" -o "$OBJ/vmxcodec_arm.o"
echo ">> compilando a ponte JNI"
"$CXX" "${COMMON[@]}" -Wall -Wextra -c app/src/omtOn/cpp/vmx_jni.cpp -o "$OBJ/vmx_jni.o"

echo ">> ligando libvmxjni.so"
"$CXX" -shared "$OBJ"/vmxcodec.o "$OBJ"/vmxcodec_arm.o "$OBJ"/vmx_jni.o \
  -static-libstdc++ -Wl,--gc-sections -Wl,-z,max-page-size=16384 -Wl,--build-id=none -s \
  -o "$OUTDIR/libvmxjni.so"

# Confere que as funções que o app chama estão mesmo exportadas
EXPORTS="$("$NM" -D --defined-only "$OUTDIR/libvmxjni.so" 2>/dev/null || true)"
for fn in nCreate nDestroy nDecode; do
  if ! grep -q "Java_br_com_tfeventos_vmixcut_video_VmxDecoder_$fn" <<<"$EXPORTS"; then
    echo "ERRO: a função JNI $fn não está exportada em libvmxjni.so"
    rm -f "$OUTDIR/libvmxjni.so"
    exit 4
  fi
done
ls -l "$OUTDIR/libvmxjni.so"
echo ">> OK"
