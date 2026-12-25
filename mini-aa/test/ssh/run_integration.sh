#!/usr/bin/env bash
# Copyright (c) 2026 CallMeLewis
# Run the HeadUnit SSH integration test through WSL. Needs paramiko (installed on first run).
set -euo pipefail
APP="$(cd "$(dirname "$0")/../.." && pwd)"
ROOT="$(cd "$APP/.." && pwd)"
APP_W="/mnt${APP}"
ROOT_W="/mnt${ROOT}"
PORT="${1:-2223}"
wsl.exe -d Ubuntu-26.04 -- bash -lc \
    "bash '$APP_W/test/ssh/wsl_integration.sh' '$APP_W' '$ROOT_W/artifacts/mini-aa-build' '$ROOT_W/artifacts/mini-aa-cache' '$PORT'"
