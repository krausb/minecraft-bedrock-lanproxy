package de.minecraft.lanproxy;

import android.content.Context;
import android.content.SharedPreferences;
import de.minecraft.lanproxy.domain.ServerAddress;
import de.minecraft.lanproxy.domain.ServerConfig;
import java.util.ArrayList;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;

public final class ServerStore {
    private final SharedPreferences preferences;

    public ServerStore(Context context) {
        preferences = context.getSharedPreferences("lan-proxy-settings", Context.MODE_PRIVATE);
    }

    public List<ServerConfig> load() {
        String saved = preferences.getString("profiles", null);
        List<ServerConfig> servers = new ArrayList<>();
        if (saved != null) {
            try {
                JSONArray rows = new JSONArray(saved);
                for (int i = 0; i < rows.length(); i++) {
                    JSONArray row = rows.getJSONArray(i);
                    servers.add(new ServerConfig(row.getString(0), ServerAddress.parse(row.getString(1)),
                            row.getBoolean(2), row.getBoolean(3)));
                }
                return servers;
            } catch (JSONException | IllegalArgumentException badData) {
                preferences.edit().putString("profiles-backup", saved).apply();
                servers.clear();
            }
        }
        String creative = "creative.minecraft.archnovation.dev:443";
        String survival = "survival.minecraft.archnovation.dev:443";
        String old = preferences.getString("server-address", creative);
        servers.add(new ServerConfig("Creative", ServerAddress.parse(creative), true, true));
        servers.add(new ServerConfig("Survival", ServerAddress.parse(survival), true, true));
        if (!old.equals(creative) && !old.equals(survival) && !old.equals("95.111.243.170:19132")) {
            try {
                ServerAddress address = ServerAddress.parse(old);
                servers.add(new ServerConfig("Mein Server", address, address.port() == 443, false));
            } catch (IllegalArgumentException ignored) {
                // Older versions allowed addresses that might no longer be valid.
            }
        }
        save(servers);
        return servers;
    }

    public void save(List<ServerConfig> servers) {
        JSONArray rows = new JSONArray();
        for (ServerConfig server : servers) {
            rows.put(new JSONArray().put(server.name()).put(server.address().toString())
                    .put(server.https()).put(server.selected()));
        }
        preferences.edit().putString("profiles", rows.toString()).apply();
    }
}
