package de.minecraft.lanproxy.protocol;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

public final class ReliableSignal {
    public final long recipient, nonce, sequence;
    public final byte[] message;

    private ReliableSignal(long recipient, long nonce, long sequence, byte[] message) {
        this.recipient = recipient;
        this.nonce = nonce;
        this.sequence = sequence;
        this.message = message;
    }

    public static ReliableSignal decode(NetherNetPacket packet) {
        byte[] body = packet.body();
        boolean ack = packet.type() == NetherNetPacket.ACKNOWLEDGEMENT;
        if (ack ? body.length != 24 : packet.type() != NetherNetPacket.RELIABLE || body.length < 56) {
            throw new IllegalArgumentException("Invalid reliable packet length");
        }
        ByteBuffer data = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN);
        long recipient = data.getLong(), nonce = data.getLong(), sequence = data.getLong();
        if (sequence == 0) throw new IllegalArgumentException("Invalid sequence");
        if (ack) return new ReliableSignal(recipient, nonce, sequence, null);
        int size = Short.toUnsignedInt(data.getShort());
        if (size < 32 || size > body.length - 24 || data.getShort() != NetherNetPacket.MESSAGE
                || data.getLong() != packet.sender() || data.getLong(44) != recipient
                || Integer.toUnsignedLong(data.getInt(52)) > body.length - 56) {
            throw new IllegalArgumentException("Invalid embedded signal");
        }
        return new ReliableSignal(recipient, nonce, sequence, Arrays.copyOfRange(body, 44, body.length));
    }

    public byte[] acknowledge(long sender) {
        byte[] body = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN)
                .putLong(sender).putLong(nonce).putLong(sequence).array();
        return DiscoveryCodec.encode(NetherNetPacket.ACKNOWLEDGEMENT, recipient, body);
    }

    public static byte[] encode(long sender, long recipient, long nonce, long sequence, String text) {
        byte[] message = NetherNetSignal.encode(recipient, text);
        byte[] body = ByteBuffer.allocate(44 + message.length).order(ByteOrder.LITTLE_ENDIAN)
                .putLong(recipient).putLong(nonce).putLong(sequence)
                .putShort((short) (20 + message.length)).putShort((short) NetherNetPacket.MESSAGE)
                .putLong(sender).putLong(1).put(message).array();
        return DiscoveryCodec.encode(NetherNetPacket.RELIABLE, sender, body);
    }
}
