#!/usr/bin/env python3
# Copyright (c) 2026 CallMeLewis
"""Small SSH exec server used only by HeadUnitIntegration.

Runs the received command with /bin/sh on this machine. Password is "secret".
Uploads (commands with "cat >") get the channel's input as their stdin.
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


def run_upload(channel, text):
    proc = subprocess.Popen(
        ["/bin/sh", "-c", text],
        stdin=subprocess.PIPE,
        stdout=subprocess.PIPE,
        stderr=subprocess.PIPE,
    )
    try:
        while True:
            data = channel.recv(32768)
            if not data:
                break
            proc.stdin.write(data)
            proc.stdin.flush()
        proc.stdin.close()
        out, err = proc.communicate(timeout=30)
    except Exception:
        proc.kill()
        raise
    return proc.returncode, out, err


def run(channel, command):
    try:
        text = command.decode("utf-8")
        test_dir = os.environ.get("MINI_AA_TEST_DIR")
        if test_dir:
            text = text.replace("/tmp/mini-aa-update.tar", os.path.join(test_dir, "upload.tar"))
            text = text.replace("/tmp/mini-aa-update", os.path.join(test_dir, "unpack"))
            text = text.replace("/opt/aa/setup.sh", os.path.join(test_dir, "installed-setup.sh"))
        if text.strip() == "reboot":
            if test_dir and os.path.exists(os.path.join(test_dir, "reboot-refuse")):
                channel.sendall_stderr(b"reboot: permission denied\n")
                channel.send_exit_status(1)
                return
            # Simulate the link drop of a restart, without restarting the test machine.
            if test_dir:
                with open(os.path.join(test_dir, "reboot-called"), "w", encoding="utf-8") as marker:
                    marker.write("1\n")
            channel.close()
            return
        if "cat >" in text:
            code, out, err = run_upload(channel, text)
        else:
            proc = subprocess.run(
                ["/bin/sh", "-c", text],
                stdin=subprocess.DEVNULL,
                capture_output=True,
                timeout=30,
            )
            code, out, err = proc.returncode, proc.stdout, proc.stderr
        if out:
            channel.sendall(out)
        if err:
            channel.sendall_stderr(err)
        channel.send_exit_status(code)
    except Exception as exc:  # noqa: BLE001 - test server
        try:
            if not channel.closed:
                channel.sendall_stderr(f"server error: {exc}\n".encode())
                channel.send_exit_status(1)
        except Exception:  # noqa: BLE001 - test server
            pass
    finally:
        if not channel.closed:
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
