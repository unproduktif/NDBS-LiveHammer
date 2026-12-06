import java.awt.*;
import java.util.*;

import javax.swing.*;

public final class BidderAuctionGUI extends AuctionWindow {
    private final JButton[] quick = new JButton[3];
    private final JTextField amount = new JTextField(13);
    private final JButton submit = button("Ajukan penawaran", this::submitCustom);
    private final Map<String, String> drafts = new HashMap<>();
    private static final int[] STEPS = {0, 1, 5};

    public BidderAuctionGUI(String host, String name, String pass) {
        super(host, name, pass, false);
        LiveHammerStyle.primary(submit);
        actions.setLayout(new GridLayout(0, 1, 0, 5));
        JPanel shortcuts = new JPanel(new GridLayout(1, 3, 4, 0));
        for (int n = 0; n < quick.length; n++) {
            final int step = STEPS[n];
            quick[n] =
                    button(
                            "—",
                            () -> {
                                ItemInfo i = current();
                                if (i != null) bid(i, i.nextMin + step * i.increment);
                            });
            shortcuts.add(quick[n]);
        }
        actions.add(shortcuts);
        JPanel custom = new JPanel(new BorderLayout(6,0));custom.setOpaque(false);
        JLabel rp=new JLabel("Rp");rp.setLabelFor(amount);custom.add(rp,BorderLayout.WEST);custom.add(amount);amount.setToolTipText("Masukkan nominal rupiah utuh");
        actions.add(custom);actions.add(submit);
        amount.addActionListener(e -> submitCustom());
        installExtras(false,()->{});
        tabs.setTitleAt(tabs.getTabCount()-1,"Wishlist & aktivitas");
    }

    private void submitCustom() {
        ItemInfo i = current();
        if (i == null || !submit.isEnabled()) return;
        try {
            bid(i, ItemInfo.parseMoney(amount.getText()));
        } catch (NumberFormatException e) {
            note("Nominal tidak valid. Contoh: 1.500.000");
        }
    }

    private void bid(ItemInfo i, long value) {
        if (!ready || !i.isLive() || seconds(i)<=0) return;
        if(value<i.nextMin||value>Math.min(ItemInfo.MAX_MONEY,i.nextMin*10)){JOptionPane.showMessageDialog(this,"Nominal di luar rentang penawaran.");return;}
        if(JOptionPane.showConfirmDialog(this,"Tawar "+ItemInfo.rupiah(value)+" untuk "+i.name+"?","Konfirmasi penawaran",JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION && ready)send("BID|" + i.id + "|" + value);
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
            quick[n].setText(i != null && i.isLive() ? ItemInfo.rupiah(value) : "—");
            quick[n].setText(i != null && i.isLive() ? (value>=10000000 ? (n==0?"Min. bid":"+"+STEPS[n]+" langkah") : ItemInfo.rupiah(value)) : "—");
            quick[n].setToolTipText((n == 0 ? "Bid minimum" : "Minimum + " + STEPS[n] + " kenaikan")+": "+ItemInfo.rupiah(value));
            quick[n].setEnabled(can && value <= Math.min(ItemInfo.MAX_MONEY, i.nextMin * 10));
        }
        submit.setEnabled(can);
        amount.setEnabled(can);
    }

    public static void main(String[] args) {
        launch(() -> new BidderAuctionGUI("127.0.0.1", "", null));
    }
}
