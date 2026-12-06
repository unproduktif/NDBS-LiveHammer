import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.*;
import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.*;
import javax.swing.plaf.basic.BasicButtonUI;
import javax.swing.table.DefaultTableCellRenderer;

/** Shared, dependency-free visual system. */
final class LiveHammerStyle {
    static final Color INK = new Color(0x111827), PAPER = new Color(0xF1F5F9),
        BLUE = new Color(0x2563EB), GREEN = new Color(0x047857), RED = new Color(0xB91C1C),
        MUTED = new Color(0x64748B), LINE = new Color(0xDCE3EC), WHITE = Color.WHITE;
    private LiveHammerStyle() {}
    static void install() {
        Font body = new Font("SansSerif", Font.PLAIN, 13);
        for (String key : new String[]{"Label","Button","TextField","TextArea","PasswordField","Table","TableHeader","ComboBox","TabbedPane","CheckBox","OptionPane","List","ToolTip"}) {
            UIManager.put(key+".font",body); UIManager.put(key+".foreground",INK);
        }
        UIManager.put("Panel.background",PAPER);
        UIManager.put("Button.background",WHITE);
        UIManager.put("TextField.background",WHITE);
        UIManager.put("TextArea.background",WHITE);
        Border input = new CompoundBorder(new LineBorder(LINE,1,true),new EmptyBorder(8,10,8,10));
        UIManager.put("TextField.border",input); UIManager.put("PasswordField.border",input);
        UIManager.put("TextArea.border",new EmptyBorder(8,10,8,10));
        UIManager.put("Table.selectionBackground",new Color(0xDBEAFE));
        UIManager.put("Table.selectionForeground",INK);
        UIManager.put("TabbedPane.selected",WHITE);
        UIManager.put("TabbedPane.contentAreaColor",WHITE);
        UIManager.put("TabbedPane.tabInsets",new Insets(9,13,9,13));
        UIManager.put("ScrollPane.border",new LineBorder(LINE,1,true));
    }
    static void primary(JButton b) { style(b,true); }
    static void secondary(JButton b) { style(b,false); }
    private static void style(JButton b, boolean primary) {
        b.setUI(new BasicButtonUI()); b.setOpaque(false); b.setContentAreaFilled(false);
        b.setBorderPainted(false); b.setFocusPainted(false);
        b.setBorder(new EmptyBorder(9,12,9,12));
        b.setFont(b.getFont().deriveFont(Font.BOLD,12f));
        b.setForeground(primary?WHITE:INK); b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setUI(new BasicButtonUI(){
            @Override public void paint(Graphics gg,JComponent c){
                Graphics2D g=(Graphics2D)gg.create(); ImageUtil.hints(g);
                ButtonModel m=b.getModel();
                Color bg=!b.isEnabled()?new Color(0xE2E8F0):primary?(m.isPressed()?new Color(0x1E40AF):m.isRollover()?new Color(0x1D4ED8):BLUE):(m.isPressed()?new Color(0xDBEAFE):m.isRollover()?new Color(0xEFF6FF):WHITE);
                g.setColor(bg); g.fillRoundRect(0,0,c.getWidth()-1,c.getHeight()-1,12,12);
                g.setColor(b.hasFocus()?BLUE:primary?bg:LINE); g.drawRoundRect(0,0,c.getWidth()-1,c.getHeight()-1,12,12);
                if(b.hasFocus()){g.setColor(primary?WHITE:BLUE);g.drawRoundRect(3,3,c.getWidth()-7,c.getHeight()-7,9,9);}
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
    static void scroll(JScrollPane s) { s.setBorder(BorderFactory.createEmptyBorder()); s.getVerticalScrollBar().setUnitIncrement(18); s.getHorizontalScrollBar().setUnitIncrement(18); }
    static void table(JTable t) {
        t.setShowGrid(false);t.setIntercellSpacing(new Dimension(0,1));t.setRowHeight(30);t.setFillsViewportHeight(true);
        t.getTableHeader().setReorderingAllowed(false);
        t.setDefaultRenderer(Object.class,new DefaultTableCellRenderer(){
            @Override public Component getTableCellRendererComponent(JTable table,Object v,boolean sel,boolean focus,int r,int c){
                super.getTableCellRendererComponent(table,v,sel,focus,r,c);putClientProperty("html.disable",Boolean.TRUE);setBorder(new EmptyBorder(4,8,4,8));if(!sel)setBackground(r%2==0?WHITE:new Color(0xF8FAFC));return this;
            }});
        t.getTableHeader().setDefaultRenderer(new DefaultTableCellRenderer(){
            @Override public Component getTableCellRendererComponent(JTable table,Object v,boolean s,boolean f,int r,int c){
                super.getTableCellRendererComponent(table,v,false,false,r,c);setBackground(INK);setForeground(WHITE);setBorder(new EmptyBorder(8,8,8,8));setFont(table.getFont().deriveFont(Font.BOLD,12f));return this;
            }});
    }
    static BufferedImage asset(String path) { try{return ImageIO.read(Path.of("assets").resolve(path).toFile());}catch(IOException e){return null;} }
}
