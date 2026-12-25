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

rm -rf /tmp/aau-test
mkdir -p /tmp/aau-test/archive-src/entrynav2-aa-test
cat > /tmp/aau-test/archive-src/entrynav2-aa-test/setup.sh <<'EOF'
#!/bin/sh
echo "FAKE_INSTALL_OK version=$(cat VERSION)"
EOF
printf 'test-1\n' > /tmp/aau-test/archive-src/entrynav2-aa-test/VERSION
head -c 900000 /dev/zero > /tmp/aau-test/archive-src/entrynav2-aa-test/payload.bin
tar -cf /tmp/aau-test/input.tar -C /tmp/aau-test/archive-src entrynav2-aa-test
cat > /tmp/aau-test/installed-setup.sh <<'EOF'
#!/bin/sh
echo "FAKE_STATUS_OK $1"
echo "  installed:        version 0.1.10-test.1 (fake)"
EOF

MINI_AA_TEST_DIR=/tmp/aau-test /tmp/sshvenv/bin/python "$APP/test/ssh/ssh_server.py" "$PORT" > /tmp/aausshserver.log 2>&1 &
pid=$!
trap 'kill "$pid" 2>/dev/null || true' EXIT
for _ in $(seq 1 100); do
    grep -q READY /tmp/aausshserver.log && break
    sleep 0.1
done
if ! grep -q READY /tmp/aausshserver.log; then
    cat /tmp/aausshserver.log >&2
    exit 1
fi

rm -rf /tmp/aau-inst
mkdir -p /tmp/aau-inst
CP="$BUILD/classes:$CACHE/jsch-0.2.21.jar"
javac --release 8 -cp "$CP" -d /tmp/aau-inst "$APP/test/dev/entrynav2/miniaa/HeadUnitIntegration.java"
java -cp "/tmp/aau-inst:$CP" dev.entrynav2.miniaa.HeadUnitIntegration "$PORT" /tmp/aau-test
