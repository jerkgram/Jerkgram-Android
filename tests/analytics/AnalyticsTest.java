package org.telegram.messenger.analytics;

import com.sun.net.httpserver.HttpServer;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.*;

public final class AnalyticsTest {
    static int checks;
    static void check(boolean b) { checks++; if (!b) throw new AssertionError("check " + checks); }
    static AnalyticsQueue queue(boolean fresh) throws Exception { return new AnalyticsQueue(Files.createTempDirectory("analytics-test").toFile(), fresh); }
    public static void main(String[] args) throws Exception {
        AnalyticsVisibility lifecycle = new AnalyticsVisibility();
        check(lifecycle.start()); check(!lifecycle.start()); check(!lifecycle.stop(false));
        check(!lifecycle.stop(true)); check(!lifecycle.start()); check(lifecycle.stop(false));
        check(!lifecycle.start()); check(!lifecycle.settleBackground()); check(lifecycle.stop(false));
        check(lifecycle.settleBackground()); check(!lifecycle.settleBackground()); check(lifecycle.start());
        Path dir = Files.createTempDirectory("analytics-state");
        AnalyticsQueue q = new AnalyticsQueue(dir.toFile(), true);
        String id = q.installationId(); check(UUID.fromString(id).version() == 4); check(UUID.fromString(id).variant() == 2);
        q.consent(true); q.enqueue(AnalyticsQueue.Name.install_registered, 0); q.enqueue(AnalyticsQueue.Name.app_opened, 0);
        check(q.size() == 2); String event = q.batch().get(0).id;
        q = new AnalyticsQueue(dir.toFile()); check(q.consent); check(q.installationId().equals(id)); check(q.batch().get(0).id.equals(event));
        q.enqueue(AnalyticsQueue.Name.install_registered, 1); check(q.size() == 2);
        q.consent(false); q.consent(true); q.enqueue(AnalyticsQueue.Name.install_registered, 2); check(q.size() == 0);
        // JG: an untouched v2 journal inherits the default without replacing installation identity.
        Path defaultDir = Files.createTempDirectory("analytics-default");
        AnalyticsQueue untouched = new AnalyticsQueue(defaultDir.toFile(), false);
        String existingId = untouched.installationId();
        AnalyticsQueue defaulted = new AnalyticsQueue(defaultDir.toFile(), true, true);
        check(defaulted.consent && defaulted.installationId().equals(existingId));
        defaulted.enqueue(AnalyticsQueue.Name.install_registered, 0);
        check(defaulted.size() == 0); // An upgrade is not a new install.
        defaulted.enqueue(AnalyticsQueue.Name.app_opened, 0);
        defaulted.consent(false);
        AnalyticsQueue optedOut = new AnalyticsQueue(defaultDir.toFile(), false, true);
        check(!optedOut.consent && optedOut.size() == 0 && optedOut.installationId().equals(existingId));
        AnalyticsQueue newDefault = new AnalyticsQueue(Files.createTempDirectory("analytics-new-default").toFile(), true, true);
        check(newDefault.consent);
        newDefault.enqueue(AnalyticsQueue.Name.install_registered, 0);
        check(newDefault.size() == 1);
        AnalyticsQueue unknown = queue(false); unknown.enqueue(AnalyticsQueue.Name.install_registered, 0); check(unknown.size() == 0);
        unknown.enqueue(AnalyticsQueue.Name.app_opened, 0); check(unknown.size() == 1);
        q.clear(); for (int i=0;i<510;i++) q.enqueue(AnalyticsQueue.Name.app_opened, i);
        check(q.size() == 500); check(q.batch().size() == 20); check(q.batch().get(0).occurredAt == 10);
        List<AnalyticsQueue.Event> batch = q.batch();
        q.enqueue(AnalyticsQueue.Name.session_started, 1000);
        q.acknowledge(batch, new HashSet<>(Arrays.asList(batch.get(1).id))); check(q.size() == 499);
        q.clear(); q.enqueue(AnalyticsQueue.Name.app_opened, 0);
        Files.move(dir.resolve("events.bin"), dir.resolve("events.bak")); Files.write(dir.resolve("events.tmp"), new byte[]{1});
        q = new AnalyticsQueue(dir.toFile()); check(q.size() == 1); check(q.installationId().equals(id));
        Files.delete(dir.resolve("events.tmp")); Files.createDirectory(dir.resolve("events.tmp"));
        try { q.enqueue(AnalyticsQueue.Name.app_opened, 1); throw new AssertionError(); } catch(java.io.IOException expected) {}
        check(q.size() == 1); Files.delete(dir.resolve("events.tmp"));
        AnalyticsTransport.Metadata meta = new AnalyticsTransport.Metadata("1.2.3", "100", "16", 16, "RU", "Test \"device\"\n");
        byte[] payload = AnalyticsTransport.payload(id, meta, q.batch()); Files.write(Path.of(args[0]), payload);
        try { AnalyticsTransport.payload(id, new AnalyticsTransport.Metadata("bad version", "100", "16",16,null,null), q.batch()); throw new AssertionError(); } catch(IllegalArgumentException expected) { check(true); }
        try { AnalyticsTransport.payload(id, meta, Arrays.asList(q.batch().get(0), q.batch().get(0))); throw new AssertionError(); } catch(IllegalArgumentException expected) { check(true); }
        q.prune(604800001); check(q.size() == 0);
        q.enqueue(AnalyticsQueue.Name.app_opened, 300001); q.prune(0); check(q.size() == 0);
        // Cumulative engagement and exact monotonic session boundaries.
        List<AnalyticsQueue.Name> names = new ArrayList<>();
        AnalyticsSession session = new AnalyticsSession(null);
        session.foreground(0, 100000, names::add); check(names.size() == 2);
        session.foreground(1, 100001, names::add); check(names.size() == 2);
        session.background(4000, names::add); session.foreground(64000, 164000, names::add);
        session.engagement(69000, names::add); check(!names.contains(AnalyticsQueue.Name.session_engaged));
        session.engagement(70000, names::add); check(Collections.frequency(names, AnalyticsQueue.Name.session_engaged) == 1);
        session.engagement(80000, names::add); check(Collections.frequency(names, AnalyticsQueue.Name.session_engaged) == 1);
        session.background(81000, names::add); session.foreground(1880000, 0, names::add);
        check(Collections.frequency(names, AnalyticsQueue.Name.session_started) == 1);
        session.background(1880000, names::add); session.foreground(3680000, 0, names::add);
        check(Collections.frequency(names, AnalyticsQueue.Name.session_started) == 2);
        // Session survives process restart.
        q.clear(); session = new AnalyticsSession(q); names.clear();
        session.foreground(0, System.currentTimeMillis(), names::add); session.background(4000, names::add);
        q = new AnalyticsQueue(dir.toFile()); session = new AnalyticsSession(q);
        session.foreground(0, System.currentTimeMillis(), names::add); session.engagement(6000, names::add);
        check(Collections.frequency(names, AnalyticsQueue.Name.session_started) == 1);
        check(Collections.frequency(names, AnalyticsQueue.Name.session_engaged) == 1);
        // v1 journals migrate without regenerating identity or inventing a new install.
        Path legacyDir = Files.createTempDirectory("analytics-v1");
        try (java.io.DataOutputStream out = new java.io.DataOutputStream(Files.newOutputStream(legacyDir.resolve("events.bin")))) {
            out.writeInt(1); out.writeUTF(id); out.writeBoolean(false); out.writeUTF(""); out.writeLong(0);
            out.writeInt(0); out.writeLong(0); out.writeInt(0);
        }
        AnalyticsQueue migrated = new AnalyticsQueue(legacyDir.toFile(), true, true);
        check(migrated.installationId().equals(id)); check(!migrated.fresh && !migrated.consent);
        migrated.enqueue(AnalyticsQueue.Name.install_registered, 0); check(migrated.size() == 0);
        Path corrupt = Files.createTempDirectory("analytics-corrupt"); Files.write(corrupt.resolve("events.bin"), new byte[]{1,2});
        try { new AnalyticsQueue(corrupt.toFile()); throw new AssertionError(); } catch (java.io.IOException expected) { check(true); }
        Path interrupted = Files.createTempDirectory("analytics-orphan"); Files.write(interrupted.resolve("events.tmp"), new byte[]{1,2});
        try { new AnalyticsQueue(interrupted.toFile()); throw new AssertionError(); } catch (java.io.IOException expected) { check(true); }
        AnalyticsQueue retry = queue(false);
        long retryNow = 0;
        for (int attempt = 0; attempt < 4; attempt++) {
            retry.retry(retryNow, 0, new Random(attempt));
            long delay = retry.nextAttempt() - retryNow, base = 5000L << attempt;
            check(delay >= base && delay <= base * 1.25); retryNow = retry.nextAttempt();
        }
        retry.retry(retryNow, 0, new Random()); check(retry.nextAttempt() - retryNow == 3600000);
        AtomicInteger requests = new AtomicInteger(), status = new AtomicInteger(200);
        AtomicReference<String> response = new AtomicReference<>("{}");
        AtomicReference<Runnable> during = new AtomicReference<>(() -> {});
        List<String> bodies = new ArrayList<>();
        HttpServer server = HttpServer.create(new java.net.InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/v3/events", exchange -> {
            requests.incrementAndGet();
            check("application/json".equals(exchange.getRequestHeaders().getFirst("Content-Type")));
            check(exchange.getRequestHeaders().getFirst("Authorization") == null);
            bodies.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)); during.get().run();
            byte[] bytes = response.get().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status.get(), bytes.length); exchange.getResponseBody().write(bytes); exchange.close();
        });
        server.createContext("/timeout", exchange -> {
            try { Thread.sleep(8500); } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
            exchange.close();
        });
        server.start();
        try {
            AnalyticsTransport transport = new AnalyticsTransport("http://127.0.0.1:"+server.getAddress().getPort()+"/v3/events");
            for (String n : new String[]{"3","0","null"}) {
                q.clear(); q.enqueue(AnalyticsQueue.Name.app_opened,0); status.set(200);
                response.set("{\"ok\":true,\"schema\":3,\"processed\":1,\"newEvents\":"+n+",\"timezone\":\"Europe/Moscow\"}");
                AnalyticsDelivery.send(q,meta,transport,null,0,new Random(1),()->true); check(q.size()==0);
            }
            for (int code : new int[]{400,413,415}) {
                q.clear(); q.enqueue(AnalyticsQueue.Name.app_opened,0); status.set(code); response.set("{\"error\":\"invalid_device_model\"}");
                AnalyticsDelivery.send(q,meta,transport,null,0,new Random(1),()->true); check(q.batch().isEmpty());
            }
            for (int code : new int[]{408,429,503}) {
                q.clear(); q.enqueue(AnalyticsQueue.Name.app_opened,0); status.set(code);
                String original=q.batch().get(0).id; long now=0;
                for(int i=0;i<5;i++) { AnalyticsDelivery.send(q,meta,transport,null,now,new Random(1),()->true); now=q.nextAttempt(); }
                check(q.failures()==5); check(q.batch().get(0).id.equals(original));
                int count=requests.get(); AnalyticsDelivery.send(q,meta,transport,null,now,new Random(),()->true); check(requests.get()==count);
                q=new AnalyticsQueue(dir.toFile()); check(q.failures()==5); q.resumeRetry(now-1); check(q.failures()==5);
                q.resumeRetry(now); check(q.failures()==0); status.set(200);
                AnalyticsDelivery.send(q,meta,transport,null,now,new Random(),()->true); check(q.size()==0);
                check(bodies.get(bodies.size()-1).equals(bodies.get(bodies.size()-2)));
            }
            q.clear(); q.enqueue(AnalyticsQueue.Name.app_opened,0); AtomicBoolean enabled=new AtomicBoolean(true);
            during.set(()->enabled.set(false)); status.set(200);
            AnalyticsDelivery.send(q,meta,transport,null,0,new Random(),enabled::get); check(q.size()==1);
            int count=requests.get(); AnalyticsDelivery.send(q,meta,transport,null,0,new Random(),()->false); check(requests.get()==count);
            transport.cancel(); try { transport.post(payload); throw new AssertionError(); } catch(java.io.IOException expected) { check(true); }
            check(AnalyticsTransport.retryAfter("99999",0)==3600000);
            check(AnalyticsTransport.retryAfter("Thu, 01 Jan 1970 00:02:00 GMT",0)==120000);
            check(AnalyticsTransport.retryAfter("invalid",0)==0);
            check(AnalyticsConfig.ENABLED && !AnalyticsConfig.productionAllowed());
            q.clear(); q.enqueue(AnalyticsQueue.Name.app_opened, 0);
            AnalyticsQueue pending = q;
            during.set(() -> { try { pending.enqueue(AnalyticsQueue.Name.session_engaged, 0); }
                catch (java.io.IOException e) { throw new RuntimeException(e); } });
            AnalyticsTransport freshTransport = new AnalyticsTransport("http://127.0.0.1:" + server.getAddress().getPort() + "/v3/events");
            AnalyticsDelivery.send(q, meta, freshTransport, null, 0, new Random(), () -> true);
            check(q.size() == 1 && q.batch().get(0).name == AnalyticsQueue.Name.session_engaged);
            during.set(() -> {});
            AnalyticsTransport slow = new AnalyticsTransport("http://127.0.0.1:" + server.getAddress().getPort() + "/timeout");
            AnalyticsDelivery.send(q, meta, slow, null, 0, new Random(), () -> true);
            check(q.failures() == 1 && q.size() == 1);
        } finally { server.stop(0); }
        q.clear(); q.enqueue(AnalyticsQueue.Name.app_opened, 0);
        AnalyticsTransport disconnected = new AnalyticsTransport("http://127.0.0.1:" + server.getAddress().getPort() + "/v3/events");
        AnalyticsDelivery.send(q, meta, disconnected, null, 0, new Random(), () -> true);
        check(q.failures() == 1 && q.size() == 1);
        System.out.println("PASS "+checks+" queue/session/loopback checks; no production requests");
    }
}
