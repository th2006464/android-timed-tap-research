package com.foxtang.miaosha;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.interfaces.RSAPublicKey;

final class LocalAdb {
    private static final String LOOPBACK = "127.0.0.1";
    private static final int PORT = 5555;
    static final String ENDPOINT = LOOPBACK + ":" + PORT;
    private static final int CNXN = 0x4e584e43;
    private static final int AUTH = 0x48545541;
    private static final int OPEN = 0x4e45504f;
    private static final int OKAY = 0x59414b4f;
    private static final int WRTE = 0x45545257;
    private static final int CLSE = 0x45534c43;
    private static final int ADB_VERSION = 0x01000000;
    private static final int MAX_PAYLOAD = 4096;
    private static final int IO_TIMEOUT_MS = 5000;
    private static final int AUTH_TIMEOUT_MS = 45_000;
    private static final int LOCAL_ID = 1;
    private static final int AUTH_TOKEN = 1, AUTH_SIGNATURE = 2, AUTH_PUBLIC_KEY = 3;
    private static final byte[] SHA1_DIGEST_INFO = {
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
    };
    private static final String SETTING = "settings --user current ";
    private static final String SERVICES = "secure enabled_accessibility_services";
    private static final String SERVICE = "com.foxtang.miaosha/.TapService";
    private static final String LONG_SERVICE = "com.foxtang.miaosha/com.foxtang.miaosha.TapService";
    private static final String HAS_SERVICE = "*\":" + SERVICE + ":\"*|*\":" + LONG_SERVICE + ":\"*";
    private static final String CONFIRMED = "miaosha_accessibility_configured";
    private static final String ENABLE_SERVICE = "shell:"
            + "value=$(" + SETTING + "get " + SERVICES + ") || exit 1\n"
            + "case \":$value:\" in\n" + HAS_SERVICE + ") ;;\n"
            + "*) [ \"$value\" != null ] || value=; " + SETTING + "put " + SERVICES
            + " \"${value:+$value:}" + SERVICE + "\" || exit 1 ;;\nesac\n"
            + "value=$(" + SETTING + "get " + SERVICES + ") || exit 1\n"
            + "case \":$value:\" in\n" + HAS_SERVICE + ") echo " + CONFIRMED + " ;;\nesac\n\0";

    private final Socket socket;
    private final DataInputStream input;
    private final DataOutputStream output;

    private LocalAdb(Socket socket) throws IOException {
        this.socket = socket;
        input = new DataInputStream(socket.getInputStream());
        output = new DataOutputStream(socket.getOutputStream());
    }

    static void enable(PrivateKey identity, byte[] publicKey, Runnable awaitingApproval)
            throws IOException, GeneralSecurityException {
        try (Socket socket = new Socket()) {
            try {
                socket.connect(new InetSocketAddress(LOOPBACK, PORT), 2000);
            } catch (IOException failedConnection) {
                throw new IOException("无法连接本机 ADB，请检查 5555 端口是否开启", failedConnection);
            }
            socket.setSoTimeout(IO_TIMEOUT_MS);
            LocalAdb connection = new LocalAdb(socket);
            connection.authenticate(identity, publicKey, awaitingApproval);
            connection.enableAccessibility();
        } catch (SocketTimeoutException timeout) {
            throw new IOException("本机 ADB 响应超时，请检查调试状态后重试", timeout);
        }
    }

    private void authenticate(PrivateKey identity, byte[] publicKey, Runnable awaitingApproval)
            throws IOException, GeneralSecurityException {
        send(CNXN, ADB_VERSION, MAX_PAYLOAD, "host::\0".getBytes(StandardCharsets.US_ASCII));
        Packet packet = read();
        if (packet.command == CNXN) return;
        requireToken(packet);
        send(AUTH, AUTH_SIGNATURE, 0, signToken(identity, packet.data));
        packet = read();
        if (packet.command == CNXN) return;
        requireToken(packet);
        awaitingApproval.run();
        socket.setSoTimeout(AUTH_TIMEOUT_MS);
        try {
            send(AUTH, AUTH_PUBLIC_KEY, 0, publicKey);
            if (read().command != CNXN) throw new IOException("系统未授权本机 ADB 调试");
        } catch (SocketTimeoutException timeout) {
            throw new IOException("等待 ADB 授权超时，请重试并在系统弹窗中允许调试", timeout);
        }
        socket.setSoTimeout(IO_TIMEOUT_MS);
    }

    private static void requireToken(Packet packet) throws IOException {
        if (packet.command != AUTH || packet.arg0 != AUTH_TOKEN || packet.data.length != 20) {
            throw new IOException("本机端口未提供兼容的 ADB 连接");
        }
    }

    private void enableAccessibility() throws IOException {
        send(OPEN, LOCAL_ID, 0, ENABLE_SERVICE.getBytes(StandardCharsets.US_ASCII));
        Packet ready = read();
        if (ready.command != OKAY || ready.arg1 != LOCAL_ID || ready.arg0 == 0) {
            throw new IOException("系统未接受 ADB 命令");
        }
        int remoteId = ready.arg0;
        ByteArrayOutputStream reply = new ByteArrayOutputStream();
        while (true) {
            Packet packet = read();
            if (packet.arg0 != remoteId || packet.arg1 != LOCAL_ID) throw invalidPacket();
            if (packet.command == CLSE) {
                send(CLSE, LOCAL_ID, remoteId, new byte[0]);
                break;
            }
            if (packet.command != WRTE || packet.data.length == 0
                    || reply.size() + packet.data.length > MAX_PAYLOAD) throw invalidPacket();
            reply.write(packet.data);
            send(OKAY, LOCAL_ID, remoteId, new byte[0]);
        }
        String result = new String(reply.toByteArray(), StandardCharsets.UTF_8).trim();
        if (!CONFIRMED.equals(result)) throw new IOException("系统未接受无障碍设置，请使用系统设置开启");
    }

    private Packet read() throws IOException {
        int command = Integer.reverseBytes(input.readInt());
        int arg0 = Integer.reverseBytes(input.readInt());
        int arg1 = Integer.reverseBytes(input.readInt());
        int length = Integer.reverseBytes(input.readInt());
        int checksum = Integer.reverseBytes(input.readInt());
        int magic = Integer.reverseBytes(input.readInt());
        if (magic != ~command || length < 0 || length > MAX_PAYLOAD) throw invalidPacket();
        byte[] data = new byte[length];
        input.readFully(data);
        if (checksum(data) != checksum) throw invalidPacket();
        return new Packet(command, arg0, arg1, data);
    }

    private void send(int command, int arg0, int arg1, byte[] data) throws IOException {
        byte[] header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN).putInt(command)
                .putInt(arg0).putInt(arg1).putInt(data.length).putInt(checksum(data)).putInt(~command).array();
        output.write(header);
        output.write(data);
        output.flush();
    }

    private static int checksum(byte[] data) {
        int sum = 0;
        for (byte b : data) sum += b & 0xff;
        return sum;
    }

    private static IOException invalidPacket() {
        return new IOException("本机端口返回了无效的 ADB 响应");
    }

    static byte[] signToken(PrivateKey identity, byte[] token) throws GeneralSecurityException {
        // The daemon provides an already hashed challenge. Sign its SHA-1 DigestInfo directly.
        Signature signer = Signature.getInstance("NONEwithRSA");
        signer.initSign(identity);
        signer.update(SHA1_DIGEST_INFO);
        signer.update(token);
        return signer.sign();
    }

    // Android's ADB public key format stores a 2048-bit RSA key as little-endian words.
    static byte[] encodePublicKey(RSAPublicKey key) {
        BigInteger modulus = key.getModulus();
        BigInteger word = BigInteger.ONE.shiftLeft(32);
        ByteBuffer encoded = ByteBuffer.allocate(524).order(ByteOrder.LITTLE_ENDIAN);
        encoded.putInt(64).putInt(modulus.modInverse(word).negate().intValue());
        putLittleEndian(encoded, modulus);
        putLittleEndian(encoded, BigInteger.ONE.shiftLeft(4096).mod(modulus));
        encoded.putInt(key.getPublicExponent().intValue());
        return encoded.array();
    }

    private static void putLittleEndian(ByteBuffer buffer, BigInteger value) {
        byte[] bigEndian = value.toByteArray();
        for (int i = 0; i < 256; i++) {
            buffer.put(i < bigEndian.length ? bigEndian[bigEndian.length - 1 - i] : (byte) 0);
        }
    }

    private static final class Packet {
        final int command, arg0, arg1;
        final byte[] data;

        Packet(int command, int arg0, int arg1, byte[] data) {
            this.command = command;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.data = data;
        }
    }
}
