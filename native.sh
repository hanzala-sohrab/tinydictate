#!/usr/bin/env bash
# native.sh NDK OUT ABIS: builds OUT/lib/<abi>/libtinydictate.so and OUT/assets from the tinyasr checkout.
set -euo pipefail
ndk=$1 out=$2 abis=$3
root=$(cd "$(dirname "$0")" && pwd)
asr=${TINYASR_DIR:-$root/../tinyasr}
bin=$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin

mkdir -p "$out/assets"
for f in en-ru-uk.tzf hi-mr-ur.tzf silero_vad.onnx; do
  [ "$out/assets/$f" -nt "$asr/models/$f.gz" ] || { gzip -dc "$asr/models/$f.gz" > "$out/assets/$f.tmp"; mv "$out/assets/$f.tmp" "$out/assets/$f"; }
done

rm -rf "$out/lib"
for abi in ${abis//,/ }; do
  case $abi in
    arm64-v8a) t=aarch64-linux-android ;;
    x86_64) t=x86_64-linux-android ;;
    *) echo "unknown ABI $abi" >&2; exit 1 ;;
  esac
  cargo build --quiet --release --lib --features c-api --target "$t" --manifest-path "$asr/Cargo.toml" 2> "$out/cargo.log" || { cat "$out/cargo.log" >&2; exit 1; }
  mkdir -p "$out/lib/$abi"
  "$bin/${t}33-clang" -shared -fPIC -O2 -Wall -Werror -I"$asr/include" "$root/app/src/main/cpp/engine.c" \
    "$asr/target/$t/release/libtinyasr.a" -Wl,--gc-sections,--exclude-libs,ALL,-z,max-page-size=16384 \
    -landroid -llog -lm -ldl -s -o "$out/lib/$abi/libtinydictate.so"
done
