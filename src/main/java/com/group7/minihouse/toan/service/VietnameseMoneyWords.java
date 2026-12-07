package com.group7.minihouse.toan.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

final class VietnameseMoneyWords {
    private static final String[] DIGITS = {
        "không", "một", "hai", "ba", "bốn", "năm", "sáu", "bảy", "tám", "chín"
    };
    private static final String[] SCALES = {"", "nghìn", "triệu"};

    private VietnameseMoneyWords() {}

    static String read(BigDecimal amount) {
        String[] parts = amount.abs().stripTrailingZeros().toPlainString().split("\\.");
        String whole = parts[0];
        List<String> words = new ArrayList<>();
        if (amount.signum() < 0) {
            words.add("âm");
        }
        if (whole.equals("0")) {
            words.add(DIGITS[0]);
        }
        int firstLength = (whole.length() - 1) % 3 + 1;
        for (int start = 0, end = firstLength; start < whole.length(); start = end, end += 3) {
            int group = Integer.parseInt(whole.substring(start, end));
            if (group == 0) {
                continue;
            }
            readGroup(group, start > 0, words);
            int scale = (whole.length() - end) / 3;
            if (scale % 3 != 0) {
                words.add(SCALES[scale % 3]);
            }
            for (int i = 0; i < scale / 3; i++) {
                words.add("tỷ");
            }
        }
        if (parts.length == 2) {
            words.add("phẩy");
            for (char digit : parts[1].toCharArray()) {
                words.add(DIGITS[digit - '0']);
            }
        }
        words.add("đồng");
        String text = String.join(" ", words);
        return Character.toUpperCase(text.charAt(0)) + text.substring(1);
    }

    private static void readGroup(int group, boolean afterHigherGroup, List<String> words) {
        int hundreds = group / 100;
        int tens = group / 10 % 10;
        int ones = group % 10;
        boolean readHundreds = hundreds > 0 || afterHigherGroup;
        if (readHundreds) {
            words.add(DIGITS[hundreds]);
            words.add("trăm");
        }
        if (tens > 1) {
            words.add(DIGITS[tens]);
            words.add("mươi");
        } else if (tens == 1) {
            words.add("mười");
        } else if (ones > 0 && readHundreds) {
            words.add("linh");
        }
        if (ones > 0) {
            words.add(ones == 1 && tens > 1 ? "mốt" : ones == 5 && tens > 0 ? "lăm" : DIGITS[ones]);
        }
    }
}
