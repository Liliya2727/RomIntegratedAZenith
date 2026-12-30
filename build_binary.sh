#!/bin/sh
#
# build_binary.sh — build the AZenith daemon (Cargo/) as an
# aarch64-linux-android binary and stage it as `vendor.azenith-service`.
#
# Usage:
#   ./build_binary.sh                 # release build
#   ./build_binary.sh --debug         # debug build
#   ./build_binary.sh --clean         # cargo clean first
#   ./build_binary.sh --soc SOC       # override [DEVICE] SOC (mediatek|snapdragon|exynos|unisoc|tensor|none)
#   ./build_binary.sh --output DIR    # stage into DIR (default: ./output)
#   ./build_binary.sh --help
#
# Transaction codes are resolved natively from VDEX/DEX at runtime — no
# Binder Resolver APK or Gradle step is required.
#
# Toolchains:
#   * Android NDK + cargo-ndk (CI / Linux hosts), or
#   * Termux's native aarch64 toolchain (`cargo build` directly).
#
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
CARGO_DIR="$ROOT/Cargo"
TARGET="aarch64-linux-android"
PROFILE="release"
OUT_DIR="$ROOT/output"
CLEAN=0
USE_NDK=0

say() {
	printf '\n==> %s\n' "$*"
}

warn() {
	printf 'warning: %s\n' "$*" >&2
}

die() {
	printf 'error: %s\n' "$*" >&2
	exit 1
}

usage() {
	sed -n '2,20p' "$0" | sed 's/^# \{0,1\}//'
}

while [ $# -gt 0 ]; do
	case "$1" in
	--debug)
		PROFILE="debug"
		;;
	--release)
		PROFILE="release"
		;;
	--clean)
		CLEAN=1
		;;
	--soc)
		[ $# -ge 2 ] || die "--soc needs a value (mediatek|snapdragon|exynos|unisoc|tensor|none)"
		AZENITH_SOC="$2"
		export AZENITH_SOC
		shift
		;;
	--output)
		[ $# -ge 2 ] || die "--output needs a directory"
		OUT_DIR="$2"
		shift
		;;
	-h | --help)
		usage
		exit 0
		;;
	*)
		die "unknown option: $1 (try --help)"
		;;
	esac
	shift
done

[ -f "$CARGO_DIR/Cargo.toml" ] || die "Cargo project not found at $CARGO_DIR"

# Resolve relative --output paths before `cd "$CARGO_DIR"` below.
case "$OUT_DIR" in
/*) ;;
*) OUT_DIR="$PWD/$OUT_DIR" ;;
esac

# ---------------------------------------------------------------------------
# 1. Pick the toolchain
# ---------------------------------------------------------------------------
HOST=$(rustc -vV | sed -n 's/^host: //p')
[ -n "$HOST" ] || die "could not determine rustc host triple"

NDK_DIR=${ANDROID_NDK_HOME:-${ANDROID_NDK_ROOT:-${NDK_HOME:-}}}
HAVE_SDK=0
if [ -n "${ANDROID_HOME:-}" ] || [ -n "${ANDROID_SDK_ROOT:-}" ]; then
	HAVE_SDK=1
fi

if command -v cargo-ndk >/dev/null 2>&1 && { [ -n "$NDK_DIR" ] || [ "$HAVE_SDK" -eq 1 ]; }; then
	USE_NDK=1
	say "Building with cargo-ndk (NDK: ${NDK_DIR:-auto-detected})"
else
	say "Building with the host Rust toolchain (no cargo-ndk/NDK found)"

	if command -v rustup >/dev/null 2>&1; then
		rustup target list --installed | grep -qx "$TARGET" ||
			die "Rust target $TARGET is not installed; run: rustup target add $TARGET"
	fi

	# Cargo/.cargo/config.toml asks for the API-34 clang wrapper. When NDK's
	# llvm/prebuilt/.../bin is on PATH we can cross-compile directly without
	# cargo-ndk. Termux ships an API-24 wrapper instead; fall back to it on
	# native aarch64 hosts.
	if command -v aarch64-linux-android34-clang >/dev/null 2>&1; then
		CC_aarch64_linux_android=aarch64-linux-android34-clang
		AR_aarch64_linux_android=llvm-ar
		export CC_aarch64_linux_android AR_aarch64_linux_android
	elif [ "$HOST" = "$TARGET" ] && command -v aarch64-linux-android-clang >/dev/null 2>&1; then
		warn "aarch64-linux-android34-clang not found; falling back to aarch64-linux-android-clang (Termux)"
		CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER=aarch64-linux-android-clang
		export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER
	else
		die "no Android clang linker found; add the NDK llvm/bin to PATH, install cargo-ndk, or build on Termux"
	fi
fi

# ---------------------------------------------------------------------------
# 3. Build
# ---------------------------------------------------------------------------
cd "$CARGO_DIR"

if [ "$CLEAN" -eq 1 ]; then
	say "Cleaning previous build output"
	cargo clean
fi

say "Building azenith-service ($PROFILE)"
if [ "$USE_NDK" -eq 1 ]; then
	if [ "$PROFILE" = "release" ]; then
		cargo ndk -t arm64-v8a build --release
	else
		cargo ndk -t arm64-v8a build
	fi
else
	if [ "$PROFILE" = "release" ]; then
		cargo build --release
	else
		cargo build
	fi
fi

BINARY="$CARGO_DIR/target/$TARGET/$PROFILE/azenith-service"
[ -f "$BINARY" ] || die "build finished but binary is missing: $BINARY"

# ---------------------------------------------------------------------------
# 4. Stage
# ---------------------------------------------------------------------------
OUT="$OUT_DIR/vendor.azenith-service"
install -Dm755 "$BINARY" "$OUT"

say "Done"
printf 'Binary: %s\n' "$OUT"
ls -lh "$OUT"
if command -v file >/dev/null 2>&1; then
	file "$OUT"
fi
