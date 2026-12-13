import java.awt.*;
import java.io.*;
import java.net.*;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.file.*;
import java.util.Arrays;
import javax.swing.*;
import org.springframework.boot.loader.launch.JarLauncher;

/** Keep Spring and the desktop controller in one process so closing it also closes H2. */
public final class Launcher {
    private static final String TITLE = "课序 · 课程变更影响分析系统";
    private static final Color BLUE = new Color(0x205BD5);
    private static FileLock lock;

    public static void main(String[] args) {
        Path home = Path.of(System.getProperty("jpackage.app-path")).toAbsolutePath().getParent();
        Path data = home.resolve("运行数据");
        Path log = data.resolve("启动日志.txt");
        boolean check = Arrays.asList(args).contains("--self-test");
        try {
            Files.createDirectories(data);
            lock = FileChannel.open(data.resolve("app.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE).tryLock();
            if (lock == null) {
                if (!check) JOptionPane.showMessageDialog(null, "系统已启动，请在任务栏中打开「课序」窗口。", TITLE, JOptionPane.INFORMATION_MESSAGE);
                System.exit(2);
            }
            var output = new PrintStream(Files.newOutputStream(log), true, "UTF-8");
            System.setOut(output);
            System.setErr(output);
            int port = choosePort();
            String url = "http://127.0.0.1:" + port;
            System.setProperty("java.awt.headless", "false");
            JarLauncher.main(new String[] {
                "--spring.config.location=classpath:/application.yml", "--spring.profiles.active=demo",
                "--app.seed=true", "--server.address=127.0.0.1", "--server.port=" + port,
                "--spring.datasource.url=jdbc:h2:file:" + data.resolve("courses").toString().replace('\\', '/') +
                    ";MODE=MySQL;DATABASE_TO_LOWER=TRUE;AUTO_SERVER=FALSE"
            });
            if (check) {
                for (String route : new String[]{"/", "/api/health", "/api/workspace"}) {
                    var request = (HttpURLConnection) URI.create(url + route).toURL().openConnection(Proxy.NO_PROXY);
                    request.setReadTimeout(15000);
                    try (var body = request.getInputStream()) {
                        if (request.getResponseCode() != 200 || body.read() == -1) throw new IOException(route);
                    }
                    System.out.println("OK " + route);
                }
                System.exit(0);
            }
            EventQueue.invokeAndWait(() -> showWindow(url, !Arrays.asList(args).contains("--no-browser")));
        } catch (Throwable failure) {
            failure.printStackTrace();
            if (!check) JOptionPane.showMessageDialog(null,
                "启动失败。请将整个压缩包解压到可写的普通文件夹，保留 app 与 runtime。\n" +
                "请查看日志（如已生成）\n" + log + "\n" + failure, TITLE, JOptionPane.ERROR_MESSAGE);
            System.exit(1);
        }
    }

    private static int choosePort() throws IOException {
        try (var socket = new ServerSocket(18186, 1, InetAddress.getByName("127.0.0.1"))) {
            return socket.getLocalPort();
        } catch (BindException inUse) {
            try (var socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
                return socket.getLocalPort();
            }
        }
    }

    private static void showWindow(String url, boolean openBrowser) {
        JFrame frame = new JFrame(TITLE);
        frame.setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        JPanel panel = new JPanel(new GridLayout(4, 1, 0, 8));
        panel.setBorder(BorderFactory.createEmptyBorder(20, 24, 20, 24));
        panel.setBackground(Color.WHITE);
        JLabel title = new JLabel("课序    |    课程变更影响分析系统");
        title.setForeground(BLUE);
        title.setFont(new Font("Microsoft YaHei UI", Font.BOLD, 19));
        panel.add(title);
        panel.add(new JLabel("服务已启动。演示期间请保留此窗口，关闭即退出。"));
        JTextField address = new JTextField(url);
        address.setEditable(false);
        panel.add(address);
        JButton open = new JButton("在浏览器中打开系统");
        open.setBackground(BLUE);
        open.setForeground(Color.WHITE);
        open.setFocusPainted(false);
        open.addActionListener(event -> {
            try {
                Desktop.getDesktop().browse(URI.create(url));
            } catch (Exception e) {
                address.selectAll();
                JOptionPane.showMessageDialog(frame, "请复制窗口中的地址，在浏览器里打开。");
            }
        });
        panel.add(open);
        frame.add(panel);
        frame.pack();
        frame.setLocationRelativeTo(null);
        frame.setVisible(true);
        if (openBrowser) open.doClick();
    }
}
