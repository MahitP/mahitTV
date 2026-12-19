package dev.mahit.tv;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Talking to things at home, and only at home: every address must be a private IPv4 one, there are no redirects, and a
 * reply has a size and a time it can't pass. Android's own HTTP classes refuse plain HTTP to an address the build
 * didn't know (network_security_config.xml), and these are only known once the person has added them, so this writes
 * the request on a socket. Never on the main thread.
 */
final class Lan {
    private Lan() {}

    /** Not final: the tests' pretend devices can't listen on 80. */
    static int HTTP = 80;
    static final int HTTPS = 443, SMALL = 512 * 1024, LARGE = 6 * 1024 * 1024;
    private static final int CONNECT_MS = 2000, READ_MS = 3000;
    private static final long TOTAL_NS = 12_000_000_000L;
    /** Tests talk to devices that only exist on this computer (127.0.0.1). */
    static boolean loopback;

    static final class Reply {
        int code;
        String body = "";
        byte[] raw = new byte[0];   // the body as it came (IPP is binary)
        /** The certificate's SHA-256 it showed (HTTPS only). */
        String pin = "";
    }

    /** The certificate isn't the one this hub showed when it was paired. */
    static final class WrongCertificate extends IOException {
        WrongCertificate() {
            super("another certificate");
        }
    }

    /** "192.168.1.20" and the other private ranges; false for a name, a public address or anything else. */
    static boolean home(String host) {
        byte[] a = host == null ? null : KasaClient.ipv4(host);
        if (a == null) return false;
        int one = a[0] & 255, two = a[1] & 255;
        return one == 10 || one == 192 && two == 168 || one == 172 && two >= 16 && two <= 31 || one == 169 && two == 254
                || loopback && one == 127;
    }

    /**
     * One request. `pin` null: plain HTTP; "": HTTPS with whatever certificate it shows (while pairing: Reply.pin says
     * which); else HTTPS with that certificate only. `headers` are name, value, name, value…
     */
    static Reply http(String host, int port, String pin, String method, String path, String body, int max, String... headers)
            throws IOException {
        if (!home(host)) throw new IOException("not on the home network");
        long until = System.nanoTime() + TOTAL_NS;
        Reply reply = new Reply();
        Socket plain = new Socket();
        Socket s = plain;
        try {
            plain.connect(new InetSocketAddress(InetAddress.getByAddress(KasaClient.ipv4(host)), port), CONNECT_MS);
            plain.setSoTimeout(READ_MS);
            if (pin != null) s = secure(plain, host, port, pin, reply);
            byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
            StringBuilder head = new StringBuilder(method).append(' ').append(path).append(" HTTP/1.1\r\nHost: ").append(host);
            if (port != (pin == null ? HTTP : HTTPS)) head.append(':').append(port);
            boolean accepts = false;   // a caller's own Accept wins (a printer refuses JSON with 406)
            for (int i = 0; i < headers.length; i += 2) accepts |= headers[i].equalsIgnoreCase("Accept");
            head.append("\r\nConnection: close\r\n").append(accepts ? "" : "Accept: application/json\r\n").append("Accept-Encoding: identity\r\n");
            boolean typed = false;
            for (int i = 0; i + 1 < headers.length; i += 2) {
                if ((headers[i] + headers[i + 1]).matches("(?s).*[\\r\\n].*")) throw new IOException("bad header");
                head.append(headers[i]).append(": ").append(headers[i + 1]).append("\r\n");
                typed |= headers[i].equalsIgnoreCase("Content-Type");
            }
            if (body != null) {
                if (!typed) head.append("Content-Type: application/json\r\n");
                head.append("Content-Length: ").append(bytes.length).append("\r\n");
            }
            head.append("\r\n");
            OutputStream out = s.getOutputStream();
            out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
            out.write(bytes);
            out.flush();
            read(new BufferedInputStream(s.getInputStream()), reply, max, until);
            return reply;
        } finally {
            s.close();
            plain.close();
        }
    }

    static void read(InputStream in, Reply reply, int max, long until) throws IOException {
        String status = line(in);
        String[] parts = status.split(" ");
        if (!status.startsWith("HTTP/") || parts.length < 2 || !parts[1].matches("\\d{3}")) throw new IOException("not HTTP");
        reply.code = Integer.parseInt(parts[1]);
        long length = -1;
        boolean chunked = false;
        for (int lines = 0; ; lines++) {
            String h = line(in);
            if (h.isEmpty()) break;
            if (lines > 100) throw new IOException("too many headers");
            int colon = h.indexOf(':');
            if (colon < 0) continue;
            String name = h.substring(0, colon).trim().toLowerCase(Locale.ROOT), value = h.substring(colon + 1).trim();
            if (name.equals("content-length") && value.matches("\\d{1,9}")) length = Long.parseLong(value);
            if (name.equals("transfer-encoding")) chunked = value.toLowerCase(Locale.ROOT).contains("chunked");
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (reply.code == 204 || reply.code == 304) return;
        if (chunked) {
            while (true) {
                String size = line(in).split(";")[0].trim();
                if (!size.matches("[0-9a-fA-F]{1,7}")) throw new IOException("bad chunk");
                int n = Integer.parseInt(size, 16);
                if (n == 0) break;
                copy(in, out, n, max, until, true);
                line(in);
            }
        } else {
            copy(in, out, length, max, until, length >= 0);
        }
        reply.raw = out.toByteArray();
        reply.body = out.toString("UTF-8");
    }

    private static void copy(InputStream in, ByteArrayOutputStream out, long n, int max, long until, boolean exact) throws IOException {
        byte[] buffer = new byte[16384];
        while (n != 0) {
            if (System.nanoTime() > until) throw new SocketTimeoutException("too slow");
            int got = in.read(buffer, 0, n < 0 ? buffer.length : (int) Math.min(buffer.length, n));
            if (got < 0) {
                if (exact) throw new IOException("cut short");
                return;
            }
            if (out.size() + got > max) throw new IOException("too long");
            out.write(buffer, 0, got);
            if (n > 0) n -= got;
        }
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int c; (c = in.read()) != '\n'; ) {
            if (c < 0) throw new IOException("cut short");
            if (b.length() > 8192) throw new IOException("line too long");
            if (c != '\r') b.append((char) c);
        }
        return b.toString();
    }

    /**
     * TLS for a hub that signs its own certificate, as a Hue Bridge does: no authority vouches for it, so the one seen
     * when the person pressed its button is the one it must show ever after.
     */
    private static Socket secure(Socket plain, String host, int port, String pin, Reply reply) throws IOException {
        boolean[] wrong = {false};
        X509TrustManager trust = new X509TrustManager() {
            @Override public void checkClientTrusted(X509Certificate[] chain, String type) throws CertificateException {
                throw new CertificateException("no clients");
            }

            @Override public void checkServerTrusted(X509Certificate[] chain, String type) throws CertificateException {
                String shown = chain == null || chain.length == 0 ? "" : sha256(chain[0].getEncoded());
                if (shown.isEmpty() || !pin.isEmpty() && !pin.equals(shown)) {
                    wrong[0] = true;
                    throw new CertificateException("another certificate");
                }
                reply.pin = shown;
            }

            @Override public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        };
        try {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, new TrustManager[] {trust}, null);
            SSLSocket s = (SSLSocket) context.getSocketFactory().createSocket(plain, host, port, true);
            s.startHandshake();
            return s;
        } catch (GeneralSecurityException e) {
            throw new IOException(e);
        } catch (IOException e) {
            if (wrong[0]) throw new WrongCertificate();
            throw e;
        }
    }

    static String sha256(byte[] data) {
        try {
            StringBuilder b = new StringBuilder();
            for (byte x : MessageDigest.getInstance("SHA-256").digest(data)) b.append(String.format(Locale.ROOT, "%02x", x));
            return b.toString();
        } catch (GeneralSecurityException e) {
            return "";
        }
    }

    // MARK: - UDP

    interface Heard {
        /** A packet came (on the calling thread). True: that's enough, stop listening. */
        boolean from(String host, byte[] data);
    }

    /** Sends `packet` and listens for `ms`, sending it again every `again` ms until something answers enough. */
    static void ask(String host, int port, byte[] packet, int ms, int again, Heard heard) throws IOException {
        if (!home(host)) throw new IOException("not on the home network");
        ask(Collections.singleton(host), port, packet, ms, again, heard);
    }

    /** The same to everything on the TV's networks. */
    static void shout(int port, byte[] packet, int ms, int again, Heard heard) throws IOException {
        ask(broadcasts(), port, packet, ms, again, heard);
    }

    private static void ask(Set<String> hosts, int port, byte[] packet, int ms, int again, Heard heard) throws IOException {
        try (DatagramSocket s = new DatagramSocket()) {
            s.setBroadcast(true);
            long start = System.nanoTime(), end = start + ms * 1_000_000L, send = start;
            byte[] buffer = new byte[16 * 1024];
            while (true) {
                long now = System.nanoTime();
                if (now >= end) return;
                if (now >= send) {
                    IOException failed = null;
                    int sent = 0;
                    for (String h : hosts) {
                        try {
                            s.send(new DatagramPacket(packet, packet.length, InetAddress.getByName(h), port));
                            sent++;
                        } catch (IOException e) {
                            failed = e;   // one network may refuse broadcasts while another takes them
                        }
                    }
                    if (sent == 0 && failed != null) throw failed;
                    send = now + again * 1_000_000L;
                }
                s.setSoTimeout((int) Math.max(1, (Math.min(end, send) - now) / 1_000_000L));
                DatagramPacket p = new DatagramPacket(buffer, buffer.length);
                try {
                    s.receive(p);
                } catch (SocketTimeoutException quiet) {
                    continue;
                }
                String from = p.getAddress().getHostAddress();
                if (home(from) && heard.from(from, java.util.Arrays.copyOf(p.getData(), p.getLength()))) return;
            }
        }
    }

    private static Set<String> broadcasts() {
        Set<String> out = new LinkedHashSet<>();
        try {
            for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!n.isUp() || n.isLoopback() || n.isPointToPoint()) continue;
                for (InterfaceAddress a : n.getInterfaceAddresses()) {
                    if (a.getBroadcast() != null && home(a.getAddress().getHostAddress())) out.add(a.getBroadcast().getHostAddress());
                }
            }
        } catch (IOException | RuntimeException e) {
            AppLog.w("broadcast addresses: " + e.getMessage());
        }
        if (out.isEmpty()) out.add("255.255.255.255");
        if (loopback) out.add("127.0.0.1");
        return out;
    }
}
