package de.minecraft.lanproxy.protocol;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

public final class DiscoveryCodec {
    private static final int HEADER_SIZE = 20;
    private static final int HMAC_SIZE = 32;
    private static final byte[] KEY = createKey();

    private DiscoveryCodec() {}

    public static byte[] encode(int type, long sender, byte[] body) {
        if (type < NetherNetPacket.REQUEST || type > NetherNetPacket.ACKNOWLEDGEMENT) {
            throw new IllegalArgumentException("Unbekannter NetherNet-Pakettyp");
        }
        if (body.length > 0xffff - HEADER_SIZE) {
            throw new IllegalArgumentException("NetherNet-Paket ist zu groß");
        }

        ByteBuffer plain = ByteBuffer.allocate(HEADER_SIZE + body.length)
                .order(ByteOrder.LITTLE_ENDIAN);
        plain.putShort((short) (HEADER_SIZE + body.length));
        plain.putShort((short) type);
        plain.putLong(sender);
        plain.putLong(1L);
        plain.put(body);

        try {
            byte[] payload = plain.array();
            byte[] signature = hmac(payload);
            Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
            cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(KEY, "AES"));
            byte[] encrypted = cipher.doFinal(payload);
            byte[] result = Arrays.copyOf(signature, signature.length + encrypted.length);
            System.arraycopy(encrypted, 0, result, signature.length, encrypted.length);
            return result;
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("NetherNet-Paket konnte nicht verschlüsselt werden", exception);
        }
    }

    public static NetherNetPacket decode(byte[] packet) {
        if (packet.length < HMAC_SIZE + 16 || (packet.length - HMAC_SIZE) % 16 != 0) {
            throw new IllegalArgumentException("Ungültige AES-Länge");
        }
        try {
            byte[] signature = Arrays.copyOfRange(packet, 0, HMAC_SIZE);
            Cipher cipher = Cipher.getInstance("AES/ECB/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(KEY, "AES"));
            byte[] payload = cipher.doFinal(packet, HMAC_SIZE, packet.length - HMAC_SIZE);
            if (!MessageDigest.isEqual(signature, hmac(payload))) {
                throw new IllegalArgumentException("Ungültiger HMAC");
            }
            if (payload.length < HEADER_SIZE) {
                throw new IllegalArgumentException("Discovery-Header fehlt");
            }
            ByteBuffer header = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN);
            int size = Short.toUnsignedInt(header.getShort());
            int type = Short.toUnsignedInt(header.getShort());
            long sender = header.getLong();
            header.getLong();
            if (size < HEADER_SIZE || size > payload.length
                    || type < NetherNetPacket.REQUEST || type > NetherNetPacket.ACKNOWLEDGEMENT) {
                throw new IllegalArgumentException("Ungültige Discovery-Länge oder Pakettyp");
            }
            return new NetherNetPacket(
                    type,
                    sender,
                    Arrays.copyOfRange(payload, HEADER_SIZE, payload.length));
        } catch (GeneralSecurityException exception) {
            throw new IllegalArgumentException("Ungültiges Discovery-Paket", exception);
        }
    }

    private static byte[] hmac(byte[] payload) throws GeneralSecurityException {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(KEY, "HmacSHA256"));
        return mac.doFinal(payload);
    }

    private static byte[] createKey() {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] applicationId = new byte[] {
                    (byte) 0xef, (byte) 0xbe, (byte) 0xad, (byte) 0xde,
                    0, 0, 0, 0
            };
            return digest.digest(applicationId);
        } catch (GeneralSecurityException exception) {
            throw new ExceptionInInitializerError(exception);
        }
    }
}
