import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.*;

final class LiveHammerStyle {
    static final Color INK = new Color(0x20354A),
            PAPER = new Color(0xF7F9FB),
            BLUE = new Color(0x2452A4),
            GREEN = new Color(0x176557),
            RED = new Color(0xA33632);

    private LiveHammerStyle() {}

    static void install() {
        Font body = new Font("Segoe UI", Font.PLAIN, 14);
        for (String key :
                new String[] {
                    "Label",
                    "Button",
                    "TextField",
                    "TextArea",
                    "PasswordField",
                    "Table",
                    "TableHeader",
                    "ComboBox",
                    "TabbedPane"
                }) UIManager.put(key + ".font", body);
        for (String key : new String[] {"Label", "Button", "TextField", "Table"})
            UIManager.put(key + ".foreground", INK);
        UIManager.put("Panel.background", PAPER);
        UIManager.put("Button.background", Color.WHITE);
        UIManager.put("Button.select", new Color(0xC8DAF0));
        UIManager.put(
                "TextField.border",
                new CompoundBorder(
                        BorderFactory.createLineBorder(new Color(0xAABBCB)),
                        new EmptyBorder(5, 7, 5, 7)));
        UIManager.put("PasswordField.border", UIManager.getBorder("TextField.border"));
        UIManager.put("Table.selectionBackground", new Color(0xDCE9FA));
        UIManager.put("Table.selectionForeground", INK);
        UIManager.put("Button.focus", BLUE);
        UIManager.put("TabbedPane.selected", Color.WHITE);
    }

    static void primary(JButton b) {
        b.setBackground(BLUE);
        b.setForeground(Color.WHITE);
        b.setOpaque(true);
        b.setBorder(
                new CompoundBorder(
                        BorderFactory.createLineBorder(BLUE), new EmptyBorder(8, 16, 8, 16)));
        b.setFocusPainted(true);
        b.addPropertyChangeListener(
                "enabled", e -> b.setBackground(b.isEnabled() ? BLUE : new Color(0xDFE6EB)));
    }

    static void table(JTable table) {
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(4, 1));
        table.setFillsViewportHeight(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader()
                .setDefaultRenderer(
                        new javax.swing.table.DefaultTableCellRenderer() {
                            @Override
                            public Component getTableCellRendererComponent(
                                    JTable t, Object v, boolean s, boolean f, int r, int c) {
                                super.getTableCellRendererComponent(t, v, false, false, r, c);
                                setBorder(new EmptyBorder(6, 3, 6, 3));
                                setBackground(INK);
                                setForeground(Color.WHITE);
                                setFont(t.getFont().deriveFont(Font.BOLD, 12f));
                                return this;
                            }
                        });
    }

    static BufferedImage asset(String path) {
        try {
            return ImageIO.read(Path.of("assets").resolve(path).toFile());
        } catch (IOException e) {
            return null;
        }
    }
}
