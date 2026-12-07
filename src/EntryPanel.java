import java.awt.*;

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
    private final JLabel title = LiveHammerStyle.headline("", 19), feedback = new JLabel(" ");
    private final JLabel accountHint = LiveHammerStyle.muted("Harus unik. Huruf saja boleh, misalnya ayu.");
    private final JPanel displayField;
    private final JLabel passwordLabel = new JLabel("Password");
    private final boolean admin;
    private boolean register;

    interface Handler {
        void connect(String host, String name, String password, String display);
    }

    EntryPanel(boolean admin, Handler handler, Runnable cancel) {
        super(new GridBagLayout());
        this.admin = admin;
        setBackground(Color.WHITE);
        JPanel exhibit = new AuctionSlideshow();
        GridBagConstraints shell=new GridBagConstraints();shell.fill=GridBagConstraints.BOTH;shell.weighty=1;
        JPanel form=new JPanel();form.setBackground(Color.WHITE);form.setBorder(new EmptyBorder(18,16,18,16));
        form.setLayout(new BoxLayout(form,BoxLayout.Y_AXIS));
        JLabel brand = LiveHammerStyle.headline("NDBS LiveHammer:", 32);
        brand.setForeground(LiveHammerStyle.ACCENT);
        brand.setAlignmentX(LEFT_ALIGNMENT);
        form.add(brand);
        JLabel subtitle = LiveHammerStyle.headline("Aplikasi Lelang Daring Real-Time", 19);
        subtitle.setAlignmentX(LEFT_ALIGNMENT);
        form.add(subtitle);
        form.add(Box.createVerticalStrut(24));
        title.setAlignmentX(LEFT_ALIGNMENT);form.add(title);form.add(Box.createVerticalStrut(18));
        JLabel displayLabel = new JLabel("Nama akun (opsional)", LiveHammerStyle.icon("user"), SwingConstants.LEADING);
        displayField = field(displayLabel, display);
        displayField.add(LiveHammerStyle.muted("Terlihat di lelang. Boleh sama dengan peserta lain."), BorderLayout.SOUTH);
        if (!admin) {
            form.add(field(new JLabel("Username", LiveHammerStyle.icon("at-sign"), SwingConstants.LEADING), account));
            accountHint.setAlignmentX(LEFT_ALIGNMENT);
            accountHint.setBorder(new EmptyBorder(0, 0, 8, 0));
            form.add(accountHint);
            form.add(displayField);
        }
        form.add(field(passwordLabel,password));
        char mask=password.getEchoChar();JCheckBox show=new JCheckBox("Tampilkan password");show.setOpaque(false);show.setAlignmentX(LEFT_ALIGNMENT);show.addActionListener(e->password.setEchoChar(show.isSelected()?(char)0:mask));form.add(show);
        JPanel addressField = field(new JLabel("Alamat IP atau nama server"), host);
        JLabel networkHint = LiveHammerStyle.muted("Satu laptop: 127.0.0.1. Dua laptop: isi IP laptop server.");
        networkHint.setFont(networkHint.getFont().deriveFont(12f));
        addressField.add(networkHint, BorderLayout.SOUTH);
        addressField.setVisible(false);
        JButton network = AuctionWindow.button("Ubah alamat server", () -> {
            addressField.setVisible(!addressField.isVisible());
            if (addressField.isVisible()) host.requestFocusInWindow();
            revalidate();
        });
        network.setIcon(LiveHammerStyle.icon("sliders"));
        network.setAlignmentX(LEFT_ALIGNMENT);
        form.add(Box.createVerticalStrut(8));
        feedback.setAlignmentX(LEFT_ALIGNMENT);form.add(feedback);form.add(Box.createVerticalStrut(10));
        for(JButton b:new JButton[]{submit,alternative,change}){b.setAlignmentX(LEFT_ALIGNMENT);LiveHammerStyle.secondary(b);b.setMaximumSize(new Dimension(Integer.MAX_VALUE,40));form.add(b);form.add(Box.createVerticalStrut(7));}
        LiveHammerStyle.primary(submit);
        form.add(network);
        form.add(addressField);
        JPanel aligned=new JPanel(new GridBagLayout());aligned.setBackground(Color.WHITE);GridBagConstraints f=new GridBagConstraints();f.fill=GridBagConstraints.HORIZONTAL;f.insets=new Insets(8,12,8,12);aligned.add(form,f);
        JScrollPane scroll=new JScrollPane(aligned);LiveHammerStyle.scroll(scroll);scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);scroll.setMinimumSize(new Dimension(0,0));scroll.setPreferredSize(new Dimension(420,520));
        shell.gridx=0;shell.weightx=.42;add(scroll,shell);
        exhibit.setPreferredSize(new Dimension(420,420));exhibit.setMinimumSize(new Dimension());
        shell.gridx=1;shell.weightx=.58;add(exhibit,shell);
        addComponentListener(new java.awt.event.ComponentAdapter(){public void componentResized(java.awt.event.ComponentEvent e){boolean wide=getWidth()>=850;if(exhibit.isVisible()!=wide){exhibit.setVisible(wide);revalidate();}}});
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
                        result(address.isBlank() ? "Isi alamat di Ubah alamat server." : name.isBlank()
                                ? "Isi username yang digunakan untuk masuk." : "Isi password untuk melanjutkan.", true);
                        return;
                    }
                    if (!ItemInfo.clean(name).equals(name)
                            || register && !ItemInfo.clean(shown).equals(shown)) {
                        result("Periksa nama. Pemisah | ; # dan ~ tidak dapat digunakan.", true);
                        return;
                    }
                    if (register) {
                        String error = ItemInfo.usernameError(name);
                        if (error != null) { result(error, true); return; }
                        if (pass.length() < 6 || pass.length() > 128) {
                            result("Gunakan password sepanjang 6–128 karakter.", true);
                            return;
                        }
                    }
                    pending(true);
                    handler.connect(address, name, pass, register ? shown : null);
                });
        mode();
    }

    private static JPanel field(JLabel label, JTextField field) {
        label.setLabelFor(field);
        JPanel group = new JPanel(new BorderLayout(0, 4));
        group.setOpaque(false);
        group.setAlignmentX(LEFT_ALIGNMENT);
        group.setBorder(new EmptyBorder(0, 0, 8, 0));
        group.add(label, BorderLayout.NORTH);
        field.setColumns(24);
        group.add(field);
        return group;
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
        displayField.setVisible(register);
        display.setVisible(register);
        accountHint.setVisible(register);
        passwordLabel.setText(register ? "Password (minimal 6 karakter)" : "Password");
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
        feedback.setText(ItemInfo.html(text, 270));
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
        result("Akun berhasil dibuat. Masuk dengan username " + account.getText().trim() + " dan password Anda.", false);
        password.requestFocusInWindow();
    }
}
