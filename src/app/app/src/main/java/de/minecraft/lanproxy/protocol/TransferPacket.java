package de.minecraft.lanproxy.protocol;

public final class TransferPacket {
    private TransferPacket() {}

    public static byte[] create(String host, int port, int protocol) {
        if (!BedrockSession.supports(protocol) || host == null || host.trim().isEmpty() || port < 1 || port > 65535) {
            throw new IllegalArgumentException("Host und gültigen Zielport angeben");
        }
        ProtocolWriter packet = new ProtocolWriter();
        packet.varUInt(85);
        packet.string(host);
        packet.littleEndian16(port);
        packet.byteValue(0);
        packet.byteValue(0);
        if (protocol == 2259) packet.byteValue(0); // Keine Transfer-Screen-Optionen
        return packet.toByteArray();
    }
}
