import javax.swing.*;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/** Panel foto barang: sudut membulat, gradien bawah, dan badge status (mis. "LIVE"). */
public class PhotoPanel extends JComponent {
    private BufferedImage image;
    private String badge = "";
    private Color badgeColor = Color.GRAY;
    private final int arc;

    public PhotoPanel() { this(18); }

    public PhotoPanel(int arc) {
        this.arc = arc;
        setOpaque(false);
    }

    public void setImage(BufferedImage img) {
        this.image = img;
        repaint();
    }

    public void setBadge(String text, Color color) {
        this.badge = text == null ? "" : text;
        this.badgeColor = color;
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = (Graphics2D) g0.create();
        ImageUtil.hints(g);
        int w = getWidth(), h = getHeight();

        Shape oldClip=g.getClip();
        g.clip(new RoundRectangle2D.Float(0, 0, w, h, arc, arc));
        g.setColor(new Color(0xE2E8F0));
        g.fillRect(0, 0, w, h);
        if (image != null) ImageUtil.paintCover(g, image, 0, 0, w, h);
        else {g.setColor(LiveHammerStyle.MUTED);String text="Belum ada foto";FontMetrics fm=g.getFontMetrics();g.drawString(text,(w-fm.stringWidth(text))/2,h/2);}
        g.setPaint(new GradientPaint(0, h * 0.55f, new Color(0, 0, 0, 0), 0, h, new Color(0, 0, 0, 160)));
        if(image!=null)g.fillRect(0, 0, w, h);
        g.setClip(oldClip);

        if (!badge.isEmpty()) {
            g.setFont(new Font("Segoe UI", Font.BOLD, 12));
            FontMetrics fm = g.getFontMetrics();
            int bw = fm.stringWidth(badge) + 22, bh = 24;
            g.setColor(badgeColor);
            g.fillRoundRect(12, 12, bw, bh, bh, bh);
            g.setColor(Color.WHITE);
            g.drawString(badge, 12 + 11, 12 + (bh - fm.getHeight()) / 2 + fm.getAscent());
        }
        g.dispose();
    }
}
