import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.util.*;
import java.util.List;
import java.util.function.Supplier;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.plaf.basic.BasicSplitPaneUI;

/** Katalog dan detail bersama: satu pilihan barang untuk timer, riwayat dan semua aksi. */
abstract class AuctionWindow extends JFrame implements AuctionConnection.Listener {
    static final Color MUTED = LiveHammerStyle.MUTED;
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
    private static final AuctionTable.Column[] HISTORY_COLUMNS = {
        AuctionTable.Column.TIME, AuctionTable.Column.BIDDER, AuctionTable.Column.AMOUNT, AuctionTable.Column.VALIDITY, AuctionTable.Column.ROUND
    };
    private final AuctionTable history = new AuctionTable(HISTORY_COLUMNS);
    private JButton activityToggle;
    private final JTextArea feed = new JTextArea(3, 40);
    final LotGrid grid = new LotGrid(this);
    private boolean selecting;
    boolean ready;
    String selected, username;
    private int online;
    private final boolean admin;
    private final DashboardStats stats;
    private final JPanel detailPages = new JPanel(new CardLayout());
    private final JLabel emptyTitle = LiveHammerStyle.headline("", 23), emptyHint = new JLabel();
    private final JPanel archivePhoto = new JPanel(new BorderLayout());
    private final JButton emptyAction = button("", this::leaveEmptyCatalog);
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
        var icon = LiveHammerStyle.asset("brand/monogram.png");
        if (icon != null) setIconImage(icon);
        JPanel header = new JPanel(new BorderLayout(18, 4));
        header.setBackground(Color.WHITE);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0,0,1,0,LiveHammerStyle.LINE),new EmptyBorder(10, 20, 10, 20)));
        JLabel brand = LiveHammerStyle.headline("LiveHammer", 23);
        if (icon != null)
            brand.setIcon(new ImageIcon(icon.getScaledInstance(30, 30, Image.SCALE_SMOOTH)));
        brand.setIconTextGap(9);
        summary.setForeground(MUTED);
        connectionLabel.setForeground(LiveHammerStyle.INK);
        connectionLabel.setFont(LiveHammerStyle.body(13));
        header.add(brand, BorderLayout.WEST);
        summary.setFont(summary.getFont().deriveFont(12f));
        header.add(summary);
        header.add(connectionLabel, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);
        body.add(entry, "entry");
        body.add(room, "room");
        add(body);
        connectionLabel.setText("Belum terhubung");

        JPanel catalog = LiveHammerStyle.surface(new BorderLayout(0, 8), 12);
        JPanel bar = new JPanel(new BorderLayout());
        JPanel tools = new JPanel(new BorderLayout(8,6));tools.setOpaque(false);
        JLabel catalogTitle=LiveHammerStyle.headline("Katalog lelang",21);
        bar.setOpaque(false);bar.add(catalogTitle,BorderLayout.WEST);bar.add(filter,BorderLayout.EAST);
        tools.add(bar,BorderLayout.NORTH);
        search.setToolTipText("Cari nama, ID, kategori, atau kondisi barang");
        JLabel searchLabel=LiveHammerStyle.muted("Cari");searchLabel.setIcon(LiveHammerStyle.icon("search"));searchLabel.setLabelFor(search);
        JPanel searchRow=new JPanel(new BorderLayout(6,0));searchRow.setOpaque(false);searchRow.add(searchLabel,BorderLayout.WEST);searchRow.add(search);tools.add(searchRow);
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener(){
            public void insertUpdate(javax.swing.event.DocumentEvent e){refreshCatalog();}
            public void removeUpdate(javax.swing.event.DocumentEvent e){refreshCatalog();}
            public void changedUpdate(javax.swing.event.DocumentEvent e){refreshCatalog();}
        });
        JPanel sortRow=new JPanel(new BorderLayout(6,0));sortRow.setOpaque(false);sortRow.add(LiveHammerStyle.muted("Urutkan"),BorderLayout.WEST);sortRow.add(sort);tools.add(sortRow,BorderLayout.SOUTH);
        sort.addActionListener(e->refreshCatalog());
        catalog.add(tools, BorderLayout.NORTH);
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
                                 "Wishlist".equals(value) ? "Favorit saya" : ItemInfo.statusText(String.valueOf(value)),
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
        JPanel introduction = new JPanel(new BorderLayout(14,8)) {
            @Override public Dimension getMaximumSize() {
                return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
            }
        };
        introduction.setOpaque(false);
        introduction.setAlignmentX(LEFT_ALIGNMENT);
        photo.setPreferredSize(new Dimension(192, 146));
        introduction.add(photo, BorderLayout.NORTH);
        JPanel facts = new JPanel();
        facts.setOpaque(false);
        facts.setLayout(new BoxLayout(facts, BoxLayout.Y_AXIS));
        for (JLabel field : new JLabel[]{meta, description, leader, reserve}) {
            field.setAlignmentX(LEFT_ALIGNMENT);
            facts.add(field);
            facts.add(Box.createVerticalStrut(6));
        }
        introduction.add(facts);
        detail.add(introduction);
        detail.add(Box.createVerticalStrut(14));
        JLabel historyTitle = LiveHammerStyle.headline("Riwayat penawaran", 16);
        historyTitle.setAlignmentX(LEFT_ALIGNMENT);
        detail.add(historyTitle);
        detail.add(Box.createVerticalStrut(6));
        actions.setMaximumSize(new Dimension(Integer.MAX_VALUE, Integer.MAX_VALUE));
        history.setEmptyMessage("Belum ada penawaran untuk barang ini.");
        JScrollPane hist = new JScrollPane(history);
        hist.setPreferredSize(new Dimension(340, 130));
        hist.setAlignmentX(0f);
        detail.add(hist);
        older.setAlignmentX(0f);
        detail.add(older);
        JScrollPane scroll = new JScrollPane(detail);
        LiveHammerStyle.scroll(scroll);
        scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.getViewport().addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) {
                int w = Math.max(120, scroll.getViewport().getWidth()-38);
                boolean alongside = w >= 515;
                BorderLayout layout = (BorderLayout) introduction.getLayout();
                String position = alongside ? BorderLayout.WEST : BorderLayout.NORTH;
                if (!position.equals(layout.getConstraints(photo))) {
                    introduction.remove(photo);
                    introduction.add(photo, position);
                    introduction.revalidate();
                }
                int available = alongside ? w - photo.getPreferredSize().width - layout.getHgap() : w;
                if (available != detailWidth) { detailWidth = available; refreshDetail(); }
            }
        });
        // Harga dan tombol tetap terlihat walaupun pengguna sedang menggulir riwayat.
        JPanel offer = new JPanel(new BorderLayout(0, 6));
        offer.setBackground(Color.WHITE);
        offer.setBorder(new EmptyBorder(0, 10, 9, 10));
        JPanel ticket = new JPanel(new BorderLayout(8, 0));
        ticket.setBackground(LiveHammerStyle.INK);
        ticket.setBorder(new EmptyBorder(7, 12, 8, 12));
        JLabel priceCaption = new JLabel("Harga saat ini");
        priceCaption.setForeground(LiveHammerStyle.BRASS);
        nextMinimum.setForeground(Color.WHITE);
        JPanel slipHeading = new JPanel(new BorderLayout(6, 0));
        slipHeading.setOpaque(false);
        slipHeading.add(priceCaption);
        timer.setHorizontalAlignment(SwingConstants.TRAILING);
        slipHeading.add(timer, BorderLayout.EAST);
        ticket.add(slipHeading, BorderLayout.NORTH);
        ticket.add(price);
        ticket.add(nextMinimum, BorderLayout.SOUTH);
        JPanel topOffer = new JPanel(new BorderLayout(0, 4));
        topOffer.setOpaque(false);
        topOffer.add(ticket);
        notice.setForeground(LiveHammerStyle.ACCENT);
        notice.setFont(notice.getFont().deriveFont(Font.BOLD, 12f));
        topOffer.add(notice, BorderLayout.SOUTH);
        offer.add(topOffer, BorderLayout.NORTH);
        offer.add(actions, BorderLayout.SOUTH);
        JPanel stage = new JPanel(new BorderLayout());
        JPanel itemHeading = new JPanel(new BorderLayout());
        itemHeading.setBackground(Color.WHITE);
        itemHeading.setBorder(new EmptyBorder(11, 16, 0, 16));
        itemHeading.add(name);
        stage.add(itemHeading, BorderLayout.NORTH);
        stage.add(scroll);
        stage.add(offer, BorderLayout.SOUTH);
        actions.setOpaque(false);
        detailPages.add(stage, "detail");
        detailPages.add(emptyDetail(), "empty");
        tabs.addTab(admin ? "Barang & lelang" : "Barang & tawaran", LiveHammerStyle.icon("grid"), detailPages);
        LiveHammerStyle.navigation(tabs);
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
        split.setBackground(LiveHammerStyle.PAPER);
        split.setUI(new BasicSplitPaneUI() {
            @Override
            public BasicSplitPaneDivider createDefaultDivider() {
                return new BasicSplitPaneDivider(this) {
                    {
                        setBackground(LiveHammerStyle.PAPER);
                        setBorder(null);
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
                        g.setColor(LiveHammerStyle.MUTED);
                        g.drawLine(cx-1, cy-12, cx-1, cy+12);
                        g.drawLine(cx+2, cy-12, cx+2, cy+12);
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
        feed.setBackground(LiveHammerStyle.INK);feed.setForeground(Color.WHITE);feed.setBorder(new EmptyBorder(6,12,6,12));
        JPanel activity=new JPanel(new BorderLayout());JButton toggle=button("Tampilkan aktivitas lelang",()->{});activityToggle=toggle;
        toggle.setIcon(LiveHammerStyle.icon("activity"));
        JScrollPane logScroll=new JScrollPane(feed);LiveHammerStyle.scroll(logScroll);activity.add(toggle,BorderLayout.NORTH);activity.add(logScroll);
        toggle.addActionListener(e->{logScroll.setVisible(!logScroll.isVisible());toggle.setText(logScroll.isVisible()?"Sembunyikan aktivitas lelang":"Tampilkan aktivitas lelang");activity.revalidate();});
        logScroll.setVisible(false);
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

    private JPanel emptyDetail() {
        JPanel panel = new JPanel(new GridBagLayout());
        panel.setBackground(Color.WHITE);
        BufferedImage vase = LiveHammerStyle.asset("collection/meiping-1980-186.jpg");
        if (vase != null) {
            JLabel print = new JLabel(new ImageIcon(vase.getScaledInstance(-1, 190, Image.SCALE_SMOOTH)));
            JLabel credit = LiveHammerStyle.muted("Vas meiping, arsip CMA 1980.186");
            credit.setFont(LiveHammerStyle.body(12));
            credit.setBorder(new EmptyBorder(6,0,0,0));
            archivePhoto.setOpaque(false);
            archivePhoto.setBorder(new EmptyBorder(0,0,0,24));
            archivePhoto.add(print);
            archivePhoto.add(credit, BorderLayout.SOUTH);
            panel.add(archivePhoto);
            panel.addComponentListener(new ComponentAdapter() {
                @Override public void componentResized(ComponentEvent e) { fitArchivePhoto(); }
            });
        }
        JPanel message = new JPanel();
        message.setOpaque(false);
        message.setLayout(new BoxLayout(message, BoxLayout.Y_AXIS));
        for (JComponent c : new JComponent[]{emptyTitle, emptyHint, emptyAction}) {
            c.setAlignmentX(Component.LEFT_ALIGNMENT);
            message.add(c);
            message.add(Box.createVerticalStrut(8));
        }
        LiveHammerStyle.primary(emptyAction);
        panel.add(message);
        return panel;
    }

    private void fitArchivePhoto() {
        archivePhoto.setVisible(items.isEmpty() && detailPages.getWidth() >= 600 && detailPages.getHeight() >= 280);
    }

    private void leaveEmptyCatalog() {
        if (admin && items.isEmpty()) tabs.setSelectedIndex(1);
        else {
            search.setText("");
            filter.setSelectedItem("Semua");
        }
    }

    void showPersonalCatalog(String category) {
        search.setText("");
        filter.setSelectedItem(category);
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
        l.setFont(LiveHammerStyle.bold(size));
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
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0, (ms + 999) / 1000));
    }

    String openingTime(ItemInfo i) {
        int s = seconds(i);
        if (!ready || s > 10) return "Mulai " + AuctionExtras.date(i.scheduledAt);
        return s == 0 ? "Menunggu pembukaan" : "Dibuka dalam " + s + " detik";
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
                item.id, k -> ImageUtil.placeholder(item.id, item.category, 480, 260));
    }

    String position(ItemInfo item) {
        if (admin && item.bidCount > 0) return item.bidCount + " penawaran · " + item.leaderLabel;
        if (!mine.contains(item.id)) return (favorites.contains(item.id)?"Favorit · ":"")+item.bidCount + " penawaran";
        if (item.isLive()) return username.equals(item.leader) ? "Anda memimpin" : "Anda dilampaui";
        return "SOLD".equals(item.status) && username.equals(item.leader)
                ? "Anda menang"
                : "Tidak menang";
    }

    void selectionChanged(String old, String next) {}
    void roundChanged(String id) {}

    abstract void refreshActions();

    void extra(String[] p) {}

    private void refreshDetail() {
        ItemInfo i = current();
        ((CardLayout) detailPages.getLayout()).show(detailPages, i == null ? "empty" : "detail");
        if (i == null) {
            boolean noLots = items.isEmpty();
            fitArchivePhoto();
            emptyTitle.setText(noLots ? "Katalog masih kosong" : "Tidak ada barang yang cocok");
            emptyHint.setText(ItemInfo.html(noLots
                    ? (admin ? "Tambahkan barang pertama untuk membuka lelang." : "Barang akan muncul saat pelelang menambahkannya.")
                    : "Coba kata kunci lain atau tampilkan semua barang.", Math.min(detailWidth, 260)));
            emptyAction.setText(noLots ? "Tambah barang pertama" : "Tampilkan semua barang");
            emptyAction.setVisible(!noLots || admin);
            emptyAction.setEnabled(ready);
        }
        name.setText(i == null ? "Pilih barang di katalog" : ItemInfo.html(i.name, detailWidth));
        meta.setText(
                i == null
                        ? " "
                        : ItemInfo.html(
                                i.id
                                        + "  •  "
                                         + i.category
                                         + "  •  Putaran " + i.round
                                        + "  •  "
                                        + i.condition
                                        + "  •  Awal "
                                        + ItemInfo.rupiah(i.startPrice)
                                        + "  •  Kenaikan "
                                        + ItemInfo.rupiah(i.increment),
                                detailWidth));
        description.setText(i == null ? " " : ItemInfo.html(i.description+(i.scheduledAt>0?" • Jadwal: "+AuctionExtras.date(i.scheduledAt):"")+(i.status.equals("UPCOMING")?" • Durasi "+i.durationSeconds+" dtk":""), detailWidth));
        notice.setText(i == null ? " " : !admin && mine.contains(i.id) ? position(i)
                : i.isLive() ? (admin ? "Lelang sedang menerima tawaran" : "Pilih tawaran cepat atau isi nominal sendiri")
                : i.scheduledAt > 0 ? "Akan dibuka sesuai jadwal"
                : "UPCOMING".equals(i.status) ? (admin ? "Barang siap dibuka untuk penawaran" : "Menunggu pelelang membuka lelang")
                : "SOLD".equals(i.status) ? "Lelang selesai · Terjual" : "Lelang selesai · Tidak terjual");
        price.setText(i == null ? "—" : ItemInfo.rupiah(i.price));
        price.setForeground(Color.WHITE);
        leader.setText(
                i == null
                        ? " "
                        : i.bidCount == 0
                                ? "Belum ada penawar"
                                : "Penawar tertinggi: "
                                        + i.leaderLabel
                                        + "  •  "
                                        + i.bidCount
                                         + " penawaran sah");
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
                i != null && i.isLive() ? LiveHammerStyle.GREEN : LiveHammerStyle.INK);
        updateTimer();
        refreshActions();
    }

    private void refreshHistory() {
        List<String[]> newestFirst = new ArrayList<>(histories.getOrDefault(selected, List.of()));
        Collections.reverse(newestFirst);
        history.setRows(newestFirst, HISTORY_COLUMNS);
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
        if (i == null || !i.isLive()) nextMinimum.setText(" ");
        else if (i.nextMin > ItemInfo.MAX_MONEY) nextMinimum.setText("Batas nominal lelang tercapai");
        else nextMinimum.setText((i.bidCount == 0 ? "Bid pertama minimal " : "Minimum ") + ItemInfo.rupiah(i.nextMin));
        timer.setForeground(Color.WHITE);
        if (i == null) timer.setText(" ");
        else if (i.scheduledAt > 0 && ready && seconds(i) <= 10) {
            timer.setForeground(LiveHammerStyle.BRASS);
            timer.setText(openingTime(i));
        }
        else if (!i.isLive()) timer.setText(ItemInfo.statusText(i.status));
        else if (!ready) timer.setText("Menunggu sinkronisasi");
        else {
            int s = seconds(i);
            timer.setForeground(s<=10?LiveHammerStyle.BRASS:Color.WHITE);
            timer.setText(
                    s == 0
                            ? "Waktu habis • menunggu hasil"
                            : String.format("Sisa %02d:%02d", s / 60, s % 60));
        }
    }

    private void accept(ItemInfo i) {
        items.put(i.id, i);
        long remainingMs = i.remaining * 1000L;
        if (i.scheduledAt > 0) {
            long serverNow = i.serverTime > 0 ? i.serverTime : System.currentTimeMillis();
            remainingMs = Math.max(0, i.scheduledAt - serverNow);
        }
        clockEnd.put(i.id, System.nanoTime() / 1000000 + remainingMs);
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
            case "BIDDER_LABEL", "BIDS_DISQUALIFIED" -> {
                var pages = "BIDS_DISQUALIFIED".equals(p[0]) && p.length > 2
                        ? List.of(histories.getOrDefault(p[2], List.of())) : histories.values();
                for (List<String[]> page : pages) {
                    for (String[] bid : page) {
                        if (!bid[5].equals(p[1])) continue;
                        if ("BIDDER_LABEL".equals(p[0])) bid[1] = p[2];
                        else bid[3] = "Didiskualifikasi";
                    }
                }
                refreshHistory();
                if (extras != null) extras.message(p);
            }
            case "EDIT_INFO", "USERS", "USERS_CHANGED", "MY_HISTORY", "PRICE_CHART", "OK", "PROFILE" -> {if(extras!=null)extras.message(p);}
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
                connectionLabel.setText("Terhubung");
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
                boolean newRound = prev != null && prev.round != i.round;
                if (newRound) {
                    mine.remove(i.id);
                    endingNotified.remove(i.id);
                    roundChanged(i.id);
                }
                if (prev != null
                         && !newRound
                        && i.isLive()
                        && prev.leader.equals(username)
                        && !i.leader.equals(username))
                    notifyUser("[" + i.id + "] Penawaran Anda dilampaui oleh " + i.leaderLabel + ".");
                if(prev!=null&&!admin&&mine.contains(i.id)&&prev.isLive()&&!i.isLive())notifyUser("["+i.id+"] "+(i.status.equals("SOLD")&&username.equals(i.leader)?"Anda memenangkan "+i.name+" seharga "+ItemInfo.rupiah(i.price):"Lelang "+i.name+" berakhir; Anda tidak menang."));
                if (prev != null && "SOLD".equals(prev.status) && (!prev.leader.equals(i.leader) || !prev.status.equals(i.status))
                        && (admin || mine.contains(i.id) || favorites.contains(i.id))) {
                    String result = "SOLD".equals(i.status)
                            ? "Pemenang pengganti: " + i.leaderLabel + " dengan " + ItemInfo.rupiah(i.price)
                            : "Tidak terjual; tidak ada tawaran pengganti yang memenuhi syarat";
                    notifyUser("[" + i.id + "] " + result + ".");
                }
                if (prev != null && !prev.category.equals(i.category)) {
                    photos.remove(i.id);
                    requestedPhotos.remove(i.id);
                    if (i.id.equals(selected)) requestPhoto(i.id);
                }
                accept(i);
                if (newRound || prev == null || sort.getSelectedIndex()!=0 || matchesFilter(prev) != matchesFilter(i)||!prev.name.equals(i.name)) refreshCatalog();
                else {
                    grid.repaintLot(i.id);
                    if (!prev.status.equals(i.status) || !prev.leader.equals(i.leader)) updateSummary();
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
                    if (p[1].equals(selected)) history.prepend(entry);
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
            case "HAMMER" -> {
                String result =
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
                                     + ".";
                if (admin) notifyUser(result); else note(result);
            }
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
            case "LOG" -> {
                int end = p[1].indexOf(']');
                String lot = p[1].startsWith("[") && end > 1 ? p[1].substring(1, end) : "";
                if (admin || mine.contains(lot) || favorites.contains(lot) || lot.equals(selected))
                    notifyUser(p[1]);
                else note(p[1]);
            }
            default -> extra(p);
        }
    }

    private void notifyUser(String text){note(text);if(activityToggle!=null)activityToggle.setText("Aktivitas • Notifikasi baru");if(extras!=null)extras.notification(text);}
    void installExtras(boolean admin,Runnable export){extras=new AuctionExtras(this,admin,export);JScrollPane scroll=new JScrollPane(extras);scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);LiveHammerStyle.scroll(scroll);tabs.addTab(admin ? "Kelola" : "Aktivitas saya",LiveHammerStyle.icon(admin ? "sliders" : "bookmark"),scroll);tabs.addChangeListener(e->{if(tabs.getSelectedComponent()==scroll){extras.selection();extras.changed();}});}
    void resetUser() {}
}
