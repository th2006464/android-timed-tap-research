package com.foxtang.miaosha;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.util.Arrays;
import javax.crypto.Cipher;

public final class LocalAdbTest {
    public static void main(String[] args) throws Exception {
        KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
        generator.initialize(2048);
        KeyPair identity = generator.generateKeyPair();
        RSAPublicKey key = (RSAPublicKey) identity.getPublic();
        ByteBuffer publicKey = ByteBuffer.wrap(LocalAdb.encodePublicKey(key)).order(ByteOrder.LITTLE_ENDIAN);
        check(publicKey.remaining() == 524 && publicKey.getInt() == 64);
        check(key.getModulus().intValue() * publicKey.getInt() == -1);
        check(integer(publicKey).equals(key.getModulus()));
        check(integer(publicKey).equals(BigInteger.ONE.shiftLeft(4096).mod(key.getModulus())));
        check(publicKey.getInt() == key.getPublicExponent().intValue());

        byte[] token = new byte[20];
        Arrays.fill(token, (byte) 42);
        Cipher rsa = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        rsa.init(Cipher.DECRYPT_MODE, key);
        byte[] signed = rsa.doFinal(LocalAdb.signToken(identity.getPrivate(), token));
        byte[] prefix = {0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a,
                0x05, 0x00, 0x04, 0x14};
        check(signed.length == prefix.length + token.length);
        check(Arrays.equals(Arrays.copyOfRange(signed, 0, prefix.length), prefix));
        check(Arrays.equals(Arrays.copyOfRange(signed, prefix.length, signed.length), token));
        System.out.println("Local ADB authentication tests passed");
    }

    private static BigInteger integer(ByteBuffer littleEndian) {
        byte[] bigEndian = new byte[256];
        for (int i = bigEndian.length - 1; i >= 0; i--) bigEndian[i] = littleEndian.get();
        return new BigInteger(1, bigEndian);
    }

    private static void check(boolean condition) {
        if (!condition) throw new AssertionError();
    }
}
