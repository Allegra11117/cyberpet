package com.cyberpet.desktop;

import java.awt.*;
import java.awt.event.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.*;

/**
 * 桌面宠 Swing 客户端。
 *
 * <p>启动后在桌面右下角显示一只可拖拽的浮动桌宠图标，
 * 点击展开聊天窗口，通过 HTTP + SSE 流与后端
 * {@code http://localhost:8910/api/text-chat} 通信。</p>
 *
 * <p>无需浏览器 —— 全部使用原生 Java Swing 组件渲染。</p>
 *
 * @author cyberpet
 */
public class CyberPetDesktop {

    // ---------- 后端 API ----------
    private static final String API_URL = "http://localhost:8910/api/text-chat";
    private static final String PET_IMAGE_CLASSPATH = "/static/images/pet.png";

    // ---------- 桌宠窗口 ----------
    private JFrame petFrame;
    private JLabel petImageLabel;
    private JLabel statusLabel;

    // ---------- 聊天窗口 ----------
    private JFrame chatFrame;
    private JTextPane chatTextPane;
    private JTextField inputField;
    private JButton sendBtn;

    // ---------- 状态 ----------
    private final AtomicBoolean isStreaming = new AtomicBoolean(false);
    private volatile Thread sseThread;

    private final HttpClient httpClient = HttpClient.newHttpClient();
    private BufferedImage petImage;

    // ---------- 拖拽 ----------
    private int dragX, dragY;

    /**
     * 启动桌面宠。
     *
     * @param args 命令行参数（未使用）
     */
    public static void main(String[] args) {
        SwingUtilities.invokeLater(CyberPetDesktop::new);
    }

    /**
     * 构造桌面宠，初始化桌宠窗口和聊天窗口。
     */
    public CyberPetDesktop() {
        System.out.println("[桌宠] 正在初始化...");
        loadPetImage();
        initPetWindow();
        initChatWindow();
        startFloatingAnimation();
        // 启动后先闪烁吸引注意
        startAttentionAnimation();
        System.out.println("[桌宠] 桌宠已出现在桌面右下角！点击宠物即可打开聊天窗口。");
    }

    // ==================== 桌宠窗口 ====================

    private void loadPetImage() {
        try (InputStream is = getClass().getResourceAsStream(PET_IMAGE_CLASSPATH)) {
            if (is != null) {
                petImage = ImageIO.read(is);
            }
        } catch (IOException ignored) {
            // 图片不可用，使用占位图标
        }
    }

    private void initPetWindow() {
        petFrame = new JFrame();
        petFrame.setUndecorated(true);
        petFrame.setAlwaysOnTop(true);
        petFrame.setFocusableWindowState(false);

        // 面板
        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setOpaque(false);
        panel.setBorder(new EmptyBorder(8, 8, 8, 8));

        // 宠物头像（圆形裁剪由绘制实现）
        petImageLabel = new JLabel() {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                if (petImage != null) {
                    // 裁剪为圆形
                    int size = Math.min(getWidth(), getHeight());
                    Ellipse2D circle = new Ellipse2D.Double(
                            (getWidth() - size) / 2.0, (getHeight() - size) / 2.0, size, size);
                    g2.setClip(circle);
                    g2.drawImage(petImage, 0, 0, getWidth(), getHeight(), this);
                } else {
                    // 占位圆
                    g2.setColor(new Color(99, 102, 241));
                    g2.fillOval(10, 10, getWidth() - 20, getHeight() - 20);
                    g2.setColor(Color.WHITE);
                    g2.setFont(new Font("SansSerif", Font.BOLD, 28));
                    FontMetrics fm = g2.getFontMetrics();
                    String txt = "🐱";
                    g2.drawString(txt, (getWidth() - fm.stringWidth(txt)) / 2,
                            (getHeight() + fm.getAscent()) / 2);
                }
                g2.dispose();
            }
        };
        petImageLabel.setPreferredSize(new Dimension(96, 96));
        panel.add(petImageLabel, BorderLayout.CENTER);

        // 状态文字
        statusLabel = new JLabel("🐱 小黑", SwingConstants.CENTER);
        statusLabel.setFont(new Font("SansSerif", Font.PLAIN, 12));
        statusLabel.setForeground(new Color(99, 102, 241));

        // 半透明背景
        JLabel statusBg = new JLabel();
        statusBg.setLayout(new BorderLayout());
        statusBg.setOpaque(true);
        statusBg.setBackground(new Color(255, 255, 255, 220));
        statusBg.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(200, 200, 230), 1),
                new EmptyBorder(3, 10, 3, 10)));
        statusBg.add(statusLabel, BorderLayout.CENTER);
        panel.add(statusBg, BorderLayout.SOUTH);

        // 窗口形状：软圆角矩形
        petFrame.setContentPane(panel);
        petFrame.pack();

        // 设置窗口为圆角矩形
        Dimension size = petFrame.getSize();
        petFrame.setShape(new RoundRectangle2D.Double(0, 0, size.width, size.height, 30, 30));

        // 背景透明（平台相关，Windows 下可能需要额外处理）
        petFrame.setBackground(new Color(0, 0, 0, 0));

        // 初始位置：先在屏幕中央出现，然后滑到右下角
        Dimension screen = Toolkit.getDefaultToolkit().getScreenSize();
        int centerX = (screen.width - size.width) / 2;
        int centerY = (screen.height - size.height) / 2;
        petFrame.setLocation(centerX, centerY);

        // 0.8 秒后滑动到右下角
        final int targetX = screen.width - size.width - 30;
        final int targetY = screen.height - size.height - 80;
        javax.swing.Timer slideTimer = new javax.swing.Timer(16, null);
        final long startTime = System.currentTimeMillis();
        final int startX = centerX;
        final int startY = centerY;
        slideTimer.addActionListener(evt -> {
            float t = Math.min(1f, (System.currentTimeMillis() - startTime) / 800f);
            // easeOutCubic
            float eased = 1 - (1 - t) * (1 - t) * (1 - t);
            petFrame.setLocation(
                    startX + (int) ((targetX - startX) * eased),
                    startY + (int) ((targetY - startY) * eased));
            if (t >= 1f) slideTimer.stop();
        });
        slideTimer.setRepeats(true);
        slideTimer.start();

        // 点击展开/收起聊天
        panel.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                toggleChat();
            }
        });

        // 拖拽支持
        panel.addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                dragX = e.getXOnScreen() - petFrame.getX();
                dragY = e.getYOnScreen() - petFrame.getY();
            }
        });
        panel.addMouseMotionListener(new MouseAdapter() {
            @Override
            public void mouseDragged(MouseEvent e) {
                petFrame.setLocation(e.getXOnScreen() - dragX, e.getYOnScreen() - dragY);
            }
        });

        // 右键退出
        JPopupMenu popup = new JPopupMenu();
        JMenuItem exitItem = new JMenuItem("退出");
        exitItem.addActionListener(e -> System.exit(0));
        popup.add(exitItem);
        panel.setComponentPopupMenu(popup);

        petFrame.setVisible(true);
    }

    // ==================== 浮动动画 ====================

    /**
     * 启动后短暂放大缩小，吸引注意力。
     */
    private void startAttentionAnimation() {
        final Dimension originalSize = petFrame.getSize();
        javax.swing.Timer timer = new javax.swing.Timer(100, null);
        final long startTime = System.currentTimeMillis();
        timer.addActionListener(e -> {
            float elapsed = (System.currentTimeMillis() - startTime) / 1000f;
            if (elapsed > 2f) {
                petFrame.setSize(originalSize);
                ((javax.swing.Timer) e.getSource()).stop();
                return;
            }
            float scale = 1f + (float) (Math.sin(elapsed * Math.PI * 3) * 0.12 * Math.max(0, 1 - elapsed / 2f));
            petFrame.setSize((int) (originalSize.width * scale), (int) (originalSize.height * scale));
        });
        timer.start();
    }

    private void startFloatingAnimation() {
        Timer timer = new Timer(50, null);
        final int[] frameCount = {0};
        final int startY = petFrame.getY();
        timer.addActionListener(e -> {
            frameCount[0]++;
            double offset = Math.sin(frameCount[0] * 0.04) * 6;
            petFrame.setLocation(petFrame.getX(), (int) (startY + offset));
        });
        timer.start();
    }

    // ==================== 聊天窗口 ====================

    private void initChatWindow() {
        chatFrame = new JFrame("小黑 - 聊天");
        chatFrame.setDefaultCloseOperation(JFrame.HIDE_ON_CLOSE);
        chatFrame.setResizable(false);

        JPanel root = new JPanel(new BorderLayout());
        root.setBorder(BorderFactory.createEmptyBorder(4, 4, 4, 4));

        // ---- 头部 ----
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(new Color(99, 102, 241));
        header.setBorder(new EmptyBorder(10, 14, 10, 14));

        JLabel titleLbl = new JLabel("🐱 小黑 - 聊天窗口");
        titleLbl.setForeground(Color.WHITE);
        titleLbl.setFont(new Font("SansSerif", Font.BOLD, 14));
        header.add(titleLbl, BorderLayout.WEST);

        JButton closeBtn = new JButton("✕");
        closeBtn.setFont(new Font("SansSerif", Font.BOLD, 14));
        closeBtn.setForeground(Color.WHITE);
        closeBtn.setContentAreaFilled(false);
        closeBtn.setBorderPainted(false);
        closeBtn.setFocusPainted(false);
        closeBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        closeBtn.addActionListener(e -> hideChat());
        header.add(closeBtn, BorderLayout.EAST);

        root.add(header, BorderLayout.NORTH);

        // ---- 消息区域 ----
        chatTextPane = new JTextPane();
        chatTextPane.setEditable(false);
        chatTextPane.setBackground(new Color(249, 250, 251));
        chatTextPane.setFont(new Font("SansSerif", Font.PLAIN, 14));
        chatTextPane.setBorder(new EmptyBorder(10, 12, 10, 12));

        JScrollPane scrollPane = new JScrollPane(chatTextPane);
        scrollPane.setPreferredSize(new Dimension(400, 420));
        scrollPane.setBorder(null);
        scrollPane.setVerticalScrollBarPolicy(JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED);
        root.add(scrollPane, BorderLayout.CENTER);

        // ---- 输入区域 ----
        JPanel inputPanel = new JPanel(new BorderLayout(6, 0));
        inputPanel.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, new Color(229, 231, 235)),
                new EmptyBorder(8, 8, 8, 8)));

        inputField = new JTextField();
        inputField.setFont(new Font("SansSerif", Font.PLAIN, 14));
        inputField.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(new Color(209, 213, 219)),
                new EmptyBorder(6, 10, 6, 10)));
        inputField.addActionListener(e -> sendMessage());
        inputPanel.add(inputField, BorderLayout.CENTER);

        sendBtn = new JButton("发送");
        sendBtn.setFont(new Font("SansSerif", Font.BOLD, 13));
        sendBtn.setBackground(new Color(34, 197, 94));
        sendBtn.setForeground(Color.WHITE);
        sendBtn.setBorderPainted(false);
        sendBtn.setFocusPainted(false);
        sendBtn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        sendBtn.setBorder(new EmptyBorder(8, 18, 8, 18));
        sendBtn.addActionListener(e -> sendMessage());
        inputPanel.add(sendBtn, BorderLayout.EAST);

        root.add(inputPanel, BorderLayout.SOUTH);
        chatFrame.setContentPane(root);
        chatFrame.pack();
    }

    // ==================== 聊天逻辑 ====================

    private void toggleChat() {
        if (chatFrame.isVisible()) {
            hideChat();
        } else {
            showChat();
        }
    }

    private void showChat() {
        // 定位在桌宠左侧
        Point petLoc = petFrame.getLocation();
        Dimension petSize = petFrame.getSize();
        Dimension chatSize = chatFrame.getSize();
        chatFrame.setLocation(petLoc.x - chatSize.width - 10,
                Math.max(0, petLoc.y + petSize.height / 2 - chatSize.height / 2));
        chatFrame.setVisible(true);
        inputField.requestFocus();
    }

    private void hideChat() {
        // 终止正在进行的 SSE 流
        if (sseThread != null && sseThread.isAlive()) {
            sseThread.interrupt();
        }
        chatFrame.setVisible(false);
    }

    private void sendMessage() {
        String text = inputField.getText().trim();
        if (text.isEmpty() || isStreaming.get()) return;

        isStreaming.set(true);
        inputField.setEnabled(false);
        sendBtn.setEnabled(false);
        inputField.setText("");

        appendMessage(text, true);
        updateStatus("🤔 思考中...");

        // 后台线程读取 SSE 流
        sseThread = new Thread(() -> readSSEStream(text));
        sseThread.setDaemon(true);
        sseThread.start();
    }

    private void readSSEStream(String userMessage) {
        try {
            String jsonBody = "{\"text\":\"" + escapeJson(userMessage) + "\"}";

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(API_URL))
                    .header("Content-Type", "application/json")
                    .timeout(java.time.Duration.ofMinutes(5))
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody))
                    .build();

            HttpResponse<InputStream> response = httpClient.send(request,
                    HttpResponse.BodyHandlers.ofInputStream());

            if (response.statusCode() != 200) {
                SwingUtilities.invokeLater(() -> appendMessage("服务器错误: HTTP " + response.statusCode(), false));
                return;
            }

            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(response.body(), StandardCharsets.UTF_8))) {

                StringBuilder aiContent = new StringBuilder();
                appendMessage("", false); // 占位气泡
                int aiBubbleStart = chatTextPane.getDocument().getLength();

                String line;
                while ((line = reader.readLine()) != null) {
                    if (Thread.currentThread().isInterrupted()) break;

                    if (line.startsWith("data:")) {
                        String content = line.substring(5).trim();
                        if ("[DONE]".equals(content)) {
                            SwingUtilities.invokeLater(() -> {
                                updateAIBubble(aiBubbleStart, aiContent.toString());
                                updateStatus("😊 回复完成");
                            });
                            break;
                        }
                        aiContent.append(content);
                        final String currentText = aiContent.toString();
                        SwingUtilities.invokeLater(() -> {
                            updateAIBubble(aiBubbleStart, currentText);
                            updateStatus("😄 正在回复...");
                            scrollChatToBottom();
                        });
                    }
                }
            }
        } catch (java.net.ConnectException e) {
            SwingUtilities.invokeLater(() -> {
                updateStatus("😴 后端未启动");
                appendMessage("后端服务未启动，请双击运行 启动桌宠.bat 后再试", false);
            });
        } catch (InterruptedException ignored) {
            // 用户关闭了聊天窗口
        } catch (IOException e) {
            SwingUtilities.invokeLater(() -> {
                updateStatus("😢 连接失败");
                String errMsg = "无法连接后端服务，请确保已运行启动桌宠.bat\n(" + e.getMessage() + ")";
                appendMessage(errMsg, false);
            });
        } finally {
            SwingUtilities.invokeLater(() -> {
                isStreaming.set(false);
                inputField.setEnabled(true);
                sendBtn.setEnabled(true);
                inputField.requestFocus();
            });
        }
    }

    /**
     * 更新 AI 正在写入的气泡内容（替换上次追加的 AI 消息）。
     */
    private void updateAIBubble(int startOffset, String newText) {
        try {
            StyledDocument doc = (StyledDocument) chatTextPane.getDocument();
            int length = doc.getLength() - startOffset;
            if (length > 0) {
                doc.remove(startOffset, length);
            }
            // 追加新内容
            SimpleAttributeSet attrs = new SimpleAttributeSet();
            StyleConstants.setForeground(attrs, new Color(31, 41, 55));
            StyleConstants.setBold(attrs, true);
            doc.insertString(startOffset, "🐱 小黑：", attrs);

            SimpleAttributeSet bodyAttrs = new SimpleAttributeSet();
            StyleConstants.setForeground(bodyAttrs, new Color(31, 41, 55));
            StyleConstants.setBold(bodyAttrs, false);
            doc.insertString(doc.getLength(), newText + "\n\n", bodyAttrs);
        } catch (BadLocationException ignored) {
        }
    }

    /**
     * 在聊天文本区域追加一条消息。
     *
     * @param text   消息内容
     * @param isUser true 表示用户消息，右对齐蓝色；false 表示 AI 消息
     */
    private void appendMessage(String text, boolean isUser) {
        try {
            StyledDocument doc = (StyledDocument) chatTextPane.getDocument();
            SimpleAttributeSet attrs = new SimpleAttributeSet();

            if (isUser) {
                StyleConstants.setForeground(attrs, new Color(59, 130, 246));
                StyleConstants.setBold(attrs, true);
                doc.insertString(doc.getLength(), "👤 你：", attrs);

                SimpleAttributeSet bodyAttrs = new SimpleAttributeSet();
                StyleConstants.setForeground(bodyAttrs, new Color(59, 130, 246));
                StyleConstants.setBold(bodyAttrs, false);
                doc.insertString(doc.getLength(), text + "\n\n", bodyAttrs);
            } else {
                // AI 占位或错误消息
                StyleConstants.setForeground(attrs, new Color(31, 41, 55));
                StyleConstants.setBold(attrs, true);
                doc.insertString(doc.getLength(), "🐱 小黑：", attrs);

                SimpleAttributeSet bodyAttrs = new SimpleAttributeSet();
                StyleConstants.setForeground(bodyAttrs, new Color(31, 41, 55));
                StyleConstants.setBold(bodyAttrs, false);
                doc.insertString(doc.getLength(), text + "\n\n", bodyAttrs);
            }
            scrollChatToBottom();
        } catch (BadLocationException ignored) {
        }
    }

    private void scrollChatToBottom() {
        chatTextPane.setCaretPosition(chatTextPane.getDocument().getLength());
    }

    private void updateStatus(String status) {
        statusLabel.setText(status);
    }

    /**
     * 对 JSON 字符串中的特殊字符进行转义。
     */
    private static String escapeJson(String s) {
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
