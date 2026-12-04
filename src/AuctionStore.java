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
            "SELECT a.*,u.name AS leader,u.display_name FROM auction_items a LEFT JOIN users u ON"
                + " u.id=a.leader_id ";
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
        // Tambah satu kolom; ID, salt, hash dan relasi bid milik akun lama tetap sama.
        if (scalar("SELECT name FROM pragma_table_info('users') WHERE name='display_name'")
                .isEmpty()) {
            transaction(
                    () -> {
                        update(
                                "ALTER TABLE users ADD COLUMN display_name TEXT NOT NULL DEFAULT"
                                    + " ''");
                        update("UPDATE users SET display_name=name");
                    });
        }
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

    record Account(long id, String name, String display) {
        String label() {
            return ItemInfo.person(name, display);
        }
    }

    record Credentials(Account account, byte[] salt, byte[] secret) {
        boolean matches(String password) {
            return MessageDigest.isEqual(hash(password, salt), secret);
        }
    }

    Credentials credentials(String name) throws SQLException {
        try (PreparedStatement p = prepare("SELECT * FROM users WHERE name=?", name);
                ResultSet r = p.executeQuery()) {
            if (r.next()) {
                Account account =
                        new Account(
                                r.getLong("id"), r.getString("name"), r.getString("display_name"));
                return new Credentials(account, r.getBytes("salt"), r.getBytes("secret"));
            }
            return null;
        }
    }

    void register(String name, String display, byte[] salt, byte[] secret) throws SQLException {
        try (PreparedStatement p =
                prepare(
                        "INSERT INTO users(name,display_name,salt,secret) VALUES(?,?,?,?) ON"
                            + " CONFLICT(name) DO NOTHING",
                        name,
                        display,
                        salt,
                        secret)) {
            if (p.executeUpdate() != 1)
                throw new IllegalArgumentException(
                        "Nama akun sudah digunakan. Pilih nama lain atau masuk.");
        }
    }

    static byte[] hash(String pass, byte[] salt) {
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

    String history(String id, long before) throws SQLException {
        Deque<String> lines = new ArrayDeque<>();
        int first = 0;
        try (PreparedStatement p =
                        prepare(
                                "SELECT seq,stamp,name,display_name,amount FROM bids JOIN users ON"
                                    + " users.id=bids.user_id WHERE item_id=? AND seq<? ORDER BY"
                                    + " seq DESC LIMIT 50",
                                id,
                                before);
                ResultSet r = p.executeQuery()) {
            while (r.next()) {
                first = r.getInt("seq");
                lines.addFirst(
                        entry(
                                r.getLong("stamp"),
                                ItemInfo.person(r.getString("name"), r.getString("display_name")),
                                r.getLong("amount")));
            }
        }
        return first + "|" + String.join("#", lines);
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
