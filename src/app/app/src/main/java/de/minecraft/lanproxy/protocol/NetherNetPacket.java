package de.minecraft.lanproxy.protocol;

public final class NetherNetPacket {
    public static final int REQUEST = 0;
    public static final int RESPONSE = 1;
    public static final int MESSAGE = 2;
    public static final int RELIABLE = 3;
    public static final int ACKNOWLEDGEMENT = 4;

    private final int type;
    private final long sender;
    private final byte[] body;

    public NetherNetPacket(int type, long sender, byte[] body) {
        this.type = type;
        this.sender = sender;
        this.body = body.clone();
    }

    public int type() {
        return type;
    }

    public long sender() {
        return sender;
    }

    public byte[] body() {
        return body.clone();
    }
}
