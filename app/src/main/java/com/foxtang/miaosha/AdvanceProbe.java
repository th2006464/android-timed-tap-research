package com.foxtang.miaosha;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.Arrays;
import java.util.concurrent.TimeUnit;

final class AdvanceProbe {
    private static final String HOST = "www.aliyun.com";
    private static final int CONNECT_TIMEOUT_MS = 1000;

    static long measureMillis() {
        InetSocketAddress endpoint;
        try {
            endpoint = new InetSocketAddress(InetAddress.getByName(HOST), 80);
        } catch (IOException e) {
            return -1;
        }
        return medianMillis(connectMillis(endpoint), connectMillis(endpoint), connectMillis(endpoint));
    }

    private static long connectMillis(InetSocketAddress endpoint) {
        try (Socket socket = new Socket()) {
            long start = System.nanoTime();
            socket.connect(endpoint, CONNECT_TIMEOUT_MS);
            return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        } catch (IOException e) {
            return -1;
        }
    }

    static long medianMillis(long first, long second, long third) {
        long[] samples = {first, second, third};
        Arrays.sort(samples);
        if (samples[1] < 0) return -1;
        if (samples[0] < 0) return (samples[1] + samples[2] + 1) / 2;
        return samples[1];
    }

    static int matchAdvance(long millis) {
        int step = TapSequence.ADVANCE_STEP_MS;
        long bounded = Math.min(millis, TapSequence.MAX_ADVANCE_MS);
        return (int) ((bounded + step / 2) / step * step);
    }
}
