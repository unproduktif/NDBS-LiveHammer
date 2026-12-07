import java.awt.*;
import java.awt.event.HierarchyEvent;
import java.awt.image.BufferedImage;
import javax.swing.*;
import javax.swing.border.EmptyBorder;

/** Foto dokumenter pada halaman masuk; pemutaran hanya aktif saat panel terlihat. */
final class AuctionSlideshow extends JPanel {
    private record Slide(BufferedImage photo, String caption, String credit) {
        Slide(String file, String caption, String credit) {
            this(LiveHammerStyle.asset("auction/" + file + ".jpg"), caption, credit);
        }
    }

    private static final Slide[] SLIDES = {
        new Slide("preview", "Pratinjau koleksi", "Honagum Suwnoo"),
        new Slide("bid", "Papan tawaran diangkat", "Ravenelartgroup"),
        new Slide("hammer", "Di balik palu lelang", "Financial Times")
    };
    private final JLabel index = new JLabel(), caption = LiveHammerStyle.headline("", 23), credit = new JLabel();
    private final JButton pause = new JButton("Jeda");
    private final Timer advance = new Timer(6000, e -> move(1));
    private final Timer fade = new Timer(30, e -> animate());
    private final JPanel photo = new JPanel() {
        @Override protected void paintComponent(Graphics graphics) {
            super.paintComponent(graphics);
            Graphics2D g = (Graphics2D) graphics.create();
            if (opacity < 1) drawPhoto(g, previous);
            g.setComposite(AlphaComposite.SrcOver.derive(opacity));
            drawPhoto(g, current);
            g.dispose();
        }
    };
    private int previous, current;
    private float opacity = 1;
    private long started;
    private boolean paused;

    AuctionSlideshow() {
        super(new BorderLayout());
        setBackground(LiveHammerStyle.INK);
        photo.setBackground(LiveHammerStyle.INK);
        add(photo);
        JPanel footer = new JPanel(new BorderLayout(0, 5));
        footer.setOpaque(false);
        footer.setBorder(new EmptyBorder(14, 20, 14, 20));
        index.setFont(LiveHammerStyle.bold(12));
        index.setForeground(LiveHammerStyle.BRASS);
        footer.add(index, BorderLayout.NORTH);
        caption.setForeground(Color.WHITE);
        footer.add(caption);
        JPanel bottom = new JPanel(new BorderLayout(0, 10));
        bottom.setOpaque(false);
        credit.setFont(LiveHammerStyle.body(12));
        credit.setForeground(Color.WHITE);
        bottom.add(credit, BorderLayout.NORTH);
        JPanel controls = new JPanel(new FlowLayout(FlowLayout.LEADING, 4, 0));
        controls.setOpaque(false);
        JButton back = new JButton("Sebelumnya"), next = new JButton("Berikutnya");
        back.addActionListener(e -> move(-1));
        next.addActionListener(e -> move(1));
        pause.addActionListener(e -> {
            paused = !paused;
            pause.setText(paused ? "Lanjutkan" : "Jeda");
            syncPlayback();
        });
        for (JButton button : new JButton[]{back, pause, next}) {
            LiveHammerStyle.secondary(button);
            controls.add(button);
        }
        bottom.add(controls);
        footer.add(bottom, BorderLayout.SOUTH);
        add(footer, BorderLayout.SOUTH);
        updateCaption();
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0) syncPlayback();
        });
    }

    private void drawPhoto(Graphics2D g, int slide) {
        BufferedImage image = SLIDES[slide].photo();
        if (image != null) ImageUtil.paintCover(g, image, 0, 0, photo.getWidth(), photo.getHeight());
    }

    private void updateCaption() {
        Slide slide = SLIDES[current];
        index.setText("RUANG LELANG     /     0" + (current + 1) + "  DARI  0" + SLIDES.length);
        caption.setText(slide.caption());
        credit.setText("Foto: " + slide.credit());
    }

    private void move(int step) {
        previous = current;
        current = Math.floorMod(current + step, SLIDES.length);
        updateCaption();
        started = System.nanoTime();
        opacity = 0;
        fade.restart();
        if (!paused && isShowing()) advance.restart();
    }

    private void animate() {
        opacity = Math.min(1f, (System.nanoTime() - started) / 420_000_000f);
        if (opacity == 1f) fade.stop();
        photo.repaint();
    }

    private void syncPlayback() {
        if (isShowing() && !paused) advance.restart();
        else advance.stop();
        if (!isShowing()) {
            fade.stop();
            opacity = 1;
        }
    }
}
