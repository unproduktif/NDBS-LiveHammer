import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;

import javax.net.ssl.SSLServerSocketFactory;

public final class LiveHammerServer {
    public static final int TCP_PORT = Integer.getInteger("hammer.tcp", 7777);
    public static final int UDP_PORT = Integer.getInteger("hammer.udp", 9999);
    private final AuctionStore store;
    private final DatagramSocket udp;
    private final String password;
    private final Set<Client> clients = new LinkedHashSet<>();
    private final ExecutorService pool = Executors.newCachedThreadPool();
    private final Semaphore capacity = new Semaphore(100);

    LiveHammerServer(AuctionStore store, DatagramSocket udp, String password) {
        this.store = store;
        this.udp = udp;
        this.password = password;
    }

    public static void main(String[] args) throws Exception {
        String pass = System.getenv("LIVEHAMMER_ADMIN_PASSWORD");
        if (pass == null || pass.isBlank())
            throw new IllegalStateException("Atur LIVEHAMMER_ADMIN_PASSWORD pada server.");
        String file = System.getProperty("hammer.db", "livehammer.db");
        boolean tls = Boolean.getBoolean("hammer.tls");
        try (ServerSocket tcp =
                        tls
                                ? SSLServerSocketFactory.getDefault().createServerSocket(TCP_PORT)
                                : new ServerSocket(TCP_PORT);
                DatagramSocket udp = new DatagramSocket(UDP_PORT);
                AuctionStore db = new AuctionStore(file)) {
            LiveHammerServer server = new LiveHammerServer(db, udp, pass);
            server.tick();
            Executors.newSingleThreadScheduledExecutor()
                    .scheduleAtFixedRate(
                            () -> {
                                try {
                                    server.tick();
                                } catch (Exception e) {
                                    System.err.println("Timer: " + e);
                                }
                            },
                            1,
                            1,
                            TimeUnit.SECONDS);
            System.out.printf(
                    "LiveHammer | TCP %d (%s) | UDP %d | SQLite %s%n",
                    tcp.getLocalPort(), tls ? "TLS" : "LAN", udp.getLocalPort(), file);
            while (true) {
                Socket s = tcp.accept();
                if (!server.capacity.tryAcquire()) {
                    s.close();
                    continue;
                }
                server.pool.execute(server.new Client(s));
            }
        }
    }

    // Modul 4: transaksi dan pemasukan event ke antrean klien mempunyai urutan yang sama.
    // Penulisan TCP dilakukan di luar monitor, sehingga satu klien lambat tidak menahan bid.
    private void broadcast(String msg) {
        for (Client c : clients) c.send(msg);
    }

    private void online() {
        broadcast("ONLINE|" + clients.stream().filter(c -> !c.admin).count());
    }

    private void publish(AuctionItem i) {
        broadcast("ITEM|" + i.serialize(System.currentTimeMillis()));
    }

    private void hammer(AuctionItem i) throws SQLException {
        store.closeItem(i);
        AuctionItem closed = store.item(i.id);
        publish(closed);
        broadcast(
                "HAMMER|"
                        + i.id
                        + "|"
                        + i.name
                        + "|"
                        + i.leader
                        + "|"
                        + i.price
                        + "|"
                        + closed.status
                        + "|"
                        + i.bidCount);
    }

    private synchronized void tick() throws SQLException {
        long now = System.currentTimeMillis();
        for (AuctionItem i : store.items(true)) {
            if (i.deadline <= now) {
                hammer(i);
                continue;
            }
            byte[] data =
                    ("TICK|" + i.id + "|" + i.seconds(now) + "|" + i.version)
                            .getBytes(StandardCharsets.UTF_8);
            for (Client c : clients) {
                try {
                    udp.send(
                            new DatagramPacket(
                                    data, data.length, c.socket.getInetAddress(), c.port));
                } catch (IOException e) {
                    System.err.println("UDP: " + e.getMessage());
                }
            }
        }
    }

    private synchronized void leave(Client c) {
        if (clients.remove(c)) online();
    }

    private synchronized void command(Client c, String[] p) throws SQLException {
        if (p[0].equals("LOGIN")) {
            if (clients.contains(c)) throw new IllegalArgumentException("Sesi sudah aktif.");
            try {
                if (p.length != 5) throw new IllegalArgumentException("Format login salah.");
                String name = text(p[1], 64);
                c.port = Integer.parseInt(p[2]);
                if (c.port < 1 || c.port > 65535)
                    throw new IllegalArgumentException("Port UDP tidak valid.");
                String pass = new String(Base64.getDecoder().decode(p[4]), StandardCharsets.UTF_8);
                c.admin = p[3].equals("ADMIN");
                if (c.admin) {
                    if (!password.equals(pass))
                        throw new IllegalArgumentException("Password admin salah.");
                    c.account = new AuctionStore.Account(0, "ADMIN-PELELANG");
                } else {
                    if (!"BIDDER".equals(p[3]) || name.toUpperCase(Locale.ROOT).startsWith("ADMIN"))
                        throw new IllegalArgumentException("Nama atau peran tidak valid.");
                    c.account = store.login(name, pass);
                }
                for (Client other : clients)
                    if (c.account.equals(other.account)) {
                        c.send("BUSY|Akun masih terhubung; menunggu sesi lama berakhir.");
                        return;
                    }
            } catch (IllegalArgumentException e) {
                c.send("LOGIN_FAIL|" + e.getMessage());
                return;
            }
            clients.add(c);
            c.send("LOGIN_OK|" + c.account.name());
            StringJoiner catalog = new StringJoiner("#");
            for (AuctionItem i : store.items(false))
                catalog.add(i.serialize(System.currentTimeMillis()));
            c.send("MINE|" + store.mine(c.account.id()));
            c.send("CATALOG|" + catalog);
            online();
            return;
        }
        if (!clients.contains(c)) throw new IllegalArgumentException("Login diperlukan.");
        switch (p[0]) {
            case "PING" -> c.send("PONG");
            case "DETAIL" -> {
                store.item(p[1]);
                c.send("HISTORY|" + p[1] + "|" + store.history(p[1]));
                String photo = store.photo(p[1]);
                if (!photo.isEmpty()) c.send("IMAGE|" + p[1] + "|" + photo);
            }
            case "ADD_ITEM" -> {
                c.requireAdmin();
                if (p.length != 11)
                    throw new IllegalArgumentException("Data barang tidak lengkap.");
                String request = UUID.fromString(p[10]).toString();
                String previous = store.addedItem(request);
                if (!previous.isEmpty()) {
                    c.send("ADDED|" + previous);
                    return;
                }
                String name = text(p[1], 120),
                        cat = text(p[2], 60),
                        cond = text(p[3], 60),
                        desc = ItemInfo.clean(p[8]);
                long start = ItemInfo.parseMoney(p[4]),
                        inc = ItemInfo.parseMoney(p[5]),
                        reserve = ItemInfo.parseMoney(p[6]);
                int dur = Integer.parseInt(p[7]);
                if (start == 0
                        || inc == 0
                        || reserve != 0 && reserve < start
                        || dur < 10
                        || dur > 3600
                        || desc.length() > 1500)
                    throw new IllegalArgumentException(
                            "Periksa harga, cadangan, deskripsi (maks. 1500 karakter), dan durasi"
                                + " (10–3600 detik).");
                if (p[9].length() > 600000
                        || !p[9].isEmpty() && ImageUtil.base64ToImage(p[9]) == null)
                    throw new IllegalArgumentException("Foto tidak valid.");
                String[] id = new String[1];
                store.transaction(
                        () -> {
                            id[0] =
                                    store.add(
                                            name, cat, cond, desc, start, inc, reserve, dur, p[9]);
                            store.recordAdd(request, id[0]);
                        });
                publish(store.item(id[0]));
                c.send("ADDED|" + id[0]);
            }
            case "START_ITEM" -> {
                c.requireAdmin();
                store.start(store.item(p[1]), System.currentTimeMillis());
                publish(store.item(p[1]));
            }
            case "CLOSE_ITEM" -> {
                c.requireAdmin();
                hammer(store.item(p[1]));
            }
            case "BID" -> {
                if (c.admin) throw new IllegalArgumentException("Pelelang tidak boleh menawar.");
                AuctionItem i = store.item(p[1]);
                long now = System.currentTimeMillis(), amount = ItemInfo.parseMoney(p[2]);
                if (i.isLive() && i.deadline <= now) hammer(i);
                store.bid(i, c.account, amount, now);
                AuctionItem updated = store.item(i.id);
                publish(updated);
                broadcast(
                        "VALID|"
                                + i.id
                                + "|"
                                + updated.bidCount
                                + "|"
                                + AuctionStore.entry(now, c.account.name(), amount));
                if (updated.deadline > i.deadline)
                    broadcast("LOG|[" + i.id + "] Anti-sniping: +10 detik.");
            }
            default -> throw new IllegalArgumentException("Perintah tidak dikenal.");
        }
    }

    private static String text(String value, int max) {
        String s = ItemInfo.clean(value);
        if (s.isBlank() || s.length() > max)
            throw new IllegalArgumentException("Teks kosong atau terlalu panjang.");
        return s;
    }

    private final class Client implements Runnable {
        final Socket socket;
        final BlockingQueue<String> queue = new ArrayBlockingQueue<>(256);
        int port;
        boolean admin;
        AuctionStore.Account account;

        Client(Socket s) {
            socket = s;
        }

        void requireAdmin() {
            if (!admin) throw new IllegalArgumentException("Khusus admin.");
        }

        void send(String msg) {
            if (!queue.offer(msg)) disconnect();
        }

        void disconnect() {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }

        void write() {
            try (BufferedWriter out =
                    new BufferedWriter(
                            new OutputStreamWriter(
                                    socket.getOutputStream(), StandardCharsets.UTF_8))) {
                while (!socket.isClosed()) {
                    String msg = queue.take();
                    out.write(msg);
                    out.newLine();
                    out.flush();
                }
            } catch (IOException | InterruptedException e) {
                disconnect();
            }
        }

        public void run() {
            Future<?> writer = pool.submit(this::write);
            try (socket;
                    BufferedReader in =
                            new BufferedReader(
                                    new InputStreamReader(
                                            socket.getInputStream(), StandardCharsets.UTF_8))) {
                socket.setSoTimeout(30000);
                String line;
                while ((line = readCommand(in)) != null) {
                    try {
                        command(this, line.split("\\|", -1));
                    } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
                        send("ERROR|" + e.getMessage());
                    } catch (SQLException e) {
                        System.err.println(e);
                        send(
                                (line.startsWith("LOGIN|") ? "LOGIN_FAIL" : "ERROR")
                                        + "|Operasi database gagal. Periksa keadaan lelang.");
                    }
                }
            } catch (IOException ignored) {
            } finally {
                disconnect();
                writer.cancel(true);
                leave(this);
                capacity.release();
            }
        }
    }

    private static String readCommand(BufferedReader in) throws IOException {
        StringBuilder b = new StringBuilder();
        for (int ch; (ch = in.read()) != -1; ) {
            if (ch == '\n') return b.toString();
            if (ch != '\r') b.append((char) ch);
            if (b.length() > 610000) throw new IOException("Pesan terlalu besar");
        }
        return null;
    }
}
