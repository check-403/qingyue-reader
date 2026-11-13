#!/usr/bin/env bash
#
# 下载内置离线语音所需的二进制（约 45MB）：
#   - sherpa-onnx v2.0.1 运行时（arm64-v8a 的两个 .so）
#   - Piper 中文模型 zh_CN-xiao_ya-medium（int8，22.05kHz）
#
# 这些文件不入库，原因见 README「构建」一节。首次构建前执行一次即可，
# 重复执行会跳过已经校验通过的文件。
#
#   ./scripts/fetch-tts-assets.sh
#
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
APP="$ROOT/reader/app/src/main"
LIB_DIR="$APP/jniLibs/arm64-v8a"
ASSET_DIR="$APP/assets/tts"
CACHE="${TTS_CACHE:-${TMPDIR:-/tmp}/qingyue-tts-cache}"

SHERPA_TAG="v2.0.1"
MODEL_NAME="vits-piper-zh_CN-xiao_ya-medium-int8"

SHERPA_TAR="$CACHE/sherpa-onnx-${SHERPA_TAG}-android.tar.bz2"
MODEL_TAR="$CACHE/${MODEL_NAME}.tar.bz2"

SHERPA_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/${SHERPA_TAG}/sherpa-onnx-${SHERPA_TAG}-android.tar.bz2"
MODEL_URL="https://github.com/k2-fsa/sherpa-onnx/releases/download/tts-models/${MODEL_NAME}.tar.bz2"

# 压缩包校验和：上游改包（重新打包同 tag）时这里会报出来，而不是悄悄换掉音色
SHERPA_TAR_SHA="39003753ec293425ed56723ea9b972b98841a490af3311670c3060548d654330"
MODEL_TAR_SHA="eab027e194e70289233cf12308373611fa4e2e96ef2d97354ef433ab663d831f"

if command -v sha256sum >/dev/null 2>&1; then
    sha256() { sha256sum "$1" | awk '{print $1}'; }
else
    sha256() { shasum -a 256 "$1" | awk '{print $1}'; }
fi

# 解压后的目标文件 → 期望校验和（与压缩包校验和互为保险）
TARGETS=(
    "$LIB_DIR/libsherpa-onnx-jni.so:5db8f89f12b2c900a98c9e01e00c475c59db35e9437a62e36e27839ec48b5575"
    "$LIB_DIR/libonnxruntime.so:33847ad43bffe204699fd4a27f7f3603452a8cdaf2f9a44983a0bc31ffcf2da1"
    "$ASSET_DIR/zh_CN-xiao_ya-medium.onnx:d4145488f47914614116e4f77338532d827cfccf5f5d7a58c15c5e54cc5434ba"
    "$ASSET_DIR/lexicon.txt:003e76f89fec389ec109b557f47cc315a1ac31a99091f0cc9d15949f9024416b"
    "$ASSET_DIR/tokens.txt:e9e6d2838a2676749adbf0376c4cf3c3cd28eb27ed953dcc2adcab8db3c33ba7"
)

all_present() {
    local entry file want
    for entry in "${TARGETS[@]}"; do
        file="${entry%%:*}"
        want="${entry##*:}"
        [[ -f "$file" ]] || return 1
        [[ "$(sha256 "$file")" == "$want" ]] || return 1
    done
}

if all_present; then
    echo "内置语音资源已就绪（5 个文件校验通过），无需下载。"
    exit 0
fi

mkdir -p "$CACHE" "$LIB_DIR" "$ASSET_DIR"

# fetch <url> <输出> <期望 sha256>
fetch() {
    local url="$1" out="$2" want="$3"
    if [[ -f "$out" && "$(sha256 "$out")" == "$want" ]]; then
        echo "  ✓ 已缓存 $(basename "$out")"
        return 0
    fi
    echo "  ↓ $(basename "$out")"
    rm -f "$out"
    if command -v curl >/dev/null 2>&1; then
        curl -L --fail --progress-bar -o "$out" "$url"
    else
        wget -q --show-progress -O "$out" "$url"
    fi
    local got
    got="$(sha256 "$out")"
    if [[ "$got" != "$want" ]]; then
        echo "校验失败：$(basename "$out")" >&2
        echo "  期望 $want" >&2
        echo "  实际 $got" >&2
        rm -f "$out"
        exit 1
    fi
}

echo "==> 下载 sherpa-onnx ${SHERPA_TAG} 运行时（43MB）"
fetch "$SHERPA_URL" "$SHERPA_TAR" "$SHERPA_TAR_SHA"

echo "==> 下载 Piper 中文模型（13MB）"
fetch "$MODEL_URL" "$MODEL_TAR" "$MODEL_TAR_SHA"

echo "==> 解出需要的文件"
# 运行时：只取 jni 与其直接依赖的 onnxruntime，c-api / cxx-api 用不上（省 4.4MB）
tar xjf "$SHERPA_TAR" -C "$APP" \
    ./jniLibs/arm64-v8a/libsherpa-onnx-jni.so \
    ./jniLibs/arm64-v8a/libonnxruntime.so
# 模型：只取权重、词典、词表；phone.fst / number.fst / json 是 piper 原生用的，sherpa 不读
tar xjf "$MODEL_TAR" -C "$ASSET_DIR" --strip-components=1 \
    "${MODEL_NAME}/zh_CN-xiao_ya-medium.onnx" \
    "${MODEL_NAME}/lexicon.txt" \
    "${MODEL_NAME}/tokens.txt"
chmod 644 "$LIB_DIR"/*.so "$ASSET_DIR"/*

if ! all_present; then
    echo "解压后校验失败，请删除 $CACHE 后重试。" >&2
    exit 1
fi

echo
echo "完成。资源位置："
du -sh "$LIB_DIR" "$ASSET_DIR" | sed 's/^/  /'
echo "现在可以构建：cd reader && ./gradlew :app:assembleDebug"
