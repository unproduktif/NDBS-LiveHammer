import java.text.NumberFormat;
import java.util.*;

/**
 * Model data barang lelang (dipakai Server, Admin, dan Bidder). Format serialize (dipisah ';'):
 * id;nama;kategori;kondisi;hargaSaatIni;penawarTertinggi;status;sisaDetik;jumlahBid;hargaAwal;kelipatan;bidMinimalBerikutnya;statusReserve;deskripsi;versi
 */
public class ItemInfo {
    public String id = "",
            name = "",
            category = "",
            condition = "",
            leader = "",
            leaderLabel = "",
            status = "",
            reserveState = "NONE",
            description = "";
    public static final long MAX_MONEY = 999_999_999_999L;
    /** Untuk pendaftaran saja; akun lama tetap dapat masuk dengan nama aslinya. */
    static String usernameError(String name) {
        if (name.toUpperCase(Locale.ROOT).startsWith("ADMIN"))
            return "Awalan admin khusus untuk pelelang. Pilih username lain.";
        if (!name.matches("[A-Za-z0-9][A-Za-z0-9 ._-]{0,31}"))
            return "Username: gunakan 1–32 karakter. Mulai dengan huruf atau angka, misalnya ayu.";
        return null;
    }
    public long price, startPrice, increment, nextMin, version;
    public int remaining, bidCount, durationSeconds=45, extendWindow=10, extendSeconds=10;
    public long scheduledAt, reservePrice, serverTime;
    public int round = 1;

    boolean canReopen() {
        return "UNSOLD".equals(status) || "RELIST_PENDING".equals(status);
    }

    public static ItemInfo parse(String s) {
        String[] f = s.split(";", -1);
        ItemInfo i = new ItemInfo();
        i.id = f[0];
        i.name = f[1];
        i.category = f[2];
        i.condition = f[3];
        i.price = Long.parseLong(f[4]);
        i.leader = f[5];
        i.status = f[6];
        i.remaining = Integer.parseInt(f[7]);
        i.bidCount = Integer.parseInt(f[8]);
        i.startPrice = Long.parseLong(f[9]);
        i.increment = Long.parseLong(f[10]);
        i.nextMin = Long.parseLong(f[11]);
        i.reserveState = f[12];
        i.description = f[13];
        i.version = Long.parseLong(f[14]);
        i.leaderLabel = f.length > 15 ? f[15] : i.leader;
        if(f.length>19){i.durationSeconds=Integer.parseInt(f[16]);i.scheduledAt=Long.parseLong(f[17]);i.extendWindow=Integer.parseInt(f[18]);i.extendSeconds=Integer.parseInt(f[19]);}
        if (f.length > 20) i.serverTime = Long.parseLong(f[20]);
        if (f.length > 21) i.round = Integer.parseInt(f[21]);
        return i;
    }

    public static List<ItemInfo> parseCatalog(String msg) {
        List<ItemInfo> list = new ArrayList<>();
        String raw = msg.substring(msg.indexOf('|') + 1);
        for (String e : raw.split("#")) {
            if (e.isEmpty()) continue;
            try {
                list.add(parse(e));
            } catch (RuntimeException ignored) {
            }
        }
        return list;
    }

    /**
     * Empat kolom tabel diikuti ID akun untuk memperbarui halaman riwayat yang sudah dimuat.
     */
    public static List<String[]> parseHistory(String raw) {
        List<String[]> list = new ArrayList<>();
        for (String e : raw.split("#")) {
            String[] f = e.split("~", -1);
            if (f.length >= 3) {
                String status = f.length > 4 && f[4].equals("1") ? "Didiskualifikasi" : "Sah";
                list.add(new String[] {f[0], f[1], rupiah(Long.parseLong(f[2])), status,
                        f.length > 5 ? f[5] : "1", f.length > 3 ? f[3] : ""});
            }
        }
        return list;
    }

    public boolean isLive() {
        return "LIVE".equals(status);
    }

    static String person(String account, String display) {
        if (account == null || account.isEmpty()) return "";
        return display == null || display.isBlank() || display.equals(account)
                ? account
                : display + " (" + account + ")";
    }

    static String statusText(String status) {
        return switch (status) {
            case "LIVE" -> "Berlangsung";
            case "UPCOMING" -> "Belum dibuka";
            case "SOLD" -> "Terjual";
            case "UNSOLD" -> "Tidak terjual";
            case "RELIST_PENDING" -> "Menunggu lelang ulang";
            default -> status;
        };
    }

    // ---------- Helper statis ----------
    public static String rupiah(long v) {
        NumberFormat nf = NumberFormat.getNumberInstance(Locale.forLanguageTag("id-ID"));
        nf.setMaximumFractionDigits(0);
        return "Rp " + nf.format(v);
    }

    /** Rupiah utuh, opsional awalan Rp dan pemisah ribuan Indonesia. */
    public static long parseMoney(String s) {
        if (s.length() > 32) throw new NumberFormatException("Nominal terlalu panjang");
        String text = s.trim().replaceFirst("(?i)^Rp\\s*", "");
        if (!text.matches("[0-9]+|[1-9][0-9]{0,2}(?:\\.[0-9]{3})+"))
            throw new NumberFormatException("Gunakan rupiah utuh, contoh 1.500.000");
        String digits = text.replace(".", "");
        if (digits.isEmpty() || digits.length() > 12)
            throw new NumberFormatException("nominal tidak valid");
        return Long.parseLong(digits);
    }

    /** Buang karakter pemisah protokol agar pesan tidak rusak. */
    public static String clean(String s) {
        return s == null ? "" : s.replaceAll("[|;#~\\p{Cntrl}]", " ").trim();
    }

    public static String esc(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    /** Teks HTML dengan lebar tetap agar otomatis wrap di JLabel. */
    public static String html(String text, int widthPx) {
        return "<html><div style='width:" + widthPx + "px'>" + esc(text) + "</div></html>";
    }
}
