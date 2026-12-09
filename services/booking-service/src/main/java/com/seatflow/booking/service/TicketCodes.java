package com.seatflow.booking.service;

import java.security.SecureRandom;

/** Short, readable ticket codes like SF-7K3PQ9XD (no 0/O or 1/I to avoid mix-ups at the counter). */
final class TicketCodes {

    private static final String ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private TicketCodes() {
    }

    static String next() {
        StringBuilder code = new StringBuilder("SF-");
        for (int i = 0; i < 8; i++) {
            code.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return code.toString();
    }
}
