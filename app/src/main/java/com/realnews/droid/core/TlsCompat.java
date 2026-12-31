package com.realnews.droid.core;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.security.KeyManagementException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.List;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/**
 * TLS 1.2 / 1.3 enabler, the Android analogue of the mbed TLS layer the iOS 6
 * app had to embed because the legacy OS stack could not negotiate with
 * modern CDNs.
 *
 * On Android, TLS 1.2 is compiled into the platform from 4.1 onward but
 * HttpsURLConnection only enables it by default from Android 5.0. On Android
 * 4.4 the default enabled set is {SSLv3, TLSv1}, which most modern servers
 * reject. TLS 1.3 needs Android 10+ (or an updated conscrypt), so we simply
 * enable every protocol the underlying socket reports as supported.
 */
public final class TlsCompat {

    private TlsCompat() {
    }

    private static volatile boolean installed = false;

    public static synchronized void install() {
        if (installed) return;
        try {
            SSLSocketFactory base = defaultFactory();
            if (base != null) {
                HttpsURLConnection.setDefaultSSLSocketFactory(new EnablingFactory(base));
            }
            installed = true;
        } catch (Throwable ignore) {
            // Never break the app because of a TLS setup problem; the platform
            // defaults still work on Android 5+.
        }
    }

    private static SSLSocketFactory defaultFactory()
            throws NoSuchAlgorithmException, KeyStoreException, KeyManagementException {
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(
                TrustManagerFactory.getDefaultAlgorithm());
        tmf.init((KeyStore) null);
        SSLContext ctx = SSLContext.getInstance("TLS");
        ctx.init(null, tmf.getTrustManagers(), new SecureRandom());
        return ctx.getSocketFactory();
    }

    static String[] bestProtocols(SSLSocket socket) {
        String[] supported = socket.getSupportedProtocols();
        List<String> wanted = new ArrayList<String>(4);
        // Ordered from strongest to weakest; "TLSv1.3" only exists when the
        // platform (Android 10+, updated providers) actually provides it.
        for (String p : new String[]{"TLSv1.3", "TLSv1.2", "TLSv1.1", "TLSv1"}) {
            for (String s : supported) {
                if (s.equalsIgnoreCase(p)) {
                    wanted.add(s);
                    break;
                }
            }
        }
        if (wanted.isEmpty()) return null;
        return wanted.toArray(new String[wanted.size()]);
    }

    private static final class EnablingFactory extends SSLSocketFactory {

        private final SSLSocketFactory delegate;

        EnablingFactory(SSLSocketFactory delegate) {
            this.delegate = delegate;
        }

        private Socket configure(Socket socket) {
            if (socket instanceof SSLSocket) {
                SSLSocket s = (SSLSocket) socket;
                String[] protocols = bestProtocols(s);
                if (protocols != null) {
                    try {
                        s.setEnabledProtocols(protocols);
                    } catch (IllegalArgumentException ignore) {
                        // Not supported on this socket; keep platform defaults.
                    }
                }
            }
            return socket;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return delegate.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return delegate.getSupportedCipherSuites();
        }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            return configure(delegate.createSocket(s, host, port, autoClose));
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return configure(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return configure(delegate.createSocket(host, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return configure(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return configure(delegate.createSocket(address, port, localAddress, localPort));
        }
    }
}
