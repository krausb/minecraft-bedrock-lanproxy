import de.minecraft.lanproxy.domain.ServerAddress;
import de.minecraft.lanproxy.domain.ServerConfig;
import de.minecraft.lanproxy.domain.ServerStatus;
import de.minecraft.lanproxy.protocol.*;
import java.util.*;

/** Run with java -ea after compiling the domain and protocol packages on JDK 17+. */
public class ProtocolTest {
    static byte[] hex(String s) { return HexFormat.of().parseHex(s); }

    public static void main(String[] args) {
        LanDiagnostics diagnostics = new LanDiagnostics();
        var peer = new java.net.InetSocketAddress("192.0.2.1", 7551);
        diagnostics.listening(2);
        diagnostics.received();
        diagnostics.rejected();
        diagnostics.received();
        diagnostics.requested(peer);
        diagnostics.replied();
        diagnostics.replied();
        diagnostics.connecting(peer, "Creative");
        var stats = diagnostics.snapshot();
        assert stats.listening() && stats.worlds() == 2;
        assert stats.packets() == 2 && stats.requests() == 1 && stats.invalid() == 1;
        assert stats.replies() == 2 && stats.attempts() == 1 && stats.failures() == 0;
        assert stats.lastRequest().endsWith("192.0.2.1:7551");
        for (int i = 0; i < 20; i++) diagnostics.failed();
        assert diagnostics.snapshot().history().lines().count() == 12;
        diagnostics.reset();
        assert diagnostics.snapshot().listening() && diagnostics.snapshot().history().isEmpty();
        assert diagnostics.snapshot().requests() == 0 && diagnostics.snapshot().failures() == 0;
        diagnostics.stopped();
        assert !diagnostics.snapshot().listening() && diagnostics.snapshot().worlds() == 0;
        System.out.println("OK: Discovery counters, recent events, reset and stop");
        LanWorlds worlds = new LanWorlds();
        for (String name : List.of("Creative", "Survival")) {
            worlds.add(new ServerConfig(name, ServerAddress.parse(name.toLowerCase(Locale.ROOT) + ".test:443"), true, true),
                    new ServerStatus("Bedrock", "1.26.71", 2259, "Level", 2, 10, 1));
        }
        assert worlds.all().size() == 2 && worlds.find(0) == null;
        for (LanWorlds.World world : worlds.all()) {
            NetherNetPacket card = DiscoveryCodec.decode(world.response());
            assert card.type() == NetherNetPacket.RESPONSE;
            String body = new String(card.body(), java.nio.charset.StandardCharsets.US_ASCII);
            assert body.substring(4).startsWith("0708" + HexFormat.of().formatHex(world.config().name().getBytes()));
            byte[] join = ReliableSignal.encode(42, card.sender(), 7, 1, "CONNECTREQUEST 9 test");
            ReliableSignal requestEnvelope = ReliableSignal.decode(DiscoveryCodec.decode(join));
            LanWorlds.World target = worlds.find(NetherNetSignal.decode(requestEnvelope.message).recipient());
            assert target == world && target.protocol() == 2259;
            assert target.config().address().host().equals(world.config().name().toLowerCase(Locale.ROOT) + ".test");
        }
        System.out.println("OK: Two worlds, separate IDs, display names and transfer targets");
        var first = worlds.all().iterator().next();
        long firstId = DiscoveryCodec.decode(first.response()).sender();
        var supported = new ServerStatus("Test", "1.26.71", 2259, "Test", 0, 10, 1);
        assert !worlds.update(first.config(), supported);
        assert worlds.find(firstId) == first;
        var unknown = new ServerStatus("Test", "future", 9999, "Test", 0, 10, 1);
        assert worlds.update(first.config(), unknown);
        assert worlds.find(firstId) == null && worlds.all().size() == 1;
        assert !worlds.update(first.config(), unknown);
        assert worlds.update(first.config(), supported) && worlds.all().size() == 2;
        var warnings = new VersionWarnings();
        warnings.server("Testwelt", BedrockSession.serverWarning(9999));
        for (String id : List.of("08b1", "270f")) {
            BedrockSession mismatch = new BedrockSession(first.config().address(), 2259,
                    Map.of(), data -> { throw new AssertionError("Unexpected server response"); });
            try {
                mismatch.receive(hex("0006c1010000" + id));
                throw new AssertionError("Missing version warning");
            } catch (BedrockSession.VersionMismatch e) {
                assert e.getMessage().contains(Integer.toString(Integer.parseInt(id, 16)));
                assert e.getMessage().contains("2259");
                warnings.client("Creative · " + e.getMessage());
            }
            assert !mismatch.transferred();
        }
        assert warnings.text().contains("Creative") && warnings.text().contains("Testwelt");
        warnings.client("");
        assert !warnings.hasClientWarning() && warnings.text().contains("9999");
        warnings.server("Testwelt", null);
        assert warnings.text().isEmpty();
        try {
            new BedrockSession(first.config().address(), 2259, Map.of(), data -> {})
                    .receive(hex("0003c10100"));
            throw new AssertionError("Malformed packet accepted");
        } catch (IllegalArgumentException e) {
            assert !(e instanceof BedrockSession.VersionMismatch);
        }
        System.out.println("OK: Version warnings, malformed packet, isolation and recovery");
        // Generated with the Python proxy's encode_reliable and encode_acknowledgement.
        byte[] request = hex("fae67c4ad5422ef33d839670a017d021b2dcc426e0e853df750c3f211b6cb1a374452060107f839ebc1842dfc6c434d515b9f4cd318654227965c09492a34d419c89b3310b7bf1674de1ec0468fee330b5f314c8a1fc6f3a22c63d8f8057724b24cd9efd48348d302e56c7b1912bea51c3064b88e3c519abe06c18f4014423db295507bfa049309579f18595f49f3ae7");
        assert Arrays.equals(request, ReliableSignal.encode(42,43,44,45,"CONNECTREQUEST 9 test"));
        ReliableSignal envelope = ReliableSignal.decode(DiscoveryCodec.decode(request));
        assert NetherNetSignal.decode(envelope.message).data().equals("test");
        assert Arrays.equals(envelope.acknowledge(42), hex("d000cf6853e057d7d078b6e7d4024524612f824dc5030426ff52eb50b44a31a901f93fd456ef0fca02c9ac3605d96051aabff080e61f5644d354787dfdc5cc2a87c7f82e1dec83f1b27a33170a44a63d"));
        for (int version : new int[]{2225,2259}) {
            boolean modern = version == 2259;
            List<byte[]> sent = new ArrayList<>();
            Map<String,byte[]> templates = new HashMap<>();
            for (String key : "tplPacksInfo tplPackStack tpl313 tpl337 tplStartGame tplItemRegistry tplChunkRadius tpl145".split(" "))
                templates.put(key, new byte[1]);
            BedrockSession session = new BedrockSession(ServerAddress.parse("mc.test:443"), version, templates, sent::add);
            session.receive(hex("0006c1010000" + (modern ? "08d3" : "08b1")));
            assert Arrays.equals(sent.get(0), hex(modern ? "000d8f010001000000000000000000" : "000c8f0100010000000000000000"));
            for (String batch : new String[]{"0101","020802","020803","0145","0171"})
                session.receive(hex("00ff" + batch));
            assert session.transferred();
            assert Arrays.equals(sent.get(sent.size()-1), hex("00ff" + (modern ? "0e" : "0d")
                    + "55076d632e74657374bb010000" + (modern ? "00" : "")));
        }
        System.out.println("OK: Reliable, ACK, 2225, 2259, transfer to port 443");
    }
}
