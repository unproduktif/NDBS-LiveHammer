import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.*;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.plaf.basic.BasicTabbedPaneUI;

/** Shared, dependency-free visual system. */
final class LiveHammerStyle {
    static final Color INK = new Color(0x27292D), PAPER = new Color(0xF6F5F2),
        ACCENT = new Color(0x662D38), GREEN = new Color(0x286343), RED = new Color(0xA13834),
        MUTED = new Color(0x625F5D), LINE = new Color(0xDAD6D1), WHITE = Color.WHITE,
        STONE = new Color(0xE8E4DE), BRASS = new Color(0xD7B882), BLUSH = new Color(0xF3E8E8);
    private static final java.util.Map<String, Icon> icons = new java.util.HashMap<>();
    private static final Font REGULAR = face("Regular", Font.PLAIN), BOLD = face("Bold", Font.BOLD);
    private LiveHammerStyle() {}
    private static Font face(String weight, int style) {
        try {
            return Font.createFont(Font.TRUETYPE_FONT, Path.of("assets/type/IBMPlexSans-" + weight + ".ttf").toFile());
        } catch (IOException | FontFormatException missing) {
            return new Font("SansSerif", style, 14);
        }
    }
    static Font body(float size) { return REGULAR.deriveFont(size); }
    static Font bold(float size) { return BOLD.deriveFont(size); }
    static void install() {
        Font body = body(14);
        UIManager.getLookAndFeelDefaults().put(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        for (String key : new String[]{"Panel","Label","Button","TextField","TextArea","PasswordField","Table","TableHeader","ComboBox","TabbedPane","CheckBox","OptionPane","List","ToolTip","MenuItem","FileChooser"}) {
            UIManager.put(key+".font",body); UIManager.put(key+".foreground",INK);
        }
        UIManager.put("OptionPane.background", PAPER);
        UIManager.put("ComboBox.background", WHITE);
        UIManager.put("ComboBox.selectionBackground", BLUSH);
        UIManager.put("ComboBox.selectionForeground", INK);
        UIManager.put("CheckBox.focus", ACCENT);
        UIManager.put("Button.select", BLUSH);
        UIManager.put("control", PAPER);
        UIManager.put("ScrollBar.width", 13);
        UIManager.put("ScrollBar.thumb", LINE);
        UIManager.put("ScrollBar.track", PAPER);
        UIManager.put("Panel.background",PAPER);
        UIManager.put("Button.background",WHITE);
        UIManager.put("TextField.background",WHITE);
        UIManager.put("TextArea.background",WHITE);
        Border input = new CompoundBorder(new LineBorder(LINE,1,true),new EmptyBorder(8,10,8,10));
        UIManager.put("TextField.border",input); UIManager.put("PasswordField.border",input);
        UIManager.put("TextArea.border",new EmptyBorder(8,10,8,10));
        UIManager.put("Table.selectionBackground",BLUSH);
        UIManager.put("Table.selectionForeground",INK);
        UIManager.put("TabbedPane.selected",WHITE);
        UIManager.put("TabbedPane.focus",ACCENT);
        UIManager.put("TabbedPane.contentAreaColor",WHITE);
        UIManager.put("TabbedPane.tabInsets",new Insets(9,13,9,13));
        UIManager.put("ScrollPane.border",new LineBorder(LINE,1,true));
    }
    static void primary(JButton b) { style(b,true); }
    static void secondary(JButton b) { style(b,false); }
    private static void style(JButton b, boolean primary) {
        b.setUI(new BasicButtonUI()); b.setOpaque(false); b.setContentAreaFilled(false);
        b.setBorderPainted(false); b.setFocusPainted(false);
        b.setBorder(new EmptyBorder(8,12,8,12));
        b.setFont(bold(13));
        b.setForeground(primary?WHITE:INK); b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setUI(new BasicButtonUI(){
            @Override public void paint(Graphics gg,JComponent c){
                Graphics2D g=(Graphics2D)gg.create(); ImageUtil.hints(g);
                ButtonModel m=b.getModel();
                Color bg = !b.isEnabled() ? PAPER : primary
                        ? (m.isPressed() ? ACCENT.darker() : m.isRollover() ? new Color(0x793844) : ACCENT)
                        : (m.isPressed() ? STONE : m.isRollover() ? PAPER : WHITE);
                g.setColor(bg); g.fillRoundRect(0,0,c.getWidth()-1,c.getHeight()-1,5,5);
                g.setColor(b.hasFocus()?ACCENT:primary?bg:LINE); g.drawRoundRect(0,0,c.getWidth()-1,c.getHeight()-1,5,5);
                if(b.hasFocus()){g.setColor(primary?WHITE:ACCENT);g.drawRect(3,3,c.getWidth()-7,c.getHeight()-7);}
                g.dispose(); super.paint(gg,c);
            }
            @Override protected void paintButtonPressed(Graphics g, AbstractButton b) {}
        });
        b.setRolloverEnabled(true);
    }
    static JPanel surface(LayoutManager layout,int pad) {
        JPanel p=new JPanel(layout); p.setBackground(WHITE);
        p.setBorder(new CompoundBorder(new LineBorder(LINE,1,true),new EmptyBorder(pad,pad,pad,pad))); return p;
    }
    static JLabel muted(String text) { JLabel l=new JLabel(text); l.setForeground(MUTED); return l; }
    static JLabel headline(String text, int size) {
        JLabel title = new JLabel(text);
        title.setFont(bold(size));
        title.setForeground(INK);
        return title;
    }
    static Icon icon(String name) {
        return icons.computeIfAbsent(name, key -> {
            BufferedImage image = asset("phosphor/" + key + ".png");
            if (image == null) return null;
            Image small = image.getScaledInstance(18, 18, Image.SCALE_SMOOTH);
            return new ImageIcon(new java.awt.image.BaseMultiResolutionImage(small, image));
        });
    }
    static void scroll(JScrollPane s) { s.setBorder(BorderFactory.createEmptyBorder()); s.getVerticalScrollBar().setUnitIncrement(18); s.getHorizontalScrollBar().setUnitIncrement(18); }
    static Color statusTint(String status) {
        return switch (status) {
            case "Berlangsung", "Memimpin", "Sah", "Aktif" -> new Color(0xE3EDE5);
            case "Terjual", "Menang" -> new Color(0xF4EBD9);
            case "Belum dibuka" -> STONE;
            case "Diblokir", "Didiskualifikasi" -> BLUSH;
            default -> PAPER;
        };
    }
    static void navigation(JTabbedPane tabs) {
        tabs.setBackground(PAPER);
        tabs.setUI(new BasicTabbedPaneUI() {
            @Override protected void installDefaults() {
                super.installDefaults();
                tabInsets = new Insets(8, 10, 8, 10);
                tabAreaInsets = new Insets(0, 0, 2, 0);
                contentBorderInsets = new Insets(0, 0, 0, 0);
                selectedTabPadInsets = new Insets(0, 0, 0, 0);
            }
            @Override protected void paintTabBackground(Graphics g, int placement, int index,
                    int x, int y, int w, int h, boolean selected) {
                g.setColor(selected ? WHITE : PAPER);
                g.fillRect(x, y, w, h);
            }
            @Override protected void paintTabBorder(Graphics g, int placement, int index,
                    int x, int y, int w, int h, boolean selected) {
                g.setColor(selected ? ACCENT : LINE);
                g.fillRect(x, y+h-2, w, selected ? 2 : 1);
            }
            @Override protected void paintContentBorder(Graphics g, int placement, int selectedIndex) {}
        });
    }
    static BufferedImage asset(String path) { try{return ImageIO.read(Path.of("assets").resolve(path).toFile());}catch(IOException e){return null;} }
}
