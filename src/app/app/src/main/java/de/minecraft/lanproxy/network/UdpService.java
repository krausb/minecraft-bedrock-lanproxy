package de.minecraft.lanproxy.network;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.util.concurrent.atomic.AtomicBoolean;

public final class UdpService implements AutoCloseable {
    public static final int DEFAULT_PORT = 7551;
    private final DatagramSocket socket;
    private final AtomicBoolean closed = new AtomicBoolean();

    public UdpService(int port) throws SocketException {
        socket = new DatagramSocket(null);
        socket.setBroadcast(true);
        socket.setReuseAddress(false);
        socket.bind(new InetSocketAddress("0.0.0.0", port));
    }

    public Datagram receive() throws IOException {
        byte[] buffer = new byte[65_535];
        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
        socket.receive(packet);
        byte[] data = new byte[packet.getLength()];
        System.arraycopy(packet.getData(), packet.getOffset(), data, 0, data.length);
        return new Datagram(data, new InetSocketAddress(packet.getAddress(), packet.getPort()));
    }

    public synchronized void send(byte[] data, InetSocketAddress peer) throws IOException {
        if (closed.get()) {
            throw new SocketException("UDP-Listener wurde beendet");
        }
        socket.send(new DatagramPacket(data, data.length, peer));
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            socket.close();
        }
    }

    public static final class Datagram {
        private final byte[] data;
        private final InetSocketAddress peer;

        private Datagram(byte[] data, InetSocketAddress peer) {
            this.data = data;
            this.peer = peer;
        }

        public byte[] data() {
            return data;
        }

        public InetSocketAddress peer() {
            return peer;
        }
    }
}
