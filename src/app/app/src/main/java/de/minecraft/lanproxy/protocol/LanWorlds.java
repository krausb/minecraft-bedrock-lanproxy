package de.minecraft.lanproxy.protocol;

import de.minecraft.lanproxy.domain.ServerConfig;
import de.minecraft.lanproxy.domain.ServerStatus;
import java.security.SecureRandom;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** Keep the same network ID while the advertised protocol stays unchanged. */
public final class LanWorlds {
    public record World(ServerConfig config, int protocol, byte[] response) {}
    private final Map<Long, World> worlds = new LinkedHashMap<>();
    private final SecureRandom random = new SecureRandom();

    public synchronized void add(ServerConfig config, ServerStatus status) {
        long id;
        do {
            id = random.nextLong();
        } while (id == 0 || worlds.containsKey(id));
        ServerStatus display = new ServerStatus(config.name(), status.version(), status.protocol(),
                status.level(), status.players(), status.maxPlayers(), status.gameType());
        byte[] response = DiscoveryCodec.encode(NetherNetPacket.RESPONSE, id,
                ServerDataCodec.responseBody(display));
        worlds.put(id, new World(config, status.protocol(), response));
    }

    public synchronized boolean update(ServerConfig config, ServerStatus status) {
        boolean supported = BedrockSession.supports(status.protocol());
        var entries = worlds.values().iterator();
        while (entries.hasNext()) {
            World old = entries.next();
            if (!old.config().name().equals(config.name())) continue;
            if (old.protocol() == status.protocol()) return false;
            entries.remove();
            if (supported) add(config, status);
            return true;
        }
        if (supported) add(config, status);
        return supported;
    }

    public synchronized World find(long id) { return worlds.get(id); }
    public synchronized Collection<World> all() { return new java.util.ArrayList<>(worlds.values()); }
}
