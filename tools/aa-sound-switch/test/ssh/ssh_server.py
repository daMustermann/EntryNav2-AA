#!/usr/bin/env python3
# Copyright (c) 2026 CallMeLewis
"""Small SSH exec server used only by HeadUnitIntegrationTest.

Runs the received command with /bin/sh on this machine. Password is "secret".
"""

import os
import socket
import subprocess
import sys
import threading

import paramiko

PORT = int(sys.argv[1])
HOST_KEY = paramiko.RSAKey.generate(2048)


class Server(paramiko.ServerInterface):
    def check_auth_password(self, username, password):
        if username == "root" and password == "secret":
            return paramiko.AUTH_SUCCESSFUL
        return paramiko.AUTH_FAILED

    def get_allowed_auths(self, username):
        return "password"

    def check_channel_request(self, kind, chanid):
        if kind == "session":
            return paramiko.OPEN_SUCCEEDED
        return paramiko.OPEN_FAILED_ADMINISTRATIVELY_PROHIBITED

    def check_channel_exec_request(self, channel, command):
        thread = threading.Thread(target=run, args=(channel, command), daemon=True)
        thread.start()
        return True


def run(channel, command):
    try:
        text = command.decode("utf-8")
        test_dir = os.environ.get("AA_SOUND_SWITCH_TEST_DIR")
        if test_dir:
            text = text.replace("/var/local/data/AA", test_dir)
        proc = subprocess.run(
            ["/bin/sh", "-c", text],
            capture_output=True,
            timeout=15,
        )
        if proc.stdout:
            channel.sendall(proc.stdout)
        if proc.stderr:
            channel.sendall_stderr(proc.stderr)
        channel.send_exit_status(proc.returncode)
    finally:
        channel.close()


def handle(sock):
    try:
        transport = paramiko.Transport(sock)
        transport.add_server_key(HOST_KEY)
        transport.start_server(server=Server())
        channel = transport.accept(20)
        if channel is not None:
            while transport.is_active():
                transport.join(1)
    except Exception as exc:  # noqa: BLE001 - test server
        print("server error:", exc, file=sys.stderr)
    finally:
        sock.close()


def main():
    listener = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
    listener.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
    listener.bind(("127.0.0.1", PORT))
    listener.listen(8)
    print("READY", flush=True)
    while True:
        sock, _ = listener.accept()
        threading.Thread(target=handle, args=(sock,), daemon=True).start()


if __name__ == "__main__":
    main()
