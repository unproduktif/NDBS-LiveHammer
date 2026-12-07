import java.awt.*;
import java.awt.event.ComponentAdapter;
import java.awt.event.ComponentEvent;
import java.util.*;

import javax.swing.*;

public final class BidderAuctionGUI extends AuctionWindow {
    private final JButton[] quick = new JButton[3];
    private final JPanel shortcuts = new JPanel(new GridLayout(1, 3, 5, 3));
    private final JTextField amount = new JTextField(13);
    private final JButton submit = button("Ajukan penawaran", this::submitCustom);
    private final Map<String, String> drafts = new HashMap<>();
    private static final int[] STEPS = {0, 1, 5};

    public BidderAuctionGUI(String host, String name, String pass) {
        super(host, name, pass, false);
        LiveHammerStyle.primary(submit);
        actions.setLayout(new BorderLayout(0, 5));
        shortcuts.setOpaque(false);
        for (int n = 0; n < quick.length; n++) {
            JButton choice = new JButton("—");
            LiveHammerStyle.secondary(choice);
            choice.setForeground(LiveHammerStyle.ACCENT);
            choice.setBorder(BorderFactory.createEmptyBorder(6, 8, 6, 8));
            choice.addActionListener(e -> {
                ItemInfo i = current();
                if (i != null) bid(i, Long.parseLong(e.getActionCommand()));
            });
            quick[n] = choice;
            shortcuts.add(quick[n]);
        }
        shortcuts.addComponentListener(new ComponentAdapter() {
            @Override public void componentResized(ComponentEvent e) { fitQuickAmounts(); }
        });
        actions.add(shortcuts, BorderLayout.NORTH);
        JPanel custom = new JPanel(new BorderLayout(6,0));custom.setOpaque(false);
        JLabel rp=new JLabel("Tawaran sendiri (Rp)");rp.setLabelFor(amount);custom.add(rp,BorderLayout.WEST);custom.add(amount);amount.setToolTipText("Masukkan nominal rupiah utuh");
        actions.add(custom);actions.add(submit, BorderLayout.SOUTH);
        amount.addActionListener(e -> submitCustom());
        installExtras(false,()->{});
    }

    private void submitCustom() {
        ItemInfo i = current();
        if (i == null || !submit.isEnabled()) return;
        try {
            bid(i, ItemInfo.parseMoney(amount.getText()));
        } catch (NumberFormatException e) {
            JOptionPane.showMessageDialog(this, "Isi nominal dalam rupiah utuh, misalnya 1500000 atau 1.500.000.",
                    "Periksa tawaran", JOptionPane.INFORMATION_MESSAGE);
            amount.requestFocusInWindow();
        }
    }

    private void bid(ItemInfo i, long value) {
        if (!ready || !i.isLive() || seconds(i)<=0) return;
        long maximum = Math.min(ItemInfo.MAX_MONEY, i.nextMin * 10);
        if (value < i.nextMin || value > maximum) {
            JOptionPane.showMessageDialog(this, "Masukkan tawaran antara " + ItemInfo.rupiah(i.nextMin)
                    + " dan " + ItemInfo.rupiah(maximum) + ".", "Periksa tawaran", JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if(JOptionPane.showConfirmDialog(this,"Tawar "+ItemInfo.rupiah(value)+" untuk "+i.name+"?","Konfirmasi penawaran",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION && ready)send("BID|" + i.id + "|" + value + "|" + i.round);
    }

    void selectionChanged(String old, String next) {
        if (old != null) drafts.put(old, amount.getText());
        amount.setText(drafts.getOrDefault(next, ""));
    }

    void resetUser() {
        drafts.clear();
        amount.setText("");
    }

    void refreshActions() {
        ItemInfo i = current();
        boolean can =
                ready
                        && i != null
                        && i.isLive()
                        && seconds(i) > 0
                        && !username.equals(i.leader)
                        && i.nextMin <= ItemInfo.MAX_MONEY;
        for (int n = 0; n < quick.length; n++) {
            long value = i == null ? 0 : i.nextMin + STEPS[n] * i.increment;
            boolean live = i != null && i.isLive();
            boolean allowed = live && value <= Math.min(ItemInfo.MAX_MONEY, i.nextMin * 10);
            String amountText = live ? ItemInfo.rupiah(value) : "—";
            String hint = !live ? "Lelang tidak sedang berlangsung." : !allowed ? "Melebihi batas tawaran."
                    : (n == 0 ? "Tawaran minimum: " : "Tawar ") + amountText;
            quick[n].setText(amountText);
            quick[n].setActionCommand(Long.toString(value));
            quick[n].setToolTipText(hint);
            quick[n].setEnabled(can && allowed);
        }
        fitQuickAmounts();
        submit.setEnabled(can);
        amount.setEnabled(can);
    }

    @Override void roundChanged(String id) {
        drafts.remove(id);
        if (id.equals(selected)) amount.setText("");
    }

    private void fitQuickAmounts() {
        int available = shortcuts.getWidth();
        if (available <= 0) return;
        GridLayout layout = (GridLayout) shortcuts.getLayout();
        int widest = 0;
        for (JButton choice : quick) widest = Math.max(widest, choice.getPreferredSize().width);
        int rows = available >= quick.length * widest + 2 * layout.getHgap() ? 1 : quick.length;
        if (rows != layout.getRows()) {
            layout.setRows(rows);
            shortcuts.revalidate();
        }
    }

    public static void main(String[] args) {
        launch(() -> new BidderAuctionGUI("127.0.0.1", "", null));
    }
}
