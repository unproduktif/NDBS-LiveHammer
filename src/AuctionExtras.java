import java.awt.*;
import java.time.*;
import java.time.format.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Feature workspace sharing the active auction session. No direct DB access from clients. */
final class AuctionExtras extends JPanel implements Scrollable {
    public Dimension getPreferredScrollableViewportSize(){return getPreferredSize();}
    public int getScrollableUnitIncrement(Rectangle r,int o,int d){return 18;}
    public int getScrollableBlockIncrement(Rectangle r,int o,int d){return Math.max(18,r.height-18);}
    public boolean getScrollableTracksViewportWidth(){return true;}
    public boolean getScrollableTracksViewportHeight(){return getParent() instanceof JViewport v && v.getHeight()>=getPreferredSize().height;}
    @Override public Dimension getPreferredSize(){return new Dimension(320,super.getPreferredSize().height);}
    static final String SCHEDULE_LABEL = "Jadwal lokal (yyyy-MM-dd HH:mm; kosong = manual)";
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm[:ss]").withResolverStyle(ResolverStyle.STRICT);
    static String date(long t){return DATE.format(Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()));}
    static long parseSchedule(String text) {
        if (text.isBlank()) return 0;
        try {
            long when = LocalDateTime.parse(text.trim(), DATE).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();
            if (when <= 0) throw new IllegalArgumentException("Jadwal harus di masa depan.");
            return when;
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("Gunakan format yyyy-MM-dd HH:mm, boleh disertai detik (:ss).");
        }
    }
    private final AuctionWindow window;
    private final boolean admin;
    private final JLabel selected=new JLabel("Pilih barang pada katalog"), status=new JLabel(" "), heading=AuctionWindow.label("Fitur tambahan",16);
    private final JButton edit,remove,favorite,chart,block,unblock,refresh;
    private final AuctionTable table = new AuctionTable();
    private final JScrollPane ledger = new JScrollPane(table);
    private final JPanel output=new JPanel(new BorderLayout(0,6));
    private final PriceChart graph=new PriceChart();
    private final DefaultListModel<String> notifications=new DefaultListModel<>();
    private final JList<String> notificationList=new JList<>(notifications);
    private String mode="", chartId="";
    private final javax.swing.Timer sync;

    AuctionExtras(AuctionWindow w,boolean admin,Runnable export){
        super(new BorderLayout(0,8));this.window=w;this.admin=admin;
        setBackground(LiveHammerStyle.PAPER);setBorder(new EmptyBorder(12,12,12,12));
        JPanel header = new JPanel(new BorderLayout(0, 8));
        header.setOpaque(false);
        JPanel lot = LiveHammerStyle.surface(new BorderLayout(0, 5), 10);
        lot.setBackground(LiveHammerStyle.PAPER);
        lot.add(LiveHammerStyle.headline("Barang terpilih", 18), BorderLayout.NORTH);
        selected.setForeground(LiveHammerStyle.MUTED);
        lot.add(selected);
        JPanel lotActions = new JPanel(new GridLayout(0, 2, 6, 6));
        lotActions.setOpaque(false);
        edit = action("Edit & jadwal", "edit-3", () -> withItem(i -> w.send("EDIT_INFO|" + i.id)));
        remove = action("Hapus barang", "trash-2", () -> withItem(i -> {
            if (JOptionPane.showConfirmDialog(w, "Hapus " + i.name + " dari katalog?", "Konfirmasi hapus",
                    JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION) w.send("REMOVE_ITEM|" + i.id + "|" + i.version);
        }));
        favorite = action("Simpan favorit", "bookmark", () -> withItem(i ->
                w.send("FAVORITE|" + i.id + "|" + (w.favorites.contains(i.id) ? 0 : 1))));
        chart = action("Grafik harga", "trending-up", () -> withItem(i -> {
            chartId = i.id;
            showMode("chart", "Grafik harga: " + i.name);
            request();
        }));
        if (admin) { lotActions.add(edit); lotActions.add(remove); }
        else lotActions.add(favorite);
        lotActions.add(chart);
        lot.add(lotActions, BorderLayout.SOUTH);

        JPanel navigation = LiveHammerStyle.surface(new BorderLayout(0, 6), 10);
        navigation.add(LiveHammerStyle.headline(admin ? "Peserta & laporan" : "Aktivitas saya", 17), BorderLayout.NORTH);
        JPanel menu = new JPanel(new GridLayout(0, 2, 6, 6));
        menu.setOpaque(false);
        if (admin) {
            menu.add(action("Kelola peserta", "users", () -> { showMode("users", "Daftar peserta"); request(); }));
            menu.add(action("Laporan lelang", "list", () -> { showMode("report", "Hasil lelang"); report(); }));
            menu.add(action("Ekspor CSV", "download", export));
        } else {
            menu.add(action("Favorit saya", "bookmark", () -> { w.showPersonalCatalog("Wishlist"); showMode("favorites","Favorit saya"); listItems(true); }));
            menu.add(action("Riwayat tawaran", "clock", () -> { showMode("history","Tawaran saya"); request(); }));
            menu.add(action("Kemenangan", "award", () -> { w.showPersonalCatalog("Saya Menang"); showMode("wins","Barang yang saya menangkan"); listItems(false); }));
            menu.add(action("Profil akun", "user", () -> w.send("PROFILE")));
        }
        menu.add(action("Notifikasi", "bell", () -> showMode("notices","Notifikasi sesi ini")));
        navigation.add(menu);
        JPanel tools = new JPanel(new GridLayout(0,1,10,8));
        tools.setOpaque(false);
        tools.add(lot);
        tools.add(navigation);
        header.add(tools);
        add(header, BorderLayout.NORTH);
        addComponentListener(new java.awt.event.ComponentAdapter() {
            public void componentResized(java.awt.event.ComponentEvent e) {
                boolean wide = getWidth() >= 680;
                ((GridLayout) tools.getLayout()).setColumns(wide ? 2 : 1);
                int columns = wide || getWidth() < 410 ? 1 : 2;
                for (JPanel buttons : new JPanel[]{menu, lotActions})
                    ((GridLayout) buttons.getLayout()).setColumns(columns);
                revalidate();
            }
        });
        JPanel section=LiveHammerStyle.surface(new BorderLayout(0,8),10);
        JPanel bar=new JPanel(new BorderLayout(4,4));bar.setOpaque(false);bar.add(heading);
        refresh=AuctionWindow.button("Muat ulang",this::request);bar.add(refresh,BorderLayout.EAST);section.add(bar,BorderLayout.NORTH);
        section.add(output);
        JPanel controls=new JPanel(new GridLayout(0,2,6,5));controls.setOpaque(false);
        block=AuctionWindow.button("Blokir akun",()->setBlocked(true));unblock=AuctionWindow.button("Aktifkan akun",()->setBlocked(false));controls.add(block);controls.add(unblock);
        table.getSelectionModel().addListSelectionListener(e -> updateParticipantActions());
        JPanel foot=new JPanel(new BorderLayout(0,5));foot.setOpaque(false);foot.add(controls,BorderLayout.NORTH);status.setForeground(LiveHammerStyle.MUTED);foot.add(status);section.add(foot,BorderLayout.SOUTH);
        block.setVisible(false);unblock.setVisible(false);add(section);
        sync=new javax.swing.Timer(300, e->{if(isShowing() && window.ready && needsServerData()) request();});sync.setRepeats(false);
        reset();selection();
    }
    private static JButton action(String text, String icon, Runnable handler) {
        JButton button = AuctionWindow.button(text, handler);
        button.setIcon(LiveHammerStyle.icon(icon));
        button.setIconTextGap(8);
        button.setHorizontalAlignment(SwingConstants.LEADING);
        return button;
    }
    private void withItem(java.util.function.Consumer<ItemInfo> task){ItemInfo i=window.current();if(window.ready&&i!=null)task.accept(i);else status.setText("Pilih barang dan pastikan koneksi aktif.");}
    void selection(){
        ItemInfo i=window.current();boolean ok=window.ready&&i!=null;
        String lotInfo = i == null ? "Pilih barang di katalog." : i.id + "   " + i.name;
        if (admin && i != null && !i.status.equals("UPCOMING"))
            lotInfo += "\nBarang yang sudah dibuka tidak dapat diedit atau dihapus.";
        selected.setText("<html>" + ItemInfo.esc(lotInfo).replace("\n", "<br>") + "</html>");
        edit.setEnabled(ok&&i.status.equals("UPCOMING"));remove.setEnabled(edit.isEnabled());chart.setEnabled(ok);favorite.setEnabled(ok);
        favorite.setText(ok&&window.favorites.contains(i.id)?"Hapus dari favorit":"Simpan favorit");
        refresh.setEnabled(window.ready);updateParticipantActions();
        if(mode.equals("favorites"))listItems(true);else if(mode.equals("wins"))listItems(false);
        if (mode.equals("chart")) {
            String id = i == null ? "" : i.id;
            if (!chartId.equals(id)) {
                chartId = id;
                graph.setData(java.util.List.of());
                table.setRows(java.util.List.of(), AuctionTable.Column.SEQUENCE, AuctionTable.Column.TIME, AuctionTable.Column.PRICE);
                status.setText(" ");
                scheduleRefresh();
            }
            heading.setText(ItemInfo.html(i == null ? "Grafik harga" : "Grafik harga: " + i.name, 220));
            refresh.setEnabled(ok);
        }
    }
    void offline(){selection();status.setText("Koneksi terputus • data terakhir");sync.stop();}
    void reset(){
        notifications.clear();
        chartId="";
        showMode(admin ? "report" : "history", admin ? "Hasil lelang" : "Tawaran saya");
    }
    void notification(String text){notifications.add(0,LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))+"  "+text);while(notifications.size()>200)notifications.remove(200);status.setText(ItemInfo.html(text,240));}
    private boolean needsServerData() {
        return mode.equals("users") || mode.equals("history") || mode.equals("chart") && !chartId.isEmpty();
    }
    private void scheduleRefresh() {
        if (isShowing() && window.ready && needsServerData() && !sync.isRunning()) sync.start();
    }
    void changed(){selection();if(mode.equals("report"))report();scheduleRefresh();}
    private void showMode(String next,String title){
        mode=next;heading.setText(ItemInfo.html(title,220));status.setText(" ");output.removeAll();block.setVisible(next.equals("users"));unblock.setVisible(next.equals("users"));
        table.setRows(java.util.List.of());
        table.setEmptyMessage(switch (next) {
            case "history" -> "Belum ada tawaran dari akun ini.";
            case "favorites" -> "Belum ada barang favorit.";
            case "wins" -> "Belum ada barang yang dimenangkan.";
            case "report" -> "Tambahkan barang untuk melihat laporan.";
            case "users" -> "Belum ada peserta terdaftar.";
            default -> "";
        });
        ledger.setPreferredSize(new Dimension(260, next.equals("chart") ? 152 : 232));
        if(next.equals("chart")){graph.setData(java.util.List.of());output.add(graph);output.add(ledger,BorderLayout.SOUTH);}
        else if(next.equals("notices")){output.add(new JScrollPane(notificationList));}
        else {output.add(ledger);}
        refresh.setVisible(!next.equals("notices"));revalidate();output.revalidate();output.repaint();
        if (isShowing()) SwingUtilities.invokeLater(() -> {
            Rectangle titleBounds = SwingUtilities.convertRectangle(heading.getParent(), heading.getBounds(), this);
            titleBounds.height = Math.min(getVisibleRect().height, output.getPreferredSize().height + titleBounds.height);
            scrollRectToVisible(titleBounds);
        });
    }
    private void request(){
        if(!window.ready){status.setText("Belum terhubung.");return;}
        switch(mode){
            case "users"->window.send("USERS");
            case "history"->window.send("MY_HISTORY");
            case "chart"->{if(window.items.containsKey(chartId))window.send("PRICE_CHART|"+chartId);else status.setText("Barang sudah tidak tersedia.");}
            case "report"->report();case "favorites"->listItems(true);case "wins"->listItems(false);
        }
    }
    private void listItems(boolean wish) {
        java.util.List<String[]> rows = new ArrayList<>();
        for (ItemInfo i : window.items.values()) {
            if (wish ? window.favorites.contains(i.id) : i.status.equals("SOLD") && window.username.equals(i.leader))
                rows.add(new String[]{i.id, i.name, ItemInfo.statusText(i.status), ItemInfo.rupiah(i.price)});
        }
        table.setRows(rows, AuctionTable.Column.LOT, AuctionTable.Column.NAME, AuctionTable.Column.STATUS, AuctionTable.Column.PRICE);
        status.setText(wish && rows.isEmpty()
                ? ItemInfo.html("Pilih filter Semua di katalog, pilih barang, lalu klik Simpan favorit.", 240)
                : rows.size()+" barang");
    }
    private void report() {
        java.util.List<String[]> rows = new ArrayList<>();
        java.math.BigInteger total = java.math.BigInteger.ZERO;
        int sold = 0, unsold = 0;
        for (ItemInfo i : window.items.values()) {
            boolean won = i.status.equals("SOLD");
            rows.add(new String[]{i.id, i.name, ItemInfo.statusText(i.status), ItemInfo.rupiah(i.price),
                    Integer.toString(i.bidCount), won ? i.leaderLabel : "—"});
            if (won) { sold++; total = total.add(java.math.BigInteger.valueOf(i.price)); }
            else if (i.status.equals("UNSOLD")) unsold++;
        }
        table.setRows(rows, AuctionTable.Column.LOT, AuctionTable.Column.NAME, AuctionTable.Column.STATUS,
                AuctionTable.Column.PRICE, AuctionTable.Column.COUNT, AuctionTable.Column.WINNER);
        status.setText(ItemInfo.html("Terjual "+sold+" • Tidak terjual "+unsold+" • Nilai terjual Rp "+
                java.text.NumberFormat.getIntegerInstance(Locale.forLanguageTag("id-ID")).format(total),260));
    }

    private void updateParticipantActions() {
        int row = table.getSelectedRow();
        boolean selectedUser = window.ready && mode.equals("users") && row >= 0
                && row < table.getRowCount() && table.getColumnCount() == 5;
        boolean blocked = selectedUser && "Diblokir".equals(table.getValueAt(row, 3));
        block.setEnabled(selectedUser && !blocked);
        unblock.setEnabled(blocked);
    }

    private void showParticipants(java.util.List<String[]> participants) {
        int row = table.getSelectedRow();
        Object selectedId = row < 0 ? null : table.getValueAt(row, 0);
        table.setRows(participants, AuctionTable.Column.ACCOUNT, AuctionTable.Column.USERNAME,
                AuctionTable.Column.DISPLAY, AuctionTable.Column.STATUS, AuctionTable.Column.COUNT);
        for (int r = 0; selectedId != null && r < table.getRowCount(); r++)
            if (selectedId.equals(table.getValueAt(r, 0))) { table.setRowSelectionInterval(r, r); break; }
        updateParticipantActions();
        status.setText(participants.size()+" peserta. Pilih satu baris untuk mengelola akun.");
    }
    private void setBlocked(boolean value) {
        int row = table.getSelectedRow();
        if (!mode.equals("users") || row < 0 || !window.ready) return;
        String name = String.valueOf(table.getValueAt(row, 1));
        String id = String.valueOf(table.getValueAt(row, 0));
        String prompt = value
                ? "Blokir " + name + "? Semua bid lamanya akan didiskualifikasi.\n"
                        + "Barang yang ia menangkan beralih ke penawar sah berikutnya pada putaran yang sama.\n"
                        + "Jika tidak ada tawaran yang memenuhi harga cadangan, barang menjadi tidak terjual."
                : "Aktifkan " + name + "? Peserta dapat menawar lagi. Bid yang gugur tetap tidak sah.";
        if (JOptionPane.showConfirmDialog(window, prompt, "Manajemen akun",
                JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION)
            window.send("BLOCK_USER|" + id + "|" + (value ? 1 : 0));
    }
    private static java.util.List<String[]> parse(String raw){java.util.List<String[]> rows=new ArrayList<>();if(!raw.isEmpty())for(String r:raw.split("#"))rows.add(r.split("~",-1));return rows;}
    void message(String[] p){
        switch(p[0]){
            case "BIDDER_LABEL", "USERS_CHANGED" -> { if (mode.equals("users")) scheduleRefresh(); }
            case "ERROR","OK"->{status.setText(ItemInfo.html(p[1],260));if(p[0].equals("OK"))window.note(p[1]);}
            case "PROFILE"->{if(!admin){String value=JOptionPane.showInputDialog(window,"Nama akun yang ditampilkan untuk username "+p[1]+":",p[2]);if(value!=null&&!value.isBlank())window.send("UPDATE_PROFILE|"+ItemInfo.clean(value));}}
            case "PROFILE_UPDATED"->status.setText(ItemInfo.html("Profil diperbarui: "+p[2],240));
            case "EDIT_INFO"->{if(admin)editDialog(ItemInfo.parse(p[1]),Long.parseLong(p[2]));}
            case "USERS"->{if(mode.equals("users")) showParticipants(parse(p[1]));}
            case "MY_HISTORY"->{if(mode.equals("history")){
                var rows=parse(p[1]);
                for(int n=0;n<rows.size();n++){
                    String[] r=rows.get(n);
                    if(r.length==6){r=Arrays.copyOf(r,7);r[6]="1";rows.set(n,r);}
                    r[3]=ItemInfo.rupiah(Long.parseLong(r[3]));r[4]=ItemInfo.statusText(r[4]);
                }
                table.setRows(rows, AuctionTable.Column.LOT, AuctionTable.Column.NAME, AuctionTable.Column.TIME,
                        AuctionTable.Column.AMOUNT, AuctionTable.Column.STATUS, AuctionTable.Column.RESULT, AuctionTable.Column.ROUND);
                status.setText(rows.size()+" penawaran terbaru");
            }}
            case "PRICE_CHART"->{if(mode.equals("chart")&&chartId.equals(p[1])){
                var rows=parse(p[2]);java.util.List<PriceChart.Point> points=new ArrayList<>();
                for(String[] r:rows){points.add(new PriceChart.Point(Integer.parseInt(r[0]),Long.parseLong(r[2])));r[2]=ItemInfo.rupiah(Long.parseLong(r[2]));}
                graph.setData(points);
                table.setRows(rows, AuctionTable.Column.SEQUENCE, AuctionTable.Column.TIME, AuctionTable.Column.PRICE);
                status.setText("Grafik menampilkan hingga 500 penawaran sah terbaru.");
            }}
        }
    }
    private void editDialog(ItemInfo i,long reserve){
        JTextField name=new JTextField(i.name),cat=new JTextField(i.category),cond=new JTextField(i.condition),start=new JTextField(""+i.startPrice),inc=new JTextField(""+i.increment),res=new JTextField(""+reserve),duration=new JTextField(""+i.durationSeconds),schedule=new JTextField(i.scheduledAt>0?date(i.scheduledAt):""),windowSec=new JTextField(""+i.extendWindow),ext=new JTextField(""+i.extendSeconds);
        JTextArea desc=new JTextArea(i.description,3,24);desc.setLineWrap(true);desc.setWrapStyleWord(true);
        JPanel form=new JPanel(new GridBagLayout());String[] labels={"Nama","Kategori","Kondisi","Harga awal (Rp)","Kenaikan (Rp)","Harga cadangan (0 = tanpa)","Durasi (10–3600 detik)",SCHEDULE_LABEL,"Ambang anti-sniping (detik)","Tambahan waktu (detik; 0/0 = nonaktif)","Deskripsi"};JComponent[] fields={name,cat,cond,start,inc,res,duration,schedule,windowSec,ext,new JScrollPane(desc)};
        for(int n=0;n<labels.length;n++){GridBagConstraints g=new GridBagConstraints();g.gridx=0;g.gridy=n*2;g.anchor=GridBagConstraints.WEST;g.insets=new Insets(4,4,2,4);JLabel label=new JLabel(labels[n]);label.setLabelFor(fields[n]);form.add(label,g);g.gridy++;g.fill=GridBagConstraints.HORIZONTAL;g.weightx=1;form.add(fields[n],g);}
        String[] photo={"KEEP"};JLabel photoState=new JLabel("Foto lama dipertahankan");
        JButton choosePhoto=AuctionWindow.button("Ganti foto…",()->{}),removePhoto=AuctionWindow.button("Hapus foto",()->{photo[0]="";photoState.setText("Foto akan dihapus");});
        choosePhoto.addActionListener(e->{JFileChooser fc=new JFileChooser();if(fc.showOpenDialog(window)==JFileChooser.APPROVE_OPTION){try{photo[0]=ImageUtil.fileToBase64(fc.getSelectedFile());photoState.setText("Foto baru siap");}catch(Exception ex){JOptionPane.showMessageDialog(window,"Foto gagal dimuat: "+ex.getMessage());}}});
        JPanel photoTools=new JPanel(new GridLayout(0,2,4,4));photoTools.add(choosePhoto);photoTools.add(removePhoto);
        GridBagConstraints pg=new GridBagConstraints();pg.gridx=0;pg.gridy=labels.length*2;pg.fill=GridBagConstraints.HORIZONTAL;pg.weightx=1;form.add(photoState,pg);pg.gridy++;form.add(photoTools,pg);
        JScrollPane scroll=new JScrollPane(form);scroll.setPreferredSize(new Dimension(405,Math.max(220,Math.min(480,window.getHeight()-150))));scroll.getVerticalScrollBar().setUnitIncrement(18);
        while(JOptionPane.showConfirmDialog(window,scroll,"Edit / jadwalkan "+i.id,JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION){
            try{long when=parseSchedule(schedule.getText());if(when!=0&&when<=System.currentTimeMillis())throw new IllegalArgumentException("Jadwal harus di masa depan.");
                String payload=String.join("|","EDIT_ITEM",i.id,""+i.version,ItemInfo.clean(name.getText()),ItemInfo.clean(cat.getText()),ItemInfo.clean(cond.getText()),""+ItemInfo.parseMoney(start.getText()),""+ItemInfo.parseMoney(inc.getText()),""+ItemInfo.parseMoney(res.getText()),ItemInfo.clean(desc.getText()),""+Integer.parseInt(duration.getText().trim()),""+when,""+Integer.parseInt(windowSec.getText().trim()),""+Integer.parseInt(ext.getText().trim()),photo[0]);
                if(window.send(payload))status.setText("Menunggu konfirmasi server…");return;
            }catch(RuntimeException e){JOptionPane.showMessageDialog(window,"Periksa data: "+e.getMessage());}
        }
    }
}
