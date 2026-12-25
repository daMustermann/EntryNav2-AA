package dev.aaentrynav.soundswitch;

import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.JSchException;
import com.jcraft.jsch.Session;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Read and write /var/local/data/AA/audio-wifi on an EntryNav2 head unit over SSH as root.
 *
 * The head unit runs an old SSH server, so old key exchange, host key, cipher and MAC names are offered as well as the
 * modern ones. The host key is not checked. The password is only kept in memory by the caller.
 */
final class HeadUnit {
    static final String DEFAULT_DIR = "/var/local/data/AA";
    static final int DEFAULT_PORT = 22;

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
    private static final long COMMAND_TIMEOUT_NS = 15_000_000_000L;

    static final class ReadResult {
        final boolean fileExists;
        final String content;
        final boolean selectBtExists;
        final boolean enabled;

        ReadResult(boolean fileExists, String content, boolean selectBtExists, boolean enabled) {
            this.fileExists = fileExists;
            this.content = content;
            this.selectBtExists = selectBtExists;
            this.enabled = enabled;
        }
    }

    private final String dataDir;

    HeadUnit() {
        this(DEFAULT_DIR);
    }

    HeadUnit(String dataDir) {
        this.dataDir = dataDir;
    }

    ReadResult read(String host, int port, String password) throws JSchException, IOException {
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
            final String output = exec(session, command);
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
            return new ReadResult(exists, content, selectBt, AudioWifiSetting.isEnabled(exists, content, selectBt));
        } finally {
            session.disconnect();
        }
    }

    void write(String host, int port, String password, String content) throws JSchException, IOException {
        final Session session = connect(host, port, password);
        try {
            final String tmp = shellQuote(dataDir + "/audio-wifi.tmp");
            final String target = shellQuote(dataDir + "/audio-wifi");
            final String escaped = content.replace("'", "'\\''");
            final String command =
                    "printf '%s' '" + escaped + "' > " + tmp + " && mv " + tmp + " " + target
                            + " && printf '__AAW_OK__\\n'";
            final String output = exec(session, command);
            if (!output.contains("__AAW_OK__")) {
                throw new IOException("The head unit did not confirm the change.");
            }
        } finally {
            session.disconnect();
        }
    }

    private static Session connect(String host, int port, String password) throws JSchException {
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
        session.setTimeout(15000);
        session.connect(8000);
        return session;
    }

    private static String exec(Session session, String command) throws JSchException, IOException {
        final ChannelExec channel = (ChannelExec) session.openChannel("exec");
        channel.setCommand(command);
        final InputStream in = channel.getInputStream();
        final InputStream err = channel.getErrStream();
        channel.connect(8000);
        final long deadline = System.nanoTime() + COMMAND_TIMEOUT_NS;
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final ByteArrayOutputStream errors = new ByteArrayOutputStream();
        final byte[] buffer = new byte[4096];
        try {
            while (true) {
                drain(in, out, buffer);
                drain(err, errors, buffer);
                if (channel.isClosed()) {
                    drain(in, out, buffer);
                    drain(err, errors, buffer);
                    break;
                }
                if (System.nanoTime() > deadline) {
                    throw new IOException("The head unit did not answer in time.");
                }
                try {
                    Thread.sleep(20);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted.");
                }
            }
            final int status = channel.getExitStatus();
            final String stdout = new String(out.toByteArray(), StandardCharsets.UTF_8);
            final String stderr = new String(errors.toByteArray(), StandardCharsets.UTF_8).trim();
            if (status < 0) {
                throw new IOException("The head unit closed the connection without a status.");
            }
            if (status != 0) {
                throw new IOException("Head unit command failed" + (stderr.isEmpty() ? "." : ": " + stderr));
            }
            return stdout;
        } finally {
            channel.disconnect();
        }
    }

    private static void drain(InputStream in, ByteArrayOutputStream out, byte[] buffer) throws IOException {
        while (in.available() > 0) {
            final int n = in.read(buffer);
            if (n < 0) {
                break;
            }
            out.write(buffer, 0, n);
        }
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
