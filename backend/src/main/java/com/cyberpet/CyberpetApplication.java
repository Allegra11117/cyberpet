package com.cyberpet;

import java.util.Arrays;

import javax.swing.SwingUtilities;

import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import com.cyberpet.desktop.CyberPetDesktop;

/**
 * 桌宠应用主入口。
 *
 * <p>默认仅启动 Spring Boot 后端（端口 8910）。
 * 如需同时启动 Java 桌面宠窗口，可在启动时传入 --desktop 参数。
 *
 * @author cyberpet
 */
@SpringBootApplication
@MapperScan("com.cyberpet.mapper")
public class CyberpetApplication {

    public static void main(String[] args) {
        boolean desktopMode = Arrays.asList(args).contains("--desktop");

        // 带 --desktop 参数时才启动 Java 桌面宠窗口
        if (desktopMode) {
            new Thread(() -> SwingUtilities.invokeLater(CyberPetDesktop::new), "pet-launcher").start();
        }

        // 主线程启动 Spring Boot
        try {
            SpringApplication.run(CyberpetApplication.class, args);
        } catch (Exception e) {
            System.err.println("[桌宠] 后端启动异常: " + e.getMessage());
            // 后端启动失败时，若启动了桌面宠窗口则仍然可见
        }
    }
}
