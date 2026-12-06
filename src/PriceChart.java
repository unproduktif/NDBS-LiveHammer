import java.awt.*;
import java.util.List;
import javax.swing.*;

/** Responsive, dependency-free bid-price plot. X is bid sequence, Y is actual rupiah. */
final class PriceChart extends JPanel {
    record Point(int seq,long amount){}
    private List<Point> points=List.of();
    PriceChart(){setBackground(Color.WHITE);setPreferredSize(new Dimension(280,200));setMinimumSize(new Dimension(160,110));}
    void setData(List<Point> data){points=List.copyOf(data);repaint();}
    @Override protected void paintComponent(Graphics graphics){super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create();ImageUtil.hints(g);int w=getWidth(),h=getHeight();g.setFont(getFont().deriveFont(11f));
        if(points.isEmpty()){g.setColor(LiveHammerStyle.MUTED);g.drawString("Belum ada data grafik.",10,24);g.dispose();return;}
        long min=points.stream().mapToLong(Point::amount).min().orElse(0),max=points.stream().mapToLong(Point::amount).max().orElse(1);if(max==min){min=Math.max(0,min-1);max++;}
        int left=Math.min(w/2,Math.max(48,g.getFontMetrics().stringWidth(ItemInfo.rupiah(max))+10)),right=w-12,top=12,bottom=h-32;if(right<=left||bottom<=top){g.dispose();return;}
        for(int k=0;k<=4;k++){int y=bottom-(bottom-top)*k/4;long value=min+(max-min)*k/4;g.setColor(LiveHammerStyle.LINE);g.drawLine(left,y,right,y);g.setColor(LiveHammerStyle.MUTED);g.drawString(ItemInfo.rupiah(value),3,y+4);}
        int a=points.get(0).seq(),b=points.get(points.size()-1).seq();int prevX=0,prevY=0;boolean first=true;g.setStroke(new BasicStroke(2));g.setColor(LiveHammerStyle.BLUE);
        for(Point p:points){int x=a==b?(left+right)/2:left+(int)((right-left)*(p.seq()-a)/(double)(b-a));int y=bottom-(int)((bottom-top)*(p.amount()-min)/(double)(max-min));if(!first)g.drawLine(prevX,prevY,x,y);if(points.size()<45||first||p.seq()==b)g.fillOval(x-3,y-3,6,6);prevX=x;prevY=y;first=false;}
        g.setColor(LiveHammerStyle.MUTED);g.drawString("Bid "+a,left,h-10);String end="Bid "+b;if(a!=b)g.drawString(end,right-g.getFontMetrics().stringWidth(end),h-10);g.dispose();
    }
}
