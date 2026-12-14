package com.settleguard.auth;

import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.regex.Pattern;

public final class Passwords {
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z][A-Za-z0-9._-]{2,63}");

    private Passwords() {
    }

    public static BCryptPasswordEncoder encoder() {
        return new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2B, 12);
    }

    static String username(String input) {
        if (input == null || !USERNAME.matcher(input).matches()) {
            throw new IllegalArgumentException("Username must have 3–64 allowed ASCII characters.");
        }
        return input.toLowerCase(Locale.ROOT);
    }

    static boolean valid(String password) {
        if (password == null || password.length() < 4 || password.length() > 72
                || !StandardCharsets.UTF_8.newEncoder().canEncode(password)) {
            return false;
        }
        int length = password.getBytes(StandardCharsets.UTF_8).length;
        return length >= 12 && length <= 72;
    }

    static void require(String password) {
        if (!valid(password)) {
            throw new IllegalArgumentException("Password must contain 12–72 UTF-8 bytes.");
        }
    }
}
