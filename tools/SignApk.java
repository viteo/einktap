import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import com.android.apksig.KeyConfig;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Thin CLI wrapper around Google's apksig library to align, sign, and verify an APK. */
public final class SignApk {
    public static void main(String[] args) throws Exception {
        if (args.length != 7) {
            System.err.println(
                "Usage: SignApk <min_sdk> <in.apk> <out.apk> <keystore> <storepass> <alias> <keypass>");
            System.exit(2);
        }

        int minSdk = Integer.parseInt(args[0]);
        File inApk = new File(args[1]);
        File outApk = new File(args[2]);
        File keystoreFile = new File(args[3]);
        char[] storePass = args[4].toCharArray();
        String alias = args[5];
        char[] keyPass = args[6].toCharArray();

        KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
        try (InputStream in = Files.newInputStream(keystoreFile.toPath())) {
            ks.load(in, storePass);
        }

        PrivateKey privateKey = (PrivateKey) ks.getKey(alias, keyPass);
        Certificate[] chain = ks.getCertificateChain(alias);
        if (privateKey == null || chain == null || chain.length == 0) {
            throw new IllegalStateException("Key alias not found in keystore: " + alias);
        }

        List<X509Certificate> certs = new ArrayList<>();
        for (Certificate cert : chain) {
            certs.add((X509Certificate) cert);
        }

        ApkSigner.SignerConfig config =
            new ApkSigner.SignerConfig.Builder("CERT", new KeyConfig.Jca(privateKey), certs).build();

        new ApkSigner.Builder(Collections.singletonList(config))
            .setInputApk(inApk)
            .setOutputApk(outApk)
            .setMinSdkVersion(minSdk)
            .setV1SigningEnabled(minSdk < 24)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .build()
            .sign();

        ApkVerifier.Result result = new ApkVerifier.Builder(outApk).build().verify();
        if (!result.isVerified()) {
            throw new IllegalStateException("APK signature verification failed: " + result.getErrors());
        }
        System.out.printf(
            "Signed & verified %s (%d bytes, v1=%s v2=%s v3=%s)%n",
            outApk.getPath(),
            outApk.length(),
            result.isVerifiedUsingV1Scheme(),
            result.isVerifiedUsingV2Scheme(),
            result.isVerifiedUsingV3Scheme());
    }
}
