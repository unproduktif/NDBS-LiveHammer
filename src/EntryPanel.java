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
        setBackground(LiveHammerStyle.PAPER);
        setBorder(new EmptyBorder(20,24,20,24));
        JPanel left = new JPanel(new BorderLayout(0,14)) {
            @Override protected void paintComponent(Graphics gg) {
                Graphics2D g=(Graphics2D)gg.create(); ImageUtil.hints(g);
                g.setPaint(new GradientPaint(0,0,new Color(0x111827),getWidth(),getHeight(),new Color(0x1E40AF)));
                g.fillRoundRect(0,0,getWidth(),getHeight(),26,26);g.dispose();
            }
        };
        left.setOpaque(false);left.setBorder(new EmptyBorder(30,30,30,30));
        JPanel words=new JPanel();words.setOpaque(false);words.setLayout(new BoxLayout(words,BoxLayout.Y_AXIS));
        JLabel tag=AuctionWindow.label("LIVEHAMMER  /  2.0",13);tag.setForeground(new Color(0x93C5FD));words.add(tag);
        words.add(Box.createVerticalStrut(18));
        JLabel role=AuctionWindow.label(admin?"<html>Kelola lelang<br>dengan mudah.</html>":"<html>Temukan barang.<br>Menangkan lelang.</html>",28);role.setForeground(Color.WHITE);words.add(role);
        words.add(Box.createVerticalStrut(12));
        JLabel help=new JLabel(admin?"<html>Atur barang, harga, waktu, dan hasil pelelangan dalam satu ruang kerja.</html>":"<html>Ikuti penawaran langsung dengan harga dan waktu yang tersinkronisasi.</html>");help.setForeground(new Color(0xDBEAFE));words.add(help);
        left.add(words,BorderLayout.NORTH);
        left.add(new JComponent(){
            @Override protected void paintComponent(Graphics gg){
                Graphics2D g=(Graphics2D)gg.create();ImageUtil.hints(g);
                double size=Math.min(getWidth(),getHeight())*.70;g.translate(getWidth()/2.0,getHeight()/2.0);g.scale(size/140,size/140);
                g.setColor(new Color(255,255,255,25));g.fillOval(-70,-70,140,140);
                g.rotate(-Math.PI/4);g.setColor(new Color(0xBFDBFE));g.fillRoundRect(-36,-38,72,24,10,10);g.fillRoundRect(-8,-17,16,76,8,8);g.rotate(Math.PI/4);
                g.setColor(Color.WHITE);g.fillRoundRect(-45,49,90,11,8,8);g.dispose();
            }
        },BorderLayout.CENTER);
        JLabel foot=new JLabel("TCP / UDP  •  Real-time auction");foot.setForeground(new Color(0xBFDBFE));left.add(foot,BorderLayout.SOUTH);
        GridBagConstraints shell=new GridBagConstraints();shell.fill=GridBagConstraints.BOTH;shell.weightx=.46;shell.weighty=1;shell.insets=new Insets(0,0,0,16);
        left.setPreferredSize(new Dimension(355,400));left.setMinimumSize(new Dimension(0,0));add(left,shell);
        JPanel form=LiveHammerStyle.surface(new GridBagLayout(),26);form.setLayout(new BoxLayout(form,BoxLayout.Y_AXIS));
        JLabel eyebrow=LiveHammerStyle.muted(admin?"ADMIN CONSOLE":"BIDDER WORKSPACE");eyebrow.setAlignmentX(LEFT_ALIGNMENT);form.add(eyebrow);form.add(Box.createVerticalStrut(8));
        title.setAlignmentX(LEFT_ALIGNMENT);form.add(title);form.add(Box.createVerticalStrut(18));
        field(form,new JLabel("Alamat server"),host);
        if(!admin){field(form,new JLabel("Nama akun"),account);field(form,displayLabel,display);}
        field(form,new JLabel("Password"),password);
        char mask=password.getEchoChar();JCheckBox show=new JCheckBox("Tampilkan password");show.setOpaque(false);show.setAlignmentX(LEFT_ALIGNMENT);show.addActionListener(e->password.setEchoChar(show.isSelected()?(char)0:mask));form.add(show);
        feedback.setAlignmentX(LEFT_ALIGNMENT);form.add(feedback);form.add(Box.createVerticalStrut(10));
        for(JButton b:new JButton[]{submit,alternative,change}){b.setAlignmentX(LEFT_ALIGNMENT);LiveHammerStyle.secondary(b);b.setMaximumSize(new Dimension(Integer.MAX_VALUE,40));form.add(b);form.add(Box.createVerticalStrut(7));}
        LiveHammerStyle.primary(submit);
        JPanel aligned=new JPanel(new GridBagLayout());GridBagConstraints f=new GridBagConstraints();f.fill=GridBagConstraints.HORIZONTAL;f.weightx=1;f.insets=new Insets(8,12,8,12);aligned.add(form,f);
        JScrollPane scroll=new JScrollPane(aligned);LiveHammerStyle.scroll(scroll);scroll.setHorizontalScrollBarPolicy(JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);scroll.setMinimumSize(new Dimension(0,0));scroll.setPreferredSize(new Dimension(420,520));
        shell.gridx=1;shell.weightx=.54;shell.insets=new Insets(0,0,0,0);add(scroll,shell);
        addComponentListener(new java.awt.event.ComponentAdapter(){public void componentResized(java.awt.event.ComponentEvent e){boolean wide=getWidth()>=850;if(left.isVisible()!=wide){left.setVisible(wide);revalidate();}}});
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
        form.add(Box.createVerticalStrut(4));
        field.setColumns(21);
        field.setMaximumSize(new Dimension(Integer.MAX_VALUE, 40));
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
        result("Akun berhasil dibuat. Masukkan password untuk masuk.", false);
        password.requestFocusInWindow();
    }
}
