package de.minecraft.lanproxy.protocol;

import de.minecraft.lanproxy.domain.ServerConfig;
import de.minecraft.lanproxy.domain.ServerStatus;
import java.security.SecureRandom;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;

/** Built before the receiver starts. One stable network ID and discovery response per world. */
public final class LanWorlds {
    public record World(ServerConfig config, int protocol, byte[] response) {}
    private final Map<Long, World> worlds = new LinkedHashMap<>();
    private final SecureRandom random = new SecureRandom();

    public void add(ServerConfig config, ServerStatus status) {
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

    public World find(long id) { return worlds.get(id); }
    public Collection<World> all() { return worlds.values(); }
}
