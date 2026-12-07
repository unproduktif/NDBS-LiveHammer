import java.awt.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableColumn;
import javax.swing.table.TableRowSorter;

/** Tampilan buku penawaran yang sama untuk riwayat, grafik, peserta, dan laporan. */
final class AuctionTable extends JTable {
    enum Column {
        LOT("ID barang", "BRG-999"), ACCOUNT("ID", "99999", true),
        NAME("Nama barang", "Nama barang lelang"), BIDDER("Penawar", "Nama (username)"),
        USERNAME("Username", "nama.peserta"), DISPLAY("Nama akun", "Nama peserta"),
        TIME("Waktu server", "00/00/0000 00:00:00"), PRICE("Harga", "Rp 999.999.999.999", true),
        AMOUNT("Nominal", "Rp 999.999.999.999", true), COUNT("Tawaran sah", "999", true),
        SEQUENCE("Urutan", "999", true), STATUS("Status", "Belum dibuka"),
        VALIDITY("Status tawaran", "Didiskualifikasi"), RESULT("Posisi peserta", "Tidak memimpin"),
         WINNER("Pemenang", "Nama (username)"), ROUND("Putaran", "999", true);

        final String title, sample;
        final boolean numeric;
        Column(String title, String sample) { this(title, sample, false); }
        Column(String title, String sample, boolean numeric) {
            this.title = title;
            this.sample = sample;
            this.numeric = numeric;
        }
    }

    private static final class Rows extends AbstractTableModel {
        Column[] columns = {};
        final List<String[]> entries = new ArrayList<>();
        public int getRowCount() { return entries.size(); }
        public int getColumnCount() { return columns.length; }
        public String getColumnName(int c) { return columns[c].title; }
        public Object getValueAt(int r, int c) { return entries.get(r)[c]; }
    }

    private final Rows rows = new Rows();
    private String emptyMessage = "";

    AuctionTable(Column... columns) {
        setModel(rows);
        setRowSorter(new TableRowSorter<>(rows));
        setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        setShowGrid(false);
        setIntercellSpacing(new Dimension(0, 0));
        setRowHeight(32);
        setFillsViewportHeight(true);
        setBackground(Color.WHITE);
        setSelectionBackground(LiveHammerStyle.BLUSH);
        setSelectionForeground(LiveHammerStyle.INK);
        getTableHeader().setReorderingAllowed(false);
        getTableHeader().setDefaultRenderer(new Cell(true));
        setDefaultRenderer(Object.class, new Cell(false));
        setRows(List.of(), columns);
    }

    void setEmptyMessage(String message) {
        emptyMessage = message;
        getAccessibleContext().setAccessibleDescription(message);
        repaint();
    }

    void setRows(List<String[]> entries, Column... columns) {
        rows.entries.clear();
        rows.entries.addAll(entries);
        if (Arrays.equals(rows.columns, columns)) {
            rows.fireTableDataChanged();
            return;
        }
        rows.columns = columns.clone();
        rows.fireTableStructureChanged();
        TableRowSorter<?> sorter = (TableRowSorter<?>) getRowSorter();
        FontMetrics fm = getFontMetrics(getFont());
        for (int c = 0; c < columns.length; c++) {
            Column column = columns[c];
            TableColumn view = getColumnModel().getColumn(c);
            int width = Math.max(fm.stringWidth(column.title) + 34, fm.stringWidth(column.sample) + 22);
            view.setMinWidth(width);
            view.setPreferredWidth(width);
            if (column.numeric) sorter.setComparator(c, Comparator.comparingLong(
                    (String v) -> Long.parseLong(v.replace("Rp ", "").replace(".", ""))));
            if (column == Column.TIME) sorter.setComparator(c, Comparator.comparing(AuctionTable::timeKey));
        }
    }

    // Bentuk tanggal server dd/MM/yyyy diurutkan menurut tahun, bulan, hari.
    private static String timeKey(String value) {
        if (value.equals("Harga awal")) return "";
        if (value.length() < 10 || value.charAt(2) != '/') return value;
        return value.substring(6, 10) + value.substring(3, 5) + value.substring(0, 2) + value.substring(10);
    }

    void prepend(String[] entry) {
        rows.entries.add(0, entry);
        rows.fireTableRowsInserted(0, 0);
    }

    @Override public boolean getScrollableTracksViewportWidth() {
        return getParent() instanceof JViewport port && port.getWidth() >= getMinimumSize().width;
    }

    @Override protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        if (getRowCount() == 0) {
            g.setColor(LiveHammerStyle.MUTED);
            g.drawString(emptyMessage, 10, 25);
        }
    }

    private final class Cell extends DefaultTableCellRenderer {
        private final boolean header;
        Cell(boolean header) {
            this.header = header;
            putClientProperty("html.disable", true);
        }
        @Override public Component getTableCellRendererComponent(JTable t, Object value, boolean selected,
                boolean focus, int r, int c) {
            super.getTableCellRendererComponent(t, value, selected, focus, r, c);
            int modelIndex = convertColumnIndexToModel(c);
            Column col = rows.columns[modelIndex];
            setHorizontalAlignment(col.numeric ? RIGHT : LEFT);
            setIcon(null);
            setToolTipText(value.toString());
            if (header) {
                setFont(LiveHammerStyle.bold(12));
                setBackground(LiveHammerStyle.STONE);
                setForeground(LiveHammerStyle.INK);
                setBorder(BorderFactory.createCompoundBorder(BorderFactory.createMatteBorder(0,0,1,0,LiveHammerStyle.LINE),
                        new EmptyBorder(7, 10, 7, 10)));
                var keys = t.getRowSorter().getSortKeys();
                if (!keys.isEmpty() && keys.get(0).getColumn() == modelIndex) {
                    boolean ascending = keys.get(0).getSortOrder() == SortOrder.ASCENDING;
                    setIcon(UIManager.getIcon(ascending ? "Table.ascendingSortIcon" : "Table.descendingSortIcon"));
                }
            } else {
                setFont(t.getFont());
                boolean status = col == Column.STATUS || col == Column.VALIDITY || col == Column.RESULT;
                setBackground(selected ? t.getSelectionBackground() : status ? LiveHammerStyle.statusTint(value.toString())
                        : (r % 2 == 0 ? Color.WHITE : LiveHammerStyle.PAPER));
                setForeground(LiveHammerStyle.INK);
                setBorder(focus ? BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(LiveHammerStyle.ACCENT),
                        new EmptyBorder(3, 9, 3, 9)) : new EmptyBorder(4, 10, 4, 10));
            }
            return this;
        }
    }
}
