import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.SecureRandom;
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
        if ((pass == null || pass.isBlank()) && System.console() != null) {
            char[] chars = System.console().readPassword("Password admin untuk server ini: ");
            if (chars != null) {
                pass = new String(chars);
                Arrays.fill(chars, '\0');
            }
        }
        if (pass == null || pass.isBlank())
            throw new IllegalStateException(
                    "Jalankan server di terminal interaktif atau atur LIVEHAMMER_ADMIN_PASSWORD.");
        Path file =
                Path.of(System.getProperty("hammer.db", "data/livehammer.db"))
                        .toAbsolutePath()
                        .normalize();
        if (System.getProperty("hammer.db") == null
                && !Files.exists(file)
                && Files.exists(Path.of("livehammer.db")))
            throw new IllegalStateException(
                    "Database lama ditemukan di folder utama. Gunakan -Dhammer.db=livehammer.db"
                            + " atau migrasikan salinan SQLite sebelum memulai.");
        Files.createDirectories(file.getParent());
        boolean tls = Boolean.getBoolean("hammer.tls");
        try (ServerSocket tcp =
                        tls
                                ? SSLServerSocketFactory.getDefault().createServerSocket(TCP_PORT)
                                : new ServerSocket(TCP_PORT);
                DatagramSocket udp = new DatagramSocket(UDP_PORT);
                AuctionStore db = new AuctionStore(file.toString())) {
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
                        + i.leaderLabel
                        + "|"
                        + i.price
                        + "|"
                        + closed.status
                        + "|"
                        + i.bidCount);
    }

    private synchronized void tick() throws SQLException {
        long now = System.currentTimeMillis();
        for (AuctionItem i : store.due(now)) {
            store.start(i, now);
            AuctionItem updated = store.item(i.id);
            publish(updated);
            broadcast("LOG|[" + i.id + "] " + (updated.isLive()
                    ? "Lelang terjadwal dimulai." : "Jadwal sudah berakhir; barang tidak terjual."));
        }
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

    private void access(Client c, String[] p) throws SQLException {
        if (c.account != null) throw new IllegalArgumentException("Sesi sudah aktif.");
        boolean register = p[0].equals("REGISTER");
        if (p.length != (register ? 4 : 5))
            throw new IllegalArgumentException("Data akun tidak lengkap.");
        String name = text(p[1], 64);
        if (!name.equals(p[1].trim()))
            throw new IllegalArgumentException("Username mengandung pemisah yang tidak didukung.");
        String pass =
                new String(Base64.getDecoder().decode(p[p.length - 1]), StandardCharsets.UTF_8);
        if (register) {
            String nameError = ItemInfo.usernameError(name);
            if (nameError != null) throw new IllegalArgumentException(nameError);
            String display = p[2].isBlank() ? name : text(p[2], 64);
            if (!p[2].isBlank() && !display.equals(p[2].trim()))
                throw new IllegalArgumentException(
                        "Nama akun mengandung pemisah yang tidak didukung.");
            if (pass.length() < 6 || pass.length() > 128)
                throw new IllegalArgumentException("Password peserta harus 6–128 karakter.");
            byte[] salt = new byte[16];
            new SecureRandom().nextBytes(salt);
            byte[] secret = AuctionStore.hash(pass, salt);
            synchronized (this) {
                store.register(name, display, salt, secret);
                for (Client other : clients) if (other.admin) other.send("USERS_CHANGED");
            }
            c.send("REGISTERED|" + name);
            return;
        }
        int port = Integer.parseInt(p[2]);
        if (port < 1 || port > 65535) throw new IllegalArgumentException("Port UDP tidak valid.");
        boolean admin = p[3].equals("ADMIN");
        AuctionStore.Account account;
        if (admin) {
            if (!password.equals(pass)) throw new IllegalArgumentException("Password admin salah.");
            account = new AuctionStore.Account(0, "ADMIN-PELELANG", "Pelelang");
        } else {
            if (!p[3].equals("BIDDER")) throw new IllegalArgumentException("Peran tidak valid.");
            AuctionStore.Credentials credentials;
            synchronized (this) {
                credentials = store.credentials(name);
            }
            if (credentials == null)
                throw new IllegalArgumentException(
                        "Akun belum terdaftar. Periksa username atau pilih Daftar peserta.");
            // Hash password berjalan di thread klien tanpa memblokir timer atau transaksi bid.
            if (!credentials.matches(pass))
                throw new IllegalArgumentException("Password peserta salah.");
            account = credentials.account();
        }
        synchronized (this) {
            if(!admin && store.blocked(account.id())) throw new IllegalArgumentException("Akun diblokir oleh admin.");
            for (Client other : clients)
                if (other.account.id() == account.id()) {
                    c.send(
                            "BUSY|Akun masih aktif di perangkat lain. Tutup sesi tersebut, lalu"
                                    + " coba lagi.");
                    return;
                }
            c.account = account;
            c.admin = admin;
            c.port = port;
            clients.add(c);
            c.send("LOGIN_OK|" + account.name() + "|" + account.label());
            StringJoiner catalog = new StringJoiner("#");
            for (AuctionItem i : store.items(false))
                catalog.add(i.serialize(System.currentTimeMillis()));
            c.send("MINE|" + store.mine(c.account.id()));
            if(!admin) c.send("FAVORITES|"+store.favorites(c.account.id()));
            c.send("CATALOG|" + catalog);
            online();
        }
    }

    private synchronized void command(Client c, String[] p) throws SQLException {
        if (!clients.contains(c)) throw new IllegalArgumentException("Login diperlukan.");
        if (!c.admin && store.blocked(c.account.id())) throw new IllegalArgumentException("Akun diblokir.");
        switch (p[0]) {
            case "EDIT_INFO" -> {
                c.requireAdmin(); AuctionItem i=store.item(p[1]);
                if(!i.status.equals("UPCOMING")) throw new IllegalArgumentException("Hanya barang belum dibuka yang dapat diedit.");
                c.send("EDIT_INFO|"+i.serialize(System.currentTimeMillis())+"|"+i.reserve);
            }
            case "EDIT_ITEM" -> {
                c.requireAdmin(); if(p.length!=15) throw new IllegalArgumentException("Data edit tidak lengkap.");
                AuctionItem i=store.item(p[1]);long version=Long.parseLong(p[2]);
                String name=text(p[3],120),cat=text(p[4],60),cond=text(p[5],60),desc=ItemInfo.clean(p[9]);
                long start=ItemInfo.parseMoney(p[6]),inc=ItemInfo.parseMoney(p[7]),reserve=ItemInfo.parseMoney(p[8]);
                int duration=Integer.parseInt(p[10]),window=Integer.parseInt(p[12]),extension=Integer.parseInt(p[13]);long schedule=Long.parseLong(p[11]);
                if(start==0||inc==0||(reserve!=0&&reserve<start)||duration<10||duration>3600||desc.length()>1500||window<0||window>300||extension<0||extension>300||(window==0)!=(extension==0)||schedule<0||(schedule!=0&&schedule<=System.currentTimeMillis())) throw new IllegalArgumentException("Periksa harga, durasi, jadwal masa depan, dan anti-sniping (0/0 untuk nonaktif, 1–300 detik untuk aktif).");
                String photo=p[14];if(!photo.equals("KEEP")&&(photo.length()>600000||!photo.isEmpty()&&ImageUtil.base64ToImage(photo)==null))throw new IllegalArgumentException("Foto tidak valid.");
                store.edit(i,version,name,cat,cond,desc,start,inc,reserve,duration,schedule,window,extension,photo);
                publish(store.item(i.id));if(!photo.equals("KEEP"))broadcast("PHOTO_CHANGED|"+i.id);c.send("OK|Barang berhasil diperbarui.");
            }
            case "REMOVE_ITEM" -> {
                c.requireAdmin();AuctionItem i=store.item(p[1]);store.remove(i,Long.parseLong(p[2]));
                broadcast("REMOVED|"+i.id);c.send("OK|Barang dihapus dari katalog.");
            }
            case "FAVORITE" -> {
                if(c.admin) throw new IllegalArgumentException("Khusus peserta.");
                if(!p[2].equals("1")&&!p[2].equals("0")) throw new IllegalArgumentException("Nilai favorit tidak valid.");
                store.favorite(c.account.id(),p[1],p[2].equals("1"));c.send("FAVORITES|"+store.favorites(c.account.id()));
            }
            case "PROFILE" -> {if(c.admin)throw new IllegalArgumentException("Khusus peserta.");c.send("PROFILE|"+c.account.name()+"|"+c.account.display());}
            case "UPDATE_PROFILE" -> {
                if(c.admin)throw new IllegalArgumentException("Khusus peserta.");String display=text(p[1],64);store.updateDisplay(c.account.id(),display);c.account=new AuctionStore.Account(c.account.id(),c.account.name(),display);
                for(AuctionItem i:store.items(false))if(i.leader.equals(c.account.name()))publish(i);
                broadcast("BIDDER_LABEL|" + c.account.id() + "|" + c.account.label());
                c.send("PROFILE_UPDATED|"+c.account.label()+"|"+display);c.send("OK|Profil berhasil disimpan.");
            }
            case "MY_HISTORY" -> { if(c.admin) throw new IllegalArgumentException("Khusus peserta.");c.send("MY_HISTORY|"+store.personal(c.account.id())); }
            case "PRICE_CHART" -> c.send("PRICE_CHART|"+p[1]+"|"+store.prices(p[1]));
            case "USERS" -> {c.requireAdmin();c.send("USERS|"+store.users());}
            case "BLOCK_USER" -> {
                c.requireAdmin();long id=Long.parseLong(p[1]);
                if(!p[2].equals("1")&&!p[2].equals("0")) throw new IllegalArgumentException("Status tidak valid.");
                boolean block=p[2].equals("1");
                List<String> revised = store.block(id, block);
                if(block) for(Client other:new ArrayList<>(clients)) if(!other.admin&&other.account.id()==id){clients.remove(other);other.disconnect();}
                for (String lot : revised) {
                    publish(store.item(lot));
                    broadcast("BIDS_DISQUALIFIED|" + id + "|" + lot);
                }
                online();c.send("USERS|"+store.users());c.send("OK|Status akun diperbarui.");
            }
            case "PING" -> c.send("PONG");
            case "DETAIL", "HISTORY" -> {
                store.item(p[1]);
                c.send("HISTORY|" + p[1] + "|" + store.history(p[1], Long.MAX_VALUE));
                if (p[0].equals("DETAIL")) sendPhoto(c, p[1]);
            }
            case "PHOTO" -> sendPhoto(c, p[1]);
            case "OLDER" ->
                    c.send("OLDER|" + p[1] + "|" + store.history(p[1], Long.parseLong(p[2])));
            case "ADD_ITEM" -> {
                c.requireAdmin();
                if (p.length != 11 && p.length != 12)
                    throw new IllegalArgumentException("Data barang tidak lengkap.");
                String request = UUID.fromString(p[p.length-1]).toString();
                String previous = store.addedItem(request);
                if (!previous.isEmpty()) {
                    store.item(previous);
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
                long schedule = p.length == 12 ? Long.parseLong(p[10]) : 0;
                if (schedule != 0 && schedule <= System.currentTimeMillis())
                    throw new IllegalArgumentException("Jadwal harus di masa depan.");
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
                                             name, cat, cond, desc, start, inc, reserve, dur, p[9], schedule);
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
            case "REOPEN_ITEM" -> {
                c.requireAdmin();
                AuctionItem i = store.item(p[1]);
                store.reopen(i, Long.parseLong(p[2]), System.currentTimeMillis());
                publish(store.item(i.id));
                broadcast("LOG|[" + i.id + "] Putaran " + (i.round+1) + " dibuka dari harga awal.");
            }
            case "CLOSE_ITEM" -> {
                c.requireAdmin();
                AuctionItem i = store.item(p[1]);
                if ((p.length > 2 ? Integer.parseInt(p[2]) : 1) != i.round)
                    throw new IllegalArgumentException("Putaran lelang sudah berubah.");
                hammer(i);
            }
            case "BID" -> {
                if (c.admin) throw new IllegalArgumentException("Pelelang tidak boleh menawar.");
                AuctionItem i = store.item(p[1]);
                long now = System.currentTimeMillis(), amount = ItemInfo.parseMoney(p[2]);
                if ((p.length > 3 ? Integer.parseInt(p[3]) : 1) != i.round)
                    throw new IllegalArgumentException("Putaran lelang sudah berubah. Periksa kembali tawaran.");
                if (i.isLive() && i.deadline <= now) hammer(i);
                int seq = store.bid(i, c.account, amount, now);
                AuctionItem updated = store.item(i.id);
                publish(updated);
                broadcast(
                        "VALID|"
                                + i.id
                                + "|"
                                + seq
                                + "|"
                                + AuctionStore.entry(now, c.account.label(), amount, c.account.id(), false, i.round)
                                + "|"
                                + c.account.name());
                if (updated.deadline > i.deadline)
                    broadcast("LOG|[" + i.id + "] Anti-sniping: +"+i.extendSeconds+" detik.");
            }
            default -> throw new IllegalArgumentException("Perintah tidak dikenal.");
        }
    }

    private void sendPhoto(Client client, String id) throws SQLException {
        String photo = store.photo(id);
        if (!photo.isEmpty()) client.send("IMAGE|" + id + "|" + photo);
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
                    String[] parts = line.split("\\|", -1);
                    boolean auth = parts[0].equals("LOGIN") || parts[0].equals("REGISTER");
                    try {
                        if (auth) access(this, parts);
                        else command(this, parts);
                    } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
                        send((auth ? "LOGIN_FAIL|" : "ERROR|") + ItemInfo.clean(e.getMessage()));
                    } catch (SQLException e) {
                        System.err.println(e);
                        send(
                                (auth ? "LOGIN_FAIL" : "ERROR")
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
