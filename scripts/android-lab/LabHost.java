package org.openthedoor.lab;

import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.concurrent.TimeUnit;

/** Run explicitly with JDK 21. Accepts only known markers, never logs arbitrary input. */
public final class LabHost {
    private static final String LOCAL = "127.0.0.1";

    static String receive(ServerSocket server) throws IOException {
        try (Socket client = server.accept()) {
            if (!client.getInetAddress().isLoopbackAddress()) {
                throw new IOException("Unexpected source");
            }
            client.setSoTimeout(3000);
            Exchange.send(client, Exchange.GREETING);
            InputStream input = client.getInputStream();
            StringBuilder marker = new StringBuilder();
            for (int i = 0; i < 10; i++) {
                int b = input.read();
                if (b == '\n' && ("LAB_GAME".contentEquals(marker) || "LAB_OTHER".contentEquals(marker))) {
                    Exchange.send(client, Exchange.ACK);
                    return marker.toString();
                }
                if (b < 0) break;
                marker.append((char) b);
            }
            throw new IOException("Invalid test marker");
        }
    }

    private static void check(ServerSocket server) throws Exception {
        try (var executor = java.util.concurrent.Executors.newSingleThreadExecutor()) {
            for (String expected : new String[] {"LAB_GAME", "LAB_OTHER"}) {
                var result = executor.submit(() -> receive(server));
                Exchange.probe(LOCAL, server.getLocalPort(), expected);
                if (!expected.equals(result.get(5, TimeUnit.SECONDS))) throw new AssertionError();
                System.out.println("PASS JVM loopback " + expected);
            }
        }
    }

    public static void main(String[] args) throws Exception {
        boolean test = args.length == 1 && args[0].equals("--self-test");
        if (!test && !(args.length == 1 && args[0].equals("--loopback"))) {
            throw new IllegalArgumentException("Expected --loopback or --self-test");
        }
        try (ServerSocket server = new ServerSocket(test ? 0 : Exchange.PORT, 4, InetAddress.getByName(LOCAL))) {
            server.setSoTimeout(1000);
            if (test) {
                check(server);
                return;
            }
            System.out.println("Lab TCP " + LOCAL + ":" + Exchange.PORT + " for 5 minutes or 16 markers");
            long end = System.nanoTime() + TimeUnit.MINUTES.toNanos(5);
            for (int count = 0; count < 16 && System.nanoTime() < end;) {
                try {
                    String marker = receive(server);
                    System.out.println(++count + " " + marker);
                } catch (SocketTimeoutException ignored) {
                    // Idle or incomplete marker. Check the deadline again.
                } catch (IOException rejected) {
                    System.err.println("Test exchange rejected");
                }
            }
        }
    }
}
