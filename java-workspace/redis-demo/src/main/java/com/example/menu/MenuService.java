package com.example.menu;

import com.example.service.CacheAvalancheDemoService;
import com.example.service.CacheBreakdownDemoService;
import com.example.service.CachePenetrationDemoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Scanner;

/**
 * 交互式菜单服务
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MenuService {

    private final CachePenetrationDemoService cachePenetrationDemoService;
    private final CacheBreakdownDemoService cacheBreakdownDemoService;
    private final CacheAvalancheDemoService cacheAvalancheDemoService;

    public void showMenu() {
        Scanner scanner = new Scanner(System.in);

        while (true) {
            printMenu();

            String choice;
            try {
                choice = scanner.nextLine().trim();
            } catch (Exception e) {
                log.info("非交互式环境，自动运行所有演示...");
                runAllDemos();
                return;
            }

            switch (choice) {
                case "1":
                    cachePenetrationDemoService.run();
                    break;
                case "2":
                    cacheBreakdownDemoService.run();
                    break;
                case "3":
                    cacheAvalancheDemoService.run();
                    break;
                case "4":
                    runAllDemos();
                    break;
                case "0":
                    log.info("退出程序");
                    return;
                default:
                    log.warn("无效选择，请重新输入");
            }

            log.info("\n按回车键继续...");
            try {
                scanner.nextLine();
            } catch (Exception e) {
                return;
            }
        }
    }

    private void printMenu() {
        System.out.println("\n");
        System.out.println("╔══════════════════════════════════════════════════════════╗");
        System.out.println("║            Redis 缓存问题演示系统                         ║");
        System.out.println("╠══════════════════════════════════════════════════════════╣");
        System.out.println("║                                                          ║");
        System.out.println("║   [1] 缓存穿透演示 (Cache Penetration)                   ║");
        System.out.println("║       查询不存在的数据，绕过缓存攻击数据库                ║");
        System.out.println("║                                                          ║");
        System.out.println("║   [2] 缓存击穿演示 (Cache Breakdown)                     ║");
        System.out.println("║       热点key过期，大量并发请求打到数据库                 ║");
        System.out.println("║                                                          ║");
        System.out.println("║   [3] 缓存雪崩演示 (Cache Avalanche)                     ║");
        System.out.println("║       大量缓存同时过期，数据库压力剧增                    ║");
        System.out.println("║                                                          ║");
        System.out.println("║   [4] 运行所有演示                                       ║");
        System.out.println("║                                                          ║");
        System.out.println("║   [0] 退出程序                                           ║");
        System.out.println("║                                                          ║");
        System.out.println("╚══════════════════════════════════════════════════════════╝");
        System.out.print("\n请输入选项 (0-4): ");
    }

    private void runAllDemos() {
        cachePenetrationDemoService.run();

        log.info("\n");
        log.info("═══════════════════════════════════════════════════════════");
        log.info("                    下一个演示                             ");
        log.info("═══════════════════════════════════════════════════════════");

        cacheBreakdownDemoService.run();

        log.info("\n");
        log.info("═══════════════════════════════════════════════════════════");
        log.info("                    下一个演示                             ");
        log.info("═══════════════════════════════════════════════════════════");

        cacheAvalancheDemoService.run();
    }
}
