package de.squadsync.network;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;
import javax.net.ssl.X509TrustManager;
import java.io.InputStream;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateException;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Builds a TLSv1.2 SSLSocketFactory backed by BOTH the JVM's default trust store
 * and bundled public Root CA certificates (Google Trust Services R1/R4 & Let's Encrypt ISRG Root X1)
 * so Cloudflare Workers wss:// connections succeed on legacy Java 8u51 (Minecraft 1.8.9 default).
 */
public final class SslHelper {

    private static final String[] BUNDLED_CERTS = {
            "/assets/squadsync/certs/gtsr1.pem",
            "/assets/squadsync/certs/gtsr4.pem",
            "/assets/squadsync/certs/isrgrootx1.pem",
            "/assets/squadsync/certs/isrgrootx2.pem",
            "/assets/squadsync/certs/digicert_g2.pem",
            "/assets/squadsync/certs/usertrust_rsa.pem"
    };

    private static volatile SSLSocketFactory cachedFactory;

    private SslHelper() {
    }

    public static SSLSocketFactory getSocketFactory() throws Exception {
        SSLSocketFactory factory = cachedFactory;
        if (factory != null) {
            return factory;
        }
        synchronized (SslHelper.class) {
            if (cachedFactory == null) {
                cachedFactory = createSocketFactory();
            }
            return cachedFactory;
        }
    }

    private static SSLSocketFactory createSocketFactory() throws Exception {
        List<X509TrustManager> trustManagers = new ArrayList<X509TrustManager>();

        // 1. Default JVM trust manager
        X509TrustManager defaultTm = buildTrustManager(null);
        if (defaultTm != null) {
            trustManagers.add(defaultTm);
        }

        // 2. Bundled modern public Root CAs
        KeyStore bundledStore = KeyStore.getInstance(KeyStore.getDefaultType());
        bundledStore.load(null, null);
        CertificateFactory cf = CertificateFactory.getInstance("X.509");

        int loadedCount = 0;
        for (int i = 0; i < BUNDLED_CERTS.length; i++) {
            String path = BUNDLED_CERTS[i];
            InputStream is = SslHelper.class.getResourceAsStream(path);
            if (is == null) {
                continue;
            }
            try {
                Certificate cert = cf.generateCertificate(is);
                bundledStore.setCertificateEntry("squadsync-ca-" + i, cert);
                loadedCount++;
            } finally {
                is.close();
            }
        }

        if (loadedCount > 0) {
            X509TrustManager bundledTm = buildTrustManager(bundledStore);
            if (bundledTm != null) {
                trustManagers.add(bundledTm);
            }
        }

        if (trustManagers.isEmpty()) {
            throw new IllegalStateException("No X509TrustManager available");
        }

        TrustManager[] combined = new TrustManager[]{new CompositeTrustManager(trustManagers)};
        SSLContext sslContext = SSLContext.getInstance("TLSv1.2");
        sslContext.init(null, combined, null);
        return sslContext.getSocketFactory();
    }

    private static X509TrustManager buildTrustManager(KeyStore keyStore) throws Exception {
        TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(keyStore);
        for (TrustManager tm : tmf.getTrustManagers()) {
            if (tm instanceof X509TrustManager) {
                return (X509TrustManager) tm;
            }
        }
        return null;
    }

    private static final class CompositeTrustManager implements X509TrustManager {

        private final List<X509TrustManager> delegates;
        private final X509Certificate[] acceptedIssuers;

        CompositeTrustManager(List<X509TrustManager> delegates) {
            this.delegates = delegates;
            List<X509Certificate> issuers = new ArrayList<X509Certificate>();
            for (X509TrustManager tm : delegates) {
                issuers.addAll(Arrays.asList(tm.getAcceptedIssuers()));
            }
            this.acceptedIssuers = issuers.toArray(new X509Certificate[0]);
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            CertificateException last = null;
            for (X509TrustManager tm : delegates) {
                try {
                    tm.checkClientTrusted(chain, authType);
                    return;
                } catch (CertificateException e) {
                    last = e;
                }
            }
            throw last != null ? last : new CertificateException("Client certificate not trusted");
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            CertificateException last = null;
            for (X509TrustManager tm : delegates) {
                try {
                    tm.checkServerTrusted(chain, authType);
                    return;
                } catch (CertificateException e) {
                    last = e;
                }
            }
            throw last != null ? last : new CertificateException("Server certificate not trusted");
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return acceptedIssuers.clone();
        }
    }
}
