package de.minecraft.lanproxy;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import de.minecraft.lanproxy.service.Serve;
import java.net.Inet4Address;
import java.util.ArrayList;

final class DiagnosticsDialog {
    private DiagnosticsDialog() {}

    static AlertDialog open(Activity activity) {
        ScrollView scroll = new ScrollView(activity);
        TextView report = new TextView(activity);
        int pad = Math.round(20 * activity.getResources().getDisplayMetrics().density);
        report.setPadding(pad, pad / 2, pad, pad / 2);
        report.setTextSize(15);
        report.setTextColor(0xffedf6ef);
        report.setLineSpacing(0, 1.15f);
        scroll.setBackgroundColor(0xff101916);
        scroll.addView(report);
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Netzwerkdiagnose")
                .setView(scroll)
                .setNeutralButton("Zurücksetzen", null)
                .setNegativeButton("Kopieren", null)
                .setPositiveButton("OK", null).create();
        Runnable refresh = new Runnable() {
            int tick;
            String addresses;

            @Override public void run() {
                if (!dialog.isShowing()) return;
                if (tick++ % 5 == 0) addresses = wifiAddresses(activity);
                String text = summary(addresses);
                if (!text.contentEquals(report.getText())) report.setText(text);
                report.postDelayed(this, 1000);
            }
        };
        dialog.setOnDismissListener(d -> report.removeCallbacks(refresh));
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
            Serve.diagnostics().reset();
            report.removeCallbacks(refresh);
            refresh.run();
        });
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v -> {
            ClipboardManager manager = activity.getSystemService(ClipboardManager.class);
            manager.setPrimaryClip(ClipData.newPlainText("LAN-Diagnose", report.getText()));
            Toast.makeText(activity, "Diagnose mit IP-Adressen kopiert", Toast.LENGTH_SHORT).show();
        });
        refresh.run();
        return dialog;
    }

    private static String wifiAddresses(Activity activity) {
        ConnectivityManager manager = activity.getSystemService(ConnectivityManager.class);
        var ipv4 = new ArrayList<String>();
        var ipv6 = new ArrayList<String>();
        for (var network : manager.getAllNetworks()) {
            var caps = manager.getNetworkCapabilities(network);
            if (caps == null || !caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                    || caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue;
            var properties = manager.getLinkProperties(network);
            if (properties == null) continue;
            for (var link : properties.getLinkAddresses()) {
                var address = link.getAddress();
                if (address.isLoopbackAddress()) continue;
                (address instanceof Inet4Address ? ipv4 : ipv6).add(address.getHostAddress());
            }
        }
        return "WLAN · IPv4   " + (ipv4.isEmpty() ? "nicht erkannt" : String.join(", ", ipv4))
                + "\nWLAN · IPv6   " + (ipv6.isEmpty() ? "nicht erkannt" : String.join(", ", ipv6));
    }

    private static String summary(String addresses) {
        var s = Serve.diagnostics().snapshot();
        String hint;
        if (!s.listening()) hint = "Starte den Proxy für einen neuen Test.";
        else if (s.requests() == 0) hint = "Öffne die LAN-Liste in Minecraft. Bleibt der Zähler bei 0, prüfe WLAN und Broadcast-Empfang.";
        else hint = "Pro Anfrage wird eine Antwort je Welt gesendet. Der Empfang beim Client ist damit noch offen.";
        return "UDP 7551   " + (s.listening() ? "aktiv" : "inaktiv") + "   ·   Welten: " + s.worlds()
                + "\n" + addresses
                + "\n\nSuchanfragen   " + s.requests()
                + "\nGesendete Antworten   " + s.replies()
                + "\nBeitrittsversuche   " + s.attempts()
                + "\nUDP-Pakete empfangen   " + s.packets()
                + "\nUngültige Pakete   " + s.invalid()
                + "\nUDP-Sendefehler   " + s.failures()
                + "\n\nLetzte Anfrage\n" + s.lastRequest()
                + "\n\n" + hint
                + (s.history().isEmpty() ? "" : "\n\nVerlauf · neueste zuerst\n" + s.history());
    }
}
