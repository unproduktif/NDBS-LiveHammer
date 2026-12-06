import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import java.util.function.Supplier;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.*;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.plaf.basic.BasicSplitPaneUI;

/** Katalog dan detail bersama: satu pilihan barang untuk timer, riwayat dan semua aksi. */
abstract class AuctionWindow extends JFrame implements AuctionConnection.Listener {
    static final Color NAVY = LiveHammerStyle.INK,
            TEAL = LiveHammerStyle.GREEN,
            MUTED = new Color(80, 96, 110);
    final Map<String, ItemInfo> items = new LinkedHashMap<>();
    final Set<String> mine = new HashSet<>(), favorites = new HashSet<>();
    private final JComboBox<String> sort = new JComboBox<>(new String[]{"Urutan katalog","Harga terendah","Harga tertinggi","Nama A–Z","Jadwal terdekat"});
    private final JLabel notice = new JLabel(" ");
    private final Set<String> endingNotified=new HashSet<>();
    AuctionExtras extras;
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
    private JButton activityToggle;
    private final JTextArea feed = new JTextArea(3, 40);
    final LotGrid grid = new LotGrid(this);
    private boolean selecting;
    boolean ready;
    String selected, username;
    private int online;
    private final boolean admin;
    private final DashboardStats stats;
    private final JTextField search = new JTextField();
    private int detailWidth = 310;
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
        stats = new DashboardStats(admin);
        filter =
                new JComboBox<>(
                        admin
                                ? new String[] {"Semua", "LIVE", "UPCOMING", "SOLD", "UNSOLD"}
                                : new String[] {
                                    "Semua", "LIVE", "UPCOMING", "SOLD", "UNSOLD", "Lelang Saya", "Wishlist", "Saya Menang"
                                });
        directLogin = pass != null;
        entry = new EntryPanel(admin, this::connect, this::endConnection);
        entry.host.setText(host);
        entry.account.setText(user);
        entry.password.setText(pass == null ? "" : pass);
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        Rectangle screen =
                GraphicsEnvironment.getLocalGraphicsEnvironment().getMaximumWindowBounds();
        setSize(Math.min(1360, screen.width), Math.min(900, screen.height));
        setMinimumSize(new Dimension(Math.min(680, screen.width), Math.min(520, screen.height)));
        setLocationRelativeTo(null);
        var icon = LiveHammerStyle.asset("icons/livehammer.png");
        if (icon != null) setIconImage(icon);
        JPanel header = new JPanel(new BorderLayout(18, 4));
        header.setBackground(NAVY);
        header.setBorder(new EmptyBorder(12, 16, 12, 16));
        JLabel brand = label("LiveHammer  /  2.1", 20);
        if (icon != null)
            brand.setIcon(new ImageIcon(icon.getScaledInstance(30, 30, Image.SCALE_SMOOTH)));
        brand.setForeground(Color.WHITE);
        summary.setForeground(Color.WHITE);
        connectionLabel.setForeground(new Color(172, 231, 223));
        header.add(brand, BorderLayout.WEST);
        summary.setFont(summary.getFont().deriveFont(12f));
        header.add(summary);
        header.add(connectionLabel, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        body.add(entry, "entry");
        body.add(room, "room");
        add(body);
        connectionLabel.setText("Belum terhubung");

        JPanel catalog = LiveHammerStyle.surface(new BorderLayout(0, 8), 10);
        JPanel bar = new JPanel(new BorderLayout());
        JPanel tools = new JPanel(new BorderLayout(8,6));tools.setOpaque(false);
        JLabel catalogTitle=label("Katalog lelang",17);
        bar.setOpaque(false);bar.add(catalogTitle,BorderLayout.WEST);bar.add(filter,BorderLayout.EAST);
        tools.add(bar,BorderLayout.NORTH);
        search.setToolTipText("Cari nama, ID, kategori, atau kondisi barang");
        JLabel searchLabel=LiveHammerStyle.muted("Cari barang");searchLabel.setLabelFor(search);
        JPanel searchRow=new JPanel(new BorderLayout(6,0));searchRow.setOpaque(false);searchRow.add(searchLabel,BorderLayout.WEST);searchRow.add(search);tools.add(searchRow);
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
            public void insertUpdate(javax.swing.event.DocumentEvent e){refreshCatalog();}
            public void removeUpdate(javax.swing.event.DocumentEvent e){refreshCatalog();}
            public void changedUpdate(javax.swing.event.DocumentEvent e){refreshCatalog();}
        });
        JPanel sortRow=new JPanel(new BorderLayout(6,0));sortRow.setOpaque(false);sortRow.add(LiveHammerStyle.muted("Urutkan"),BorderLayout.WEST);sortRow.add(sort);tools.add(sortRow,BorderLayout.SOUTH);
        sort.addActionListener(e->refreshCatalog());
        catalog.add(tools, BorderLayout.NORTH);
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
                        JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED,
                        JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        cards.setBorder(null);
        cards.getViewport()
                .addChangeListener(
                        e -> {
                            grid.fitWidth(cards.getViewport().getExtentSize().width);
                            if (ready && !selecting) grid.refreshVisible(false);
                        });
        catalog.add(cards);
        JPanel detail = new WidthPanel();
        detail.setLayout(new BoxLayout(detail, BoxLayout.Y_AXIS));
        detail.setBackground(Color.WHITE);
        detail.setBorder(new EmptyBorder(14, 16, 14, 16));
        meta.setForeground(MUTED);reserve.setForeground(MUTED);
        photo.setPreferredSize(new Dimension(320, 190));
        photo.setMaximumSize(new Dimension(Integer.MAX_VALUE, 190));
        for (JComponent c :
                new JComponent[] {
                    photo, name, meta, description, leader, reserve, label("Riwayat penawaran", 14)
                }) {
            c.setAlignmentX(0f);
            detail.add(c);
            detail.add(Box.createVerticalStrut(5));
        }
        actions.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        JTable bids = new JTable(history);
        LiveHammerStyle.table(bids);
        bids.getColumnModel().getColumn(2).setCellRenderer(money);
        bids.setRowHeight(30);
        bids.setFillsViewportHeight(true);
        JScrollPane hist = new JScrollPane(bids);
        hist.setPreferredSize(new Dimension(340, 130));
        hist.setAlignmentX(0f);
        detail.add(hist);
        older.setAlignmentX(0f);
        detail.add(older);
        JScrollPane scroll = new JScrollPane(detail);
        LiveHammerStyle.scroll(scroll);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getViewport().addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){int w=Math.max(120,scroll.getViewport().getWidth()-38);if(w!=detailWidth){detailWidth=w;refreshDetail();}}});
        // Harga dan tombol tetap terlihat walaupun pengguna sedang menggulir riwayat.
        JPanel offer = LiveHammerStyle.surface(new BorderLayout(0, 6), 10);
        JPanel pricing=new JPanel(new BorderLayout(8,2));pricing.setOpaque(false);
        JPanel priceBlock=new JPanel(new BorderLayout());priceBlock.setOpaque(false);priceBlock.add(LiveHammerStyle.muted("Harga saat ini"),BorderLayout.NORTH);priceBlock.add(price);
        pricing.add(priceBlock,BorderLayout.NORTH);
        JPanel timing = new JPanel(new GridLayout(2, 1));timing.setOpaque(false);
        timing.add(timer); timing.add(nextMinimum); pricing.add(timing,BorderLayout.SOUTH);
        notice.setForeground(LiveHammerStyle.BLUE);notice.setFont(notice.getFont().deriveFont(Font.BOLD,12f));
        JPanel topOffer=new JPanel(new BorderLayout(0,4));topOffer.setOpaque(false);topOffer.add(notice,BorderLayout.NORTH);topOffer.add(pricing);
        offer.add(topOffer, BorderLayout.NORTH);
        offer.add(actions, BorderLayout.SOUTH);
        JPanel stage = new JPanel(new BorderLayout());
        stage.add(scroll);
        stage.add(offer, BorderLayout.SOUTH);
        actions.setOpaque(false);
        tabs.addTab("Detail & aksi", stage);
        tabs.setTabLayoutPolicy(JTabbedPane.WRAP_TAB_LAYOUT);
        // Keep catalog and detail visible side by side. The previous compact-mode
        // reparenting could leave the split divider at x=0 after a resize/login.
        // A single persistent JSplitPane avoids that state and is shared by admin
        // and bidder because both screens inherit AuctionWindow.
        catalog.setMinimumSize(new Dimension(245, 180));
        catalog.setPreferredSize(new Dimension(420, 560));
        tabs.setMinimumSize(new Dimension(300, 180));
        tabs.setPreferredSize(new Dimension(560, 560));

        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, catalog, tabs);
        split.setBorder(new EmptyBorder(6, 12, 8, 12));
        split.setDividerSize(16);
        split.setOneTouchExpandable(true);
        split.setContinuousLayout(true);
        split.setResizeWeight(0.42);
        split.setOpaque(false);
        split.setBackground(new Color(0xE2E8F0));
        split.setUI(new BasicSplitPaneUI() {
            @Override
            public BasicSplitPaneDivider createDefaultDivider() {
                return new BasicSplitPaneDivider(this) {
                    {
                        setBackground(new Color(0xE2E8F0));
                        setBorder(BorderFactory.createMatteBorder(
                                0, 1, 0, 1, new Color(0xCBD5E1)));
                        setCursor(Cursor.getPredefinedCursor(Cursor.E_RESIZE_CURSOR));
                    }

                    @Override
                    public void paint(Graphics graphics) {
                        super.paint(graphics);
                        Graphics2D g = (Graphics2D) graphics.create();
                        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                                RenderingHints.VALUE_ANTIALIAS_ON);
                        int cx = getWidth() / 2;
                        int cy = getHeight() / 2;
                        g.setColor(new Color(0x94A3B8));
                        g.fillRoundRect(cx - 2, cy - 23, 4, 46, 4, 4);
                        g.setColor(new Color(0x64748B));
                        for (int dot = -1; dot <= 1; dot++) {
                            g.fillOval(cx - 1, cy + dot * 6 - 1, 3, 3);
                        }
                        g.dispose();
                    }
                };
            }
        });

        JPanel workspace = new JPanel(new BorderLayout());
        workspace.add(split, BorderLayout.CENTER);
        // Set the initial divider only after Swing has assigned a real size.
        // Do not reset it on subsequent resizes: users can keep their own width.
        final boolean[] dividerInitialized = {false};
        split.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                if (dividerInitialized[0] || split.getWidth() <= 0) return;
                dividerInitialized[0] = true;
                SwingUtilities.invokeLater(() -> {
                    int available = split.getWidth()
                            - split.getInsets().left - split.getInsets().right
                            - split.getDividerSize();
                    int left = Math.max(245, Math.min((int) (available * 0.42), available - 300));
                    split.setDividerLocation(left);
                    split.revalidate();
                });
            }
        });
        room.add(stats, BorderLayout.NORTH);
        room.add(workspace, BorderLayout.CENTER);
        feed.setEditable(false);feed.setLineWrap(true);feed.setWrapStyleWord(true);feed.setRows(2);
        feed.setBackground(NAVY);feed.setForeground(Color.WHITE);feed.setBorder(new EmptyBorder(6,12,6,12));
        JPanel activity=new JPanel(new BorderLayout());JButton toggle=button("Aktivitas lelang  ▾",()->{});activityToggle=toggle;
        JScrollPane logScroll=new JScrollPane(feed);LiveHammerStyle.scroll(logScroll);activity.add(toggle,BorderLayout.NORTH);activity.add(logScroll);
        toggle.addActionListener(e->{logScroll.setVisible(!logScroll.isVisible());toggle.setText(logScroll.isVisible()?"Aktivitas lelang  ▾":"Aktivitas lelang  ▸");activity.revalidate();});
        logScroll.setVisible(false);toggle.setText("Aktivitas lelang  ▸");
        room.add(activity,BorderLayout.SOUTH);
        room.addComponentListener(new ComponentAdapter(){
            public void componentResized(ComponentEvent e){
                boolean enough = room.getHeight() >= 550;
                if(stats.isVisible()!=enough){stats.setVisible(enough);room.revalidate();}
            }
        });
        header.addComponentListener(new ComponentAdapter(){public void componentResized(ComponentEvent e){summary.setVisible(header.getWidth()>=820);}});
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
                            if(!admin)for(ItemInfo i:items.values()){
                                int s=seconds(i);if(!i.isLive()||s>10){endingNotified.remove(i.id);continue;}
                                if(s>0&&(mine.contains(i.id)||favorites.contains(i.id))&&endingNotified.add(i.id))notifyUser("["+i.id+"] "+i.name+" hampir berakhir ("+s+" detik).");
                            }
                        });
        addWindowListener(
                new WindowAdapter() {
                    public void windowClosed(WindowEvent e) {
                        clock.stop();
                        endConnection();
                    }
                });
    }

    /** Force the scrolling content to follow the viewport width. */
    private static final class WidthPanel extends JPanel implements Scrollable {
        public Dimension getPreferredScrollableViewportSize(){return getPreferredSize();}
        public int getScrollableUnitIncrement(Rectangle r,int o,int d){return 18;}
        public int getScrollableBlockIncrement(Rectangle r,int o,int d){return Math.max(18,(o==SwingConstants.VERTICAL?r.height:r.width)-18);}
        public boolean getScrollableTracksViewportWidth(){return true;}
        public boolean getScrollableTracksViewportHeight(){return false;}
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
        LiveHammerStyle.secondary(b);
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
        String q=search.getText().trim().toLowerCase(Locale.ROOT);
        boolean text=(i.id+" "+i.name+" "+i.category+" "+i.condition).toLowerCase(Locale.ROOT).contains(q);
        return text && ("Semua".equals(f) || i.status.equals(f) || "Lelang Saya".equals(f) && mine.contains(i.id) || "Wishlist".equals(f)&&favorites.contains(i.id) || "Saya Menang".equals(f)&&"SOLD".equals(i.status)&&username.equals(i.leader));
    }

    void refreshCatalog() {
        List<String> visible = new ArrayList<>();
        for (ItemInfo item : items.values()) if (matchesFilter(item)) visible.add(item.id);
        Comparator<String> cmp=switch(sort.getSelectedIndex()){
            case 1->Comparator.comparingLong(id->items.get(id).price);
            case 2->Comparator.<String>comparingLong(id->items.get(id).price).reversed();
            case 3->Comparator.comparing(id->items.get(id).name,String.CASE_INSENSITIVE_ORDER);
            case 4->Comparator.comparingLong(id->items.get(id).scheduledAt>0?items.get(id).scheduledAt:Long.MAX_VALUE);
            default->null;
        };if(cmp!=null) visible.sort(cmp);
        selecting = true;
        grid.showLots(visible, selected);
        selecting = false;
        choose(grid.getSelectedValue());
        grid.refreshVisible(true);
        updateSummary();
    }

    private void updateSummary() {
        stats.update(items.values(),mine,username,online);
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
        if(extras!=null)extras.selection();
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
        if (!mine.contains(item.id)) return (favorites.contains(item.id)?"★ Favorit · ":"")+item.bidCount + " penawaran";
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
        name.setText(i == null ? "Pilih barang di katalog" : ItemInfo.html(i.name, detailWidth));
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
                                detailWidth));
        description.setText(i == null ? " " : ItemInfo.html(i.description+(i.scheduledAt>0?" • Jadwal: "+AuctionExtras.date(i.scheduledAt):"")+(i.status.equals("UPCOMING")?" • Durasi "+i.durationSeconds+" dtk":""), detailWidth));
        notice.setText(i==null?" ": !admin&&mine.contains(i.id)?position(i):i.scheduledAt>0?"Terjadwal otomatis":" ");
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
        timer.setForeground(NAVY);
        if (i == null) timer.setText(" ");
        else if (!i.isLive()) timer.setText(i.id + "   " + ItemInfo.statusText(i.status));
        else if (!ready) timer.setText("Menunggu sinkronisasi");
        else {
            int s = seconds(i);
            timer.setForeground(s<=10?LiveHammerStyle.RED:LiveHammerStyle.GREEN);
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
        if(extras!=null)extras.offline();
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
                    endingNotified.clear();favorites.clear();mine.clear();if(extras!=null)extras.reset();
                    resetUser();
                }
                username = p[1];
                identity = p[2];
            }
            case "FAVORITES" -> {
                favorites.clear();if(p.length>1&&!p[1].isEmpty()) Collections.addAll(favorites,p[1].split(","));
                if(ready)refreshCatalog();if(extras!=null)extras.selection();
            }
            case "REMOVED" -> {
                items.remove(p[1]);favorites.remove(p[1]);mine.remove(p[1]);photos.remove(p[1]);requested.remove(p[1]);requestedPhotos.remove(p[1]);histories.remove(p[1]);firstSeq.remove(p[1]);clockEnd.remove(p[1]);
                refreshCatalog();if(extras!=null)extras.changed();note("Barang "+p[1]+" dihapus dari katalog.");
            }
            case "PHOTO_CHANGED" -> {photos.remove(p[1]);requestedPhotos.remove(p[1]);grid.repaintLot(p[1]);if(p[1].equals(selected)){requestPhoto(p[1]);refreshDetail();}}
            case "PROFILE_UPDATED" -> {identity=p[1];updateSummary();if(extras!=null)extras.message(p);}
            case "EDIT_INFO", "USERS", "MY_HISTORY", "PRICE_CHART", "OK", "PROFILE" -> {if(extras!=null)extras.message(p);}
            case "MINE" -> {
                mine.clear();
                if (!p[1].isEmpty()) Collections.addAll(mine, p[1].split(","));
                updateSummary();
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
                if(extras!=null)extras.changed();
            }
            case "ITEM" -> {
                ItemInfo i = ItemInfo.parse(p[1]);
                ItemInfo prev = items.get(i.id);
                if (prev != null && prev.version >= i.version) return;
                if (prev != null
                        && i.isLive()
                        && prev.leader.equals(username)
                        && !i.leader.equals(username))
                    notifyUser("[" + i.id + "] Penawaran Anda dilampaui oleh " + i.leaderLabel + ".");
                if(prev!=null&&!admin&&mine.contains(i.id)&&prev.isLive()&&!i.isLive())notifyUser("["+i.id+"] "+(i.status.equals("SOLD")&&username.equals(i.leader)?"Anda memenangkan "+i.name+" seharga "+ItemInfo.rupiah(i.price):"Lelang "+i.name+" berakhir; Anda tidak menang."));
                accept(i);
                if (prev == null || sort.getSelectedIndex()!=0 || matchesFilter(prev) != matchesFilter(i)||!prev.name.equals(i.name)) refreshCatalog();
                else {
                    grid.repaintLot(i.id);
                    if (!prev.status.equals(i.status)) updateSummary();
                    if (i.id.equals(selected)) refreshDetail();
                }
                if(extras!=null)extras.changed();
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
                    updateSummary();
                    if(p[1].equals(selected))refreshDetail();
                }
                note("[" + p[1] + "] " + entry[1] + " menawar " + entry[2] + ".");
                if(extras!=null)extras.changed();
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
                if(activityToggle!=null)activityToggle.setText("Aktivitas • Perintah ditolak");
                notice.setText(ItemInfo.html("Ditolak: "+p[1],Math.max(120,detailWidth)));
                loadingOlder.clear();
                refreshHistory();
                if(extras!=null)extras.message(p);
                extra(p);
            }
            case "LOG" -> {note(p[1]);if(extras!=null&&p[1].contains("Anti-sniping")&&selected!=null&&p[1].startsWith("["+selected+"]"))extras.notification(p[1]);}
            default -> extra(p);
        }
    }

    private void notifyUser(String text){note(text);if(activityToggle!=null)activityToggle.setText("Aktivitas • Notifikasi baru");if(extras!=null)extras.notification(text);}
    void installExtras(boolean admin,Runnable export){extras=new AuctionExtras(this,admin,export);JScrollPane scroll=new JScrollPane(extras);scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);LiveHammerStyle.scroll(scroll);tabs.addTab("Fitur & laporan",scroll);tabs.addChangeListener(e->{if(tabs.getSelectedComponent()==scroll){extras.selection();extras.changed();}});}
    void resetUser() {}
}
