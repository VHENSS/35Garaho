package zes.grh.compat;

import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.Socket;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * Pure-Java TLS 1.2 socket factory wrapper for Android 4.1-4.4 (API 16-19) where
 * TLSv1.2 is supported by OpenSSL/Conscrypt but disabled by default on HttpsURLConnection.
 * Fails gracefully to platform defaults on older APIs (2.x / 1.x).
 */
public final class Tls12SocketFactory extends SSLSocketFactory {
    private static final String[] PREFERRED_PROTOCOLS = new String[]{"TLSv1.2", "TLSv1.1", "TLSv1"};
    private static volatile SSLSocketFactory cached;
    private static volatile boolean initialized = false;

    private final SSLSocketFactory delegate;

    private Tls12SocketFactory(SSLSocketFactory delegate) {
        this.delegate = delegate;
    }

    public static void applyIfHttps(HttpURLConnection conn) {
        if (!(conn instanceof HttpsURLConnection)) return;
        SSLSocketFactory factory = getOrNull();
        if (factory != null) {
            try {
                ((HttpsURLConnection) conn).setSSLSocketFactory(factory);
            } catch (Throwable ignored) {}
        }
    }

    private static SSLSocketFactory getOrNull() {
        if (initialized) return cached;
        synchronized (Tls12SocketFactory.class) {
            if (initialized) return cached;
            initialized = true;
            try {
                SSLContext sc = SSLContext.getInstance("TLSv1.2");
                sc.init(null, null, null);
                cached = new Tls12SocketFactory(sc.getSocketFactory());
            } catch (Throwable ignored) {
                try {
                    SSLContext sc = SSLContext.getInstance("TLS");
                    sc.init(null, null, null);
                    cached = new Tls12SocketFactory(sc.getSocketFactory());
                } catch (Throwable ignored2) {
                    cached = null;
                }
            }
            return cached;
        }
    }

    @Override
    public String[] getDefaultCipherSuites() { return delegate.getDefaultCipherSuites(); }

    @Override
    public String[] getSupportedCipherSuites() { return delegate.getSupportedCipherSuites(); }

    @Override
    public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
        return patch(delegate.createSocket(s, host, port, autoClose));
    }

    @Override
    public Socket createSocket(String host, int port) throws IOException {
        return patch(delegate.createSocket(host, port));
    }

    @Override
    public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
        return patch(delegate.createSocket(host, port, localHost, localPort));
    }

    @Override
    public Socket createSocket(InetAddress host, int port) throws IOException {
        return patch(delegate.createSocket(host, port));
    }

    @Override
    public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
        return patch(delegate.createSocket(address, port, localAddress, localPort));
    }

    private static Socket patch(Socket socket) {
        if (socket instanceof SSLSocket) {
            SSLSocket ssl = (SSLSocket) socket;
            try {
                String[] supported = ssl.getSupportedProtocols();
                if (supported != null && supported.length > 0) {
                    java.util.ArrayList<String> enabled = new java.util.ArrayList<String>(3);
                    for (int i = 0; i < PREFERRED_PROTOCOLS.length; i++) {
                        String want = PREFERRED_PROTOCOLS[i];
                        for (int j = 0; j < supported.length; j++) {
                            if (want.equals(supported[j])) {
                                enabled.add(want);
                                break;
                            }
                        }
                    }
                    if (!enabled.isEmpty()) {
                        ssl.setEnabledProtocols(enabled.toArray(new String[enabled.size()]));
                    }
                }
            } catch (Throwable ignored) {}
        }
        return socket;
    }
}
