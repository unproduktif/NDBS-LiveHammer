import java.awt.*;
import java.util.Collection;
import java.util.Set;
import javax.swing.*;

/** Local dashboard summary from the synchronized catalog; no extra network requests. */
final class DashboardStats extends JPanel {
    private final JLabel[] values = new JLabel[4];
    private final boolean admin;
    DashboardStats(boolean admin) {
        super(new GridLayout(1,4,0,0));this.admin=admin;
        setBackground(LiveHammerStyle.INK);
        String[] names=admin?new String[]{"Total barang","Sedang dilelang","Peserta online","Barang terjual"}:new String[]{"Total barang","Sedang dilelang","Saya ikuti","Saya menangkan"};
        for(int i=0;i<4;i++){
            JPanel count = new JPanel(new FlowLayout(FlowLayout.LEADING, 7, 0));
            count.setOpaque(false);
            count.setBorder(BorderFactory.createMatteBorder(0,i==0?0:1,0,0,LiveHammerStyle.MUTED));
            values[i]=AuctionWindow.label("0",18);
            values[i].setForeground(LiveHammerStyle.BRASS);
            JLabel caption = new JLabel(names[i]);
            caption.setForeground(Color.WHITE);
            count.add(values[i]);count.add(caption);add(count);
        }
        setBorder(BorderFactory.createEmptyBorder(7,12,7,12));
    }
    void update(Collection<ItemInfo> items, Set<String> mine,String username,int online){
        values[0].setText(""+items.size());values[1].setText(""+items.stream().filter(ItemInfo::isLive).count());
        values[2].setText(""+(admin?online:mine.size()));
        values[3].setText(""+items.stream().filter(i->"SOLD".equals(i.status)&&(admin||username.equals(i.leader))).count());
    }
}
