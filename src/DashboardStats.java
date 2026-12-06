import java.awt.*;
import java.util.Collection;
import java.util.Set;
import javax.swing.*;

/** Local dashboard summary from the synchronized catalog; no extra network requests. */
final class DashboardStats extends JPanel {
    private final JLabel[] values = new JLabel[4];
    private final boolean admin;
    DashboardStats(boolean admin) {
        super(new BorderLayout(0,8));this.admin=admin;
        JPanel intro=new JPanel(new BorderLayout());intro.setOpaque(false);
        intro.add(AuctionWindow.label(admin?"Dashboard pelelang":"Dashboard penawar",22),BorderLayout.NORTH);
        intro.add(LiveHammerStyle.muted(admin?"Kelola barang dan pantau pelelangan.":"Jelajahi barang, pantau penawaran, dan menangkan lelang."),BorderLayout.SOUTH);
        add(intro,BorderLayout.NORTH);
        JPanel cards=new JPanel(new GridLayout(1,4,8,0));cards.setOpaque(false);
        String[] names=admin?new String[]{"Total barang","Lelang aktif","Peserta online","Barang terjual"}:new String[]{"Total barang","Lelang aktif","Lelang saya","Saya menangkan"};
        for(int i=0;i<4;i++){
            JPanel card=LiveHammerStyle.surface(new BorderLayout(0,4),10);
            JLabel caption=LiveHammerStyle.muted(names[i]);caption.setFont(caption.getFont().deriveFont(11f));
            values[i]=AuctionWindow.label("0",24);values[i].setForeground(i==1?LiveHammerStyle.GREEN:LiveHammerStyle.INK);
            card.add(caption,BorderLayout.NORTH);card.add(values[i],BorderLayout.CENTER);cards.add(card);
        }
        add(cards);setBorder(BorderFactory.createEmptyBorder(10,12,4,12));
    }
    void update(Collection<ItemInfo> items, Set<String> mine,String username,int online){
        values[0].setText(""+items.size());values[1].setText(""+items.stream().filter(ItemInfo::isLive).count());
        values[2].setText(""+(admin?online:mine.size()));
        values[3].setText(""+items.stream().filter(i->"SOLD".equals(i.status)&&(admin||username.equals(i.leader))).count());
    }
}
