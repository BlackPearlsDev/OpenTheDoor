package org.openthedoor.lab;

import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** The host and the Android test client share this small, bounded protocol. */
final class Exchange {
    static final int PORT = 49392;
    static final String GREETING = "OTD_READY\n";
    static final String ACK = "OK\n";

    static void send(Socket socket, String message) throws IOException {
        socket.getOutputStream().write(message.getBytes(StandardCharsets.US_ASCII));
    }

    private static void expect(Socket socket, String message) throws IOException {
        byte[] response = new byte[message.length()];
        new DataInputStream(socket.getInputStream()).readFully(response);
        if (!Arrays.equals(response, message.getBytes(StandardCharsets.US_ASCII))) {
            throw new IOException("Unexpected reply");
        }
    }

    static void probe(String host, int port, String marker) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 2500);
            socket.setSoTimeout(2500);
            expect(socket, GREETING);
            send(socket, marker + "\n");
            expect(socket, ACK);
        }
    }
}
