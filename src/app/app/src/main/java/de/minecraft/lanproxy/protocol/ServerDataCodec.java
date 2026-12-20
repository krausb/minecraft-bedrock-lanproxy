package de.minecraft.lanproxy.protocol;

import de.minecraft.lanproxy.domain.ServerStatus;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;

public final class ServerDataCodec {
    private static final SecureRandom RANDOM = new SecureRandom();

    private ServerDataCodec() {}

    public static byte[] responseBody(ServerStatus status) {
        ProtocolWriter card = new ProtocolWriter();
        card.byteValue(7);
        card.string(status.name());
        card.varInt(status.protocol());
        card.string(status.version());
        card.string(status.level());
        card.varInt(status.players());
        card.varInt(status.maxPlayers());
        card.varInt(status.gameType());
        card.byteValue(0);
        card.byteValue(0);
        card.byteValue(0);
        card.byteValue(1);
        card.string(randomNonce());
        card.varInt(4);

        byte[] encodedCard = card.toByteArray();
        byte[] hex = toHex(encodedCard).getBytes(StandardCharsets.US_ASCII);
        ProtocolWriter response = new ProtocolWriter();
        response.littleEndian32(hex.length);
        response.bytes(hex);
        return response.toByteArray();
    }

    private static String randomNonce() {
        byte[] nonce = new byte[16];
        RANDOM.nextBytes(nonce);
        return toHex(nonce);
    }

    private static String toHex(byte[] bytes) {
        char[] result = new char[bytes.length * 2];
        char[] alphabet = "0123456789abcdef".toCharArray();
        for (int index = 0; index < bytes.length; index++) {
            int value = bytes[index] & 0xff;
            result[index * 2] = alphabet[value >>> 4];
            result[index * 2 + 1] = alphabet[value & 15];
        }
        return new String(result);
    }
}
