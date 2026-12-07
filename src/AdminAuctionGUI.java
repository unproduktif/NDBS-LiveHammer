import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.UUID;
import java.util.concurrent.Callable;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.filechooser.FileNameExtensionFilter;

public final class AdminAuctionGUI extends AuctionWindow {
    private final JButton start = button("Buka lelang", this::startItem),
            close = button("Tutup lelang", this::hammer);
    private final JTextField name = new JTextField(),
            price = new JTextField("500000"),
            increment = new JTextField("50000"),
            reserve = new JTextField("0"),
            duration = new JTextField("45"), schedule = new JTextField();
    private final JComboBox<String> category =
            new JComboBox<>(
                    new String[] {
                        "Elektronik", "Fashion", "Koleksi", "Otomotif", "Perabot", "Lainnya"
                    });
    private final JComboBox<String> condition =
            new JComboBox<>(
                    new String[] {
                        "Baru (Segel)",
                        "Bekas - Seperti Baru",
                        "Bekas - Baik",
                        "Bekas - Layak Pakai"
                    });
    private final JTextArea description = new JTextArea(3, 18);
    private final JPanel form = new JPanel(new GridBagLayout());
    private final JButton add = button("Tambah ke katalog", this::submit);
    private final JButton choosePhoto = button("Pilih foto…", this::pick),
            photoUrl = button("URL…", this::url),
            clearPhoto = button("Hapus", this::resetPhoto);
    private final PhotoPanel preview = new PhotoPanel();
    private final JLabel photoStatus = new JLabel("Foto opsional • maksimum 8 MB");
    private String photo = "";
    private String lastSubmission = "", requestId = "";
    private boolean uploading, submitting;

    public AdminAuctionGUI(String host, String pass) {
        super(host, "ADMIN-PELELANG", pass, true);
        LiveHammerStyle.primary(start);
        LiveHammerStyle.primary(add);
        close.setForeground(LiveHammerStyle.RED);
        actions.setLayout(new GridLayout(1,2,6,0));
        actions.add(start);
        actions.add(close);
        form.setBackground(Color.WHITE);
        form.setBorder(new EmptyBorder(14, 16, 14, 16));
        description.setLineWrap(true);
        description.setWrapStyleWord(true);
        int r = 0;
        section(r++, "Identitas barang");
        row(r++, "Nama", name);
        row(r++, "Kategori", category);
        row(r++, "Kondisi", condition);
        row(r++, "Deskripsi", new JScrollPane(description));
        section(r++, "Ketentuan lelang");
        row(r++, "Harga awal (Rp)", price);
        row(r++, "Kenaikan minimum (Rp)", increment);
        row(r++, "Cadangan (0 = tanpa)", reserve);
        row(r++, "Durasi (detik)", duration);
        row(r++, AuctionExtras.SCHEDULE_LABEL, schedule);
        section(r++, "Dokumentasi");
        preview.setPreferredSize(new Dimension(180, 100));
        row(r++, "Foto", preview);
        JPanel choices = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        choices.setOpaque(false);
        choosePhoto.setIcon(LiveHammerStyle.icon("image"));
        choices.add(choosePhoto);
        choices.add(photoUrl);
        choices.add(clearPhoto);
        row(r++, "Sumber", choices);
        row(r++, "", photoStatus);
        row(r, "", add);
        JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.add(form, BorderLayout.NORTH);
        wrapper.setBackground(Color.WHITE);
        JPanel formPage=new JPanel(new BorderLayout(0,8));formPage.setBackground(Color.WHITE);formPage.setBorder(new EmptyBorder(12,12,12,12));
        JPanel formHeader=new JPanel(new BorderLayout(0,4));formHeader.setOpaque(false);formHeader.setBorder(new EmptyBorder(4,16,0,16));formHeader.add(LiveHammerStyle.headline("Tambah barang",24),BorderLayout.NORTH);formHeader.add(LiveHammerStyle.muted("Barang dapat dibuka untuk penawaran setelah disimpan."),BorderLayout.SOUTH);formPage.add(formHeader,BorderLayout.NORTH);formPage.add(wrapper);
        JScrollPane formScroll=new JScrollPane(formPage);LiveHammerStyle.scroll(formScroll);tabs.addTab("Tambah barang",LiveHammerStyle.icon("plus-circle"),formScroll);
        resetPhoto();
        installExtras(true,this::export);
    }

    private void section(int r, String title) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridx=0; g.gridy=r*2; g.weightx=1; g.fill=GridBagConstraints.HORIZONTAL;
        g.insets=new Insets(10,2,4,2);
        JLabel heading = LiveHammerStyle.headline(title, 16);
        heading.setForeground(LiveHammerStyle.ACCENT);
        heading.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0,0,1,0,LiveHammerStyle.LINE),new EmptyBorder(0,0,5,0)));
        form.add(heading,g);
    }

    private void row(int r, String label, JComponent c) {
        GridBagConstraints g = new GridBagConstraints();
        g.gridy = r;
        g.gridx = 0;
        g.anchor = GridBagConstraints.WEST;
        g.gridy = r*2;
        g.insets = new Insets(5, 2, 3, 2);
        JLabel caption = new JLabel(label);
        caption.setLabelFor(c);
        form.add(caption, g);
        g.gridy = r*2+1;
        g.weightx = 1;
        g.fill = GridBagConstraints.HORIZONTAL;
        form.add(c, g);
    }

    private void resetPhoto() {
        photo = "";
        preview.setImage(null);
        photoStatus.setText("Foto opsional • maksimum 8 MB");
        clearPhoto.setEnabled(false);
    }

    private void pick() {
        if (uploading || submitting) return;
        JFileChooser fc = new JFileChooser();
        fc.setFileFilter(
                new FileNameExtensionFilter("Foto JPG / PNG / GIF", "jpg", "jpeg", "png", "gif"));
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File file = fc.getSelectedFile();
            loadPhoto(() -> ImageUtil.fileToBase64(file));
        }
    }

    private void url() {
        if (uploading || submitting) return;
        String address = JOptionPane.showInputDialog(this, "URL foto HTTP atau HTTPS:");
        if (address != null && !address.isBlank())
            loadPhoto(() -> ImageUtil.urlToBase64(address.trim()));
    }

    private void loadPhoto(Callable<String> source) {
        uploading = true;
        photoStatus.setText("Memuat foto…");
        refreshActions();
        new SwingWorker<BufferedImage, Void>() {
            String result;

            protected BufferedImage doInBackground() throws Exception {
                result = source.call();
                return ImageUtil.base64ToImage(result);
            }

            protected void done() {
                try {
                    preview.setImage(get());
                    photo = result;
                    photoStatus.setText("Foto siap • " + photo.length() * 3 / 4096 + " KB");
                } catch (Exception e) {
                    photoStatus.setText("Gagal memuat • foto sebelumnya dipertahankan");
                    note("Foto: " + e.getMessage());
                }
                uploading = false;
                refreshActions();
            }
        }.execute();
    }

    private void startItem() {
        ItemInfo i = current();
        if (i == null) return;
        if (!i.canReopen()) send("START_ITEM|" + i.id);
        else if (JOptionPane.showConfirmDialog(this, "Buka putaran baru untuk " + i.name + " dari "
                + ItemInfo.rupiah(i.startPrice) + " selama " + i.durationSeconds + " detik?",
                "Buka lelang kembali", JOptionPane.YES_NO_OPTION) == JOptionPane.YES_OPTION)
            send("REOPEN_ITEM|" + i.id + "|" + i.version);
    }

    private void hammer() {
        ItemInfo i = current();
        if (i == null) return;
        if (JOptionPane.showConfirmDialog(
                        this,
                        "Tutup " + i.id + " — " + i.name + "?",
                        "Tutup lelang",
                        JOptionPane.YES_NO_OPTION)
                == JOptionPane.YES_OPTION) send("CLOSE_ITEM|" + i.id + "|" + i.round);
    }

    private void submit() {
        try {
            String n = ItemInfo.clean(name.getText()), desc = ItemInfo.clean(description.getText());
            long p = ItemInfo.parseMoney(price.getText()),
                    inc = ItemInfo.parseMoney(increment.getText()),
                    res = ItemInfo.parseMoney(reserve.getText());
            int dur = Integer.parseInt(duration.getText().trim());
            if (n.isEmpty()
                    || n.length() > 120
                    || desc.length() > 1500
                    || p == 0
                    || inc == 0
                    || res != 0 && res < p
                    || dur < 10
                    || dur > 3600)
                throw new IllegalArgumentException(
                        "Periksa nama, harga, cadangan, deskripsi, atau durasi (10–3600 detik).");
            String payload =
                    String.join(
                            "|",
                            "ADD_ITEM",
                            n,
                            "" + category.getSelectedItem(),
                            "" + condition.getSelectedItem(),
                            "" + p,
                            "" + inc,
                            "" + res,
                            "" + dur,
                            desc,
                            photo);
            long when = AuctionExtras.parseSchedule(schedule.getText());
            if (when != 0) payload += "|" + when;
            if (!payload.equals(lastSubmission)) {
                if (when != 0 && when <= System.currentTimeMillis())
                    throw new IllegalArgumentException("Jadwal harus di masa depan.");
                requestId = UUID.randomUUID().toString();
                lastSubmission = payload;
            }
            submitting = send(payload + "|" + requestId);
            lockForm();
        } catch (IllegalArgumentException e) {
            JOptionPane.showMessageDialog(this, "Data belum valid: " + e.getMessage());
        }
    }

    private void lockForm() {
        for (JComponent c :
                new JComponent[] {
                     name, category, condition, description, price, increment, reserve, duration, schedule
                }) c.setEnabled(!submitting);
        refreshActions();
    }

    void refreshActions() {
        ItemInfo i = current();
        start.setText(i != null && i.canReopen() ? "Buka lelang kembali" : "Buka lelang");
        start.setEnabled(ready && i != null && ("UPCOMING".equals(i.status) || i.canReopen()));
        close.setEnabled(ready && i != null && i.isLive() && seconds(i) > 0);
        add.setEnabled(ready && !submitting && !uploading);
        choosePhoto.setEnabled(!submitting && !uploading);
        photoUrl.setEnabled(choosePhoto.isEnabled());
        clearPhoto.setEnabled(choosePhoto.isEnabled() && !photo.isEmpty());
    }

    void extra(String[] p) {
        if ("ADDED".equals(p[0])) {
            lastSubmission = "";
            requestId = "";
            name.setText("");
            description.setText("");
            schedule.setText("");
            resetPhoto();
            note("Barang " + p[1] + " tersimpan.");
            tabs.setSelectedIndex(0);
        } else if (!"ERROR".equals(p[0]) && !"OFFLINE".equals(p[0])) return;
        if (submitting && "OFFLINE".equals(p[0]))
            note("Konfirmasi terputus. Periksa katalog sebelum mengirim ulang.");
        submitting = false;
        lockForm();
    }

    private static String csv(String s) {
        if (s.matches("(?s)^\\s*[=+@\\-].*")) s = "'" + s;
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }

    String catalogCsv() {
        StringBuilder data =
                new StringBuilder("\uFEFFID,Nama,Status,Harga saat ini,Jumlah bid,Pemenang\r\n");
        for (ItemInfo i : items.values())
            data.append(
                            String.join(
                                    ",",
                                    csv(i.id),
                                    csv(i.name),
                                    csv(i.status),
                                    "" + i.price,
                                    "" + i.bidCount,
                                    csv("SOLD".equals(i.status) ? i.leaderLabel : "")))
                    .append("\r\n");
        return data.toString();
    }

    private void export() {
        if (!ready) {
            note("Tunggu sinkronisasi sebelum ekspor.");
            return;
        }
        Path dir = Path.of("exports").toAbsolutePath().normalize();
        try {
            Files.createDirectories(dir);
        } catch (IOException e) {
            note("Folder ekspor tidak dapat dibuat: " + e.getMessage());
            return;
        }
        JFileChooser fc = new JFileChooser(dir.toFile());
        fc.setSelectedFile(dir.resolve("hasil-lelang.csv").toFile());
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;
        Path dest = fc.getSelectedFile().toPath();
        if (Files.exists(dest)
                && JOptionPane.showConfirmDialog(
                                this,
                                "Ganti file yang sudah ada?",
                                "Ekspor",
                                JOptionPane.YES_NO_OPTION)
                        != JOptionPane.YES_OPTION) return;
        String data = catalogCsv();
        new SwingWorker<Void, Void>() {
            protected Void doInBackground() throws IOException {
                Files.writeString(dest, data, StandardCharsets.UTF_8);
                return null;
            }

            protected void done() {
                try {
                    get();
                    note("CSV tersimpan: " + dest);
                } catch (Exception e) {
                    note("Ekspor gagal: " + e.getMessage());
                }
            }
        }.execute();
    }

    public static void main(String[] args) {
        launch(() -> new AdminAuctionGUI("127.0.0.1", null));
    }
}
