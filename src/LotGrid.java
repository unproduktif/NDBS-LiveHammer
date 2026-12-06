import java.awt.*;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;

import javax.swing.*;
import javax.swing.border.*;

/** Katalog berurutan berdasarkan ID; Swing hanya melukis kartu yang terlihat. */
final class LotGrid extends JList<String> {
    private static final int MIN_SIDE = 210;
    private static final int CARD_MARGIN = 6;
    private final DefaultListModel<String> ids = new DefaultListModel<>();
    private final AuctionWindow room;

    LotGrid(AuctionWindow room) {
        this.room = room;
        setModel(ids);
        setLayoutOrientation(HORIZONTAL_WRAP);
        setVisibleRowCount(-1);
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setFixedCellWidth(MIN_SIDE);
        setFixedCellHeight(240);
        setBackground(LiveHammerStyle.PAPER);
        setCellRenderer(new Card());
        getAccessibleContext().setAccessibleName("Kartu barang lelang");
        ToolTipManager.sharedInstance().registerComponent(this);
    }

    void fitWidth(int width) {
        if (width <= 0) return;
        int columns = width >= 790 ? 3 : width >= 440 ? 2 : 1;
        int side = width / columns;
        if (side != getFixedCellWidth()) {
            setFixedCellWidth(side);
            setFixedCellHeight(Math.max(230, Math.min(320, side + 20)));
        }
    }

    void showLots(List<String> visible, String previous) {
        ids.clear();
        ids.addAll(visible);
        int index = ids.indexOf(previous);
        if (!ids.isEmpty()) setSelectedIndex(index >= 0 ? index : 0);
    }

    void repaintLot(String id) {
        int index = ids.indexOf(id);
        if (index >= 0) repaint(getCellBounds(index, index));
    }

    void refreshVisible(boolean repaintAll) {
        int last = getLastVisibleIndex();
        for (int index = getFirstVisibleIndex(); index >= 0 && index <= last; index++) {
            String id = ids.get(index);
            room.requestPhoto(id);
            if (repaintAll || room.items.get(id).isLive()) repaint(getCellBounds(index, index));
        }
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        if (ids.isEmpty()) {
            graphics.setColor(AuctionWindow.MUTED);
            graphics.drawString("Belum ada barang pada filter ini.", 12, 30);
        }
    }

    private int cardAt(Point point) {
        // locationToIndex juga mengembalikan sel terdekat ketika titik berada di luar kartu.
        int index = locationToIndex(point);
        if (index < 0) return -1;
        Rectangle tile = getCellBounds(index, index);
        tile.grow(-CARD_MARGIN, -CARD_MARGIN);
        return tile.contains(point) ? index : -1;
    }

    @Override
    protected void processMouseEvent(MouseEvent event) {
        if (event.getID() == MouseEvent.MOUSE_PRESSED
                && SwingUtilities.isLeftMouseButton(event)
                && cardAt(event.getPoint()) < 0) return;
        super.processMouseEvent(event);
    }

    @Override
    protected void processMouseMotionEvent(MouseEvent event) {
        if (event.getID() == MouseEvent.MOUSE_DRAGGED
                && (!getValueIsAdjusting() || cardAt(event.getPoint()) < 0)) return;
        super.processMouseMotionEvent(event);
    }

    @Override
    public String getToolTipText(MouseEvent event) {
        int index = cardAt(event.getPoint());
        if (index < 0) return null;
        ItemInfo item = room.items.get(ids.get(index));
        return ItemInfo.html(item.id + "   " + item.name + "   " + room.position(item), 225);
    }

    private static final Icon CHECK =
            new Icon() {
                public int getIconWidth() {
                    return 14;
                }

                public int getIconHeight() {
                    return 14;
                }

                public void paintIcon(Component c, Graphics graphics, int x, int y) {
                    Graphics2D g = (Graphics2D) graphics.create();
                    ImageUtil.hints(g);
                    g.translate(x, y);
                    g.setColor(LiveHammerStyle.BLUE);
                    g.fillOval(0, 0, 14, 14);
                    g.setColor(Color.WHITE);
                    g.setStroke(
                            new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                    g.drawPolyline(new int[] {3, 6, 11}, new int[] {7, 10, 4}, 3);
                    g.dispose();
                }
            };

    private final class Card extends JPanel implements ListCellRenderer<String> {
        private final JLabel number = tag(),
                time = tag(),
                name = tag(),
                price = tag(),
                status = tag(),
                position = tag();
        private final JPanel tile = new JPanel(new BorderLayout());
        private BufferedImage image;
        private final Border selectedEdge = BorderFactory.createLineBorder(LiveHammerStyle.BLUE, 2);
        private final Border plainEdge =
                BorderFactory.createCompoundBorder(
                        BorderFactory.createLineBorder(LiveHammerStyle.LINE),
                        new EmptyBorder(1, 1, 1, 1));

        Card() {
            super(new BorderLayout());
            setBackground(LiveHammerStyle.PAPER);
            setBorder(new EmptyBorder(CARD_MARGIN, CARD_MARGIN, CARD_MARGIN, CARD_MARGIN));
            add(tile);
            tile.setBackground(Color.WHITE);
            JPanel header = new JPanel(new BorderLayout());
            header.setOpaque(false);
            header.setBorder(new EmptyBorder(8, 10, 6, 10));
            number.setFont(number.getFont().deriveFont(Font.BOLD, 12f));
            time.setFont(number.getFont());
            header.add(number);
            header.add(time, BorderLayout.EAST);
            tile.add(header, BorderLayout.NORTH);
            tile.add(
                    new JComponent() {
                        @Override
                        protected void paintComponent(Graphics graphics) {
                            if (image == null) return;
                            Graphics2D g = (Graphics2D) graphics.create();
                            ImageUtil.paintCover(g, image, 0, 0, getWidth(), getHeight());
                            g.dispose();
                        }
                    });
            JPanel info = new JPanel();
            info.setLayout(new BoxLayout(info, BoxLayout.Y_AXIS));
            info.setOpaque(false);
            info.setBorder(new EmptyBorder(8, 10, 10, 10));
            price.setFont(price.getFont().deriveFont(Font.BOLD, 18f));
            price.setForeground(LiveHammerStyle.INK);
            name.setFont(name.getFont().deriveFont(Font.BOLD,13f));
            status.setFont(number.getFont());
            position.setFont(position.getFont().deriveFont(12f));
            for (JLabel label : new JLabel[] {name, price, status, position}) {
                label.setAlignmentX(LEFT_ALIGNMENT);
                info.add(label);
            }
            tile.add(info, BorderLayout.SOUTH);
        }

        private JLabel tag() {
            JLabel label = new JLabel();
            label.putClientProperty("html.disable", true);
            return label;
        }

        @Override
        public Component getListCellRendererComponent(
                JList<? extends String> list,
                String id,
                int index,
                boolean selected,
                boolean focused) {
            ItemInfo item = room.items.get(id);
            tile.setBorder(selected ? selectedEdge : plainEdge);
            tile.setBackground(focused ? new Color(0xE8F0FB) : Color.WHITE);
            number.setForeground(selected ? LiveHammerStyle.BLUE : AuctionWindow.MUTED);
            number.setText(id);
            number.setIcon(selected ? CHECK : null);
            int seconds = room.seconds(item);
            time.setText(
                    item.isLive() && room.ready
                            ? String.format("%02d:%02d", seconds / 60, seconds % 60)
                            : "");
            time.setForeground(seconds <= 10 ? LiveHammerStyle.RED : LiveHammerStyle.INK);
            image = room.imageFor(item);
            name.setText(item.name);
            price.setText(ItemInfo.rupiah(item.price));
            status.setText(ItemInfo.statusText(item.status));
            status.setForeground(item.isLive() ? LiveHammerStyle.GREEN : AuctionWindow.MUTED);
            position.setText(room.position(item));
            getAccessibleContext()
                    .setAccessibleName(
                            id
                                    + ", "
                                    + item.name
                                    + ", "
                                    + price.getText()
                                    + ", "
                                    + status.getText()
                                    + ", "
                                    + position.getText());
            return this;
        }
    }
}
