#!/usr/bin/env bash
# Copyright (c) 2026 CallMeLewis
# Runs inside WSL. Starts the test SSH server and runs HeadUnitIntegration against it.
set -euo pipefail
APP="$1"
BUILD="$2"
CACHE="$3"
PORT="$4"

if [ ! -x /tmp/sshvenv/bin/python ]; then
    python3 -m venv /tmp/sshvenv
    /tmp/sshvenv/bin/pip -q install paramiko
fi

/tmp/sshvenv/bin/python "$APP/test/ssh/ssh_server.py" "$PORT" > /tmp/sshserver.log 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
for _ in $(seq 1 100); do
    grep -q READY /tmp/sshserver.log && break
    sleep 0.1
done
if ! grep -q READY /tmp/sshserver.log; then
    cat /tmp/sshserver.log >&2
    exit 1
fi

rm -rf /tmp/aawdata /tmp/aaw-inst
mkdir -p /tmp/aawdata /tmp/aaw-inst
CP="$BUILD/classes:$CACHE/jsch-0.2.21.jar"
javac -cp "$CP" -d /tmp/aaw-inst "$APP/test/dev/aaentrynav/soundswitch/HeadUnitIntegration.java"
java -cp "/tmp/aaw-inst:$CP" dev.aaentrynav.soundswitch.HeadUnitIntegration "$PORT" /tmp/aawdata
