import javax.swing.*;
import java.awt.*;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;

/** Foto detail ditampilkan utuh, dengan label status terpisah dari informasi harga. */
public class PhotoPanel extends JComponent {
    private BufferedImage image;
    private String badge = "";
    private Color badgeColor = Color.GRAY;
    private final int arc;

    public PhotoPanel() { this(4); }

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
        g.setColor(LiveHammerStyle.PAPER);
        g.fillRect(0, 0, w, h);
        if (image != null) {
            double scale = Math.min((double) w / image.getWidth(), (double) h / image.getHeight());
            int dw = (int) Math.round(image.getWidth() * scale), dh = (int) Math.round(image.getHeight() * scale);
            g.drawImage(image, (w-dw)/2, (h-dh)/2, dw, dh, null);
        } else {
            String text = "Belum ada foto";
            g.setFont(LiveHammerStyle.body(13));
            g.setColor(LiveHammerStyle.MUTED);
            Icon symbol = LiveHammerStyle.icon("camera");
            if (symbol != null) symbol.paintIcon(this, g, (w-symbol.getIconWidth())/2, h/2-21);
            g.drawString(text, (w-g.getFontMetrics().stringWidth(text))/2, h/2+16);
        }
        g.setClip(oldClip);

        if (!badge.isEmpty()) {
            g.setFont(LiveHammerStyle.bold(12));
            FontMetrics fm = g.getFontMetrics();
            int bw = fm.stringWidth(badge) + 22, bh = 24;
            g.setColor(badgeColor);
            g.fillRect(8, 8, bw, bh);
            g.setColor(Color.WHITE);
            g.drawString(badge, 19, 8 + (bh - fm.getHeight()) / 2 + fm.getAscent());
        }
        g.dispose();
    }
}
