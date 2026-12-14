package com.settleguard;

import com.settleguard.auth.AdminBootstrap;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class SettleGuardApplication {

    public static void main(String[] args) {
        if (args.length > 0 && "--bootstrap-admin".equals(args[0])) {
            if (args.length != 2) {
                throw new IllegalArgumentException("Usage: --bootstrap-admin <username>");
            }
            AdminBootstrap.command(args[1]);
            return;
        }
        SpringApplication.run(SettleGuardApplication.class, args);
    }
}
