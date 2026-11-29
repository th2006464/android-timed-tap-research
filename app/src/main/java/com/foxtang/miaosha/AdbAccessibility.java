package com.foxtang.miaosha;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.interfaces.RSAPublicKey;

final class AdbAccessibility {
    private static final String KEYSTORE = "AndroidKeyStore";
    private static final String KEY_ALIAS = "miaosha.local-adb";
    private static volatile Progress progress = new Progress(false, "");

    static synchronized void start() {
        if (progress.running) return;
        progress = new Progress(true, "正在连接本机 ADB…");
        new Thread(AdbAccessibility::enable, "local-adb-accessibility").start();
    }

    static Progress progress() {
        return progress;
    }

    static synchronized void clearResult() {
        if (!progress.running && !progress.message.isEmpty()) progress = new Progress(false, "");
    }

    private static void enable() {
        try {
            KeyStore keys = KeyStore.getInstance(KEYSTORE);
            keys.load(null);
            if (!keys.containsAlias(KEY_ALIAS)) {
                KeyPairGenerator generator = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_RSA, KEYSTORE);
                generator.initialize(new KeyGenParameterSpec.Builder(KEY_ALIAS, KeyProperties.PURPOSE_SIGN)
                        .setKeySize(2048).setDigests(KeyProperties.DIGEST_NONE)
                        .setSignaturePaddings(KeyProperties.SIGNATURE_PADDING_RSA_PKCS1).build());
                generator.generateKeyPair();
            }
            PrivateKey identity = (PrivateKey) keys.getKey(KEY_ALIAS, null);
            RSAPublicKey key = (RSAPublicKey) keys.getCertificate(KEY_ALIAS).getPublicKey();
            String publicKey = Base64.encodeToString(LocalAdb.encodePublicKey(key), Base64.NO_WRAP)
                    + " Miaosha@localhost\0";
            LocalAdb.enable(identity, publicKey.getBytes(StandardCharsets.US_ASCII),
                    () -> progress = new Progress(true, "请在系统弹窗中允许 ADB 调试"));
            progress = new Progress(false, "已提交启用请求。如果一直未连接，请检查系统无障碍设置。");
        } catch (IOException error) {
            progress = new Progress(false, error.getMessage() == null ? "本机 ADB 连接已断开" : error.getMessage());
        } catch (GeneralSecurityException | RuntimeException error) {
            progress = new Progress(false, "无法使用本机 ADB 密钥，请使用系统设置开启");
        }
    }

    static final class Progress {
        final boolean running;
        final String message;

        Progress(boolean running, String message) {
            this.running = running;
            this.message = message;
        }
    }
}
