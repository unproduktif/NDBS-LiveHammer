import java.awt.*;
import java.time.*;
import java.time.format.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.border.EmptyBorder;

/** Feature workspace sharing the active auction session. No direct DB access from clients. */
final class AuctionExtras extends JPanel implements Scrollable {
    public Dimension getPreferredScrollableViewportSize(){return getPreferredSize();}
    public int getScrollableUnitIncrement(Rectangle r,int o,int d){return 18;}
    public int getScrollableBlockIncrement(Rectangle r,int o,int d){return Math.max(18,r.height-18);}
    public boolean getScrollableTracksViewportWidth(){return true;}
    public boolean getScrollableTracksViewportHeight(){return getParent() instanceof JViewport v && v.getHeight()>=getPreferredSize().height;}
    @Override public Dimension getPreferredSize(){return new Dimension(320,"chart".equals(mode)?650:500);}
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm").withResolverStyle(ResolverStyle.STRICT);
    static String date(long t){return DATE.format(Instant.ofEpochMilli(t).atZone(ZoneId.systemDefault()));}
    private final AuctionWindow window;
    private final boolean admin;
    private final JLabel selected=new JLabel("Pilih barang pada katalog"), status=new JLabel(" "), heading=AuctionWindow.label("Fitur tambahan",16);
    private final JButton edit,remove,favorite,chart,block,unblock,refresh;
    private final JTable table=new JTable();
    private final JPanel output=new JPanel(new BorderLayout(0,6));
    private final PriceChart graph=new PriceChart();
    private final DefaultListModel<String> notifications=new DefaultListModel<>();
    private final JList<String> notificationList=new JList<>(notifications);
    private String mode="", chartId="";
    private final javax.swing.Timer sync;

    AuctionExtras(AuctionWindow w,boolean admin,Runnable export){
        super(new BorderLayout(0,8));this.window=w;this.admin=admin;
        setBackground(LiveHammerStyle.PAPER);setBorder(new EmptyBorder(12,12,12,12));
        JPanel header=LiveHammerStyle.surface(new BorderLayout(0,6),10);
        header.add(AuctionWindow.label(admin?"Pusat pengelolaan":"Aktivitas saya",19),BorderLayout.NORTH);
        selected.setForeground(LiveHammerStyle.MUTED);header.add(selected);
        JPanel menu=new JPanel(new GridLayout(0,2,6,6));menu.setOpaque(false);
        edit=AuctionWindow.button("Edit / Jadwal",()->withItem(i->w.send("EDIT_INFO|"+i.id)));
        remove=AuctionWindow.button("Hapus barang",()->withItem(i->{if(JOptionPane.showConfirmDialog(w,"Hapus "+i.name+" dari katalog?","Konfirmasi hapus",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION)w.send("REMOVE_ITEM|"+i.id+"|"+i.version);}));
        favorite=AuctionWindow.button("Tambah wishlist",()->withItem(i->w.send("FAVORITE|"+i.id+"|"+(w.favorites.contains(i.id)?0:1))));
        chart=AuctionWindow.button("Grafik harga",()->withItem(i->{chartId=i.id;showMode("chart","Grafik harga — "+i.name);request();}));
        if(admin){menu.add(edit);menu.add(remove);menu.add(AuctionWindow.button("Manajemen pengguna",()->{showMode("users","Manajemen pengguna");request();}));menu.add(AuctionWindow.button("Laporan lelang",()->{showMode("report","Laporan pelelangan");report();}));menu.add(AuctionWindow.button("Ekspor CSV",export));}
        else {menu.add(favorite);menu.add(AuctionWindow.button("Lihat wishlist",()->{w.filter.setSelectedItem("Wishlist");showMode("favorites","Wishlist saya");listItems(true);}));menu.add(AuctionWindow.button("Riwayat pribadi",()->{showMode("history","500 penawaran pribadi terbaru");request();}));menu.add(AuctionWindow.button("Barang dimenangkan",()->{w.filter.setSelectedItem("Saya Menang");showMode("wins","Barang yang saya menangkan");listItems(false);}));}
        if(!admin)menu.add(AuctionWindow.button("Profil akun",()->{if(window.ready)window.send("PROFILE");}));
        menu.add(chart);menu.add(AuctionWindow.button("Notifikasi",()->showMode("notices","Notifikasi sesi ini")));
        header.add(menu,BorderLayout.SOUTH);add(header,BorderLayout.NORTH);
        JPanel section=LiveHammerStyle.surface(new BorderLayout(0,8),10);
        JPanel bar=new JPanel(new BorderLayout(4,4));bar.setOpaque(false);bar.add(heading);
        refresh=AuctionWindow.button("Muat ulang",this::request);bar.add(refresh,BorderLayout.EAST);section.add(bar,BorderLayout.NORTH);
        section.add(output);
        JPanel controls=new JPanel(new GridLayout(0,2,6,5));controls.setOpaque(false);
        block=AuctionWindow.button("Blokir akun",()->setBlocked(true));unblock=AuctionWindow.button("Aktifkan akun",()->setBlocked(false));controls.add(block);controls.add(unblock);
        JPanel foot=new JPanel(new BorderLayout(0,5));foot.setOpaque(false);foot.add(controls,BorderLayout.NORTH);status.setForeground(LiveHammerStyle.MUTED);foot.add(status);section.add(foot,BorderLayout.SOUTH);
        block.setVisible(false);unblock.setVisible(false);add(section);
        sync=new javax.swing.Timer(300, e->{if(isShowing()&&window.ready){if(mode.equals("chart")||mode.equals("history"))request();}});sync.setRepeats(false);
        showMode("", "Pilih fitur di atas");selection();
    }
    private void withItem(java.util.function.Consumer<ItemInfo> task){ItemInfo i=window.current();if(window.ready&&i!=null)task.accept(i);else status.setText("Pilih barang dan pastikan koneksi aktif.");}
    void selection(){
        ItemInfo i=window.current();boolean ok=window.ready&&i!=null;
        selected.setText(i==null?"Pilih barang di katalog":ItemInfo.html(i.id+" • "+i.name,250));
        edit.setEnabled(ok&&i.status.equals("UPCOMING"));remove.setEnabled(edit.isEnabled());chart.setEnabled(ok);favorite.setEnabled(ok);
        favorite.setText(ok&&window.favorites.contains(i.id)?"Hapus wishlist":"Tambah wishlist");
        refresh.setEnabled(window.ready);block.setEnabled(window.ready);unblock.setEnabled(window.ready);
        if(mode.equals("favorites"))listItems(true);else if(mode.equals("wins"))listItems(false);
    }
    void offline(){selection();status.setText("Koneksi terputus • data terakhir");sync.stop();}
    void reset(){notifications.clear();chartId="";showMode("","Pilih fitur di atas");}
    void notification(String text){notifications.add(0,LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))+"  "+text);while(notifications.size()>200)notifications.remove(200);status.setText(ItemInfo.html(text,240));}
    void changed(){selection();if(mode.equals("report"))report();if(mode.equals("chart")||mode.equals("history"))sync.restart();}
    private void showMode(String next,String title){
        mode=next;heading.setText(ItemInfo.html(title,220));status.setText(" ");output.removeAll();block.setVisible(next.equals("users"));unblock.setVisible(next.equals("users"));
        if(next.equals("chart")){graph.setData(java.util.List.of());output.add(graph);JScrollPane prices=new JScrollPane(table);prices.setPreferredSize(new Dimension(260,145));output.add(prices,BorderLayout.SOUTH);table.setPreferredScrollableViewportSize(new Dimension(260,105));}
        else if(next.equals("notices")){output.add(new JScrollPane(notificationList));}
        else if(next.isEmpty()){JTextArea help=new JTextArea("Pilih barang di katalog untuk edit, jadwal, wishlist, atau grafik harga. Gunakan menu untuk melihat data akun dan aktivitas.");help.setEditable(false);help.setLineWrap(true);help.setWrapStyleWord(true);help.setOpaque(false);output.add(help,BorderLayout.NORTH);}
        else {output.add(new JScrollPane(table));}
        setRows(new String[]{"Data"},java.util.List.of());revalidate();output.revalidate();output.repaint();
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
    private void setRows(String[] cols,java.util.List<String[]> rows){
        DefaultTableModel model=new DefaultTableModel(cols,0){public boolean isCellEditable(int r,int c){return false;}};
        for(String[] row:rows)model.addRow(row);table.setModel(model);LiveHammerStyle.table(table);table.setAutoResizeMode(JTable.AUTO_RESIZE_OFF);table.setAutoCreateRowSorter(true);
        for(int i=0;i<cols.length;i++){int width=Math.max(75,cols[i].length()*8+22);for(String[] row:rows)if(i<row.length)width=Math.max(width,table.getFontMetrics(table.getFont()).stringWidth(row[i])+22);table.getColumnModel().getColumn(i).setPreferredWidth(Math.min(300,width));}
    }
    private void listItems(boolean wish){java.util.List<String[]> rows=new ArrayList<>();for(ItemInfo i:window.items.values())if(wish?window.favorites.contains(i.id):i.status.equals("SOLD")&&window.username.equals(i.leader))rows.add(new String[]{i.id,i.name,ItemInfo.statusText(i.status),ItemInfo.rupiah(i.price)});setRows(new String[]{"ID","Nama barang","Status","Harga"},rows);status.setText(rows.size()+" barang");}
    private void report(){java.util.List<String[]> rows=new ArrayList<>();java.math.BigInteger total=java.math.BigInteger.ZERO;int sold=0,unsold=0;for(ItemInfo i:window.items.values()){rows.add(new String[]{i.id,i.name,ItemInfo.statusText(i.status),ItemInfo.rupiah(i.price),""+i.bidCount,i.status.equals("SOLD")?i.leaderLabel:"—"});if(i.status.equals("SOLD")){sold++;total=total.add(java.math.BigInteger.valueOf(i.price));}else if(i.status.equals("UNSOLD"))unsold++;}setRows(new String[]{"ID","Nama barang","Status","Harga","Bid","Pemenang"},rows);status.setText(ItemInfo.html("Terjual "+sold+" • Tidak terjual "+unsold+" • Nilai terjual Rp "+java.text.NumberFormat.getIntegerInstance(Locale.forLanguageTag("id-ID")).format(total),260));}
    private void setBlocked(boolean value){int r=table.getSelectedRow();if(!mode.equals("users")||r<0||!window.ready)return;String id=String.valueOf(table.getValueAt(r,0)), name=String.valueOf(table.getValueAt(r,1));if(JOptionPane.showConfirmDialog(window,(value?"Blokir ":"Aktifkan ")+name+"? Riwayat lelang tetap disimpan.","Manajemen akun",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION)window.send("BLOCK_USER|"+id+"|"+(value?1:0));}
    private static java.util.List<String[]> parse(String raw){java.util.List<String[]> rows=new ArrayList<>();if(!raw.isEmpty())for(String r:raw.split("#"))rows.add(r.split("~",-1));return rows;}
    void message(String[] p){
        switch(p[0]){
            case "ERROR","OK"->{status.setText(ItemInfo.html(p[1],260));if(p[0].equals("OK"))window.note(p[1]);}
            case "PROFILE"->{if(!admin){String value=JOptionPane.showInputDialog(window,"Nama tampilan untuk akun "+p[1]+":",p[2]);if(value!=null&&!value.isBlank())window.send("UPDATE_PROFILE|"+ItemInfo.clean(value));}}
            case "PROFILE_UPDATED"->status.setText(ItemInfo.html("Profil diperbarui: "+p[2],240));
            case "EDIT_INFO"->{if(admin)editDialog(ItemInfo.parse(p[1]),Long.parseLong(p[2]));}
            case "USERS"->{if(mode.equals("users")){var rows=parse(p[1]);setRows(new String[]{"ID","Username","Nama tampilan","Status","Jumlah bid"},rows);status.setText(rows.size()+" akun peserta");}}
            case "MY_HISTORY"->{if(mode.equals("history")){var rows=parse(p[1]);for(String[] r:rows){r[3]=ItemInfo.rupiah(Long.parseLong(r[3]));r[4]=ItemInfo.statusText(r[4]);}setRows(new String[]{"ID","Nama barang","Waktu server","Penawaran saya","Status lelang","Hasil saat ini"},rows);status.setText(rows.size()+" penawaran terbaru");}}
            case "PRICE_CHART"->{if(mode.equals("chart")&&chartId.equals(p[1])){var rows=parse(p[2]);java.util.List<PriceChart.Point> points=new ArrayList<>();for(String[] r:rows){points.add(new PriceChart.Point(Integer.parseInt(r[0]),Long.parseLong(r[2])));r[2]=ItemInfo.rupiah(Long.parseLong(r[2]));}graph.setData(points);setRows(new String[]{"Bid ke","Waktu server","Harga"},rows);status.setText("Maks. 500 bid terakhir • berdasarkan urutan bid");}}
        }
    }
    private void editDialog(ItemInfo i,long reserve){
        JTextField name=new JTextField(i.name),cat=new JTextField(i.category),cond=new JTextField(i.condition),start=new JTextField(""+i.startPrice),inc=new JTextField(""+i.increment),res=new JTextField(""+reserve),duration=new JTextField(""+i.durationSeconds),schedule=new JTextField(i.scheduledAt>0?date(i.scheduledAt):""),windowSec=new JTextField(""+i.extendWindow),ext=new JTextField(""+i.extendSeconds);
        JTextArea desc=new JTextArea(i.description,3,24);desc.setLineWrap(true);desc.setWrapStyleWord(true);
        JPanel form=new JPanel(new GridBagLayout());String[] labels={"Nama","Kategori","Kondisi","Harga awal (Rp)","Kenaikan (Rp)","Harga cadangan (0 = tanpa)","Durasi (10–3600 detik)","Jadwal lokal (yyyy-MM-dd HH:mm; kosong = manual)","Ambang anti-sniping (detik)","Tambahan waktu (detik; 0/0 = nonaktif)","Deskripsi"};JComponent[] fields={name,cat,cond,start,inc,res,duration,schedule,windowSec,ext,new JScrollPane(desc)};
        for(int n=0;n<labels.length;n++){GridBagConstraints g=new GridBagConstraints();g.gridx=0;g.gridy=n*2;g.anchor=GridBagConstraints.WEST;g.insets=new Insets(4,4,2,4);form.add(new JLabel(labels[n]),g);g.gridy++;g.fill=GridBagConstraints.HORIZONTAL;g.weightx=1;form.add(fields[n],g);}
        String[] photo={"KEEP"};JLabel photoState=new JLabel("Foto lama dipertahankan");
        JButton choosePhoto=AuctionWindow.button("Ganti foto…",()->{}),removePhoto=AuctionWindow.button("Hapus foto",()->{photo[0]="";photoState.setText("Foto akan dihapus");});
        choosePhoto.addActionListener(e->{JFileChooser fc=new JFileChooser();if(fc.showOpenDialog(window)==JFileChooser.APPROVE_OPTION){try{photo[0]=ImageUtil.fileToBase64(fc.getSelectedFile());photoState.setText("Foto baru siap");}catch(Exception ex){JOptionPane.showMessageDialog(window,"Foto gagal dimuat: "+ex.getMessage());}}});
        JPanel photoTools=new JPanel(new GridLayout(0,2,4,4));photoTools.add(choosePhoto);photoTools.add(removePhoto);
        GridBagConstraints pg=new GridBagConstraints();pg.gridx=0;pg.gridy=labels.length*2;pg.fill=GridBagConstraints.HORIZONTAL;pg.weightx=1;form.add(photoState,pg);pg.gridy++;form.add(photoTools,pg);
        JScrollPane scroll=new JScrollPane(form);scroll.setPreferredSize(new Dimension(405,Math.max(220,Math.min(480,window.getHeight()-150))));scroll.getVerticalScrollBar().setUnitIncrement(18);
        while(JOptionPane.showConfirmDialog(window,scroll,"Edit / jadwalkan "+i.id,JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION){
            try{long when=schedule.getText().isBlank()?0:LocalDateTime.parse(schedule.getText().trim(),DATE).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli();if(when!=0&&when<=System.currentTimeMillis())throw new IllegalArgumentException("Jadwal harus di masa depan.");
                String payload=String.join("|","EDIT_ITEM",i.id,""+i.version,ItemInfo.clean(name.getText()),ItemInfo.clean(cat.getText()),ItemInfo.clean(cond.getText()),""+ItemInfo.parseMoney(start.getText()),""+ItemInfo.parseMoney(inc.getText()),""+ItemInfo.parseMoney(res.getText()),ItemInfo.clean(desc.getText()),""+Integer.parseInt(duration.getText().trim()),""+when,""+Integer.parseInt(windowSec.getText().trim()),""+Integer.parseInt(ext.getText().trim()),photo[0]);
                if(window.send(payload))status.setText("Menunggu konfirmasi server…");return;
            }catch(RuntimeException e){JOptionPane.showMessageDialog(window,"Periksa data: "+e.getMessage());}
        }
    }
}
