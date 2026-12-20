package de.minecraft.lanproxy.domain;

public record ServerConfig(String name, ServerAddress address, boolean https, boolean selected) {
    public ServerConfig {
        name = name.trim();
        if (name.isEmpty() || name.length() > 48 || address == null) {
            throw new IllegalArgumentException("Bitte einen Namen mit 1 bis 48 Zeichen angeben.");
        }
    }

    public ServerConfig selected(boolean value) {
        return new ServerConfig(name, address, https, value);
    }
}
