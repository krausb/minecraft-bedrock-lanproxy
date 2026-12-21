package de.minecraft.lanproxy.protocol;

import java.util.LinkedHashMap;
import java.util.Map;

/** Separate from transient connection status. Keep one current issue per world. */
public final class VersionWarnings {
    private final Map<String, String> servers = new LinkedHashMap<>();
    private String client = "";

    public synchronized void server(String world, String warning) {
        if (warning == null) servers.remove(world);
        else servers.put(world, world + " · " + warning);
    }

    public synchronized void client(String message) { client = message; }
    public synchronized boolean hasClientWarning() { return !client.isEmpty(); }

    public synchronized String text() {
        String details = String.join("\n\n", servers.values());
        return client.isEmpty() ? details : details.isEmpty() ? client : client + "\n\n" + details;
    }
}
