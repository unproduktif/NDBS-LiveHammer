import java.awt.*;
import java.awt.image.BufferedImage;

import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Form masuk dan daftar bersama untuk jendela pelelang dan penawar. */
final class EntryPanel extends JPanel {
    final JTextField host = new JTextField("127.0.0.1"),
            account = new JTextField(),
            display = new JTextField();
    final JPasswordField password = new JPasswordField();
    final JButton submit = new JButton(),
            alternative = new JButton(),
            change = new JButton("Ganti akun");
    private final JLabel title = AuctionWindow.label("", 24), feedback = new JLabel(" ");
    private final JLabel displayLabel = new JLabel("Nama tampilan");
    private final boolean admin;
    private boolean register;

    interface Handler {
        void connect(String host, String name, String password, String display);
    }

    EntryPanel(boolean admin, Handler handler, Runnable cancel) {
        super(new GridBagLayout());
        this.admin = admin;
        JPanel left = new JPanel(new BorderLayout());
        left.setBackground(LiveHammerStyle.INK);
        left.setBorder(new EmptyBorder(20, 24, 20, 24));
        JLabel role = AuctionWindow.label(admin ? "Meja pelelang" : "Ruang penawar", 28);
        role.setForeground(Color.WHITE);
        left.add(role, BorderLayout.NORTH);
        BufferedImage graphic = LiveHammerStyle.asset("images/papan-lelang.png");
        left.add(
                new JComponent() {
                    @Override
                    protected void paintComponent(Graphics graphics) {
                        if (graphic == null) return;
                        Graphics2D g = (Graphics2D) graphics.create();
                        ImageUtil.hints(g);
                        double scale =
                                Math.min(
                                        getWidth() / (double) graphic.getWidth(),
                                        getHeight() / (double) graphic.getHeight());
                        int w = (int) (graphic.getWidth() * scale),
                                h = (int) (graphic.getHeight() * scale);
                        g.drawImage(
                                graphic, (getWidth() - w) / 2, (getHeight() - h) / 2, w, h, null);
                        g.dispose();
                    }
                });
        JLabel help =
                new JLabel(
                        admin
                                ? "Buka dan tutup lelang per barang."
                                : "Pilih barang dan ikuti penawarannya.");
        help.setForeground(Color.WHITE);
        left.add(help, BorderLayout.SOUTH);
        GridBagConstraints shell = new GridBagConstraints();
        shell.fill = GridBagConstraints.BOTH;
        shell.weightx = .48;
        shell.weighty = 1;
        left.setPreferredSize(new Dimension(360, 320));
        add(left, shell);
        JPanel form = new JPanel();
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setBorder(new EmptyBorder(20, 24, 20, 24));
        form.setMaximumSize(new Dimension(410, 650));
        title.setAlignmentX(LEFT_ALIGNMENT);
        form.add(title);
        form.add(Box.createVerticalStrut(15));
        field(form, new JLabel("Alamat server"), host);
        if (!admin) {
            field(form, new JLabel("Nama akun"), account);
            field(form, displayLabel, display);
        }
        field(form, new JLabel("Password"), password);
        feedback.setAlignmentX(LEFT_ALIGNMENT);
        form.add(feedback);
        form.add(Box.createVerticalStrut(8));
        for (JButton b : new JButton[] {submit, alternative, change}) {
            b.setAlignmentX(LEFT_ALIGNMENT);
            form.add(b);
            form.add(Box.createVerticalStrut(5));
        }
        LiveHammerStyle.primary(submit);
        JPanel aligned = new JPanel(new GridBagLayout());
        aligned.add(form);
        JScrollPane scroll = new JScrollPane(aligned);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.setMinimumSize(new Dimension(320, 220));
        scroll.setPreferredSize(new Dimension(420, 520));
        shell.gridx = 1;
        shell.weightx = .52;
        add(scroll, shell);
        alternative.addActionListener(
                e -> {
                    register = !register;
                    password.setText("");
                    mode();
                });
        change.addActionListener(
                e -> {
                    cancel.run();
                    register = false;
                    password.setText("");
                    mode();
                    account.selectAll();
                    account.requestFocusInWindow();
                });
        submit.addActionListener(
                e -> {
                    String address = host.getText().trim(),
                            name = admin ? "ADMIN" : account.getText().trim();
                    String shown = display.getText().trim(),
                            pass = new String(password.getPassword());
                    if (address.isBlank() || name.isBlank() || pass.isEmpty()) {
                        result("Lengkapi alamat, akun, dan password yang ditampilkan.", true);
                        return;
                    }
                    if (!ItemInfo.clean(name).equals(name)
                            || register
                                    && (shown.isBlank() || !ItemInfo.clean(shown).equals(shown))) {
                        result("Periksa nama. Pemisah | ; # dan ~ tidak dapat digunakan.", true);
                        return;
                    }
                    if (register
                            && (!name.matches("[A-Za-z0-9][A-Za-z0-9._-]{2,31}")
                                    || pass.length() < 6
                                    || pass.length() > 128)) {
                        result(
                                "Nama akun: 3–32 huruf, angka, titik, _ atau -. Password: 6–128"
                                    + " karakter.",
                                true);
                        return;
                    }
                    pending(true);
                    handler.connect(address, name, pass, register ? shown : null);
                });
        mode();
    }

    private static void field(JPanel form, JLabel label, JTextField field) {
        label.setLabelFor(field);
        label.setAlignmentX(LEFT_ALIGNMENT);
        form.add(label);
        field.setColumns(21);
        field.setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
        field.setAlignmentX(LEFT_ALIGNMENT);
        form.add(field);
        form.add(Box.createVerticalStrut(8));
    }

    private void mode() {
        title.setText(
                register
                        ? "Daftar peserta"
                        : admin ? "Masuk sebagai pelelang" : "Masuk sebagai penawar");
        submit.setText(register ? "Daftar peserta" : "Masuk");
        alternative.setText(
                register ? "Sudah punya akun? Masuk" : "Belum punya akun? Daftar peserta");
        alternative.setVisible(!admin);
        display.setVisible(register);
        displayLabel.setVisible(register);
        change.setVisible(false);
        pending(false);
        feedback.setText(" ");
        revalidate();
        repaint();
    }

    void pending(boolean busy) {
        for (JComponent c :
                new JComponent[] {submit, alternative, host, account, display, password})
            c.setEnabled(!busy);
        if (busy) {
            change.setVisible(true);
            change.setText("Batalkan");
            feedback.setForeground(LiveHammerStyle.INK);
            feedback.setText("Menghubungi server…");
        }
    }

    void result(String text, boolean error) {
        pending(false);
        change.setVisible(false);
        feedback.setForeground(error ? LiveHammerStyle.RED : LiveHammerStyle.GREEN);
        feedback.setText(ItemInfo.html(text, 235));
    }

    void failed(String text, boolean busy) {
        result(text, true);
        submit.setText("Coba lagi");
        change.setText("Ganti akun");
        change.setVisible(busy && !admin);
        password.selectAll();
        password.requestFocusInWindow();
    }

    void registered() {
        register = false;
        password.setText("");
        mode();
        result("Akun berhasil dibuat. Masukkan password untuk masuk.", false);
        password.requestFocusInWindow();
    }
}
