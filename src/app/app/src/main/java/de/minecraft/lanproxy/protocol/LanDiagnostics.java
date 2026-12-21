package de.minecraft.lanproxy.protocol;

import java.net.InetSocketAddress;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.Locale;

/** Per-run counters. Keep only a small local history, never packet contents. */
public final class LanDiagnostics {
    private static final DateTimeFormatter CLOCK = DateTimeFormatter.ofPattern("HH:mm:ss", Locale.ROOT);
    private final ArrayDeque<String> history = new ArrayDeque<>();
    private int worlds;
    private long packets, invalid, requests, replies, attempts, failures;
    private String lastRequest = "Noch keine";
    private boolean listening;

    public synchronized void listening(int count) {
        worlds = count;
        listening = true;
        event("UDP 7551 geöffnet");
    }

    public synchronized void stopped() {
        if (listening) event("UDP 7551 geschlossen");
        listening = false;
        worlds = 0;
    }

    public synchronized void worldCount(int count) {
        worlds = count;
    }

    public synchronized void reset() {
        packets = invalid = requests = replies = attempts = failures = 0;
        lastRequest = "Noch keine";
        history.clear();
    }

    public synchronized void received() { packets++; }
    public synchronized void rejected() { invalid++; }
    public synchronized void replied() { replies++; }
    public synchronized void failed() {
        failures++;
        event("UDP-Sendefehler");
    }

    public synchronized void requested(InetSocketAddress peer) {
        requests++;
        lastRequest = event("Suche von " + peer.getAddress().getHostAddress() + ":" + peer.getPort());
    }

    public synchronized void connecting(InetSocketAddress peer, String world) {
        attempts++;
        event("Beitritt zu " + world + " von " + peer.getAddress().getHostAddress());
    }

    private String event(String text) {
        String line = LocalTime.now().format(CLOCK) + "  " + text;
        if (history.size() == 12) history.removeLast();
        history.addFirst(line);
        return line;
    }

    public synchronized Snapshot snapshot() {
        return new Snapshot(listening, worlds, packets, invalid, requests, replies, attempts,
                failures, lastRequest, String.join("\n", history));
    }

    public record Snapshot(boolean listening, int worlds, long packets, long invalid, long requests,
                           long replies, long attempts, long failures, String lastRequest, String history) {}
}
