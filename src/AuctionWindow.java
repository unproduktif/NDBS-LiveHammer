import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import java.util.function.Supplier;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.*;

/** Katalog dan detail bersama: satu pilihan barang untuk timer, riwayat dan semua aksi. */
abstract class AuctionWindow extends JFrame implements AuctionConnection.Listener {
    static final Color NAVY = LiveHammerStyle.INK,
            TEAL = LiveHammerStyle.GREEN,
            MUTED = new Color(80, 96, 110);
    final Map<String, ItemInfo> items = new LinkedHashMap<>();
    final Set<String> mine = new HashSet<>();
    final JComboBox<String> filter;
    final JPanel actions = new JPanel(new FlowLayout(FlowLayout.LEFT));
    final JTabbedPane tabs = new JTabbedPane();
    final JLabel connectionLabel = new JLabel("Menyinkronkan"), summary = new JLabel(" ");
    private final Map<String, BufferedImage> photos = new HashMap<>();
    private final Map<String, List<String[]>> histories = new HashMap<>();
    private final Map<String, Integer> firstSeq = new HashMap<>();
    private final Set<String> loadingOlder = new HashSet<>();
    final JButton older = button("Muat sebelumnya", this::loadOlder);
    private final Set<String> requested = new HashSet<>();
    private final Set<String> requestedPhotos = new HashSet<>();
    private final Map<String, Long> clockEnd = new HashMap<>();
    private final PhotoPanel photo = new PhotoPanel();
    private final JLabel name = label("Pilih barang", 20),
            meta = new JLabel(),
            description = new JLabel();
    private final JLabel price = label("—", 22),
            leader = new JLabel(),
            reserve = new JLabel(),
            timer = label("—", 15);
    private final JLabel nextMinimum = new JLabel();
    private final DefaultTableModel history =
            new DefaultTableModel(new String[] {"Waktu server", "Penawar", "Nominal"}, 0) {
                public boolean isCellEditable(int r, int c) {
                    return false;
                }
            };
    private final JTextArea feed = new JTextArea(3, 40);
    final LotGrid grid = new LotGrid(this);
    private boolean selecting;
    boolean ready;
    String selected, username;
    private int online;
    private final boolean admin;
    private AuctionConnection net;
    final EntryPanel entry;
    private final CardLayout screens = new CardLayout();
    private final JPanel body = new JPanel(screens), room = new JPanel(new BorderLayout());
    private final boolean directLogin;
    private String identity = "";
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
        directLogin = pass != null;
        entry = new EntryPanel(admin, this::connect, this::endConnection);
        entry.host.setText(host);
        entry.account.setText(user);
        entry.password.setText(pass == null ? "" : pass);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        Rectangle screen =
                GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(1160, screen.width), Math.min(780, screen.height));
        setMinimumSize(new Dimension(Math.min(780, screen.width), Math.min(560, screen.height)));
        setLocationRelativeTo(null);
        var icon = LiveHammerStyle.asset("icons/livehammer.png");
        if (icon != null) setIconImage(icon);
        JPanel header = new JPanel(new BorderLayout(18, 4));
        header.setBackground(NAVY);
        header.setBorder(new EmptyBorder(12, 16, 12, 16));
        JLabel brand = label("NDBS  /  LiveHammer", 22);
        if (icon != null)
            brand.setIcon(new ImageIcon(icon.getScaledInstance(30, 30, Image.SCALE_SMOOTH)));
        brand.setForeground(Color.WHITE);
        summary.setForeground(Color.WHITE);
        connectionLabel.setForeground(new Color(172, 231, 223));
        header.add(brand, BorderLayout.WEST);
        header.add(summary);
        header.add(connectionLabel, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        body.add(entry, "entry");
        body.add(room, "room");
        add(body);
        connectionLabel.setText("Belum terhubung");

        JPanel catalog = new JPanel(new BorderLayout(0, 8));
        JPanel bar = new JPanel(new BorderLayout());
        bar.add(label("Katalog lelang", 17));
        bar.add(filter, BorderLayout.EAST);
        catalog.add(bar, BorderLayout.NORTH);
        DefaultTableCellRenderer money = new DefaultTableCellRenderer();
        money.setHorizontalAlignment(SwingConstants.RIGHT);
        filter.setRenderer(
                new DefaultListCellRenderer() {
                    @Override
                    public Component getListCellRendererComponent(
                            JList<?> list,
                            Object value,
                            int index,
                            boolean selected,
                            boolean focus) {
                        return super.getListCellRendererComponent(
                                list,
                                ItemInfo.statusText(String.valueOf(value)),
                                index,
                                selected,
                                focus);
                    }
                });
        JScrollPane cards =
                new JScrollPane(
                        grid,
                        JScrollPane.VERTICAL_SCROLLBAR_ALWAYS,
                        JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        cards.setBorder(null);
        cards.getViewport()
                .addChangeListener(
                        e -> {
                            grid.fitWidth(cards.getViewport().getExtentSize().width);
                            if (ready && !selecting) grid.refreshVisible(false);
                        });
        catalog.add(cards);
        JPanel detail = new JPanel();
        detail.setLayout(new BoxLayout(detail, BoxLayout.Y_AXIS));
        detail.setBorder(new EmptyBorder(12, 14, 12, 14));
        photo.setPreferredSize(new Dimension(380, 165));
        photo.setMaximumSize(new Dimension(Integer.MAX_VALUE, 165));
        for (JComponent c :
                new JComponent[] {
                    photo, name, meta, description, leader, reserve, label("Riwayat penawaran", 14)
                }) {
            c.setAlignmentX(0f);
            detail.add(c);
            detail.add(Box.createVerticalStrut(5));
        }
        actions.setMaximumSize(new Dimension(Integer.MAX_VALUE, 95));
        JTable bids = new JTable(history);
        LiveHammerStyle.table(bids);
        bids.getColumnModel().getColumn(2).setCellRenderer(money);
        bids.setRowHeight(23);
        bids.setFillsViewportHeight(true);
        JScrollPane hist = new JScrollPane(bids);
        hist.setPreferredSize(new Dimension(340, 130));
        hist.setAlignmentX(0f);
        detail.add(hist);
        older.setAlignmentX(0f);
        detail.add(older);
        JScrollPane scroll = new JScrollPane(detail);
        scroll.getVerticalScrollBar().setUnitIncrement(18);
        // Harga dan tombol tetap terlihat walaupun pengguna sedang menggulir riwayat.
        JPanel offer = new JPanel(new BorderLayout(4, 3));
        offer.setBorder(new EmptyBorder(6, 10, 6, 10));
        offer.add(price, BorderLayout.WEST);
        JPanel timing = new JPanel(new GridLayout(2, 1));
        timing.add(timer);
        timing.add(nextMinimum);
        offer.add(timing, BorderLayout.CENTER);
        offer.add(actions, BorderLayout.SOUTH);
        JPanel stage = new JPanel(new BorderLayout());
        stage.add(scroll);
        stage.add(offer, BorderLayout.SOUTH);
        tabs.addTab("Detail & aksi", stage);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, catalog, tabs);
        split.setBorder(new EmptyBorder(12, 12, 8, 12));
        split.setResizeWeight(.55);
        split.setDividerLocation(635);
        split.addComponentListener(
                new ComponentAdapter() {
                    private boolean compact;

                    public void componentResized(ComponentEvent event) {
                        boolean narrow = split.getWidth() < 980;
                        if (compact != narrow) {
                            compact = narrow;
                            photo.setVisible(!compact);
                            split.setDividerLocation(compact ? .32 : .55);
                        }
                    }
                });
        room.add(split);
        feed.setEditable(false);
        feed.setBackground(NAVY);
        feed.setForeground(Color.WHITE);
        feed.setBorder(new EmptyBorder(4, 12, 4, 12));
        room.add(new JScrollPane(feed), BorderLayout.SOUTH);
        grid.addListSelectionListener(
                e -> {
                    if (!selecting && !e.getValueIsAdjusting()) choose(grid.getSelectedValue());
                });
        filter.addActionListener(e -> refreshCatalog());
        clock =
                new javax.swing.Timer(
                        500,
                        e -> {
                            if (!ready) return;
                            grid.refreshVisible(false);
                            updateTimer();
                            refreshActions();
                        });
        addWindowListener(
                new WindowAdapter() {
                    public void windowClosed(WindowEvent e) {
                        clock.stop();
                        endConnection();
                    }
                });
    }

    void open() {
        refreshDetail();
        refreshHistory();
        screens.show(body, "entry");
        getRootPane().setDefaultButton(entry.submit);
        setVisible(true);
        clock.start();
        if (directLogin) entry.submit.doClick();
    }

    private void endConnection() {
        ready = false;
        if (net != null) {
            net.close();
            net = null;
        }
        connectionLabel.setText("Belum terhubung");
    }

    private void connect(String host, String name, String pass, String display) {
        endConnection();
        net = new AuctionConnection(host, name, pass, admin, display, this);
        net.start();
    }

    static JLabel label(String text, int size) {
        JLabel l = new JLabel(text);
        l.setFont(l.getFont().deriveFont(Font.BOLD, (float) size));
        return l;
    }

    static JButton button(String text, Runnable action) {
        JButton b = new JButton(text);
        b.setFocusPainted(true);
        b.addActionListener(e -> action.run());
        return b;
    }

    static void launch(Supplier<AuctionWindow> factory) {
        SwingUtilities.invokeLater(
                () -> {
                    try {
                        UIManager.setLookAndFeel(UIManager.getCrossPlatformLookAndFeelClassName());
                    } catch (Exception ignored) {
                    }
                    LiveHammerStyle.install();
                    factory.get().open();
                });
    }

    boolean send(String cmd) {
        if (ready && net != null && net.send(cmd)) return true;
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

    private boolean matchesFilter(ItemInfo i) {
        String f = (String) filter.getSelectedItem();
        return "Semua".equals(f)
                || i.status.equals(f)
                || "Lelang Saya".equals(f) && mine.contains(i.id);
    }

    private void refreshCatalog() {
        List<String> visible = new ArrayList<>();
        for (ItemInfo item : items.values()) if (matchesFilter(item)) visible.add(item.id);
        selecting = true;
        grid.showLots(visible, selected);
        selecting = false;
        choose(grid.getSelectedValue());
        grid.refreshVisible(true);
        updateSummary();
    }

    private void updateSummary() {
        summary.setText(
                (admin ? "Pelelang" : identity)
                        + "     |     "
                        + online
                        + " peserta, "
                        + items.values().stream().filter(ItemInfo::isLive).count()
                        + " lelang aktif");
    }

    private void choose(String id) {
        if (!Objects.equals(id, selected)) {
            selectionChanged(selected, id);
            selected = id;
            refreshHistory();
        }
        if (ready && id != null && !requested.contains(id) && send("HISTORY|" + id))
            requested.add(id);
        if (id != null) requestPhoto(id);
        refreshDetail();
    }

    void requestPhoto(String id) {
        if (ready && net != null && !requestedPhotos.contains(id) && net.send("PHOTO|" + id))
            requestedPhotos.add(id);
    }

    BufferedImage imageFor(ItemInfo item) {
        return photos.computeIfAbsent(
                item.id, k -> ImageUtil.placeholder(item.name, item.category, 480, 260));
    }

    String position(ItemInfo item) {
        if (admin && item.bidCount > 0) return item.bidCount + " bid · " + item.leaderLabel;
        if (!mine.contains(item.id)) return item.bidCount + " penawaran";
        if (item.isLive()) return username.equals(item.leader) ? "Anda memimpin" : "Anda dilampaui";
        return "SOLD".equals(item.status) && username.equals(item.leader)
                ? "Anda menang"
                : "Tidak menang";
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
                                : "Penawar tertinggi: "
                                        + i.leaderLabel
                                        + "  •  "
                                        + i.bidCount
                                        + " bid");
        reserve.setText(
                i == null
                        ? " "
                        : switch (i.reserveState) {
                            case "MET" -> "Harga cadangan tercapai";
                            case "NOT_MET" -> "Harga cadangan belum tercapai";
                            default -> "Tanpa harga cadangan";
                        });
        photo.setImage(i == null ? null : imageFor(i));
        photo.setBadge(
                i == null ? "" : i.id + "    " + ItemInfo.statusText(i.status),
                i != null && i.isLive() ? TEAL : NAVY);
        updateTimer();
        refreshActions();
    }

    private void refreshHistory() {
        history.setRowCount(0);
        List<String[]> h = histories.get(selected);
        if (h != null) for (int n = h.size() - 1; n >= 0; n--) history.addRow(h.get(n));
        older.setVisible(firstSeq.getOrDefault(selected, 0) > 1);
        older.setEnabled(ready && !loadingOlder.contains(selected));
    }

    private void loadOlder() {
        int first = firstSeq.getOrDefault(selected, 0);
        if (first > 1
                && !loadingOlder.contains(selected)
                && send("OLDER|" + selected + "|" + first)) {
            loadingOlder.add(selected);
            older.setEnabled(false);
        }
    }

    private void updateTimer() {
        ItemInfo i = current();
        nextMinimum.setText(
                i != null && i.isLive() ? "Minimum " + ItemInfo.rupiah(i.nextMin) : " ");
        if (i == null) timer.setText(" ");
        else if (!i.isLive()) timer.setText(i.id + "   " + ItemInfo.statusText(i.status));
        else if (!ready) timer.setText("Menunggu sinkronisasi");
        else {
            int s = seconds(i);
            timer.setText(
                    s == 0
                            ? "Waktu habis • menunggu hasil"
                            : String.format("%s   Sisa %02d:%02d", i.id, s / 60, s % 60));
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
        grid.repaintLot(id);
        if (id.equals(selected)) photo.setImage(img);
    }

    public void connection(String status) {
        ready = false;
        grid.repaint();
        older.setEnabled(false);
        connectionLabel.setText(status);
        updateTimer();
        refreshActions();
        extra(new String[] {"OFFLINE"});
    }

    public void message(String msg) {
        String[] p = msg.split("\\|", -1);
        switch (p[0]) {
            case "LOGIN_FAIL" -> {
                endConnection();
                screens.show(body, "entry");
                summary.setText(" ");
                getRootPane().setDefaultButton(entry.submit);
                entry.failed(p[1], false);
            }
            case "BUSY" -> {
                endConnection();
                screens.show(body, "entry");
                summary.setText(" ");
                getRootPane().setDefaultButton(entry.submit);
                entry.failed(p[1], true);
            }
            case "REGISTERED" -> {
                endConnection();
                entry.registered();
            }
            case "LOGIN_OK" -> {
                if (!username.equals(p[1])) {
                    selected = null;
                    feed.setText("");
                    resetUser();
                }
                username = p[1];
                identity = p[2];
            }
            case "MINE" -> {
                mine.clear();
                if (!p[1].isEmpty()) Collections.addAll(mine, p[1].split(","));
            }
            case "CATALOG" -> {
                items.clear();
                requested.clear();
                requestedPhotos.clear();
                histories.clear();
                firstSeq.clear();
                loadingOlder.clear();
                photos.clear();
                clockEnd.clear();
                refreshHistory();
                for (ItemInfo i : ItemInfo.parseCatalog(msg)) accept(i);
                ready = true;
                connectionLabel.setText("● Terhubung");
                refreshCatalog();
                entry.password.setText("");
                screens.show(body, "room");
                getRootPane().setDefaultButton(null);
            }
            case "ITEM" -> {
                ItemInfo i = ItemInfo.parse(p[1]);
                ItemInfo prev = items.get(i.id);
                if (prev != null && prev.version >= i.version) return;
                if (prev != null
                        && i.isLive()
                        && prev.leader.equals(username)
                        && !i.leader.equals(username))
                    note("[" + i.id + "] Penawaran Anda dilampaui oleh " + i.leaderLabel + ".");
                accept(i);
                if (prev == null || matchesFilter(prev) != matchesFilter(i)) refreshCatalog();
                else {
                    grid.repaintLot(i.id);
                    if (!prev.status.equals(i.status)) updateSummary();
                    if (i.id.equals(selected)) refreshDetail();
                }
            }
            case "HISTORY" -> {
                firstSeq.put(p[1], Integer.parseInt(p[2]));
                histories.put(p[1], ItemInfo.parseHistory(p[3]));
                if (p[1].equals(selected)) refreshHistory();
            }
            case "OLDER" -> {
                loadingOlder.remove(p[1]);
                int first = Integer.parseInt(p[2]);
                List<String[]> page = ItemInfo.parseHistory(p[3]);
                if (first > 0 && first + page.size() == firstSeq.getOrDefault(p[1], 0)) {
                    histories.get(p[1]).addAll(0, page);
                    firstSeq.put(p[1], first);
                }
                if (p[1].equals(selected)) refreshHistory();
            }
            case "VALID" -> {
                List<String[]> entries = ItemInfo.parseHistory(p[3]);
                if (entries.isEmpty()) return;
                String[] entry = entries.get(0);
                List<String[]> h = histories.get(p[1]);
                int seq = Integer.parseInt(p[2]);
                if (h != null && Math.max(1, firstSeq.getOrDefault(p[1], 0)) + h.size() == seq) {
                    if (h.isEmpty()) firstSeq.put(p[1], seq);
                    h.add(entry);
                    if (p[1].equals(selected)) history.insertRow(0, entry);
                }
                if (username.equals(p[4]) && mine.add(p[1])) {
                    if ("Lelang Saya".equals(filter.getSelectedItem())) refreshCatalog();
                    else grid.repaintLot(p[1]);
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
                updateSummary();
            }
            case "ERROR" -> {
                note("Ditolak: " + p[1]);
                loadingOlder.clear();
                refreshHistory();
                extra(p);
            }
            case "LOG" -> note(p[1]);
            default -> extra(p);
        }
    }

    void resetUser() {}
}
