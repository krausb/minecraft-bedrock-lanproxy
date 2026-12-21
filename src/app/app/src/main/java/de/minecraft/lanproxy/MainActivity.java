package de.minecraft.lanproxy;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.*;
import android.widget.*;
import de.minecraft.lanproxy.domain.*;
import de.minecraft.lanproxy.network.ServerMetadataClient;
import de.minecraft.lanproxy.protocol.BedrockSession;
import de.minecraft.lanproxy.service.Serve;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.*;

public final class MainActivity extends Activity {
    private static final int BG = 0xff101916, PANEL = 0xff1d2b26, GREEN = 0xffa4ed80,
            TEXT = 0xfff1f7ed, MUTED = 0xffb3c9bd, WARN = 0xffffb997;
    private final ExecutorService checks = Executors.newFixedThreadPool(4);
    private ServerStore store;
    private List<ServerConfig> servers;
    private LinearLayout cards;
    private Button action;
    private TextView status;
    private TextView warning;
    private AlertDialog statusDialog;
    private Button diagnostics;
    private AlertDialog diagnosticsDialog;
    private final Runnable refreshDiagnostics = new Runnable() {
        @Override public void run() {
            var snapshot = Serve.diagnostics().snapshot();
            String caption = snapshot.listening()
                    ? "Netzwerkdiagnose   ·   " + snapshot.requests() + " Anfragen"
                    : "Netzwerkdiagnose";
            if (!caption.contentEquals(diagnostics.getText())) diagnostics.setText(caption);
            diagnostics.postDelayed(this, 1000);
        }
    };
    private boolean running;
    private String previousWarnings = "";
    private volatile int generation;

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            update(Serve.isActive(), Serve.lastMessage);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        store = new ServerStore(this);
        servers = store.load();
        LinearLayout root = column();
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(dp(18) + insets.getSystemWindowInsetLeft(), dp(12) + insets.getSystemWindowInsetTop(),
                    dp(18) + insets.getSystemWindowInsetRight(), dp(12) + insets.getSystemWindowInsetBottom());
            return insets;
        });
        root.addView(label("MINECRAFT   /   LAN PROXY", 12, GREEN, true));
        LinearLayout heading = row();
        heading.addView(label("Meine Server", 27, TEXT, true), weight());
        heading.addView(button("Aktualisieren", PANEL, v -> render()));
        root.addView(heading);
        ScrollView scroll = new ScrollView(this);
        cards = column();
        scroll.addView(cards);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        diagnostics = button("Netzwerkdiagnose", PANEL, v -> {
            diagnosticsDialog = DiagnosticsDialog.open(this);
        });
        root.addView(diagnostics, new LinearLayout.LayoutParams(-1, dp(48)));
        warning = label("", 14, WARN, true);
        warning.setMaxLines(3);
        warning.setEllipsize(android.text.TextUtils.TruncateAt.END);
        warning.setBackground(surface(0xff40291e));
        warning.setPadding(dp(12), dp(10), dp(12), dp(10));
        warning.setVisibility(View.GONE);
        warning.setOnClickListener(v -> showProxyStatus());
        root.addView(warning, spaced());
        status = label("", 14, MUTED, false);
        status.setMaxLines(4);
        status.setPadding(0, dp(8), 0, dp(8));
        status.setOnClickListener(v -> showProxyStatus());
        root.addView(status);
        action = button("", GREEN, v -> {
            if (running) {
                stopService(new Intent(this, Serve.class));
                action.setEnabled(false);
            } else if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
            } else start();
        });
        root.addView(action, new LinearLayout.LayoutParams(-1, dp(54)));
        root.addView(brandFooter());
        setContentView(root);
    }

    private LinearLayout brandFooter() {
        LinearLayout footer = row();
        footer.setGravity(Gravity.CENTER);
        footer.setMinimumHeight(dp(48));
        footer.setContentDescription("powered by archnovation.dev – Website öffnen");
        footer.setOnClickListener(v -> {
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://archnovation.dev")));
            } catch (ActivityNotFoundException noBrowser) {
                Toast.makeText(this, "Kein Browser für https://archnovation.dev gefunden", Toast.LENGTH_LONG).show();
            }
        });
        footer.addView(label("powered by", 12, MUTED, false));
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.archnovation_mark);
        LinearLayout.LayoutParams icon = new LinearLayout.LayoutParams(dp(28), dp(19));
        icon.setMargins(dp(10), 0, dp(6), 0);
        footer.addView(mark, icon);
        TextView wordmark = label("archnovation", 16, TEXT, true);
        wordmark.setLetterSpacing(-0.045f);
        footer.addView(wordmark);
        TextView domain = label(".dev", 16, 0xffff665c, false);
        domain.setLetterSpacing(-0.045f);
        footer.addView(domain);
        return footer;
    }

    @Override protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter(Serve.ACTION_STATUS);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_NOT_EXPORTED);
        else registerReceiver(receiver, filter);
        running = Serve.isActive();
        render();
        update(running, Serve.lastMessage);
        refreshDiagnostics.run();
    }

    @Override protected void onStop() {
        if (statusDialog != null) statusDialog.dismiss();
        diagnostics.removeCallbacks(refreshDiagnostics);
        if (diagnosticsDialog != null) {
            diagnosticsDialog.dismiss();
            diagnosticsDialog = null;
        }
        unregisterReceiver(receiver);
        generation++;
        super.onStop();
    }

    @Override protected void onDestroy() {
        checks.shutdownNow();
        super.onDestroy();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == 1 && results.length > 0) start();
    }

    private void start() {
        if (running || selectedCount() == 0) return;
        startForegroundService(new Intent(this, Serve.class).setAction(Serve.ACTION_START));
        update(true, "Prüfe Server …");
    }

    private int selectedCount() {
        int count = 0;
        for (ServerConfig s : servers) if (s.selected()) count++;
        return count;
    }

    private void update(boolean active, String message) {
        String text = Serve.warningText();
        if (running != active || !previousWarnings.equals(text)) {
            running = active;
            previousWarnings = text;
            render();
        }
        status.setText(message);
        status.setTextColor(message.startsWith("Fehler") ? WARN : MUTED);
        warning.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
        warning.setText("⚠ Versionswarnung · Details anzeigen\n" + text);
        if (statusDialog != null && statusDialog.isShowing()) updateStatusDialog(text);
        updateAction();
    }

    private void showProxyStatus() {
        statusDialog = new AlertDialog.Builder(this)
                .setTitle("Proxy-Status").setMessage(status.getText())
                .setPositiveButton("OK", null)
                .setNeutralButton("Bestätigen", null).show();
        updateStatusDialog(Serve.warningText());
    }

    private void updateStatusDialog(String text) {
        statusDialog.setTitle(text.isEmpty() ? "Proxy-Status" : "⚠ Versionswarnung");
        statusDialog.setMessage(text.isEmpty() ? status.getText() : text + "\n\n" + status.getText());
        Button acknowledge = statusDialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        acknowledge.setVisibility(Serve.canAcknowledge() ? View.VISIBLE : View.GONE);
        acknowledge.setOnClickListener(v -> {
            Serve.acknowledge(this, text);
            statusDialog.dismiss();
        });
    }

    private void updateAction() {
        int count = selectedCount();
        action.setText(running ? "Proxy stoppen" : count == 0 ? "Server auswählen" : count + " Server im LAN starten");
        action.setEnabled(running || count > 0);
        action.setAlpha(action.isEnabled() ? 1f : .45f);
        action.setBackground(surface(running ? WARN : GREEN));
    }

    private void render() {
        final int request = ++generation;
        cards.removeAllViews();
        cards.addView(label(running ? "Zum Bearbeiten den Proxy stoppen." :
                "Wähle die Welten für die LAN-Liste deiner Konsole.", 14, MUTED, false));
        for (int i = 0; i < servers.size(); i++) {
            int index = i;
            ServerConfig server = servers.get(i);
            LinearLayout panel = column();
            panel.setPadding(dp(12), dp(6), dp(12), dp(14));
            panel.setBackground(surface(PANEL));
            LinearLayout head = row();
            CheckBox selected = new CheckBox(this);
            selected.setText(server.name());
            selected.setTextSize(19);
            selected.setTextColor(TEXT);
            selected.setTypeface(Typeface.DEFAULT_BOLD);
            selected.setButtonTintList(android.content.res.ColorStateList.valueOf(GREEN));
            selected.setChecked(server.selected());
            selected.setEnabled(!running);
            selected.setOnCheckedChangeListener((button, checked) -> {
                servers.set(index, server.selected(checked));
                store.save(servers);
                updateAction();
            });
            head.addView(selected, weight());
            if (!running) {
                Button edit = button("•••", BG, v -> edit(index));
                edit.setContentDescription(server.name() + " bearbeiten oder löschen");
                head.addView(edit, new LinearLayout.LayoutParams(dp(54), dp(48)));
            }
            panel.addView(head);
            panel.addView(label((server.https() ? "HTTPS" : "HTTP") + "   " + server.address(), 13, MUTED, false));
            TextView online = label("Prüfe Erreichbarkeit …", 14, MUTED, false);
            online.setPadding(0, dp(7), 0, 0);
            panel.addView(online);
            cards.addView(panel, spaced());
            checks.execute(() -> {
                if (request != generation) return;
                try {
                    ServerStatus info = new ServerMetadataClient().read(server);
                    if (request != generation) return;
                    if (server.selected()) Serve.observe(server, info);
                    boolean supported = BedrockSession.supports(info.protocol());
                    String line = supported ? "●  Online    " + info.players() + "/" + info.maxPlayers()
                            + " Spieler    ·    " + info.version() : "⚠ " + BedrockSession.serverWarning(info.protocol());
                    runOnUiThread(() -> {
                        if (request == generation) {
                            online.setText(line);
                            online.setTextColor(supported ? GREEN : WARN);
                        }
                    });
                } catch (IOException | RuntimeException error) {
                    runOnUiThread(() -> {
                        if (request != generation) return;
                        online.setText("●  Nicht erreichbar    ·    Details");
                        online.setTextColor(WARN);
                        online.setOnClickListener(v -> new AlertDialog.Builder(this).setTitle(server.name())
                                .setMessage(error.getMessage()).setPositiveButton("OK", null).show());
                    });
                }
            });
        }
        if (!running) {
            Button add = button("+  Server hinzufügen", PANEL, v -> edit(-1));
            cards.addView(add, spaced());
        }
        updateAction();
    }

    private void edit(int index) {
        ServerConfig old = index < 0 ? null : servers.get(index);
        LinearLayout form = column();
        form.setPadding(dp(20), dp(12), dp(20), 0);
        EditText name = field(form, "Anzeigename", old == null ? "" : old.name());
        EditText host = field(form, "Hostname oder IP", old == null ? "" : old.address().host());
        host.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        EditText port = field(form, "Port", old == null ? "443" : String.valueOf(old.address().port()));
        port.setInputType(InputType.TYPE_CLASS_NUMBER);
        CheckBox tls = new CheckBox(this);
        tls.setText("Serverstatus über HTTPS abrufen");
        tls.setChecked(old == null || old.https());
        tls.setOnCheckedChangeListener((b, enabled) -> {
            String current = port.getText().toString();
            if (enabled && current.equals("19132")) port.setText("443");
            if (!enabled && current.equals("443")) port.setText("19132");
        });
        form.addView(tls);
        form.addView(label("HTTP ist unverschlüsselt. Die Konsole entscheidet selbst über HTTPS.", 13, MUTED, false));
        ScrollView scroll = new ScrollView(this);
        scroll.addView(form);
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
                .setTitle(old == null ? "Server hinzufügen" : "Server bearbeiten")
                .setView(scroll).setNegativeButton("Abbrechen", null).setPositiveButton("Speichern", null);
        if (old != null) builder.setNeutralButton("Löschen", (d, which) ->
                new AlertDialog.Builder(this).setTitle(old.name() + " löschen?")
                        .setMessage("Nur der Eintrag auf diesem Handy wird entfernt.")
                        .setNegativeButton("Abbrechen", null).setPositiveButton("Löschen", (dialog, id) -> {
                            servers.remove(index);
                            save();
                        }).show());
        AlertDialog dialog = builder.create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String title = name.getText().toString().trim();
            if (title.isEmpty() || title.length() > 48) {
                name.setError("1 bis 48 Zeichen eingeben");
                return;
            }
            String hostname = host.getText().toString().trim();
            if (hostname.contains(":") && !hostname.startsWith("[")) hostname = "[" + hostname + "]";
            String number = port.getText().toString();
            if (!number.matches("[0-9]{1,5}") || Integer.parseInt(number) < 1 || Integer.parseInt(number) > 65535) {
                port.setError("Port zwischen 1 und 65535");
                return;
            }
            try {
                ServerAddress target = ServerAddress.parse(hostname + ":" + number);
                for (int i = 0; i < servers.size(); i++) {
                    if (index == i) continue;
                    if (servers.get(i).name().equalsIgnoreCase(title)) {
                        name.setError("Name bereits vergeben");
                        return;
                    }
                    if (servers.get(i).address().toString().equalsIgnoreCase(target.toString())) {
                        host.setError("Adresse und Port bereits vorhanden");
                        return;
                    }
                }
                ServerConfig entry = new ServerConfig(title, target, tls.isChecked(), old == null || old.selected());
                if (old == null) servers.add(entry);
                else servers.set(index, entry);
                dialog.dismiss();
                save();
            } catch (IllegalArgumentException error) {
                host.setError("Hostname oder IP ohne Port und ohne https:// eingeben");
            }
        });
    }

    private void save() {
        store.save(servers);
        render();
    }

    private EditText field(LinearLayout parent, String caption, String value) {
        parent.addView(label(caption, 13, GREEN, true));
        EditText field = new EditText(this);
        field.setSingleLine(true);
        field.setText(value);
        field.setHint(caption);
        parent.addView(field);
        return field;
    }

    private TextView label(String text, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT_BOLD);
        return view;
    }

    private Button button(String text, int color, View.OnClickListener click) {
        Button button = new Button(this);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextColor(color == GREEN ? BG : GREEN);
        button.setBackground(surface(color));
        button.setPadding(dp(12), 0, dp(12), 0);
        button.setOnClickListener(click);
        return button;
    }

    private GradientDrawable surface(int color) {
        GradientDrawable surface = new GradientDrawable();
        surface.setCornerRadius(dp(10));
        surface.setColor(color);
        return surface;
    }

    private LinearLayout column() {
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        return layout;
    }

    private LinearLayout row() {
        LinearLayout layout = new LinearLayout(this);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        return layout;
    }

    private LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, -2, 1);
    }

    private LinearLayout.LayoutParams spaced() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, dp(12), 0, dp(4));
        return params;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
