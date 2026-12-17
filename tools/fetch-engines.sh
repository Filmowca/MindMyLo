#!/usr/bin/env bash
# Downloads the pinned C++ engine sources (llama.cpp and whisper.cpp), verifies their SHA-256
# and unpacks them into third_party/. Linux/macOS equivalent of tools/fetch-engines.ps1.
set -euo pipefail

ROOT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
TP_DIR="$ROOT_DIR/third_party"
mkdir -p "$TP_DIR"

SKIP_DIRS=(
  docs models .github .gemini .pi skills benches media
  gguf-py conversion .devops ci bindings samples
)

sha256_file() {
  if command -v sha256sum >/dev/null 2>&1; then
    sha256sum "$1" | awk '{print tolower($1)}'
  else
    shasum -a 256 "$1" | awk '{print tolower($1)}'
  fi
}

fetch_engine() {
  local name="$1"
  local tag="$2"
  local dir="$3"
  local expected_sha="$4"

  local target="$TP_DIR/$name"
  if [ -f "$target/CMakeLists.txt" ]; then
    echo "$name already present, skipped"
    return 0
  fi
  rm -rf "$target"

  local tmp
  tmp="$(mktemp -d)"
  local zip="$tmp/$name.zip"

  echo "Downloading $name ($tag)..."
  curl -fL --retry 3 --retry-delay 2 -A "build-client" \
    "https://github.com/ggml-org/${name}/archive/refs/tags/${tag}.zip" \
    -o "$zip"

  local actual_sha
  actual_sha="$(sha256_file "$zip")"
  if [ "$actual_sha" != "$expected_sha" ]; then
    echo "ERROR: $name $tag SHA-256 $actual_sha does not match pinned $expected_sha" >&2
    rm -rf "$tmp"
    exit 1
  fi

  unzip -q "$zip" -d "$tmp"
  local src="$tmp/$dir"

  # Remove only top-level folders unused by the build (nested folders like tools/mtmd/models must remain).
  for s in "${SKIP_DIRS[@]}"; do
    if [ -d "$src/$s" ]; then
      rm -rf "$src/$s"
    fi
  done

  mv "$src" "$target"
  rm -rf "$tmp"
  echo "$name $tag verified and unpacked"
}

fetch_engine "llama.cpp"   "v1.0.0" "llama.cpp-1.0.0"   "b8d90ec2be080e8834d05e4449793160d68d62518f614be4248d380f3b7c118b"
fetch_engine "whisper.cpp" "v1.9.5" "whisper.cpp-1.9.5" "7a7a73071939f16bc028ad2f713f16f26e37afb6cc155d0f19e3d65705d2b1d9"
