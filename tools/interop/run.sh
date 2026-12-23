#!/usr/bin/env bash
# SPDX-License-Identifier: GPL-3.0-only
#
# Pairs the official Moonlight client code with the JVM test host.
#
#   ./gradlew :tools:devhost:installDist && tools/interop/run.sh
#
# Needs: git, a C compiler, and the development files of OpenSSL, libcurl and expat.
# DEVHOST overrides the command that starts the test host.
# MOONLIGHT_COMMON_C and ENET_DIR reuse existing checkouts instead of cloning.

set -euo pipefail

MOONLIGHT_COMMIT=b9260364ceec3cdf41cd617aab11a7a0bdbdbc6c
ENET_COMMIT=dc2b340ad5014bdda041b331a118410569475e04

root=$(cd "$(dirname "$0")/../.." && pwd)
work=$(mktemp -d)
host_pid=""

cleanup() {
    [[ -n $host_pid ]] && kill "$host_pid" 2>/dev/null || true
    rm -rf "$work"
}
trap cleanup EXIT

fetch() { # url commit directory
    git init -q "$3"
    git -C "$3" fetch -q --depth 1 "$1" "$2"
    git -C "$3" checkout -q FETCH_HEAD
}

mcc=${MOONLIGHT_COMMON_C:-}
enet=${ENET_DIR:-}
if [[ -z $mcc ]]; then
    mcc=$work/moonlight-common-c
    fetch https://github.com/moonlight-stream/moonlight-common-c.git "$MOONLIGHT_COMMIT" "$mcc"
fi
if [[ -z $enet ]]; then
    enet=$work/enet
    fetch https://github.com/cgutman/enet.git "$ENET_COMMIT" "$enet"
fi

# The pairing and crypto units plus the small platform helpers they call.
${CC:-cc} -std=gnu11 -O1 -ffunction-sections -Wl,--gc-sections \
    -DHAS_SOCKLEN_T \
    -I"$mcc/src" -I"$enet/include" \
    "$root/tools/interop/pair_client.c" "$mcc/src/Pairing.c" "$mcc/src/PlatformCrypto.c" \
    "$mcc/src/Misc.c" "$mcc/src/Platform.c" "$mcc/src/PlatformSockets.c" \
    -o "$work/pair_client" \
    -lcurl -lssl -lcrypto -lexpat -lpthread

devhost=${DEVHOST:-$root/tools/devhost/build/install/devhost/bin/devhost}

run_case() { # name host-pin client-pin key-type expectation
    echo "== $1"
    local log=$work/host-$4-$5.log
    # DEVHOST may be a command with arguments, so it is split on purpose.
    # shellcheck disable=SC2086
    $devhost --data "$work/data-$4-$5" --pin "$2" --http-port 0 --https-port 0 >"$log" 2>&1 &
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

    if ! "$work/pair_client" "$http" "$https" "$3" "$4" "$5"; then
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
echo "interop: all cases passed"
