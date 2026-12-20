package de.minecraft.lanproxy.protocol;

import java.math.BigInteger;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

public final class NetherNetSignal {
    private static final BigInteger MAX_CONNECTION_ID =
            new BigInteger("18446744073709551615");

    private final long recipient;
    private final String type;
    private final String connectionId;
    private final String data;

    private NetherNetSignal(long recipient, String type, String connectionId, String data) {
        this.recipient = recipient;
        this.type = type;
        this.connectionId = connectionId;
        this.data = data;
    }

    public static NetherNetSignal decode(byte[] body) {
        if (body.length < 12) {
            throw new IllegalArgumentException("NetherNet-Signalingnachricht ist zu kurz");
        }
        ByteBuffer fields = ByteBuffer.wrap(body).order(ByteOrder.LITTLE_ENDIAN);
        long recipient = fields.getLong();
        long declaredLength = Integer.toUnsignedLong(fields.getInt());
        if (declaredLength > body.length - 12) {
            throw new IllegalArgumentException("Ungültige NetherNet-Signalinglänge");
        }
        String text = new String(body, 12, body.length - 12, StandardCharsets.UTF_8);
        String[] parts = text.split(" ", 3);
        if (parts.length != 3 || !parts[1].matches("[0-9]{1,20}")
                || new BigInteger(parts[1]).compareTo(MAX_CONNECTION_ID) > 0) {
            throw new IllegalArgumentException("Ungültige NetherNet-Verbindungskennung");
        }
        return new NetherNetSignal(recipient, parts[0], parts[1], parts[2]);
    }

    public static byte[] encode(long recipient, String text) {
        byte[] encoded = text.getBytes(StandardCharsets.UTF_8);
        ByteBuffer body = ByteBuffer.allocate(12 + encoded.length)
                .order(ByteOrder.LITTLE_ENDIAN);
        body.putLong(recipient);
        body.putInt(encoded.length);
        body.put(encoded);
        return body.array();
    }

    public long recipient() {
        return recipient;
    }

    public String type() {
        return type;
    }

    public String connectionId() {
        return connectionId;
    }

    public String data() {
        return data;
    }
}
