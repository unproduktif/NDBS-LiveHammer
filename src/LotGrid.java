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
            ItemInfo item = room.items.get(id);
            if (repaintAll || item.isLive() || item.scheduledAt > 0 && room.seconds(item) <= 10)
                repaint(getCellBounds(index, index));
        }
    }

    @Override
    protected void paintComponent(Graphics graphics) {
        super.paintComponent(graphics);
        if (ids.isEmpty()) {
            graphics.setColor(AuctionWindow.MUTED);
            graphics.drawString(room.items.isEmpty() ? "Belum ada barang lelang." : "Tidak ada hasil untuk pilihan ini.", 12, 30);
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

    private final class Card extends JPanel implements ListCellRenderer<String> {
        private final JLabel number = tag(),
                time = tag(),
                name = tag(),
                price = tag(),
                status = tag(),
                position = tag();
        private final JPanel tile = new JPanel(new BorderLayout());
        private BufferedImage image;
        private final Border selectedEdge = BorderFactory.createLineBorder(LiveHammerStyle.ACCENT, 2);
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
            number.setFont(LiveHammerStyle.bold(12));
            time.setFont(number.getFont());
            header.add(number);
            status.setOpaque(true);
            status.setBorder(new EmptyBorder(2, 7, 2, 7));
            header.add(status, BorderLayout.EAST);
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
            price.setFont(LiveHammerStyle.body(16));
            price.setForeground(LiveHammerStyle.ACCENT);
            name.setFont(LiveHammerStyle.bold(16));
            status.setFont(number.getFont());
            position.setFont(position.getFont().deriveFont(12f));
            for (JLabel label : new JLabel[] {name, price, time, position}) {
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
            tile.setBackground(Color.WHITE);
            number.setForeground(selected ? LiveHammerStyle.ACCENT : AuctionWindow.MUTED);
            number.setText(id);
            number.setIcon(selected ? LiveHammerStyle.icon("check") : null);
            int seconds = room.seconds(item);
            time.setText(
                    item.isLive() && room.ready
                             ? String.format("Sisa %02d:%02d", seconds / 60, seconds % 60)
                            : item.scheduledAt > 0 ? room.openingTime(item) : "");
            time.setForeground(item.isLive() && seconds <= 10 ? LiveHammerStyle.RED : LiveHammerStyle.INK);
            image = room.imageFor(item);
            name.setText(item.name);
            price.setText(ItemInfo.rupiah(item.price));
            status.setText(ItemInfo.statusText(item.status));
            status.setForeground(item.isLive() ? LiveHammerStyle.GREEN : AuctionWindow.MUTED);
            status.setBackground(LiveHammerStyle.statusTint(status.getText()));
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
