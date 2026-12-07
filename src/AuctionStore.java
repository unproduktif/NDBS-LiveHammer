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
        try (Statement s = db.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS wishlist(user_id INTEGER NOT NULL REFERENCES users(id),item_id TEXT NOT NULL REFERENCES auction_items(id),PRIMARY KEY(user_id,item_id))");
        }
        addColumn("auction_items", "scheduled_at", "INTEGER NOT NULL DEFAULT 0");
        addColumn("auction_items", "extend_window", "INTEGER NOT NULL DEFAULT 10");
        addColumn("auction_items", "extend_seconds", "INTEGER NOT NULL DEFAULT 10");
        addColumn("users", "blocked", "INTEGER NOT NULL DEFAULT 0");
        addColumn("auction_items", "round_no", "INTEGER NOT NULL DEFAULT 1");
        addColumn("bids", "round_no", "INTEGER NOT NULL DEFAULT 1");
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
        if (scalar("SELECT name FROM pragma_table_info('bids') WHERE name='disqualified'").isEmpty()) {
            transaction(() -> {
                update("ALTER TABLE bids ADD COLUMN disqualified INTEGER NOT NULL DEFAULT 0");
                List<Long> blocked = new ArrayList<>();
                try (Statement s = db.createStatement();
                        ResultSet r = s.executeQuery("SELECT id FROM users WHERE blocked=1")) {
                    while (r.next()) blocked.add(r.getLong(1));
                }
                for (long user : blocked) disqualifyBids(user);
            });
        }
        transaction(() -> {
            List<String> pending = new ArrayList<>();
            try (PreparedStatement p = prepare("SELECT id FROM auction_items WHERE status='RELIST_PENDING'");
                    ResultSet r = p.executeQuery()) {
                while (r.next()) pending.add(r.getString(1));
            }
            for (String lot : pending) recalculateRound(lot);
        });
    }

    private void addColumn(String table, String col, String type) throws SQLException {
        if (scalar("SELECT name FROM pragma_table_info('"+table+"') WHERE name=?",col).isEmpty())
            update("ALTER TABLE "+table+" ADD COLUMN "+col+" "+type);
    }

    interface Change {
        void run() throws SQLException;
    }

    void transaction(Change change) throws SQLException {
        inTransaction(() -> {
            change.run();
            return null;
        });
    }

    private interface SqlOperation<T> {
        T run() throws SQLException;
    }

    private <T> T inTransaction(SqlOperation<T> operation) throws SQLException {
        db.setAutoCommit(false);
        try {
            T result = operation.run();
            db.commit();
            return result;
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
        String where = liveOnly ? "WHERE a.status='LIVE' " : "WHERE a.status<>'DELETED' ";
        try (PreparedStatement p = prepare(SELECT + where + "ORDER BY a.rowid");
                ResultSet r = p.executeQuery()) {
            while (r.next()) items.add(new AuctionItem(r));
        }
        return items;
    }

    AuctionItem item(String id) throws SQLException {
        try (PreparedStatement p = prepare(SELECT + "WHERE a.id=? AND a.status<>'DELETED'", id);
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
        return add(name, category, condition, desc, start, inc, reserve, duration, photo, 0);
    }

    String add(String name, String category, String condition, String desc, long start, long inc,
               long reserve, int duration, String photo, long schedule) throws SQLException {
        checkOpeningPrice(start, inc);
        String id = scalar("SELECT printf('BRG-%02d',coalesce(max(rowid),0)+1) FROM auction_items");
        update(
                "INSERT INTO"
                    + " auction_items(id,name,category,item_condition,description,start_price,increment,reserve,duration,price,scheduled_at)"
                    + " VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                id,
                name,
                category,
                condition,
                desc,
                start,
                inc,
                reserve,
                duration,
                start, schedule);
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
                        "Username sudah digunakan. Pilih username lain atau masuk.");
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
        // Membuka manual sebelum jadwal tetap diperbolehkan; terlambat tidak menambah durasi.
        long start = i.scheduledAt > 0 ? Math.min(now, i.scheduledAt) : now;
        long deadline = start + i.duration * 1000L;
        boolean expired = deadline <= now;
        update(
                "UPDATE auction_items SET status=?,deadline=?,scheduled_at=0,version=version+1 WHERE id=?",
                expired ? "UNSOLD" : "LIVE",
                expired ? 0L : deadline,
                i.id);
    }

    void reopen(AuctionItem i, long version, long now) throws SQLException {
        if (!i.canReopen() || i.version != version)
            throw new IllegalArgumentException("Barang sudah berubah atau tidak dapat dilelang ulang.");
        update("""
                UPDATE auction_items SET round_no=round_no+1,status='LIVE',price=start_price,
                    leader_id=NULL,bid_count=0,scheduled_at=0,deadline=?,version=version+1 WHERE id=?
                """, now + i.duration * 1000L, i.id);
    }

    void closeItem(AuctionItem i) throws SQLException {
        if (!i.isLive()) throw new IllegalArgumentException("Barang tidak LIVE.");
        String result = i.bidCount > 0 && i.price >= i.reserve ? "SOLD" : "UNSOLD";
        update(
                "UPDATE auction_items SET status=?,deadline=0,version=version+1 WHERE id=?",
                result,
                i.id);
    }

    static String entry(long stamp, String label, long amount, long user, boolean disqualified, int round) {
        return CLOCK.format(Instant.ofEpochMilli(stamp)) + "~" + label + "~" + amount
                + "~" + user + "~" + (disqualified ? "1" : "0") + "~" + round;
    }

    int bid(AuctionItem i, Account a, long amount, long now) throws SQLException {
        i.checkBid(a.name(), amount, now);
        long deadline = i.extendWindow > 0 && i.deadline - now <= i.extendWindow * 1000L ? i.deadline + i.extendSeconds * 1000L : i.deadline;
        return inTransaction(
                () -> {
                    // seq menghitung seluruh riwayat, bid_count hanya penawaran yang masih sah.
                    int seq = Integer.parseInt(scalar(
                            "SELECT coalesce(max(seq),0)+1 FROM bids WHERE item_id=?", i.id));
                    update(
                            "INSERT INTO bids(item_id,seq,user_id,amount,stamp,round_no) VALUES(?,?,?,?,?,?)",
                            i.id,
                            seq,
                            a.id(),
                            amount,
                             now, i.round);
                    update(
                            "UPDATE auction_items SET"
                                + " price=?,leader_id=?,bid_count=bid_count+1,deadline=?,version=version+1"
                                + " WHERE id=?",
                            amount,
                            a.id(),
                            deadline,
                            i.id);
                    return seq;
                });
    }

    String history(String id, long before) throws SQLException {
        Deque<String> lines = new ArrayDeque<>();
        int first = 0;
        try (PreparedStatement p =
                        prepare(
                                "SELECT seq,stamp,name,display_name,amount,user_id,disqualified,round_no FROM bids JOIN users ON"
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
                                r.getLong("amount"), r.getLong("user_id"), r.getBoolean("disqualified"), r.getInt("round_no")));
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
                        + " bids b JOIN auction_items a ON a.id=b.item_id AND a.round_no=b.round_no WHERE user_id=? AND disqualified=0)",
                user);
    }

    private void upcoming(AuctionItem i, long version) {
        if (!i.status.equals("UPCOMING") || i.version != version)
            throw new IllegalArgumentException("Barang berubah atau sudah dibuka. Muat ulang.");
    }
    private static void checkOpeningPrice(long start, long increment) {
        if (start > ItemInfo.MAX_MONEY - increment)
            throw new IllegalArgumentException("Harga awal ditambah kenaikan minimum tidak boleh melebihi "
                    + ItemInfo.rupiah(ItemInfo.MAX_MONEY) + ".");
    }
    void edit(AuctionItem i,long version,String name,String cat,String cond,String desc,long start,long inc,long reserve,int duration,long schedule,int window,int extension,String photo) throws SQLException {
        upcoming(i,version);
        checkOpeningPrice(start, inc);
        transaction(()->{
            update("UPDATE auction_items SET name=?,category=?,item_condition=?,description=?,start_price=?,price=?,increment=?,reserve=?,duration=?,scheduled_at=?,extend_window=?,extend_seconds=?,version=version+1 WHERE id=?",name,cat,cond,desc,start,start,inc,reserve,duration,schedule,window,extension,i.id);
            if(!photo.equals("KEEP")){
                update("DELETE FROM item_images WHERE item_id=?",i.id);
                if(!photo.isEmpty())update("INSERT INTO item_images VALUES(?,?)",i.id,photo);
            }
        });
    }
    void remove(AuctionItem i,long version) throws SQLException {
        upcoming(i,version);
        transaction(()->{
            update("DELETE FROM wishlist WHERE item_id=?",i.id);
            update("UPDATE auction_items SET status='DELETED',scheduled_at=0,version=version+1 WHERE id=?",i.id);
        });
    }
    List<AuctionItem> due(long now) throws SQLException {
        List<AuctionItem> result=new ArrayList<>();
        try(PreparedStatement p=prepare(SELECT+"WHERE a.status='UPCOMING' AND a.scheduled_at>0 AND a.scheduled_at<=?",now);ResultSet r=p.executeQuery()){
            while(r.next()) result.add(new AuctionItem(r));
        }
        return result;
    }
    void updateDisplay(long id,String display) throws SQLException {
        transaction(()->{update("UPDATE users SET display_name=? WHERE id=?",display,id);update("UPDATE auction_items SET version=version+1 WHERE leader_id=?",id);});
    }
    boolean blocked(long id) throws SQLException { return "1".equals(scalar("SELECT blocked FROM users WHERE id=?",id)); }
    List<String> block(long id, boolean value) throws SQLException {
        return inTransaction(() -> {
            if (scalar("SELECT name FROM users WHERE id=?", id).isEmpty())
                throw new IllegalArgumentException("Akun tidak ditemukan.");
            update("UPDATE users SET blocked=? WHERE id=?", value ? 1 : 0, id);
            return value ? disqualifyBids(id) : List.of();
        });
    }

    /** Dipanggil di dalam transaksi pemblokiran atau migrasi database lama. */
    private List<String> disqualifyBids(long user) throws SQLException {
        List<String> lots = new ArrayList<>();
        List<String> affectedRounds = new ArrayList<>();
        try (PreparedStatement p = prepare(
                """
                SELECT b.item_id,max(b.round_no=a.round_no) FROM bids b JOIN auction_items a ON a.id=b.item_id
                 WHERE b.user_id=? AND b.disqualified=0 GROUP BY b.item_id
                """, user);
                ResultSet r = p.executeQuery()) {
            while (r.next()) {
                String lot = r.getString(1);
                lots.add(lot);
                if (r.getBoolean(2)) affectedRounds.add(lot);
            }
        }
        update("UPDATE bids SET disqualified=1 WHERE user_id=? AND disqualified=0", user);
        for (String lot : affectedRounds) recalculateRound(lot);
        return lots;
    }

    private void recalculateRound(String lot) throws SQLException {
        update("""
                    WITH valid AS (SELECT user_id,amount,seq FROM bids b JOIN auction_items a
                                     ON a.id=b.item_id AND a.round_no=b.round_no WHERE item_id=? AND disqualified=0),
                         best AS (SELECT user_id,amount FROM valid ORDER BY amount DESC,seq DESC LIMIT 1)
                    UPDATE auction_items
                       SET leader_id=(SELECT user_id FROM best),
                           price=coalesce((SELECT amount FROM best),start_price),
                           bid_count=(SELECT count(*) FROM valid),
                           status=CASE WHEN status IN ('SOLD','RELIST_PENDING')
                                       THEN CASE WHEN (SELECT amount FROM best)>=reserve THEN 'SOLD' ELSE 'UNSOLD' END
                                       ELSE status END,
                           version=version+1
                     WHERE id=?
                     """, lot, lot);
    }
    String favorites(long id) throws SQLException {
        return scalar("SELECT coalesce(group_concat(item_id,','),'') FROM wishlist WHERE user_id=?",id);
    }
    void favorite(long user,String id,boolean add) throws SQLException {
        item(id);
        if(add) update("INSERT OR IGNORE INTO wishlist VALUES(?,?)",user,id);
        else update("DELETE FROM wishlist WHERE user_id=? AND item_id=?",user,id);
    }
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss").withZone(ZoneId.systemDefault());
    String personal(long user) throws SQLException {
        StringJoiner rows=new StringJoiner("#");
        try(PreparedStatement p=prepare("SELECT a.id,a.name,b.amount,b.stamp,a.status,a.leader_id,b.disqualified,b.round_no,a.round_no FROM bids b JOIN auction_items a ON a.id=b.item_id WHERE b.user_id=? ORDER BY b.stamp DESC,b.seq DESC LIMIT 500",user);ResultSet r=p.executeQuery()){
            while(r.next()){
                String status=r.getString(5);boolean lead=r.getLong(6)==user;
                if (r.getInt(8) != r.getInt(9)) { status="Putaran selesai"; lead=false; }
                String result = "Tidak memimpin";
                if (r.getBoolean("disqualified")) result = "Didiskualifikasi";
                else if (lead) result = switch (status) {
                    case "SOLD" -> "Menang";
                    case "LIVE" -> "Memimpin";
                    default -> "Tidak terjual";
                };
                rows.add(String.join("~",r.getString(1),r.getString(2),DATE.format(Instant.ofEpochMilli(r.getLong(4))),""+r.getLong(3),status,result,""+r.getInt(8)));
            }
        }
        return rows.toString();
    }
    String users() throws SQLException {
        StringJoiner rows=new StringJoiner("#");
        try(PreparedStatement p=prepare("SELECT u.id,u.name,u.display_name,u.blocked,(SELECT count(*) FROM bids b WHERE b.user_id=u.id AND b.disqualified=0) FROM users u ORDER BY u.id");ResultSet r=p.executeQuery()){
            while(r.next()) rows.add(String.join("~",""+r.getLong(1),r.getString(2),r.getString(3),r.getInt(4)==1?"Diblokir":"Aktif",""+r.getLong(5)));
        }
        return rows.toString();
    }
    String prices(String id) throws SQLException {
        AuctionItem i=item(id);Deque<String> rows=new ArrayDeque<>();
        try(PreparedStatement p=prepare("SELECT seq,stamp,amount FROM bids WHERE item_id=? AND round_no=? AND disqualified=0 ORDER BY seq DESC LIMIT 500",id,i.round);ResultSet r=p.executeQuery()){
            while(r.next()) rows.addFirst(r.getInt(1)+"~"+DATE.format(Instant.ofEpochMilli(r.getLong(2)))+"~"+r.getLong(3));
        }
        if(i.bidCount<=500) rows.addFirst("0~Harga awal~"+i.startPrice);
        return String.join("#",rows);
    }
    public void close() throws SQLException {
        db.close();
    }
}
