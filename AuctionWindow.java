import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import java.util.function.Consumer;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.*;

/** Katalog dan detail bersama: satu pilihan barang untuk timer, riwayat dan semua aksi. */
abstract class AuctionWindow extends JFrame implements AuctionConnection.Listener {
    static final Color NAVY = new Color(27, 46, 69),
            TEAL = new Color(15, 109, 99),
            MUTED = new Color(80, 96, 110);
    final Map<String, ItemInfo> items = new LinkedHashMap<>();
    final Set<String> mine = new HashSet<>();
    final JComboBox<String> filter;
    final JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT));
    final JTabbedPane tabs = new JTabbedPane();
    final JLabel connectionLabel = new JLabel("Menyinkronkan"), summary = new JLabel(" ");
    private final Map<String, BufferedImage> photos = new HashMap<>();
    private final Map<String, List<String[]>> histories = new HashMap<>();
    private final Set<String> requested = new HashSet<>();
    private final Map<String, Long> clockEnd = new HashMap<>();
    private final List<String> rows = new ArrayList<>();
    private final PhotoPanel photo = new PhotoPanel();
    private final JLabel name = label("Pilih barang", 20),
            meta = new JLabel(),
            description = new JLabel();
    private final JLabel price = label("—", 22),
            leader = new JLabel(),
            reserve = new JLabel(),
            timer = label("—", 15);
    private final DefaultTableModel history =
            new DefaultTableModel(new String[] {"Waktu server", "Penawar", "Nominal"}, 0) {
                public boolean isCellEditable(int r, int c) {
                    return false;
                }
            };
    private final JTextArea feed = new JTextArea(3, 40);
    private final Catalog model = new Catalog();
    final JTable table = new JTable(model);
    private boolean selecting;
    boolean ready;
    String selected, username;
    private int online;
    private final boolean admin;
    private final AuctionConnection net;
    private final javax.swing.Timer clock;

    AuctionWindow(String host, String user, String pass, boolean admin) {
        super("NDBS LiveHammer  |  " + (admin ? "Panel Pelelang" : "Ruang Penawar"));
        username = user;
        this.admin = admin;
        filter =
                new JComboBox<>(
                        admin
                                ? new String[] {"Semua", "LIVE", "UPCOMING", "SOLD", "UNSOLD"}
                                : new String[] {
                                    "Semua", "LIVE", "UPCOMING", "SOLD", "UNSOLD", "Lelang Saya"
                                });
        net = new AuctionConnection(host, user, pass, admin, this);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setSize(1160, 780);
        setMinimumSize(new Dimension(780, 560));
        setLocationRelativeTo(null);
        JPanel header = new JPanel(new BorderLayout(18, 4));
        header.setBackground(NAVY);
        header.setBorder(new EmptyBorder(12, 16, 12, 16));
        JLabel brand = label("NDBS  /  LiveHammer", 22);
        brand.setForeground(Color.WHITE);
        summary.setForeground(Color.WHITE);
        connectionLabel.setForeground(new Color(172, 231, 223));
        header.add(brand, BorderLayout.WEST);
        header.add(summary);
        header.add(connectionLabel, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        JPanel catalog = new JPanel(new BorderLayout(0, 8));
        JPanel bar = new JPanel(new BorderLayout());
        bar.add(label("Katalog lelang", 17));
        bar.add(filter, BorderLayout.EAST);
        catalog.add(bar, BorderLayout.NORTH);
        table.setRowHeight(36);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setShowVerticalLines(false);
        table.setFillsViewportHeight(true);
        table.getColumnModel().getColumn(0).setPreferredWidth(170);
        table.getColumnModel().getColumn(4).setHeaderValue(admin ? "Pemimpin" : "Posisi Anda");
        table.getColumnModel()
                .getColumn(0)
                .setCellRenderer(
                        new DefaultTableCellRenderer() {
                            @Override
                            public Component getTableCellRendererComponent(
                                    JTable t,
                                    Object value,
                                    boolean sel,
                                    boolean focused,
                                    int r,
                                    int c) {
                                super.getTableCellRendererComponent(t, value, sel, focused, r, c);
                                String id = rows.get(r);
                                setText(
                                        "<html>"
                                                + ItemInfo.esc(value.toString())
                                                + "<br><small>"
                                                + ItemInfo.esc(id)
                                                + "</small></html>");
                                setToolTipText(id + " • " + value);
                                return this;
                            }
                        });
        catalog.add(new JScrollPane(table));
        JPanel detail = new JPanel();
        detail.setLayout(new BoxLayout(detail, BoxLayout.Y_AXIS));
        detail.setBorder(new EmptyBorder(12, 14, 12, 14));
        photo.setPreferredSize(new Dimension(380, 165));
        photo.setMaximumSize(new Dimension(Integer.MAX_VALUE, 165));
        for (JComponent c :
                new JComponent[] {
                    photo,
                    name,
                    meta,
                    description,
                    price,
                    leader,
                    reserve,
                    timer,
                    actions,
                    label("Riwayat penawaran", 14)
                }) {
            c.setAlignmentX(0f);
            detail.add(c);
            detail.add(Box.createVerticalStrut(5));
        }
        actions.setMaximumSize(new Dimension(Integer.MAX_VALUE, 95));
        JTable bids = new JTable(history);
        bids.setRowHeight(23);
        bids.setFillsViewportHeight(true);
        JScrollPane hist = new JScrollPane(bids);
        hist.setPreferredSize(new Dimension(340, 130));
        hist.setAlignmentX(0f);
        detail.add(hist);
        JScrollPane scroll = new JScrollPane(detail);
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        tabs.addTab("Detail & aksi", scroll);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, catalog, tabs);
        split.setBorder(new EmptyBorder(12, 12, 8, 12));
        split.setResizeWeight(.5);
        split.setDividerLocation(545);
        add(split);
        feed.setEditable(false);
        feed.setBackground(NAVY);
        feed.setForeground(Color.WHITE);
        feed.setBorder(new EmptyBorder(4, 12, 4, 12));
        add(new JScrollPane(feed), BorderLayout.SOUTH);
        table.getSelectionModel()
                .addListSelectionListener(
                        e -> {
                            if (selecting || e.getValueIsAdjusting()) return;
                            int r = table.getSelectedRow();
                            choose(r >= 0 ? rows.get(r) : null);
                        });
        filter.addActionListener(e -> refreshRows());
        clock =
                new javax.swing.Timer(
                        500,
                        e -> {
                            if (!ready) return;
                            for (int r = 0; r < rows.size(); r++)
                                if (items.get(rows.get(r)).isLive())
                                    model.fireTableCellUpdated(r, 3);
                            updateTimer();
                            refreshActions();
                        });
        addWindowListener(
                new WindowAdapter() {
                    public void windowClosed(WindowEvent e) {
                        clock.stop();
                        net.close();
                    }
                });
    }

    void open() {
        refreshDetail();
        setVisible(true);
        clock.start();
        net.start();
    }

    static JLabel label(String text, int size) {
        JLabel l = new JLabel(text);
        l.setFont(l.getFont().deriveFont(Font.BOLD, (float) size));
        return l;
    }

    static JButton button(String text, Runnable action) {
        JButton b = new JButton(text);
        b.setFocusPainted(false);
        b.addActionListener(e -> action.run());
        return b;
    }

    static String password(String title) {
        JPasswordField field = new JPasswordField(20);
        if (JOptionPane.showConfirmDialog(null, field, title, JOptionPane.OK_CANCEL_OPTION)
                != JOptionPane.OK_OPTION) return null;
        return new String(field.getPassword());
    }

    static void launch(Consumer<String> callback) {
        SwingUtilities.invokeLater(
                () -> {
                    try {
                        UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
                    } catch (Exception ignored) {
                    }
                    String host =
                            JOptionPane.showInputDialog(
                                    "Alamat IP atau hostname server:", "127.0.0.1");
                    if (host != null && !host.isBlank()) callback.accept(host.trim());
                });
    }

    boolean send(String cmd) {
        if (ready && net.send(cmd)) return true;
        note("Perintah tidak terkirim. Periksa koneksi lalu coba kembali.");
        return false;
    }

    void note(String text) {
        if (feed.getLineCount() > 200)
            try {
                feed.replaceRange("", 0, feed.getLineEndOffset(30));
            } catch (Exception ignored) {
            }
        feed.append(text + "\n");
        feed.setCaretPosition(feed.getDocument().getLength());
    }

    ItemInfo current() {
        return items.get(selected);
    }

    int seconds(ItemInfo i) {
        long ms = clockEnd.getOrDefault(i.id, 0L) - System.nanoTime() / 1000000;
        return (int) Math.max(0, (ms + 999) / 1000);
    }

    void refreshRows() {
        selecting = true;
        rows.clear();
        String f = (String) filter.getSelectedItem();
        for (ItemInfo i : items.values())
            if ("Semua".equals(f)
                    || i.status.equals(f)
                    || "Lelang Saya".equals(f) && mine.contains(i.id)) rows.add(i.id);
        model.fireTableDataChanged();
        int row = rows.indexOf(selected);
        if (row < 0 && !rows.isEmpty()) row = 0;
        if (row >= 0) table.setRowSelectionInterval(row, row);
        selecting = false;
        choose(row < 0 ? null : rows.get(row));
        summary.setText(
                username
                        + "    •    "
                        + online
                        + " peserta    •    "
                        + items.values().stream().filter(ItemInfo::isLive).count()
                        + " lelang aktif");
    }

    private void choose(String id) {
        if (!Objects.equals(id, selected)) {
            selectionChanged(selected, id);
            selected = id;
            refreshHistory();
        }
        if (ready && id != null && !requested.contains(id) && send("DETAIL|" + id))
            requested.add(id);
        refreshDetail();
    }

    void selectionChanged(String old, String next) {}

    abstract void refreshActions();

    void extra(String[] p) {}

    private void refreshDetail() {
        ItemInfo i = current();
        name.setText(i == null ? "Pilih barang di katalog" : ItemInfo.html(i.name, 310));
        meta.setText(
                i == null
                        ? " "
                        : ItemInfo.html(
                                i.id
                                        + "  •  "
                                        + i.category
                                        + "  •  "
                                        + i.condition
                                        + "  •  Awal "
                                        + ItemInfo.rupiah(i.startPrice)
                                        + "  •  Kenaikan "
                                        + ItemInfo.rupiah(i.increment),
                                310));
        description.setText(i == null ? " " : ItemInfo.html(i.description, 310));
        price.setText(i == null ? "—" : ItemInfo.rupiah(i.price));
        price.setForeground(TEAL);
        leader.setText(
                i == null
                        ? " "
                        : i.bidCount == 0
                                ? "Belum ada penawar"
                                : "Penawar tertinggi: " + i.leader + "  •  " + i.bidCount + " bid");
        reserve.setText(
                i == null
                        ? " "
                        : switch (i.reserveState) {
                            case "MET" -> "Harga cadangan tercapai";
                            case "NOT_MET" -> "Harga cadangan belum tercapai";
                            default -> "Tanpa harga cadangan";
                        });
        if (i == null) photo.setImage(null);
        else
            photo.setImage(
                    photos.computeIfAbsent(
                            i.id, k -> ImageUtil.placeholder(i.name, i.category, 480, 260)));
        photo.setBadge(i == null ? "" : i.status, i != null && i.isLive() ? TEAL : NAVY);
        updateTimer();
        refreshActions();
    }

    private void refreshHistory() {
        history.setRowCount(0);
        List<String[]> h = histories.get(selected);
        if (h != null) for (int n = h.size() - 1; n >= 0; n--) history.addRow(h.get(n));
    }

    private void updateTimer() {
        ItemInfo i = current();
        if (i == null) timer.setText(" ");
        else if (!i.isLive()) timer.setText(i.status);
        else if (!ready) timer.setText("Menunggu sinkronisasi");
        else {
            int s = seconds(i);
            timer.setText(
                    s == 0
                            ? "Waktu habis • menunggu hasil"
                            : String.format(
                                    "Sisa %02d:%02d   •   Minimum %s",
                                    s / 60, s % 60, ItemInfo.rupiah(i.nextMin)));
        }
    }

    private void accept(ItemInfo i) {
        items.put(i.id, i);
        clockEnd.put(i.id, System.nanoTime() / 1000000 + i.remaining * 1000L);
    }

    public void tick(String id, long version, int seconds) {
        ItemInfo i = items.get(id);
        if (ready
                && i != null
                && i.isLive()
                && i.version == version
                && seconds >= 0
                && seconds <= i.remaining) {
            i.remaining = seconds;
            clockEnd.merge(id, System.nanoTime() / 1000000 + seconds * 1000L, Math::min);
        }
    }

    public void image(String id, BufferedImage img) {
        photos.put(id, img);
        if (id.equals(selected)) photo.setImage(img);
    }

    public void connection(String status) {
        ready = false;
        connectionLabel.setText(status);
        updateTimer();
        refreshActions();
        extra(new String[] {"OFFLINE"});
    }

    public void message(String msg) {
        String[] p = msg.split("\\|", -1);
        switch (p[0]) {
            case "LOGIN_FAIL" -> {
                JOptionPane.showMessageDialog(this, p[1], "Login gagal", JOptionPane.ERROR_MESSAGE);
                dispose();
            }
            case "LOGIN_OK" -> username = p[1];
            case "MINE" -> {
                mine.clear();
                if (!p[1].isEmpty()) Collections.addAll(mine, p[1].split(","));
            }
            case "CATALOG" -> {
                items.clear();
                requested.clear();
                histories.clear();
                photos.clear();
                clockEnd.clear();
                refreshHistory();
                for (ItemInfo i : ItemInfo.parseCatalog(msg)) accept(i);
                ready = true;
                connectionLabel.setText("● Terhubung");
                refreshRows();
            }
            case "ITEM" -> {
                ItemInfo i = ItemInfo.parse(p[1]);
                ItemInfo prev = items.get(i.id);
                if (prev != null && prev.version >= i.version) return;
                if (prev != null
                        && i.isLive()
                        && prev.leader.equals(username)
                        && !i.leader.equals(username))
                    note("[" + i.id + "] Penawaran Anda dilampaui oleh " + i.leader + ".");
                accept(i);
                if (prev == null || !prev.status.equals(i.status)) refreshRows();
                else {
                    int row = rows.indexOf(i.id);
                    if (row >= 0) model.fireTableRowsUpdated(row, row);
                    if (i.id.equals(selected)) refreshDetail();
                }
            }
            case "HISTORY" -> {
                histories.put(p[1], ItemInfo.parseHistory(p[2]));
                if (p[1].equals(selected)) refreshHistory();
            }
            case "VALID" -> {
                List<String[]> entries = ItemInfo.parseHistory(p[3]);
                if (entries.isEmpty()) return;
                String[] entry = entries.get(0);
                List<String[]> h = histories.get(p[1]);
                if (h != null && h.size() + 1 == Integer.parseInt(p[2])) {
                    h.add(entry);
                    if (p[1].equals(selected)) history.insertRow(0, entry);
                }
                if (username.equals(entry[1]) && mine.add(p[1])) {
                    if ("Lelang Saya".equals(filter.getSelectedItem())) refreshRows();
                    else {
                        int row = rows.indexOf(p[1]);
                        if (row >= 0) model.fireTableCellUpdated(row, 4);
                    }
                }
                note("[" + p[1] + "] " + entry[1] + " menawar " + entry[2] + ".");
            }
            case "HAMMER" ->
                    note(
                            "["
                                    + p[1]
                                    + "] "
                                    + p[2]
                                    + ": "
                                    + ("SOLD".equals(p[5])
                                            ? "terjual kepada "
                                                    + p[3]
                                                    + " • "
                                                    + ItemInfo.rupiah(Long.parseLong(p[4]))
                                            : "tidak terjual")
                                    + ".");
            case "ONLINE" -> {
                online = Integer.parseInt(p[1]);
                refreshRows();
            }
            case "ERROR" -> {
                note("Ditolak: " + p[1]);
                extra(p);
            }
            case "LOG" -> note(p[1]);
            default -> extra(p);
        }
    }

    private final class Catalog extends AbstractTableModel {
        final String[] cols = {"Barang", "Harga", "Status", "Sisa", "Posisi Anda", "Bid"};

        public int getRowCount() {
            return rows.size();
        }

        public int getColumnCount() {
            return cols.length;
        }

        public String getColumnName(int c) {
            return c == 4 && admin ? "Pemimpin" : cols[c];
        }

        public Object getValueAt(int r, int c) {
            ItemInfo i = items.get(rows.get(r));
            return switch (c) {
                case 0 -> i.name;
                case 1 -> ItemInfo.rupiah(i.price);
                case 2 -> i.status;
                case 3 -> ready && i.isLive() ? seconds(i) + " dtk" : "—";
                case 5 -> i.bidCount;
                default ->
                        admin
                                ? (i.bidCount == 0 ? "—" : i.leader)
                                : !mine.contains(i.id)
                                        ? "—"
                                        : i.isLive()
                                                ? (username.equals(i.leader)
                                                        ? "Memimpin"
                                                        : "Dilampaui")
                                                : "SOLD".equals(i.status)
                                                                && username.equals(i.leader)
                                                        ? "Menang"
                                                        : "Tidak menang";
            };
        }
    }
}
