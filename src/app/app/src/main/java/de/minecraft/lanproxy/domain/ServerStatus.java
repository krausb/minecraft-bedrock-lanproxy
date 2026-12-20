package de.minecraft.lanproxy.domain;

public final class ServerStatus {
    private final String name;
    private final String version;
    private final int protocol;
    private final String level;
    private final int players;
    private final int maxPlayers;
    private final int gameType;

    public ServerStatus(
            String name,
            String version,
            int protocol,
            String level,
            int players,
            int maxPlayers,
            int gameType) {
        this.name = name;
        this.version = version;
        this.protocol = protocol;
        this.level = level;
        this.players = players;
        this.maxPlayers = maxPlayers;
        this.gameType = gameType;
    }

    public String name() {
        return name;
    }

    public String version() {
        return version;
    }

    public int protocol() {
        return protocol;
    }

    public String level() {
        return level;
    }

    public int players() {
        return players;
    }

    public int maxPlayers() {
        return maxPlayers;
    }

    public int gameType() {
        return gameType;
    }
}
