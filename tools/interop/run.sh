#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
#
# Pairs and streams with the official Moonlight client code against the JVM test host.
#
#   ./gradlew :tools:devhost:installDist && tools/interop/run.sh
#
# Needs: git, a C compiler, a JDK (for jni.h), python3, and the development files
# of OpenSSL, libcurl, expat and Opus. Uses the default GameStream stream ports on this machine.
# DEVHOST overrides the command that starts the test host.
# MOONLIGHT_COMMON_C and NANORS_DIR reuse existing checkouts instead of cloning.

set -euo pipefail

MOONLIGHT_COMMIT=b9260364ceec3cdf41cd617aab11a7a0bdbdbc6c
NANORS_COMMIT=5c1685d972b1b8c9d1d11891d13b446b38d37415

root=$(cd "$(dirname "$0")/../.." && pwd)
enet=$root/native/src/main/cpp/enet
work=$(mktemp -d)
host_pid=""

cleanup() {
    [[ -n $host_pid ]] && kill "$host_pid" 2>/dev/null || true
    rm -rf "$work"
}
trap cleanup EXIT

fetch() { # url commit directory
    git init -q --object-format=sha1 "$3"
    git -C "$3" fetch -q --depth 1 "$1" "$2"
    git -C "$3" checkout -q FETCH_HEAD
}

mcc=${MOONLIGHT_COMMON_C:-}
nanors=${NANORS_DIR:-}
if [[ -z $mcc ]]; then
    mcc=$work/moonlight-common-c
    fetch https://github.com/moonlight-stream/moonlight-common-c.git "$MOONLIGHT_COMMIT" "$mcc"
fi
if [[ -z $nanors ]]; then
    nanors=$work/nanors
    fetch https://github.com/sleepybishop/nanors.git "$NANORS_COMMIT" "$nanors"
fi

echo "== building the client and the host's native library"
mkdir "$work/include"
ln -s "$nanors" "$work/include/nanors"
${CC:-cc} -std=gnu11 -O1 -w -DHAS_SOCKLEN_T -DHAS_POLL -DHAS_FCNTL -DHAS_GETADDRINFO -DHAS_GETNAMEINFO \
    -I"$mcc/src" -I"$enet/include" -I"$work/include" -I"$nanors" -I"$nanors/deps" -I"$nanors/deps/obl" \
    "$root/tools/interop/moonlight_client.c" "$mcc"/src/*.c "$enet"/*.c "$nanors"/rs.c "$nanors"/deps/obl/*.c \
    -o "$work/moonlight_client" \
    -lcurl -lssl -lcrypto -lexpat -lopus -lpthread

java_home=${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}
${CC:-cc} -std=gnu11 -O1 -shared -fPIC -DHAS_SOCKLEN_T -DHAS_POLL -DHAS_FCNTL -DHAS_GETADDRINFO -DHAS_GETNAMEINFO \
    -I"$enet/include" -I"$java_home/include" -I"$java_home/include/linux" \
    "$root/native/src/main/cpp/enet_jni.c" "$enet"/*.c \
    -o "$work/libcalistonight_enet.so" -lpthread
${CC:-cc} -std=gnu11 -O1 -shared -fPIC -I/usr/include/opus -I"$java_home/include" -I"$java_home/include/linux" \
    "$root/native/src/main/cpp/opus_jni.c" -o "$work/libcalistonight_opus.so" -lopus
export JAVA_OPTS="-Djava.library.path=$work"

devhost=${DEVHOST:-$root/tools/devhost/build/install/devhost/bin/devhost}

run_case() { # name host-pin client-pin key-type expectation [frames minimum drop-every audio]
    echo "== $1"
    local case_dir=$work/case-$RANDOM
    mkdir "$case_dir"
    local log=$case_dir/host.log
    local host_options=() client_options=()
    if [[ $# -ge 8 ]]; then
        host_options=(--record "$case_dir/sent.bin" --drop-every "$8" --input "$case_dir/input.txt")
        client_options=("$6" "$case_dir/received.bin" "$9")
    fi
    [[ -n ${VIDEO:-} ]] && host_options+=(--video "$VIDEO")

    # DEVHOST may be a command with arguments, so it is split on purpose.
    # shellcheck disable=SC2086
    $devhost --data "$case_dir/data" --pin "$2" --http-port 0 --https-port 0 "${host_options[@]}" >"$log" 2>&1 &
    host_pid=$!

    local ready=""
    for _ in $(seq 1 300); do
        ready=$(grep -m1 '^READY ' "$log" || true)
        [[ -n $ready ]] && break
        kill -0 "$host_pid" 2>/dev/null || break
        sleep 0.1
    done
    if [[ -z $ready ]]; then
        echo "the test host did not start:"
        cat "$log"
        exit 1
    fi

    local http=${ready#*http=}
    http=${http%% *}
    local https=${ready##*https=}

    if ! timeout 90 "$work/moonlight_client" "$http" "$https" "$3" "$4" "$5" "${client_options[@]}"; then
        echo "-- host log --"
        cat "$log"
        exit 1
    fi

    kill "$host_pid"
    wait "$host_pid" 2>/dev/null || true
    host_pid=""

    if [[ $# -ge 8 ]]; then
        python3 -I "$root/tools/interop/compare_frames.py" "$case_dir/sent.bin" "$case_dir/received.bin" "$7"
        local channels=2
        [[ $9 == surround ]] && channels=6
        python3 -I "$root/tools/interop/check_audio.py" "$case_dir/received.bin.pcm" "$channels"
        python3 -I "$root/tools/interop/check_input.py" "$case_dir/input.txt"
        local started="video started, encrypted"
        [[ ${VIDEO:-} == plain ]] && started="video started$"
        expect_in_log "$log" "$started"
        # With packets being dropped, the client's loss reports must reach the host.
        if (($8 > 0)); then
            expect_in_log "$log" "the client is losing packets"
        fi
    fi
}

expect_in_log() { # log pattern
    if ! grep -q "$2" "$1"; then
        echo "the host log lacks '$2':"
        cat "$1"
        exit 1
    fi
}

# A client that vanishes mid-stream, as when its Wi-Fi drops, must not stop the next one.
reconnect_case() {
    echo "== reconnection after a client vanishes"
    local case_dir=$work/case-reconnect
    mkdir "$case_dir"
    local log=$case_dir/host.log

    # shellcheck disable=SC2086
    $devhost --data "$case_dir/data" --pin 9753 --http-port 0 --https-port 0 >"$log" 2>&1 &
    host_pid=$!
    local ready=""
    for _ in $(seq 1 300); do
        ready=$(grep -m1 '^READY ' "$log" || true)
        [[ -n $ready ]] && break
        sleep 0.1
    done
    local http=${ready#*http=}
    http=${http%% *}
    local https=${ready##*https=}

    "$work/moonlight_client" "$http" "$https" 9753 rsa ok 100000 "$case_dir/first.bin" stereo >/dev/null 2>&1 &
    local first=$!
    for _ in $(seq 1 300); do
        grep -q '^video started' "$log" && break
        sleep 0.1
    done
    sleep 1
    kill -9 "$first"
    wait "$first" 2>/dev/null || true

    if ! timeout 90 "$work/moonlight_client" "$http" "$https" 9753 rsa ok 240 "$case_dir/second.bin" stereo \
        || [[ $(grep -c '^video started' "$log") -lt 2 ]]; then
        echo "-- host log --"
        cat "$log"
        exit 1
    fi

    kill "$host_pid"
    wait "$host_pid" 2>/dev/null || true
    host_pid=""
}

run_case "RSA client, correct PIN" 4271 4271 rsa ok
run_case "EC client, correct PIN" 0931 0931 ec ok
run_case "RSA client, wrong PIN" 1111 2222 rsa wrong-pin
run_case "streaming" 1357 1357 rsa ok 240 200 0 stereo
run_case "streaming with 4% packet loss, encrypted audio" 2468 2468 rsa ok 240 200 25 encrypted
run_case "streaming with 5.1 audio" 1122 1122 rsa ok 240 200 0 surround
run_case "streaming HEVC" 3344 3344 rsa ok 240 200 0 hevc
VIDEO=plain run_case "streaming with video not encrypted, 4% packet loss" 5566 5566 rsa ok 240 200 25 stereo
reconnect_case
echo "interop: all cases passed"
