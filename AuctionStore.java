import java.security.*;
import java.sql.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Satu koneksi SQLite, diakses di bawah monitor server. Semua SQL memakai parameter. */
final class AuctionStore implements AutoCloseable {
    private final Connection db;
    private static final String SELECT =
            "SELECT a.*,u.name AS leader FROM auction_items a LEFT JOIN users u ON u.id=a.leader_id"
                + " ";
    private static final DateTimeFormatter CLOCK =
            DateTimeFormatter.ofPattern("HH:mm:ss").withZone(ZoneId.systemDefault());

    AuctionStore(String file) throws SQLException {
        db = DriverManager.getConnection("jdbc:sqlite:" + file);
        try (Statement s = db.createStatement()) {
            s.execute("PRAGMA journal_mode=WAL");
            s.execute("PRAGMA foreign_keys=ON");
            s.execute("PRAGMA busy_timeout=5000");
            s.execute(
                    "CREATE TABLE IF NOT EXISTS users(id INTEGER PRIMARY KEY,name TEXT NOT NULL"
                        + " UNIQUE COLLATE NOCASE,salt BLOB NOT NULL,secret BLOB NOT NULL)");
            s.execute(
                    """
                    CREATE TABLE IF NOT EXISTS auction_items(
                      id TEXT PRIMARY KEY,name TEXT NOT NULL,category TEXT,item_condition TEXT,description TEXT,
                      start_price INTEGER NOT NULL,increment INTEGER NOT NULL,reserve INTEGER NOT NULL,duration INTEGER NOT NULL,
                      price INTEGER NOT NULL,leader_id INTEGER REFERENCES users(id),bid_count INTEGER DEFAULT 0,
                      status TEXT NOT NULL DEFAULT 'UPCOMING',deadline INTEGER DEFAULT 0,version INTEGER DEFAULT 0)
                    """);
            s.execute(
                    "CREATE TABLE IF NOT EXISTS item_images(item_id TEXT PRIMARY KEY REFERENCES"
                        + " auction_items(id),photo TEXT NOT NULL)");
            s.execute(
                    "CREATE TABLE IF NOT EXISTS add_requests(request_id TEXT PRIMARY KEY,item_id"
                        + " TEXT NOT NULL REFERENCES auction_items(id))");
            s.execute(
                    """
                    CREATE TABLE IF NOT EXISTS bids(item_id TEXT REFERENCES auction_items(id),seq INTEGER NOT NULL,
                    user_id INTEGER NOT NULL REFERENCES users(id),amount INTEGER NOT NULL,stamp INTEGER NOT NULL, PRIMARY KEY(item_id,seq))
                    """);
            s.execute("CREATE INDEX IF NOT EXISTS bids_user_item ON bids(user_id,item_id)");
            s.execute("CREATE INDEX IF NOT EXISTS items_live ON auction_items(status,deadline)");
        }
        if (items(false).isEmpty())
            transaction(
                    () -> {
                        add(
                                "Keychron Q1 Pro Mechanical Keyboard",
                                "Elektronik",
                                "Baru (Segel)",
                                "Keyboard mekanikal 75%, Bluetooth dan kabel.",
                                1500000,
                                50000,
                                1800000,
                                45,
                                "");
                        add(
                                "Sony WH-1000XM5 Wireless Headphones",
                                "Elektronik",
                                "Bekas - Seperti Baru",
                                "Headphone noise cancelling, baterai 30 jam.",
                                2800000,
                                100000,
                                3200000,
                                60,
                                "");
                        add(
                                "ASUS ROG Gaming Monitor 27\" 165Hz",
                                "Elektronik",
                                "Baru (Segel)",
                                "Monitor QHD tanpa harga cadangan.",
                                3200000,
                                100000,
                                0,
                                60,
                                "");
                        add(
                                "Kamera Analog Canon AE-1 Program (1981)",
                                "Koleksi",
                                "Bekas - Berfungsi",
                                "Kamera film SLR dengan lensa 50 mm.",
                                1200000,
                                50000,
                                1500000,
                                60,
                                "");
                    });
    }

    interface Change {
        void run() throws SQLException;
    }

    void transaction(Change change) throws SQLException {
        db.setAutoCommit(false);
        try {
            change.run();
            db.commit();
        } catch (SQLException | RuntimeException e) {
            db.rollback();
            throw e;
        } finally {
            db.setAutoCommit(true);
        }
    }

    private PreparedStatement prepare(String sql, Object... args) throws SQLException {
        PreparedStatement p = db.prepareStatement(sql);
        for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
        return p;
    }

    private void update(String sql, Object... args) throws SQLException {
        try (PreparedStatement p = prepare(sql, args)) {
            p.executeUpdate();
        }
    }

    private String scalar(String sql, Object... args) throws SQLException {
        try (PreparedStatement p = prepare(sql, args);
                ResultSet r = p.executeQuery()) {
            return r.next() ? r.getString(1) : "";
        }
    }

    List<AuctionItem> items(boolean liveOnly) throws SQLException {
        List<AuctionItem> items = new ArrayList<>();
        String where = liveOnly ? "WHERE a.status='LIVE' " : "";
        try (PreparedStatement p = prepare(SELECT + where + "ORDER BY a.rowid");
                ResultSet r = p.executeQuery()) {
            while (r.next()) items.add(new AuctionItem(r));
        }
        return items;
    }

    AuctionItem item(String id) throws SQLException {
        try (PreparedStatement p = prepare(SELECT + "WHERE a.id=?", id);
                ResultSet r = p.executeQuery()) {
            if (!r.next()) throw new IllegalArgumentException("Barang tidak ditemukan.");
            return new AuctionItem(r);
        }
    }

    String add(
            String name,
            String category,
            String condition,
            String desc,
            long start,
            long inc,
            long reserve,
            int duration,
            String photo)
            throws SQLException {
        String id = scalar("SELECT printf('BRG-%02d',coalesce(max(rowid),0)+1) FROM auction_items");
        update(
                "INSERT INTO"
                    + " auction_items(id,name,category,item_condition,description,start_price,increment,reserve,duration,price)"
                    + " VALUES(?,?,?,?,?,?,?,?,?,?)",
                id,
                name,
                category,
                condition,
                desc,
                start,
                inc,
                reserve,
                duration,
                start);
        if (!photo.isEmpty()) update("INSERT INTO item_images VALUES(?,?)", id, photo);
        return id;
    }

    String addedItem(String request) throws SQLException {
        return scalar("SELECT item_id FROM add_requests WHERE request_id=?", request);
    }

    void recordAdd(String request, String id) throws SQLException {
        update("INSERT INTO add_requests VALUES(?,?)", request, id);
    }

    record Account(long id, String name) {}

    Account login(String name, String password) throws SQLException {
        if (password.length() < 6 || password.length() > 128)
            throw new IllegalArgumentException("Password peserta harus 6–128 karakter.");
        try (PreparedStatement p = prepare("SELECT * FROM users WHERE name=?", name);
                ResultSet r = p.executeQuery()) {
            if (r.next()) {
                if (!MessageDigest.isEqual(
                        hash(password, r.getBytes("salt")), r.getBytes("secret")))
                    throw new IllegalArgumentException("Password peserta salah.");
                return new Account(r.getLong("id"), r.getString("name"));
            }
        }
        byte[] salt = new byte[16];
        new SecureRandom().nextBytes(salt);
        update(
                "INSERT INTO users(name,salt,secret) VALUES(?,?,?)",
                name,
                salt,
                hash(password, salt));
        return new Account(Long.parseLong(scalar("SELECT id FROM users WHERE name=?", name)), name);
    }

    private static byte[] hash(String pass, byte[] salt) {
        PBEKeySpec spec = new PBEKeySpec(pass.toCharArray(), salt, 210000, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                    .generateSecret(spec)
                    .getEncoded();
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        } finally {
            spec.clearPassword();
        }
    }

    void start(AuctionItem i, long now) throws SQLException {
        if (!i.status.equals("UPCOMING"))
            throw new IllegalArgumentException("Barang sudah pernah dibuka.");
        update(
                "UPDATE auction_items SET status='LIVE',deadline=?,version=version+1 WHERE id=?",
                now + i.duration * 1000L,
                i.id);
    }

    void closeItem(AuctionItem i) throws SQLException {
        if (!i.isLive()) throw new IllegalArgumentException("Barang tidak LIVE.");
        String result = i.bidCount > 0 && i.price >= i.reserve ? "SOLD" : "UNSOLD";
        update(
                "UPDATE auction_items SET status=?,deadline=0,version=version+1 WHERE id=?",
                result,
                i.id);
    }

    static String entry(long stamp, String name, long amount) {
        return CLOCK.format(Instant.ofEpochMilli(stamp)) + "~" + name + "~" + amount;
    }

    void bid(AuctionItem i, Account a, long amount, long now) throws SQLException {
        i.checkBid(a.name(), amount, now);
        long deadline = i.deadline - now <= 10000 ? i.deadline + 10000 : i.deadline;
        transaction(
                () -> {
                    update(
                            "INSERT INTO bids VALUES(?,?,?,?,?)",
                            i.id,
                            i.bidCount + 1,
                            a.id(),
                            amount,
                            now);
                    update(
                            "UPDATE auction_items SET"
                                + " price=?,leader_id=?,bid_count=bid_count+1,deadline=?,version=version+1"
                                + " WHERE id=?",
                            amount,
                            a.id(),
                            deadline,
                            i.id);
                });
    }

    String history(String id) throws SQLException {
        StringJoiner lines = new StringJoiner("#");
        try (PreparedStatement p =
                        prepare(
                                "SELECT stamp,name,amount FROM bids JOIN users ON"
                                    + " users.id=bids.user_id WHERE item_id=? ORDER BY seq",
                                id);
                ResultSet r = p.executeQuery()) {
            while (r.next()) lines.add(entry(r.getLong(1), r.getString(2), r.getLong(3)));
        }
        return lines.toString();
    }

    String photo(String id) throws SQLException {
        return scalar("SELECT photo FROM item_images WHERE item_id=?", id);
    }

    String mine(long user) throws SQLException {
        return scalar(
                "SELECT coalesce(group_concat(item_id,','),'') FROM (SELECT DISTINCT item_id FROM"
                    + " bids WHERE user_id=?)",
                user);
    }

    public void close() throws SQLException {
        db.close();
    }
}
