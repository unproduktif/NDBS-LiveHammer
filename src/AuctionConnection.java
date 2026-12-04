import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.concurrent.*;

import javax.net.ssl.*;
import javax.swing.SwingUtilities;

/** Listener TCP/UDP dan penulis TCP di luar event-dispatch thread Swing. */
final class AuctionConnection implements AutoCloseable {
    interface Listener {
        void message(String message);

        void image(String id, java.awt.image.BufferedImage image);

        void connection(String status);

        void tick(String id, long version, int seconds);
    }

    private final String host, name, display, encodedPass;
    private final boolean admin;
    private final Listener listener;
    private volatile Socket current;
    private volatile BlockingQueue<String> commands;
    private volatile boolean closed;

    AuctionConnection(String host, String name, String password, boolean admin, Listener listener) {
        this(host, name, password, admin, null, listener);
    }

    AuctionConnection(
            String host,
            String name,
            String password,
            boolean admin,
            String display,
            Listener listener) {
        this.host = host;
        this.name = name;
        this.display = display;
        this.admin = admin;
        encodedPass = Base64.getEncoder().encodeToString(password.getBytes(StandardCharsets.UTF_8));
        this.listener = listener;
    }

    private static Thread worker(String name, Runnable task) {
        Thread t = new Thread(task, name);
        t.setDaemon(true);
        t.start();
        return t;
    }

    void start() {
        worker("auction-connection", this::connect);
    }

    boolean send(String line) {
        BlockingQueue<String> queue = commands;
        return queue != null && queue.offer(line);
    }

    private void status(String text) {
        later(() -> listener.connection(text));
    }

    private void connect() {
        boolean previouslyConnected = false;
        while (!closed) {
            status("Menyinkronkan");
            try (DatagramSocket udp = new DatagramSocket();
                    Socket socket =
                            Boolean.getBoolean("hammer.tls")
                                    ? SSLSocketFactory.getDefault().createSocket()
                                    : new Socket()) {
                current = socket;
                socket.connect(new InetSocketAddress(host, LiveHammerServer.TCP_PORT), 4000);
                socket.setSoTimeout(20000);
                if (socket instanceof SSLSocket ssl) {
                    SSLParameters params = ssl.getSSLParameters();
                    params.setEndpointIdentificationAlgorithm("HTTPS");
                    ssl.setSSLParameters(params);
                    ssl.startHandshake();
                }
                udp.connect(socket.getInetAddress(), LiveHammerServer.UDP_PORT);
                BufferedReader in =
                        new BufferedReader(
                                new InputStreamReader(
                                        socket.getInputStream(), StandardCharsets.UTF_8));
                BufferedWriter out =
                        new BufferedWriter(
                                new OutputStreamWriter(
                                        socket.getOutputStream(), StandardCharsets.UTF_8));
                BlockingQueue<String> queue = new ArrayBlockingQueue<>(64);
                queue.add(
                        display == null
                                ? String.join(
                                        "|",
                                        "LOGIN",
                                        name,
                                        "" + udp.getLocalPort(),
                                        admin ? "ADMIN" : "BIDDER",
                                        encodedPass)
                                : String.join("|", "REGISTER", name, display, encodedPass));
                Thread writer = worker("tcp-send", () -> write(socket, out, queue));
                worker("udp-listener", () -> listenUdp(socket, udp));
                try {
                    String msg;
                    while (!closed && (msg = in.readLine()) != null) {
                        if (msg.startsWith("BUSY|")
                                || msg.startsWith("LOGIN_FAIL|")
                                || msg.startsWith("REGISTERED|")) {
                            dispatch(msg);
                            return;
                        }
                        if (msg.startsWith("CATALOG|")) {
                            previouslyConnected = true;
                            String snapshot = msg;
                            later(
                                    () -> {
                                        if (current != socket || socket.isClosed()) return;
                                        commands = queue;
                                        listener.message(snapshot);
                                    });
                        } else if (msg.startsWith("IMAGE|")) {
                            String[] p = msg.split("\\|", 3);
                            var img = ImageUtil.base64ToImage(p[2]);
                            if (img != null) later(() -> listener.image(p[1], img));
                        } else if (!msg.equals("PONG")) dispatch(msg);
                    }
                } finally {
                    writer.interrupt();
                }
                if (!previouslyConnected) {
                    dispatch(
                            "LOGIN_FAIL|Koneksi terputus sebelum selesai. Periksa alamat server"
                                + " lalu coba lagi.");
                    return;
                }
                status("Terputus • menyambung ulang");
            } catch (IOException e) {
                if (!previouslyConnected) {
                    dispatch(
                            "LOGIN_FAIL|Tidak dapat terhubung. Periksa alamat, server dan"
                                + " pengaturan TLS. "
                                    + ItemInfo.clean(e.getMessage()));
                    return;
                }
                status("Terputus • menyambung ulang");
            } finally {
                commands = null;
                current = null;
            }
            try {
                Thread.sleep(2000);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void dispatch(String msg) {
        later(() -> listener.message(msg));
    }

    private void later(Runnable task) {
        SwingUtilities.invokeLater(
                () -> {
                    if (!closed) task.run();
                });
    }

    private void listenUdp(Socket tcp, DatagramSocket udp) {
        byte[] bytes = new byte[256];
        while (!udp.isClosed()) {
            DatagramPacket pkt = new DatagramPacket(bytes, bytes.length);
            try {
                udp.receive(pkt);
                String[] p =
                        new String(bytes, 0, pkt.getLength(), StandardCharsets.UTF_8).split("\\|");
                if (p.length != 4 || !p[0].equals("TICK")) continue;
                long version = Long.parseLong(p[3]);
                int seconds = Integer.parseInt(p[2]);
                SwingUtilities.invokeLater(
                        () -> {
                            if (current == tcp) listener.tick(p[1], version, seconds);
                        });
            } catch (NumberFormatException ignored) {
            } catch (IOException e) {
                return;
            }
        }
    }

    private static void write(Socket socket, BufferedWriter out, BlockingQueue<String> queue) {
        try {
            while (!socket.isClosed()) {
                String cmd = queue.poll(5, TimeUnit.SECONDS);
                out.write(cmd == null ? "PING" : cmd);
                out.newLine();
                out.flush();
            }
        } catch (InterruptedException ignored) {
        } catch (IOException e) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    public void close() {
        closed = true;
        Socket socket = current;
        if (socket != null)
            try {
                socket.close();
            } catch (IOException ignored) {
            }
    }
}
