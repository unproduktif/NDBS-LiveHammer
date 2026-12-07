import java.awt.*;
import java.util.List;
import javax.swing.*;

/** Responsive, dependency-free bid-price plot. X is bid sequence, Y is actual rupiah. */
final class PriceChart extends JPanel {
    record Point(int seq,long amount){}
    private List<Point> points=List.of();
    PriceChart(){setBackground(Color.WHITE);setPreferredSize(new Dimension(280,200));setMinimumSize(new Dimension(160,110));}
    void setData(List<Point> data){points=List.copyOf(data);repaint();}
    @Override protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        Graphics2D g = (Graphics2D) graphics.create();
        try {
            ImageUtil.hints(g);
            g.setFont(LiveHammerStyle.body(12));
            g.setColor(LiveHammerStyle.MUTED);
            if (points.isEmpty()) {
                g.drawString("Belum ada data harga untuk barang ini.", 10, 24);
                return;
            }
            long min = points.stream().mapToLong(Point::amount).min().orElseThrow();
            long max = points.stream().mapToLong(Point::amount).max().orElseThrow();
            if (min == max) { min = Math.max(0, min - 1); max++; }
            int left = g.getFontMetrics().stringWidth(ItemInfo.rupiah(max)) + 14;
            int right = getWidth() - 12, top = 14, bottom = getHeight() - 28;
            if (right <= left || bottom <= top) return;
            int ticks = (int)Math.min(4, max-min);
            for (int k = 0; k <= ticks; k++) {
                long value = min + (max-min)*k/ticks;
                int y = bottom - (int)Math.round((bottom-top)*(double)(value-min)/(max-min));
                String label = ItemInfo.rupiah(value);
                g.setColor(LiveHammerStyle.LINE);
                g.drawLine(left, y, right, y);
                g.setColor(LiveHammerStyle.MUTED);
                g.drawString(label, left-8-g.getFontMetrics().stringWidth(label), y+4);
            }
            int first = points.get(0).seq(), last = points.get(points.size()-1).seq();
            java.awt.geom.Path2D line = new java.awt.geom.Path2D.Double();
            int x = 0, y = 0;
            g.setColor(LiveHammerStyle.ACCENT);
            g.setStroke(new BasicStroke(2));
            for (Point point : points) {
                x = first == last ? (left+right)/2 :
                        left + (int)Math.round((right-left)*(double)(point.seq()-first)/(last-first));
                y = bottom - (int)Math.round((bottom-top)*(double)(point.amount()-min)/(max-min));
                if (point.seq() == first) line.moveTo(x,y); else line.lineTo(x,y);
                if (points.size() < 32) g.fillOval(x-2,y-2,4,4);
            }
            g.draw(line);
            g.fillOval(x-4,y-4,8,8);
            g.setColor(LiveHammerStyle.MUTED);
            String start = first == 0 ? "Harga awal" : "Tawaran "+first;
            g.drawString(start, left, getHeight()-8);
            String end = "Tawaran "+last;
            int endX = right-g.getFontMetrics().stringWidth(end);
            if (last != first && endX > left + g.getFontMetrics().stringWidth(start) + 4)
                g.drawString(end, endX, getHeight()-8);
        } finally {
            g.dispose();
        }
    }
}
