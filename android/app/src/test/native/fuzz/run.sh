#!/bin/sh
# Build and run native libFuzzer harnesses for SECONDS (default 60).
set -eu
here=$(cd "$(dirname "$0")" && pwd)
native=$(cd "$here/../../../main/native" && pwd)
seconds=${1:-60}
cc=${CC:-clang}

if ! command -v "$cc" >/dev/null 2>&1; then
  echo "Need clang with libFuzzer (set CC)." >&2
  exit 1
fi

out_dir=${TMPDIR:-/tmp}/input_mirror_fuzz
mkdir -p "$out_dir"

common_flags="-std=c11 -D_GNU_SOURCE -O1 -g -fsanitize=fuzzer,address -fno-omit-frame-pointer -I$native"

cfg_bin="$out_dir/config_fuzz"
fifo_bin="$out_dir/fifo_fuzz"

"$cc" $common_flags "$here/config_fuzz.c" -o "$cfg_bin"
"$cc" $common_flags "$here/fifo_fuzz.c" -lm -o "$fifo_bin"

echo "Fuzzing parse_config for ${seconds}s..."
"$cfg_bin" -max_total_time="$seconds" -print_final_stats=1

echo "Fuzzing the control, hidden-state and restore-plan parsers for ${seconds}s..."
"$fifo_bin" -max_total_time="$seconds" -print_final_stats=1