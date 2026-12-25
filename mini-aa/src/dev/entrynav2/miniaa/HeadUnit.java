package dev.entrynav2.miniaa;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SocketFactory;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Copy a release archive to an EntryNav2 head unit over SSH and run its setup.sh.
 *
 * The head unit runs an old SSH server, so old key exchange, host key, cipher and MAC names are offered as well as the
 * modern ones. The host key is not checked. The password is only kept in memory by the caller.
 */
final class HeadUnit {
    static final int DEFAULT_PORT = 22;
    static final String DEFAULT_DATA_DIR = "/var/local/data/AA";

    /** Binds a socket to the phone's network that reaches the car. */
    interface Binder {
        void bind(Socket socket) throws IOException;
    }

    private static final String ARCHIVE_PATH = "/tmp/mini-aa-update.tar";
    private static final String UNPACK_DIR = "/tmp/mini-aa-update";
    private static final String STATUS_COMMAND =
            "if [ -f /opt/aa/setup.sh ]; then sh /opt/aa/setup.sh status; "
                    + "else echo 'AA-EntryNav is not installed.'; fi";
    private static final String INSTALL_COMMAND =
            "cd /tmp || exit 1; rm -rf "
                    + UNPACK_DIR
                    + "; mkdir "
                    + UNPACK_DIR
                    + "; tar -xf "
                    + ARCHIVE_PATH
                    + " -C "
                    + UNPACK_DIR
                    + " || exit 1; d=''; for f in "
                    + UNPACK_DIR
                    + "/*/setup.sh; do [ -f \"$f\" ] && d=\"${f%/setup.sh}\" && break; done; "
                    + "[ -n \"$d\" ] || { echo 'The update archive has no setup.sh.' >&2; exit 1; }; "
                    + "cd \"$d\" && sh setup.sh install";

    private static final String KEX =
            "curve25519-sha256,curve25519-sha256@libssh.org,ecdh-sha2-nistp256,ecdh-sha2-nistp384,"
                    + "ecdh-sha2-nistp521,diffie-hellman-group-exchange-sha256,diffie-hellman-group16-sha512,"
                    + "diffie-hellman-group18-sha512,diffie-hellman-group14-sha256,diffie-hellman-group14-sha1,"
                    + "diffie-hellman-group1-sha1,diffie-hellman-group-exchange-sha1";
    private static final String HOST_KEYS =
            "ssh-ed25519,ecdsa-sha2-nistp256,ecdsa-sha2-nistp384,ecdsa-sha2-nistp521,rsa-sha2-512,"
                    + "rsa-sha2-256,ssh-rsa,ssh-dss";
    private static final String CIPHERS =
            "aes128-ctr,aes192-ctr,aes256-ctr,aes128-gcm@openssh.com,aes256-gcm@openssh.com,aes128-cbc,"
                    + "aes256-cbc,3des-cbc";
    private static final String MACS =
            "hmac-sha2-256-etm@openssh.com,hmac-sha2-512-etm@openssh.com,hmac-sha1-etm@openssh.com,"
                    + "hmac-sha2-256,hmac-sha2-512,hmac-sha1,hmac-md5";

    private static final long CHANNEL_TIMEOUT_MS = 8000L;
    private static final long SESSION_CONNECT_TIMEOUT_MS = 12000L;
    private static final long SOCKET_CONNECT_TIMEOUT_MS = 10000L;
    private static final long STATUS_TIMEOUT_MS = 30000L;
    private static final long UPLOAD_TIMEOUT_MS = 120000L;
    private static final long INSTALL_TIMEOUT_MS = 180000L;
    private static final long REBOOT_TIMEOUT_MS = 15000L;
    private static final Pattern INSTALLED_VERSION =
            Pattern.compile("(?m)^\\s*installed:\\s+version\\s+(\\S+)");

    private final Binder binder;
    private final String dataDir;

    HeadUnit() {
        this(null, DEFAULT_DATA_DIR);
    }

    HeadUnit(Binder binder) {
        this(binder, DEFAULT_DATA_DIR);
    }

    HeadUnit(Binder binder, String dataDir) {
        this.binder = binder;
        this.dataDir = dataDir == null ? DEFAULT_DATA_DIR : dataDir;
    }

    static final class Result {
        final int exitCode;
        final String output;

        Result(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }

    static final class SoundState {
        final boolean fileExists;
        final String content;
        final boolean selectBtExists;
        final boolean enabled;
        final String installedVersion;

        SoundState(
                boolean fileExists,
                String content,
                boolean selectBtExists,
                boolean enabled,
                String installedVersion) {
            this.fileExists = fileExists;
            this.content = content;
            this.selectBtExists = selectBtExists;
            this.enabled = enabled;
            this.installedVersion = installedVersion;
        }
    }

    Result status(String host, int port, String password) throws JSchException, IOException {
        final Session session = connect(host, port, password);
        try {
            return exec(session, STATUS_COMMAND, STATUS_TIMEOUT_MS);
        } finally {
            session.disconnect();
        }
    }

    Result install(String host, int port, String password, byte[] archive) throws JSchException, IOException {
        if (archive == null || archive.length == 0) {
            throw new IOException("The app has no update archive.");
        }
        final Session session = connect(host, port, password);
        try {
            upload(session, archive);
            return exec(session, INSTALL_COMMAND, INSTALL_TIMEOUT_MS);
        } finally {
            session.disconnect();
        }
    }

    /** Restart the head unit. The dropped SSH link during the restart counts as success. */
    void reboot(String host, int port, String password) throws JSchException, IOException {
        final Session session = connect(host, port, password);
        try {
            final ChannelExec channel = (ChannelExec) session.openChannel("exec");
            channel.setCommand("reboot");
            final ByteArrayOutputStream errors = new ByteArrayOutputStream();
            channel.setErrStream(errors);
            final InputStream in = channel.getInputStream();
            channel.connect((int) CHANNEL_TIMEOUT_MS);
            final byte[] buffer = new byte[1024];
            final long deadline = System.nanoTime() + REBOOT_TIMEOUT_MS * 1_000_000L;
            try {
                while (!channel.isClosed() && session.isConnected() && System.nanoTime() < deadline) {
                    try {
                        drain(in, null, buffer);
                    } catch (IOException e) {
                        return;  // The link closed because the head unit restarted.
                    }
                    try {
                        Thread.sleep(20);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new IOException("Interrupted.");
                    }
                }
                if (!channel.isClosed() && session.isConnected()) {
                    throw new IOException("The head unit did not restart.");
                }
                final int status = channel.getExitStatus();
                if (status > 0) {
                    final String error = new String(errors.toByteArray(), StandardCharsets.UTF_8).trim();
                    throw new IOException(
                            "The head unit refused to restart" + (error.isEmpty() ? "." : ": " + error));
                }
            } finally {
                channel.disconnect();
            }
        } finally {
            session.disconnect();
        }
    }

    SoundState readSound(String host, int port, String password) throws JSchException, IOException {
        final Session session = connect(host, port, password);
        try {
            final String audio = shellQuote(dataDir + "/audio-wifi");
            final String selectBtPath = shellQuote(dataDir + "/select-bt-audio");
            final String command =
                    "if [ -f "
                            + audio
                            + " ]; then printf '__AAW_PRESENT__\\n'; cat "
                            + audio
                            + "; printf '\\n__AAW_END__\\n'; else printf '__AAW_MISSING__\\n'; fi; "
                            + "if [ -f "
                            + selectBtPath
                            + " ]; then printf '__AAW_BT__\\n'; else printf '__AAW_NOBT__\\n'; fi";
            final Result result = exec(session, command, STATUS_TIMEOUT_MS);
            if (result.exitCode != 0) {
                throw new IOException(
                        "Head unit command failed" + (result.output.isEmpty() ? "." : ": " + result.output));
            }
            final String output = result.output;
            final String present = "__AAW_PRESENT__\n";
            final String missing = "__AAW_MISSING__\n";
            final String end = "\n__AAW_END__\n";
            final boolean exists;
            String content = "";
            final int marker = output.indexOf(present);
            if (marker >= 0) {
                exists = true;
                final int start = marker + present.length();
                final int finish = output.indexOf(end, start);
                if (finish < 0) {
                    throw new IOException("Unexpected reply from the head unit.");
                }
                content = output.substring(start, finish);
            } else if (output.contains(missing)) {
                exists = false;
            } else {
                throw new IOException("Unexpected reply from the head unit: " + summarize(output));
            }
            final boolean selectBt;
            if (output.contains("__AAW_BT__")) {
                selectBt = true;
            } else if (output.contains("__AAW_NOBT__")) {
                selectBt = false;
            } else {
                throw new IOException("Unexpected reply from the head unit: " + summarize(output));
            }
            String installed = null;
            final Result status = exec(session, STATUS_COMMAND, STATUS_TIMEOUT_MS);
            if (status.exitCode == 0) {
                installed = installedVersion(status.output);
            }
            return new SoundState(
                    exists,
                    content,
                    selectBt,
                    AudioWifiSetting.isEnabledForVersion(exists, content, selectBt, installed),
                    installed);
        } finally {
            session.disconnect();
        }
    }

    static String installedVersion(String output) {
        final Matcher matcher = INSTALLED_VERSION.matcher(output == null ? "" : output);
        return matcher.find() ? matcher.group(1) : null;
    }

    void writeSound(String host, int port, String password, String content) throws JSchException, IOException {
        final Session session = connect(host, port, password);
        try {
            final String dir = shellQuote(dataDir);
            final String tmp = shellQuote(dataDir + "/audio-wifi.tmp");
            final String target = shellQuote(dataDir + "/audio-wifi");
            final String escaped = content.replace("'", "'\\''");
            final String command =
                    "mkdir -p "
                            + dir
                            + " && printf '%s' '"
                            + escaped
                            + "' > "
                            + tmp
                            + " && mv "
                            + tmp
                            + " "
                            + target
                            + " && printf '__AAW_OK__\\n'";
            final Result result = exec(session, command, STATUS_TIMEOUT_MS);
            if (result.exitCode != 0) {
                throw new IOException(
                        "Head unit command failed" + (result.output.isEmpty() ? "." : ": " + result.output));
            }
            if (!result.output.contains("__AAW_OK__")) {
                throw new IOException("The head unit did not confirm the change.");
            }
        } finally {
            session.disconnect();
        }
    }

    private Session connect(String host, int port, String password) throws JSchException {
        final JSch jsch = new JSch();
        final Session session = jsch.getSession("root", host, port);
        session.setPassword(password);
        session.setConfig("StrictHostKeyChecking", "no");
        session.setConfig("PreferredAuthentications", "password,keyboard-interactive");
        session.setConfig("kex", KEX);
        session.setConfig("server_host_key", HOST_KEYS);
        session.setConfig("cipher.c2s", CIPHERS);
        session.setConfig("cipher.s2c", CIPHERS);
        session.setConfig("mac.c2s", MACS);
        session.setConfig("mac.s2c", MACS);
        if (binder != null) {
            session.setSocketFactory(new SocketFactory() {
                @Override
                public Socket createSocket(String target, int targetPort) throws IOException {
                    final Socket socket = new Socket();
                    try {
                        binder.bind(socket);
                        socket.connect(new InetSocketAddress(target, targetPort), (int) SOCKET_CONNECT_TIMEOUT_MS);
                        return socket;
                    } catch (IOException e) {
                        try {
                            socket.close();
                        } catch (IOException ignored) {
                            // Nothing to close.
                        }
                        throw e;
                    }
                }

                @Override
                public InputStream getInputStream(Socket socket) throws IOException {
                    return socket.getInputStream();
                }

                @Override
                public OutputStream getOutputStream(Socket socket) throws IOException {
                    return socket.getOutputStream();
                }
            });
        }
        session.setTimeout(15000);
        session.connect((int) SESSION_CONNECT_TIMEOUT_MS);
        return session;
    }

    private static void upload(Session session, byte[] archive) throws JSchException, IOException {
        final ChannelExec channel = (ChannelExec) session.openChannel("exec");
        channel.setCommand("cat > " + ARCHIVE_PATH + " && wc -c < " + ARCHIVE_PATH);
        channel.setInputStream(new ByteArrayInputStream(archive));
        final ByteArrayOutputStream errors = new ByteArrayOutputStream();
        channel.setErrStream(errors);
        final InputStream in = channel.getInputStream();
        channel.connect((int) CHANNEL_TIMEOUT_MS);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            waitForExit(channel, in, out, UPLOAD_TIMEOUT_MS, "The update upload took too long. Check the Wi-Fi or cable.");
            final String stdout = new String(out.toByteArray(), StandardCharsets.UTF_8).trim();
            final String stderr = new String(errors.toByteArray(), StandardCharsets.UTF_8).trim();
            final int status = channel.getExitStatus();
            if (status != 0) {
                throw new IOException(
                        "The head unit did not store the update archive" + (stderr.isEmpty() ? "." : ": " + stderr));
            }
            final long stored;
            try {
                stored = Long.parseLong(stdout);
            } catch (NumberFormatException e) {
                throw new IOException("Unexpected reply after the upload: " + summarize(stdout + " " + stderr));
            }
            if (stored != archive.length) {
                throw new IOException(
                        "The head unit stored " + stored + " of " + archive.length + " bytes. Try again.");
            }
        } finally {
            channel.disconnect();
        }
    }

    private static Result exec(Session session, String command, long timeoutMs) throws JSchException, IOException {
        final ChannelExec channel = (ChannelExec) session.openChannel("exec");
        channel.setCommand(command);
        final ByteArrayOutputStream errors = new ByteArrayOutputStream();
        channel.setErrStream(errors);
        final InputStream in = channel.getInputStream();
        channel.connect((int) CHANNEL_TIMEOUT_MS);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            waitForExit(channel, in, out, timeoutMs, "The head unit did not answer in time.");
            final int status = channel.getExitStatus();
            final String stdout = new String(out.toByteArray(), StandardCharsets.UTF_8);
            final String stderr = new String(errors.toByteArray(), StandardCharsets.UTF_8);
            if (status < 0) {
                throw new IOException("The head unit closed the connection without a status.");
            }
            return new Result(status, combine(stdout, stderr));
        } finally {
            channel.disconnect();
        }
    }

    private static void waitForExit(
            ChannelExec channel, InputStream in, ByteArrayOutputStream out, long timeoutMs, String timeoutMessage)
            throws IOException {
        final long deadline = System.nanoTime() + timeoutMs * 1_000_000L;
        final byte[] buffer = new byte[4096];
        while (true) {
            drain(in, out, buffer);
            if (channel.isClosed()) {
                drain(in, out, buffer);
                return;
            }
            if (System.nanoTime() > deadline) {
                throw new IOException(timeoutMessage);
            }
            try {
                Thread.sleep(20);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted.");
            }
        }
    }

    private static void drain(InputStream in, ByteArrayOutputStream out, byte[] buffer) throws IOException {
        while (in.available() > 0) {
            final int n = in.read(buffer);
            if (n < 0) {
                break;
            }
            if (out != null) {
                out.write(buffer, 0, n);
            }
        }
    }

    private static String combine(String stdout, String stderr) {
        final String outText = stdout.trim();
        final String errText = stderr.trim();
        if (outText.isEmpty()) {
            return errText;
        }
        if (errText.isEmpty()) {
            return outText;
        }
        return outText + "\n" + errText;
    }

    private static String shellQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private static String summarize(String text) {
        final String trimmed = text.trim();
        if (trimmed.length() > 120) {
            return trimmed.substring(0, 120) + "...";
        }
        return trimmed;
    }
}
